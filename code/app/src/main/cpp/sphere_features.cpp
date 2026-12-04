/* Generated with the assistance of Anthropic Claude */
// Features for lining up 360° shots (T-22, AC-16). Each shot is turned to grey, its contrast is evened out locally so
// dark rooms still give features, and SIFT features are found. Two shots are matched only among the features the
// Kotlin SphereStitcher marks as lying in their overlap; a pair is kept when it passes the ratio test and matching the
// other way round finds it too. The geometry (fitting the rotation, rejecting stray pairs) lives in Kotlin.

#include <jni.h>

#include <algorithm>
#include <exception>
#include <vector>

#include <opencv2/core.hpp>
#include <opencv2/features2d.hpp>
#include <opencv2/imgproc.hpp>

namespace {

constexpr float kRatio = 0.8f;
// Lower than SIFT's default 0.04 so dim, low-contrast rooms still give features.
constexpr double kContrastThreshold = 0.02;

struct ShotFeatures {
    std::vector<cv::Point2f> points;
    cv::Mat descriptors;
};

ShotFeatures* toFeatures(jlong handle) { return reinterpret_cast<ShotFeatures*>(handle); }

cv::Mat subset(const cv::Mat& descriptors, const std::vector<int>& rows) {
    cv::Mat out(static_cast<int>(rows.size()), descriptors.cols, descriptors.type());
    for (size_t i = 0; i < rows.size(); ++i) descriptors.row(rows[i]).copyTo(out.row(static_cast<int>(i)));
    return out;
}

// Best match of every row of `query` in `train` that beats the second best by the ratio; -1 where none does.
std::vector<int> ratioMatches(cv::BFMatcher& matcher, const cv::Mat& query, const cv::Mat& train) {
    std::vector<int> best(query.rows, -1);
    if (query.empty() || train.rows < 2) return best;
    std::vector<std::vector<cv::DMatch>> knn;
    matcher.knnMatch(query, train, knn, 2);
    for (const auto& m : knn) {
        if (m.size() == 2 && m[0].distance < kRatio * m[1].distance) best[m[0].queryIdx] = m[0].trainIdx;
    }
    return best;
}

std::vector<int> readIndices(JNIEnv* env, jintArray array, int limit) {
    std::vector<int> out;
    if (array == nullptr) return out;
    jsize n = env->GetArrayLength(array);
    out.resize(n);
    env->GetIntArrayRegion(array, 0, n, out.data());
    out.erase(std::remove_if(out.begin(), out.end(), [limit](int i) { return i < 0 || i >= limit; }), out.end());
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_edu_wisc_cameramate_data_local_NativeShotFeatures_nativeDetect(JNIEnv* env, jclass /* clazz */, jintArray pixels,
                                                                     jint width, jint height, jint maxFeatures) {
    try {
        if (width <= 0 || height <= 0 || env->GetArrayLength(pixels) < width * height) return 0;
        cv::Mat gray(height, width, CV_8UC1);
        jint* argb = env->GetIntArrayElements(pixels, nullptr);
        for (int y = 0; y < height; ++y) {
            auto* row = gray.ptr<uchar>(y);
            const jint* src = argb + static_cast<size_t>(y) * width;
            for (int x = 0; x < width; ++x) {
                int p = src[x];
                int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                row[x] = static_cast<uchar>((299 * r + 587 * g + 114 * b + 500) / 1000);
            }
        }
        env->ReleaseIntArrayElements(pixels, argb, JNI_ABORT);
        cv::Mat even;
        cv::createCLAHE(2.0, cv::Size(8, 8))->apply(gray, even);
        auto sift = cv::SIFT::create(maxFeatures, 3, kContrastThreshold);
        std::vector<cv::KeyPoint> keypoints;
        auto* features = new ShotFeatures();
        sift->detectAndCompute(even, cv::noArray(), keypoints, features->descriptors);
        features->points.reserve(keypoints.size());
        for (const auto& k : keypoints) features->points.push_back(k.pt);
        return reinterpret_cast<jlong>(features);
    } catch (const std::exception&) {
        return 0;
    }
}

JNIEXPORT jfloatArray JNICALL
Java_edu_wisc_cameramate_data_local_NativeShotFeatures_nativePoints(JNIEnv* env, jclass /* clazz */, jlong handle) {
    const ShotFeatures* f = toFeatures(handle);
    jsize n = f == nullptr ? 0 : static_cast<jsize>(f->points.size());
    jfloatArray out = env->NewFloatArray(2 * n);
    if (n > 0) env->SetFloatArrayRegion(out, 0, 2 * n, reinterpret_cast<const jfloat*>(f->points.data()));
    return out;
}

JNIEXPORT jintArray JNICALL
Java_edu_wisc_cameramate_data_local_NativeShotFeatures_nativeMatch(JNIEnv* env, jclass /* clazz */, jlong first,
                                                                    jlong second, jintArray candidatesA,
                                                                    jintArray candidatesB) {
    std::vector<jint> pairs;
    try {
        const ShotFeatures* a = toFeatures(first);
        const ShotFeatures* b = toFeatures(second);
        if (a != nullptr && b != nullptr && !a->descriptors.empty() && !b->descriptors.empty()) {
            std::vector<int> ia = readIndices(env, candidatesA, a->descriptors.rows);
            std::vector<int> ib = readIndices(env, candidatesB, b->descriptors.rows);
            if (ia.size() >= 2 && ib.size() >= 2) {
                cv::Mat da = subset(a->descriptors, ia);
                cv::Mat db = subset(b->descriptors, ib);
                cv::BFMatcher matcher(cv::NORM_L2);
                std::vector<int> ab = ratioMatches(matcher, da, db);
                std::vector<int> ba = ratioMatches(matcher, db, da);
                for (size_t k = 0; k < ab.size(); ++k) {
                    int l = ab[k];
                    if (l >= 0 && ba[l] == static_cast<int>(k)) {
                        pairs.push_back(ia[k]);
                        pairs.push_back(ib[l]);
                    }
                }
            }
        }
    } catch (const std::exception&) {
        pairs.clear();
    }
    jintArray out = env->NewIntArray(static_cast<jsize>(pairs.size()));
    if (!pairs.empty()) env->SetIntArrayRegion(out, 0, static_cast<jsize>(pairs.size()), pairs.data());
    return out;
}

JNIEXPORT void JNICALL
Java_edu_wisc_cameramate_data_local_NativeShotFeatures_nativeRelease(JNIEnv* /* env */, jclass /* clazz */,
                                                                      jlong handle) {
    delete toFeatures(handle);
}

}  // extern "C"
