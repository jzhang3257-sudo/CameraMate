/* Generated with the assistance of Anthropic Claude */
#include "reconstruct.h"

#include "colmap/controllers/feature_extraction.h"
#include "colmap/controllers/feature_matching.h"
#include "colmap/controllers/feature_matching_utils.h"
#include "colmap/controllers/global_pipeline.h"
#include "colmap/controllers/image_reader.h"
#include "colmap/controllers/incremental_pipeline.h"
#include "colmap/controllers/matcher_cache.h"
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
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <map>
#include <mutex>
#include <regex>
#include <set>
#include <sstream>
#include <unordered_map>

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
    if (text.rfind(kSolverPrefix, 0) == 0) {
      CountSolver(text.substr(sizeof(kSolverPrefix) - 1));
      return;
    }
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

  // The linear solvers of the bundle adjustments, with counts, and the largest adjustment's.
  std::string Solvers() {
    std::lock_guard<std::mutex> lock(mutex_);
    std::ostringstream out;
    for (const auto& [solver, count] : solver_counts_) out << solver << " x" << count << ", ";
    out << "largest " << largest_images_ << " images " << largest_solver_;
    return out.str();
  }

 private:
  static constexpr char kSolverPrefix[] = "Bundle adjustment solver: ";

  // [text] is "N images, LINEAR_SOLVER SPARSE_LIBRARY DENSE_LIBRARY", as COLMAP (patched) logs it.
  void CountSolver(const std::string& text) {
    const size_t comma = text.find(", ");
    if (comma == std::string::npos) return;
    const int images = std::atoi(text.c_str());
    const std::string solver = text.substr(comma + 2);
    const std::string linear = solver.substr(0, solver.find(' '));
    std::lock_guard<std::mutex> lock(mutex_);
    ++solver_counts_[linear];
    if (images >= largest_images_) {
      largest_images_ = images;
      largest_solver_ = solver;
    }
  }

  Progress* progress_;
  const int frames_;
  std::mutex mutex_;
  std::map<std::string, int> solver_counts_;
  int largest_images_ = 0;
  std::string largest_solver_;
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

int OrDefault(int value, int fallback) { return value > 0 ? value : fallback; }

// COLMAP's sequential matching (what CreateSequentialFeatureMatcher runs), driven here so that its parts can be timed
// and the matcher can be handed the pairs of several frames at once.
void MatchSequential(const fs::path& database_path, const Settings& settings, Result& result) {
  const int threads = OrDefault(settings.match_threads, settings.threads);
  colmap::SequentialPairingOptions pairing;
  pairing.overlap = settings.overlap;
  pairing.quadratic_overlap = settings.quadratic_overlap;
  pairing.num_threads = threads;
  if (!settings.vocab_tree.empty()) {
    pairing.loop_detection = true;
    pairing.vocab_tree_path = settings.vocab_tree;
    pairing.loop_detection_period = settings.loop_period;
    pairing.loop_detection_num_images = settings.loop_images;
  }
  colmap::FeatureMatchingOptions matching(colmap::FeatureMatcherType::SIFT_BRUTEFORCE);
  matching.num_threads = threads;
  matching.use_gpu = false;
  colmap::TwoViewGeometryOptions geometry;

  auto database = colmap::Database::Open(database_path);
  const size_t cache_size = settings.match_cache > 0 ? settings.match_cache : pairing.CacheSize();
  auto cache = std::make_shared<colmap::FeatureMatcherCache>(cache_size, database);
  colmap::FeatureMatcherController matcher(matching, geometry, cache);
  if (!matcher.Setup()) throw std::runtime_error("COLMAP's feature matcher did not start");
  colmap::TakeFeatureMatcherWorkerSeconds();

  colmap::Timer timer;
  timer.Start();
  // With loop detection, this indexes every frame in the vocabulary tree.
  colmap::SequentialPairGenerator pairs(pairing, cache);
  result.loop_index_seconds = timer.ElapsedSeconds();
  // The generator gives each frame's sequential pairs, one frame a call, then the pairs of one loop detection query
  // a call.
  const size_t sequential_calls = cache->GetImageIds().size();
  const int batch = std::max(settings.match_batch, 1);
  size_t calls = 0;
  std::vector<std::pair<colmap::image_t, colmap::image_t>> batch_pairs;
  timer.Restart();
  while (!pairs.HasFinished()) {
    const bool sequential = calls < sequential_calls;
    batch_pairs.clear();
    for (int i = 0; i < batch && !pairs.HasFinished() && (calls < sequential_calls) == sequential; ++i) {
      const auto next = pairs.Next();
      ++calls;
      batch_pairs.insert(batch_pairs.end(), next.begin(), next.end());
    }
    matcher.Match(batch_pairs);
    if (sequential && calls == sequential_calls) {
      result.sequential_seconds = timer.ElapsedSeconds();
      timer.Restart();
    }
  }
  if (calls > sequential_calls) result.loop_seconds = timer.ElapsedSeconds();
  const colmap::FeatureMatcherWorkerSeconds workers = colmap::TakeFeatureMatcherWorkerSeconds();
  result.match_cpu_seconds = workers.matching;
  result.verify_cpu_seconds = workers.verification;
}

