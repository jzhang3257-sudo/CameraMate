#include "reconstruct.h"

#include "colmap/controllers/feature_extraction.h"
#include "colmap/controllers/feature_matching.h"
#include "colmap/controllers/global_pipeline.h"
#include "colmap/controllers/image_reader.h"
#include "colmap/controllers/incremental_pipeline.h"
#include "colmap/controllers/pairing.h"
#include "colmap/estimators/two_view_geometry.h"
#include "colmap/feature/extractor.h"
#include "colmap/feature/matcher.h"
#include "colmap/feature/sift.h"
#include "colmap/image/undistortion.h"
#include "colmap/scene/database.h"
#include "colmap/scene/reconstruction.h"
#include "colmap/scene/reconstruction_manager.h"
#include "colmap/sensor/bitmap.h"
#include "colmap/util/timer.h"

#include <glog/logging.h>

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <filesystem>
#include <fstream>
#include <mutex>
#include <regex>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace walkin {
namespace {

namespace fs = std::filesystem;

// Writes the stage and fraction for the Walk In screen, at most every 300 ms unless forced.
class Progress {
 public:
  Progress(std::string path, double from, double to)
      : path_(std::move(path)), from_(from), to_(to) {}

  // [fraction] is within the whole reconstruction, from 0 to 1.
  void Set(const std::string& label, double fraction, bool force = false) {
    if (path_.empty()) return;
    std::lock_guard<std::mutex> lock(mutex_);
    const auto now = std::chrono::steady_clock::now();
    if (!force && now - last_ < std::chrono::milliseconds(300)) return;
    last_ = now;
    const double value = from_ + (to_ - from_) * std::clamp(fraction, 0.0, 1.0);
    const std::string part = path_ + ".part";
    {
      std::ofstream out(part, std::ios::trunc);
      char number[32];
      std::snprintf(number, sizeof(number), "%.4f", value);
      out << label << "\n" << number << "\n";
      if (!out) return;
    }
    std::error_code ignored;
    fs::rename(part, path_, ignored);
  }

 private:
  const std::string path_;
  const double from_;
  const double to_;
  std::mutex mutex_;
  std::chrono::steady_clock::time_point last_{};
};

// Share of the reconstruction each stage takes, by its measured time on a phone-class CPU.
constexpr double kFeaturesEnd = 0.2;
constexpr double kMatchingEnd = 0.5;
constexpr double kMappingEnd = 0.93;

// Turns COLMAP's log lines into progress, and passes warnings on to logcat.
class ProgressSink : public google::LogSink {
 public:
  ProgressSink(Progress* progress, int frames) : progress_(progress), frames_(std::max(frames, 1)) {}

  void send(google::LogSeverity severity,
            const char* /*full_filename*/,
            const char* /*base_filename*/,
            int /*line*/,
            const google::LogMessageTime& /*time*/,
            const char* message,
            size_t message_len) override {
    const std::string text(message, message_len);
#ifdef __ANDROID__
    if (severity >= google::GLOG_WARNING) {
      __android_log_print(ANDROID_LOG_WARN, "WalkInColmap", "%s", text.c_str());
    }
#else
    (void)severity;
#endif
    std::smatch match;
    if (std::regex_search(text, match, processed_)) {
      const int done = std::stoi(match[1]);
      const int total = std::max(std::stoi(match[2]), 1);
      progress_->Set("Finding features · " + std::to_string(done) + " of " + std::to_string(total),
                     kFeaturesEnd * done / total);
    } else if (std::regex_search(text, match, matching_)) {
      const int done = std::stoi(match[1]);
      const int total = std::max(std::stoi(match[2]), 1);
      progress_->Set("Matching frames · " + std::to_string(done) + " of " + std::to_string(total),
                     kFeaturesEnd + (kMatchingEnd - kFeaturesEnd) * done / total);
    } else if (std::regex_search(text, match, registering_)) {
      const int placed = std::stoi(match[1]);
      progress_->Set("Placing frames · " + std::to_string(placed) + " placed",
                     kMatchingEnd + (kMappingEnd - kMatchingEnd) * std::min(1.0, placed / double(frames_)));
    }
  }

