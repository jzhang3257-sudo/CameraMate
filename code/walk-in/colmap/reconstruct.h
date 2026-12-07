// Walk In's structure from motion on the phone: COLMAP places the frames of a video.
#pragma once

#include <string>
#include <vector>

namespace walkin {

struct Settings {
  // The defaults are tuned for Walk In's frames (960 pixels, about five a second). On four x86_64 emulator cores
  // they place 300 frames of a one-minute video in about seven minutes, with rotations within 0.2 degrees of
  // desktop COLMAP's at its default settings.
  // SIFT features kept per frame.
  int max_features = 2000;
  // SIFT's first octave: -1 doubles the image first, as COLMAP does by default; 0 starts at full size, which
  // finds features four times faster and places the frames as well.
  int first_octave = 0;
  // Each frame is matched with the frames 1, 2, 4, ..., 2^(overlap-1) after it when quadratic_overlap is set (COLMAP
  // 4.2.1 pairs either these or the overlap frames that follow, not both), so 8 reaches 128 frames ahead.
  int overlap = 8;
  bool quadratic_overlap = true;
  // A COLMAP vocabulary tree (faiss format). When set, every loop_period-th frame is also matched with the frames
  // that look most alike, which closes loops when the walk comes back to the start.
  std::string vocab_tree;
  int loop_period = 10;
  int loop_images = 20;
  // COLMAP's global mapper (rotation averaging and global positioning) instead of the incremental mapper.
  bool global_mapper = false;
  // Incremental mapper: global bundle adjustment runs each time the model grows by this ratio, refining at most
  // ba_global_refinements times, and leaves out 3D points that add little coverage when ba_skip_redundant is set.
  double ba_global_ratio = 1.3;
  int ba_global_refinements = 2;
  bool ba_skip_redundant = true;
  // Incremental mapper in two passes: first every keyframe_step-th frame (and the last), then the rest added to
  // that model with one global bundle adjustment at the end. 0 or 1 maps every frame in one pass. On the S24 Ultra,
  // from the same matches, 3 cut the mapping of the 300 backpack frames from 358 s to 253 s (median of two, phone
  // warm) and of the room video from 56 s to 48 s, placing the same frames; the backpack's cameras stayed within
  // 0.024 degrees in rotation and 0.04% in position of the one-pass model. Every frame is still matched and
  // trained on.
  int keyframe_step = 3;
  // For measuring the mapping alone: keep workspace/database.db from an earlier run of the same frames and skip
  // feature extraction and matching.
  bool reuse_database = false;
  // For measuring the matching alone: keep the features in workspace/database.db from an earlier run of the same
  // frames, and match them again.
  bool reuse_features = false;
  // Log COLMAP's messages to standard error.
  bool verbose = false;
  // Worker threads; -1 uses every core.
  int threads = -1;

