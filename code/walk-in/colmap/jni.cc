// JNI entry point for com.splats.app.VideoDataset.
#include <android/log.h>
#include <jni.h>

#include <string>

#include "reconstruct.h"

namespace {

std::string ToString(JNIEnv* env, jstring value) {
  if (value == nullptr) return {};
  const char* chars = env->GetStringUTFChars(value, nullptr);
  std::string out(chars);
  env->ReleaseStringUTFChars(value, chars);
  return out;
}

}  // namespace

// Places the frames in [frames] with COLMAP and writes images/ and sparse/0/ to [workspace]; see reconstruct.h.
// Returns {frames, registered, points} on success. Throws java.io.IOException with COLMAP's message on failure.
extern "C" JNIEXPORT jintArray JNICALL Java_com_splats_app_VideoDataset_reconstruct(JNIEnv* env,
                                                                                   jclass,
                                                                                   jstring frames,
                                                                                   jstring workspace,
                                                                                   jstring progress,
                                                                                   jfloat progress_from,
                                                                                   jfloat progress_to,
                                                                                   jstring vocab_tree) {
  // The tuned defaults of walkin::Settings, every core, and loop detection when a vocabulary tree is given.
  walkin::Settings settings;
  settings.vocab_tree = ToString(env, vocab_tree);
  const walkin::Result result = walkin::Reconstruct(ToString(env, frames), ToString(env, workspace), settings,
                                                    ToString(env, progress), progress_from, progress_to);
  __android_log_print(ANDROID_LOG_INFO, "WalkInColmap",
                      "frames=%d registered=%d models=%d points=%d reprojection=%.3f px track=%.2f camera=%s "
                      "features=%.1fs matching=%.1fs mapping=%.1fs (keyframes=%.1fs rest=%.1fs) "
                      "undistortion=%.1fs%s%s | %s",
                      result.frames, result.registered, result.models, result.points, result.reprojection_error,
                      result.track_length, result.camera.c_str(), result.features_seconds, result.matching_seconds,
                      result.mapping_seconds, result.keyframe_seconds, result.rest_seconds,
                      result.undistortion_seconds, result.error.empty() ? "" : " error=", result.error.c_str(),
                      walkin::TimingDetails(result).c_str());
  if (!result.error.empty()) {
    env->ThrowNew(env->FindClass("java/io/IOException"), result.error.c_str());
    return nullptr;
  }
  jintArray out = env->NewIntArray(3);
  const jint values[3] = {result.frames, result.registered, result.points};
  env->SetIntArrayRegion(out, 0, 3, values);
  return out;
}