 private:
  Progress* progress_;
  const int frames_;
  const std::regex processed_{R"(Processed file \[(\d+)/(\d+)\])"};
  const std::regex matching_{R"(Processing image \[(\d+)/(\d+)\])"};
  const std::regex registering_{R"(num_reg_frames=(\d+))"};
};

void InitializeLogging() {
  static std::once_flag once;
  std::call_once(once, [] {
    if (!google::IsGoogleLoggingInitialized()) {
      google::InitGoogleLogging("walkin_colmap");
    }
    // No log files: messages go to the sink, and errors to standard error.
    for (const google::LogSeverity severity :
         {google::GLOG_INFO, google::GLOG_WARNING, google::GLOG_ERROR, google::GLOG_FATAL}) {
      google::SetLogDestination(severity, "");
    }
    FLAGS_logtostderr = false;
    FLAGS_stderrthreshold = google::GLOG_ERROR;
    FLAGS_minloglevel = google::GLOG_INFO;
  });
}

void RunThread(colmap::Thread& thread) {
  thread.Start();
  thread.Wait();
}

// The image files in frames_dir, by name, which is video order.
std::vector<std::string> FrameNames(const std::string& frames_dir) {
  std::vector<std::string> names;
  for (const auto& entry : fs::directory_iterator(frames_dir)) {
    if (entry.is_regular_file()) names.push_back(entry.path().filename().string());
  }
  std::sort(names.begin(), names.end());
  return names;
}

}  // namespace

std::vector<std::string> Keyframes(const std::vector<std::string>& names, int step) {
  std::vector<std::string> keyframes;
  if (step < 1) step = 1;
  for (size_t i = 0; i < names.size(); i += step) keyframes.push_back(names[i]);
  if (!names.empty() && keyframes.back() != names.back()) keyframes.push_back(names.back());
  return keyframes;
}

namespace {

// Deletes every model but the one with the most registered frames.
void KeepLargest(colmap::ReconstructionManager& models) {
  size_t largest = 0;
  for (size_t i = 1; i < models.Size(); ++i) {
    if (models.Get(i)->NumRegImages() > models.Get(largest)->NumRegImages()) largest = i;
  }
  for (size_t i = models.Size(); i-- > 0;) {
    if (i != largest) models.Delete(i);
  }
}

}  // namespace