// The matched pairs by frame distance: how many were matched and verified, and their median inliers. Distances the
// sequential matching does not pair are loop detection's.
std::string PairStats(const colmap::Database& database, const Settings& settings) {
  std::vector<colmap::Image> images = database.ReadAllImages();
  std::sort(images.begin(), images.end(),
            [](const colmap::Image& a, const colmap::Image& b) { return a.Name() < b.Name(); });
  std::unordered_map<colmap::image_t, int> order;
  for (size_t i = 0; i < images.size(); ++i) order[images[i].ImageId()] = static_cast<int>(i);
  std::set<int> sequential;
  for (int i = 0; i < settings.overlap; ++i) sequential.insert(settings.quadratic_overlap ? 1 << i : i + 1);
  // -1 for loop detection's pairs.
  const auto kind = [&](colmap::image_pair_t pair_id) {
    const auto [image1, image2] = colmap::PairIdToImagePair(pair_id);
    const int distance = std::abs(order[image1] - order[image2]);
    return sequential.count(distance) ? distance : -1;
  };
  struct Counts {
    int matched = 0;
    std::vector<int> inliers;
  };
  std::map<int, Counts> counts;
  for (const auto& [pair_id, num_matches] : database.ReadNumMatches()) ++counts[kind(pair_id)].matched;
  for (const auto& [pair_id, num_inliers] : database.ReadTwoViewGeometryNumInliers()) {
    counts[kind(pair_id)].inliers.push_back(num_inliers);
  }
  std::ostringstream out;
  for (auto& [distance, count] : counts) {
    if (distance != -1) out << distance;
    else out << "loop";
    int median = 0;
    if (!count.inliers.empty()) {
      std::nth_element(count.inliers.begin(), count.inliers.begin() + count.inliers.size() / 2, count.inliers.end());
      median = count.inliers[count.inliers.size() / 2];
    }
    out << ":" << count.inliers.size() << "/" << count.matched << "/" << median << " ";
  }
  std::string text = out.str();
  if (!text.empty()) text.pop_back();
  return text;
}

// Runs one incremental mapping pass and times its parts.
void MapIncrementally(const std::shared_ptr<colmap::IncrementalPipelineOptions>& options,
                      const std::shared_ptr<colmap::Database>& database,
                      const std::shared_ptr<colmap::ReconstructionManager>& models,
                      MappingTimes& times) {
  colmap::Timer timer;
  timer.Start();
  colmap::IncrementalPipeline mapper(options, database, models);
  times.load = timer.ElapsedSeconds();
  mapper.Run();
  times.total = timer.ElapsedSeconds();
  const colmap::IncrementalPipeline::PhaseSeconds& phases = mapper.Phases();
  times.initialization = phases.initialization;
  times.find_next = phases.find_next;
  times.register_next = phases.register_next;
  times.triangulate = phases.triangulate;
  times.local_ba = phases.local_refinement;
  times.local_ba_count = phases.num_local_refinements;
  times.global_ba = phases.global_refinement;
  times.global_ba_count = phases.num_global_refinements;
  times.last_global_ba = phases.last_global_refinement;
  times.colors = phases.colors;
}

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