  // The settings below are for measuring on a phone; their defaults keep COLMAP's behaviour.
  //
  // Threads for matching and geometric verification (each kind of worker gets this many) and for mapping (pose
  // estimation and Ceres); -1 uses threads. On a big.LITTLE phone, fewer threads than cores keep the work on the
  // big cores.
  int match_threads = -1;
  int mapper_threads = -1;
  // Sequential matching hands COLMAP's matcher the pairs of this many frames at once. COLMAP waits for every pair of
  // one call before the next, so with one frame's 8 pairs a call lasts as long as its slowest pair on a slow core.
  // The same pairs are matched in the same way either way.
  int match_batch = 1;
  // Frames whose features (and descriptor index) the matcher keeps in memory; -1 uses COLMAP's 5 * max(overlap,
  // loop_images), which is fewer than the 129 frames a quadratic overlap of 8 spans, so indexes are built again.
  // On the HUAWEI P60, 300 cut the backpack video's loop pairs from 21-31 s to 13-14 s, but the loop pairs found
  // changed slightly, and the room video (IMG_8726) went wrong (fewer points or a focal length near 1000 instead of
  // 806) in 6 of 11 runs with it against 2 of 10 without, so COLMAP's is kept.
  int match_cache = -1;
  // Bundle adjustments of at most this many frames use Ceres' dense Schur solver, larger ones its sparse Schur solver
  // (Eigen's sparse Cholesky, as Ceres is built without SuiteSparse); -1 keeps COLMAP's 50. Both solve the same
  // system; 400 covers every frame Walk In keeps. On the P60 dense mapped the backpack video 15% faster than sparse
  // for every adjustment, and the room video went wrong in 4 of 11 runs with it, as in 4 of 10 without.
  int ba_dense_max_images = 400;
  // Local bundle adjustment of the second mapping pass (keyframe_step > 1): the frames adjusted around each new one
  // (COLMAP: 6), the Ceres iterations (25) and the refinements (2); -1 keeps COLMAP's.
  int rest_local_ba_images = -1;
  int rest_local_ba_iterations = -1;
  int rest_local_ba_refinements = -1;
};

// Where the time of one incremental mapping pass went, in seconds of wall time.
struct MappingTimes {
  // Loading the database's matches into COLMAP's cache.
  double load = 0;
  // Registering the initial pair, with its bundle adjustment.
  double initialization = 0;
  // Choosing the next frames to register, and estimating their poses (failed trials included).
  double find_next = 0;
  double register_next = 0;
  // Triangulating the points of each new frame.
  double triangulate = 0;
  // Local bundle adjustment with track merging and filtering, and how many ran.
  double local_ba = 0;
  int local_ba_count = 0;
  // Retriangulation and global bundle adjustment, how many ran, and the last one alone.
  double global_ba = 0;
  int global_ba_count = 0;
  double last_global_ba = 0;
  // Reading the points' colours from the frames.
  double colors = 0;
  // The whole pass, loading included.
  double total = 0;
};

struct Result {
  int frames = 0;
  int registered = 0;
  int points = 0;
  int models = 0;
  double reprojection_error = 0;
  double track_length = 0;
  double focal = 0;
  std::string camera;
  double features_seconds = 0;
  double matching_seconds = 0;
  double mapping_seconds = 0;
  // With keyframe_step, the two passes of mapping_seconds: the keyframes, then the rest of the frames.
  double keyframe_seconds = 0;
  double rest_seconds = 0;
  double undistortion_seconds = 0;

  // Matching, split. loop_index_seconds builds the vocabulary tree index of every frame; sequential_seconds matches
  // and verifies the sequential pairs; loop_seconds finds and matches the loop detection pairs. Matching and
  // verification run at the same time on different threads, so their cost is given as the thread time the matcher
  // and verifier workers spent on pairs, summed over the workers.
  double loop_index_seconds = 0;
  double sequential_seconds = 0;
  double loop_seconds = 0;
  double match_cpu_seconds = 0;
  double verify_cpu_seconds = 0;
  // The matched pairs by frame distance, as "distance:verified/matched/median inliers of the verified", and the pairs
  // at other distances (from loop detection) as "loop:...". A pair is verified when its geometry has enough inliers.
  std::string pair_stats;
  // Mapping, split: the keyframe pass (or the only pass), then the pass adding the rest of the frames.
  MappingTimes first_pass;
  MappingTimes second_pass;
  // The Ceres linear solvers the bundle adjustments used, with counts, and the largest adjustment's solver.
  std::string ba_solvers;

  // Empty on success.
  std::string error;
};

// Places the frames in frames_dir (JPEG or PNG, named in video order) with COLMAP: SIFT features, sequential
// matching, then mapping with one shared camera. The largest model is undistorted to a pinhole camera and written
// to workspace: images/ holds its frames and sparse/0/ its cameras, images and points as COLMAP text.
//
// While it works, progress_file holds a label and a fraction on two lines, the fraction going from progress_from
// to progress_to. An empty progress_file reports nothing.
Result Reconstruct(const std::string& frames_dir,
                   const std::string& workspace,
                   const Settings& settings,
                   const std::string& progress_file,
                   double progress_from,
                   double progress_to);

// The split timings of a result (matching, both mapping passes, pairs and solvers) on one line, for the log.
std::string TimingDetails(const Result& result);

// The keyframes of Settings::keyframe_step: every step-th of names (in video order), and the last.
std::vector<std::string> Keyframes(const std::vector<std::string>& names, int step);

}  // namespace walkin
