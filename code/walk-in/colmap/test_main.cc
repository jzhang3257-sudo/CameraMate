// Runs Walk In's COLMAP reconstruction from the command line, for measuring it on a device through adb:
//   walkin_colmap_test <frames> <workspace> [--features N] [--overlap N] [--linear] [--vocab tree.bin]
//                      [--loop-period N] [--global] [--threads N] [--progress file] [--ba-ratio R]
//                      [--ba-refinements N] [--ba-keep-redundant] [--first-octave N] [--verbose] [--repeat N]
//                      [--keyframe-step N] [--reuse-database] [--reuse-features] [--loop-images N] [--match-threads N]
//                      [--mapper-threads N] [--match-batch N] [--match-cache N] [--ba-dense-max N]
//                      [--rest-local-ba-images N] [--rest-local-ba-iterations N] [--rest-local-ba-refinements N]
// --repeat runs the reconstruction N times in this one process, each on a thread of its own that then exits, as
// the app imports each scan of a Walk In session on a new worker thread.
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>

#include "reconstruct.h"

int main(int argc, char** argv) {
  if (argc < 3) {
    std::fprintf(stderr, "usage: %s <frames> <workspace> [options]; see test_main.cc for the options\n", argv[0]);
    return 2;
  }
  walkin::Settings settings;
  std::string progress;
  int repeat = 1;
  for (int i = 3; i < argc; ++i) {
    const std::string flag = argv[i];
    const bool has_value = i + 1 < argc;
    if (flag == "--features" && has_value) settings.max_features = std::atoi(argv[++i]);
    else if (flag == "--overlap" && has_value) settings.overlap = std::atoi(argv[++i]);
    else if (flag == "--linear") settings.quadratic_overlap = false;
    else if (flag == "--vocab" && has_value) settings.vocab_tree = argv[++i];
    else if (flag == "--loop-period" && has_value) settings.loop_period = std::atoi(argv[++i]);
    else if (flag == "--global") settings.global_mapper = true;
    else if (flag == "--threads" && has_value) settings.threads = std::atoi(argv[++i]);
    else if (flag == "--progress" && has_value) progress = argv[++i];
    else if (flag == "--ba-ratio" && has_value) settings.ba_global_ratio = std::atof(argv[++i]);
    else if (flag == "--ba-refinements" && has_value) settings.ba_global_refinements = std::atoi(argv[++i]);
    else if (flag == "--ba-keep-redundant") settings.ba_skip_redundant = false;
    else if (flag == "--verbose") settings.verbose = true;
    else if (flag == "--first-octave" && has_value) settings.first_octave = std::atoi(argv[++i]);
    else if (flag == "--repeat" && has_value) repeat = std::atoi(argv[++i]);
    else if (flag == "--keyframe-step" && has_value) settings.keyframe_step = std::atoi(argv[++i]);
    else if (flag == "--reuse-database") settings.reuse_database = true;
    else if (flag == "--reuse-features") settings.reuse_features = true;
    else if (flag == "--loop-images" && has_value) settings.loop_images = std::atoi(argv[++i]);
    else if (flag == "--match-threads" && has_value) settings.match_threads = std::atoi(argv[++i]);
    else if (flag == "--mapper-threads" && has_value) settings.mapper_threads = std::atoi(argv[++i]);
    else if (flag == "--match-batch" && has_value) settings.match_batch = std::atoi(argv[++i]);
    else if (flag == "--match-cache" && has_value) settings.match_cache = std::atoi(argv[++i]);
    else if (flag == "--ba-dense-max" && has_value) settings.ba_dense_max_images = std::atoi(argv[++i]);
    else if (flag == "--rest-local-ba-images" && has_value) settings.rest_local_ba_images = std::atoi(argv[++i]);
    else if (flag == "--rest-local-ba-iterations" && has_value) {
      settings.rest_local_ba_iterations = std::atoi(argv[++i]);
    } else if (flag == "--rest-local-ba-refinements" && has_value) {
      settings.rest_local_ba_refinements = std::atoi(argv[++i]);
    } else {
      std::fprintf(stderr, "unknown argument %s\n", argv[i]);
      return 2;
    }
  }
  std::printf("settings: features=%d overlap=%d quadratic=%d vocab=%s mapper=%s threads=%d ba-ratio=%.2f "
              "ba-refinements=%d keyframe-step=%d reuse-database=%d reuse-features=%d loop-images=%d match-threads=%d "
              "mapper-threads=%d match-batch=%d match-cache=%d ba-dense-max=%d rest-local-ba=%d/%d/%d\n",
              settings.max_features, settings.overlap, settings.quadratic_overlap ? 1 : 0,
              settings.vocab_tree.empty() ? "-" : settings.vocab_tree.c_str(),
              settings.global_mapper ? "global" : "incremental", settings.threads, settings.ba_global_ratio,
              settings.ba_global_refinements, settings.keyframe_step, settings.reuse_database ? 1 : 0,
              settings.reuse_features ? 1 : 0,
              settings.loop_images, settings.match_threads, settings.mapper_threads, settings.match_batch,
              settings.match_cache, settings.ba_dense_max_images, settings.rest_local_ba_images,
              settings.rest_local_ba_iterations, settings.rest_local_ba_refinements);
  int status = 0;
  for (int run = 1; run <= repeat; ++run) {
    walkin::Result r;
    std::thread worker([&] { r = walkin::Reconstruct(argv[1], argv[2], settings, progress, 0.0, 1.0); });
    worker.join();
    if (repeat > 1) std::printf("run %d of %d\n", run, repeat);
    std::printf("frames %d, registered %d, models %d, points %d\n", r.frames, r.registered, r.models, r.points);
    std::printf("mean reprojection error %.3f px, mean track length %.2f\n", r.reprojection_error, r.track_length);
    std::printf("camera %s\n", r.camera.c_str());
    std::printf("time: features %.1f s, matching %.1f s, mapping %.1f s, undistortion %.1f s, total %.1f s\n",
                r.features_seconds, r.matching_seconds, r.mapping_seconds, r.undistortion_seconds,
                r.features_seconds + r.matching_seconds + r.mapping_seconds + r.undistortion_seconds);
    if (settings.keyframe_step > 1) {
      std::printf("mapping passes: keyframes %.1f s, rest %.1f s\n", r.keyframe_seconds, r.rest_seconds);
    }
    // The split timings, one part a line.
    std::string details = walkin::TimingDetails(r);
    for (size_t at; (at = details.find(" | ")) != std::string::npos;) details.replace(at, 3, "\n  ");
    std::printf("  %s\n", details.c_str());
    std::fflush(stdout);
    if (!r.error.empty()) {
      std::printf("error: %s\n", r.error.c_str());
      status = 1;
    }
  }
  return status;
}
