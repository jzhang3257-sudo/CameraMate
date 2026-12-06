// Runs Walk In's COLMAP reconstruction from the command line, for measuring it on a device through adb:
//   walkin_colmap_test <frames> <workspace> [--features N] [--overlap N] [--linear] [--vocab tree.bin]
//                      [--loop-period N] [--global] [--threads N] [--progress file] [--ba-ratio R]
//                      [--ba-refinements N] [--ba-keep-redundant] [--first-octave N] [--verbose]
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

#include "reconstruct.h"

int main(int argc, char** argv) {
  if (argc < 3) {
    std::fprintf(stderr, "usage: %s <frames> <workspace> [options]; see test_main.cc for the options\n", argv[0]);
    return 2;
  }
  walkin::Settings settings;
  std::string progress;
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
    else {
      std::fprintf(stderr, "unknown argument %s\n", argv[i]);
      return 2;
    }
  }
  const walkin::Result r = walkin::Reconstruct(argv[1], argv[2], settings, progress, 0.0, 1.0);
  std::printf("settings: features=%d overlap=%d quadratic=%d vocab=%s mapper=%s threads=%d\n",
              settings.max_features, settings.overlap, settings.quadratic_overlap ? 1 : 0,
              settings.vocab_tree.empty() ? "-" : settings.vocab_tree.c_str(),
              settings.global_mapper ? "global" : "incremental", settings.threads);
  std::printf("frames %d, registered %d, models %d, points %d\n", r.frames, r.registered, r.models, r.points);
  std::printf("mean reprojection error %.3f px, mean track length %.2f\n", r.reprojection_error, r.track_length);
  std::printf("camera %s\n", r.camera.c_str());
  std::printf("time: features %.1f s, matching %.1f s, mapping %.1f s, undistortion %.1f s, total %.1f s\n",
              r.features_seconds, r.matching_seconds, r.mapping_seconds, r.undistortion_seconds,
              r.features_seconds + r.matching_seconds + r.mapping_seconds + r.undistortion_seconds);
  if (!r.error.empty()) {
    std::printf("error: %s\n", r.error.c_str());
    return 1;
  }
  return 0;
}