Result Reconstruct(const std::string& frames_dir,
                   const std::string& workspace,
                   const Settings& settings,
                   const std::string& progress_file,
                   double progress_from,
                   double progress_to) {
  InitializeLogging();
  FLAGS_stderrthreshold = settings.verbose ? google::GLOG_INFO : google::GLOG_ERROR;
  Result result;
  Progress progress(progress_file, progress_from, progress_to);
  for (const auto& entry : fs::directory_iterator(frames_dir)) {
    if (entry.is_regular_file()) ++result.frames;
  }
  ProgressSink sink(&progress, result.frames);
  google::AddLogSink(&sink);
  try {
    fs::create_directories(workspace);
    const fs::path database_path = fs::path(workspace) / "database.db";
    const bool reuse = settings.reuse_database && fs::exists(database_path);
    if (!reuse) {
      fs::remove(database_path);
      fs::remove(fs::path(workspace) / "database.db-wal");
      fs::remove(fs::path(workspace) / "database.db-shm");
    }
    colmap::Timer timer;

    // Features: one shared SIMPLE_RADIAL camera, as every frame comes from the same video.
    progress.Set("Finding features", 0.0, true);
    timer.Start();
    if (!reuse) {
      colmap::ImageReaderOptions reader;
      reader.image_path = frames_dir;
      reader.camera_model = "SIMPLE_RADIAL";
      reader.single_camera = true;
      colmap::FeatureExtractionOptions extraction(colmap::FeatureExtractorType::SIFT);
      extraction.num_threads = settings.threads;
      extraction.use_gpu = false;
      extraction.sift->max_num_features = settings.max_features;
      extraction.sift->first_octave = settings.first_octave;
      auto extractor = colmap::CreateFeatureExtractorController(database_path, reader, extraction);
      RunThread(*extractor);
    }
    result.features_seconds = timer.ElapsedSeconds();

    // Sequential matching, with loop detection when a vocabulary tree is given.
    progress.Set("Matching frames", kFeaturesEnd, true);
    timer.Restart();
    if (!reuse) {
      colmap::SequentialPairingOptions pairing;
      pairing.overlap = settings.overlap;
      pairing.quadratic_overlap = settings.quadratic_overlap;
      pairing.num_threads = settings.threads;
      if (!settings.vocab_tree.empty()) {
        pairing.loop_detection = true;
        pairing.vocab_tree_path = settings.vocab_tree;
        pairing.loop_detection_period = settings.loop_period;
        pairing.loop_detection_num_images = settings.loop_images;
      }
      colmap::FeatureMatchingOptions matching(colmap::FeatureMatcherType::SIFT_BRUTEFORCE);
      matching.num_threads = settings.threads;
      matching.use_gpu = false;
      colmap::TwoViewGeometryOptions geometry;
      auto matcher = colmap::CreateSequentialFeatureMatcher(pairing, matching, geometry, database_path);
      RunThread(*matcher);
    }
    result.matching_seconds = timer.ElapsedSeconds();

    // Mapping. Several models come out when the chain of matches breaks; the largest is kept.
    progress.Set("Placing frames", kMatchingEnd, true);
    timer.Restart();
    auto models = std::make_shared<colmap::ReconstructionManager>();
    {
      auto database = colmap::Database::Open(database_path);
      if (settings.global_mapper) {
        colmap::GlobalPipelineOptions options;
        options.num_threads = settings.threads;
        options.image_path = frames_dir;
        colmap::GlobalPipeline mapper(options, database, models);
        mapper.Run();
      } else {
        auto options = std::make_shared<colmap::IncrementalPipelineOptions>();
        options->num_threads = settings.threads;
        options->image_path = frames_dir;
        options->ba_global_frames_ratio = settings.ba_global_ratio;
        options->ba_global_points_ratio = settings.ba_global_ratio;
        options->ba_global_max_refinements = settings.ba_global_refinements;
        options->mapper.ba_global_ignore_redundant_points3D = settings.ba_skip_redundant;
        if (settings.keyframe_step > 1) {
          // First pass: the keyframes alone, so the repeated global bundle adjustments of a growing model work on
          // fewer frames.
          options->image_names = Keyframes(FrameNames(frames_dir), settings.keyframe_step);
          colmap::Timer pass;
          pass.Start();
          {
            colmap::IncrementalPipeline mapper(options, database, models);
            mapper.Run();
          }
          // COLMAP continues from one model only: keep the largest, as the result would.
          KeepLargest(*models);
          result.keyframe_seconds = pass.ElapsedSeconds();
          // Second pass: every frame. With one model given, COLMAP registers the remaining frames into it and
          // triangulates them, as `colmap mapper --input_path` does. Global bundle adjustment is left to the end of
          // the pass, once for the whole model, rather than each time the model grows by ba_global_ratio again.
          options->image_names.clear();
          options->ba_global_frames_ratio = 1e9;
          options->ba_global_points_ratio = 1e9;
          options->ba_global_frames_freq = 1 << 30;
          options->ba_global_points_freq = 1 << 30;
          pass.Restart();
          colmap::IncrementalPipeline mapper(options, database, models);
          mapper.Run();
          result.rest_seconds = pass.ElapsedSeconds();
        } else {
          colmap::IncrementalPipeline mapper(options, database, models);
          mapper.Run();
        }
      }
    }
    result.mapping_seconds = timer.ElapsedSeconds();
    result.models = static_cast<int>(models->Size());
    std::shared_ptr<colmap::Reconstruction> best;
    for (size_t i = 0; i < models->Size(); ++i) {
      const auto& model = models->Get(i);
      if (!best || model->NumRegImages() > best->NumRegImages()) best = model;
    }
    if (!best || best->NumRegImages() == 0) {
      throw std::runtime_error("COLMAP placed no frames");
    }
    result.registered = static_cast<int>(best->NumRegImages());
    result.points = static_cast<int>(best->NumPoints3D());
    result.reprojection_error = best->ComputeMeanReprojectionError();
    result.track_length = best->ComputeMeanTrackLength();
    const colmap::Camera& camera = best->Cameras().begin()->second;
    result.camera = camera.ModelName() + " " + camera.ParamsToString();
    result.focal = camera.MeanFocalLength();

    // Undistortion to a pinhole camera, which every Gaussian splatting trainer reads.
    progress.Set("Undistorting frames", kMappingEnd, true);
    timer.Restart();
    const fs::path images_dir = fs::path(workspace) / "images";
    const fs::path sparse_dir = fs::path(workspace) / "sparse" / "0";
    fs::remove_all(images_dir);
    fs::remove_all(fs::path(workspace) / "sparse");
    fs::create_directories(images_dir);
    fs::create_directories(sparse_dir);
    colmap::UndistortCameraOptions undistortion;
    const std::vector<colmap::image_t> image_ids = best->RegImageIds();
    for (size_t i = 0; i < image_ids.size(); ++i) {
      const colmap::Image& image = best->Image(image_ids[i]);
      colmap::Bitmap distorted;
      if (!distorted.Read(fs::path(frames_dir) / image.Name(), /*as_rgb=*/true)) {
        throw std::runtime_error("Cannot read " + image.Name());
      }
      colmap::Bitmap undistorted;
      colmap::Camera undistorted_camera;
      colmap::UndistortImage(undistortion, distorted, best->Camera(image.CameraId()), &undistorted,
                             &undistorted_camera);
      undistorted.SetJpegQuality(92);
      if (!undistorted.Write(images_dir / image.Name())) {
        throw std::runtime_error("Cannot write " + image.Name());
      }
      progress.Set("Undistorting frames", kMappingEnd + (1.0 - kMappingEnd) * (i + 1) / image_ids.size());
    }
    colmap::UndistortReconstruction(undistortion, best.get());
    best->WriteText(sparse_dir);
    result.undistortion_seconds = timer.ElapsedSeconds();
  } catch (const std::exception& error) {
    result.error = error.what();
  }
  google::RemoveLogSink(&sink);
  return result;
}

}  // namespace walkin