namespace {

std::string Describe(const MappingTimes& t) {
  const double other = t.total - t.load - t.initialization - t.find_next - t.register_next - t.triangulate -
                       t.local_ba - t.global_ba - t.colors;
  char text[320];
  std::snprintf(text, sizeof(text),
                "load=%.1fs init=%.1fs find=%.1fs register=%.1fs triangulate=%.1fs local-ba=%.1fs/%d "
                "global-ba=%.1fs/%d (last %.1fs) colors=%.1fs other=%.1fs",
                t.load, t.initialization, t.find_next, t.register_next, t.triangulate, t.local_ba, t.local_ba_count,
                t.global_ba, t.global_ba_count, t.last_global_ba, t.colors, other);
  return text;
}

}  // namespace

std::string TimingDetails(const Result& r) {
  char matching[256];
  std::snprintf(matching, sizeof(matching),
                "matching: loop-index=%.1fs sequential=%.1fs loop=%.1fs match-cpu=%.1fs verify-cpu=%.1fs",
                r.loop_index_seconds, r.sequential_seconds, r.loop_seconds, r.match_cpu_seconds,
                r.verify_cpu_seconds);
  return std::string(matching) + " | pairs (distance:verified/matched/median inliers): " + r.pair_stats +
         " | pass1: " + Describe(r.first_pass) + " | pass2: " + Describe(r.second_pass) + " | solvers: " +
         r.ba_solvers;
}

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
    const bool reuse_features = !reuse && settings.reuse_features && fs::exists(database_path);
    if (!reuse && !reuse_features) {
      fs::remove(database_path);
      fs::remove(fs::path(workspace) / "database.db-wal");
      fs::remove(fs::path(workspace) / "database.db-shm");
    }
    colmap::Timer timer;

    // Features: one shared SIMPLE_RADIAL camera, as every frame comes from the same video.
    progress.Set("Finding features", 0.0, true);
    timer.Start();
    if (!reuse && !reuse_features) {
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
    if (reuse_features) {
      auto database = colmap::Database::Open(database_path);
      database->ClearMatches();
      database->ClearTwoViewGeometries();
    }
    if (!reuse) MatchSequential(database_path, settings, result);
    result.matching_seconds = timer.ElapsedSeconds();
    result.pair_stats = PairStats(*colmap::Database::Open(database_path), settings);

    // Mapping. Several models come out when the chain of matches breaks; the largest is kept.
    progress.Set("Placing frames", kMatchingEnd, true);
    timer.Restart();
    auto models = std::make_shared<colmap::ReconstructionManager>();
    {
      auto database = colmap::Database::Open(database_path);
      if (settings.global_mapper) {
        colmap::GlobalPipelineOptions options;
        options.num_threads = OrDefault(settings.mapper_threads, settings.threads);
        options.image_path = frames_dir;
        colmap::GlobalPipeline mapper(options, database, models);
        mapper.Run();
      } else {
        auto options = std::make_shared<colmap::IncrementalPipelineOptions>();
        options->num_threads = OrDefault(settings.mapper_threads, settings.threads);
        options->image_path = frames_dir;
        if (settings.ba_dense_max_images >= 0) {
          options->ba_max_num_images_direct_dense_cpu_solver = settings.ba_dense_max_images;
        }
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
          MapIncrementally(options, database, models, result.first_pass);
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
          if (settings.rest_local_ba_images > 0) options->mapper.ba_local_num_images = settings.rest_local_ba_images;
          if (settings.rest_local_ba_iterations >= 0) {
            options->ba_local_max_num_iterations = settings.rest_local_ba_iterations;
          }
          if (settings.rest_local_ba_refinements > 0) {
            options->ba_local_max_refinements = settings.rest_local_ba_refinements;
          }
          pass.Restart();
          MapIncrementally(options, database, models, result.second_pass);
          result.rest_seconds = pass.ElapsedSeconds();
        } else {
          MapIncrementally(options, database, models, result.first_pass);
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
  result.ba_solvers = sink.Solvers();
  return result;
}

}  // namespace walkin
