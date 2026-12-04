// Generated with the assistance of Anthropic Claude
//
// Features for the parallax check before each 360° shot (T-22). A live analysis frame (the Y plane of a small YUV
// image) is turned upright, its contrast is evened out locally, and ORB features are found spread over the whole frame.
// Two frames' features are matched near where the sensors predict each one, with a ratio test against the other
// candidates there, and kept only when matching the other way round finds the same pair. The geometry lives in Kotlin
// (ParallaxEstimator).

#include <jni.h>

#include <algorithm>
#include <climits>
#include <cmath>
#include <exception>
#include <vector>

#include <opencv2/core.hpp>
#include <opencv2/features2d.hpp>
#include <opencv2/imgproc.hpp>

namespace {

constexpr int kMaxSide = 640;
constexpr int kGridCols = 6;
constexpr int kGridRows = 8;
constexpr int kPerCell = 60;
constexpr float kRatio = 0.9f;
constexpr int kMaxHamming = 64;
// With a single candidate in the window there is no ratio test, so the descriptor has to be closer still.
constexpr int kMaxHammingAlone = 56;

struct Features {
    int width = 0;
    int height = 0;
    std::vector<cv::Point2f> points;
    cv::Mat descriptors;
};

// Keeps the strongest few keypoints in every grid cell so plain areas next to busy ones still get features.
std::vector<cv::KeyPoint> spread(const std::vector<cv::KeyPoint>& all, int width, int height) {
    std::vector<std::vector<cv::KeyPoint>> cells(kGridCols * kGridRows);
    for (const auto& k : all) {
        int cx = std::min(kGridCols - 1, static_cast<int>(k.pt.x * kGridCols / width));
        int cy = std::min(kGridRows - 1, static_cast<int>(k.pt.y * kGridRows / height));
        cells[cy * kGridCols + cx].push_back(k);
    }
    std::vector<cv::KeyPoint> kept;
    for (auto& cell : cells) {
        std::sort(cell.begin(), cell.end(), [](const cv::KeyPoint& a, const cv::KeyPoint& b) { return a.response > b.response; });
        if (cell.size() > static_cast<size_t>(kPerCell)) cell.resize(kPerCell);
        kept.insert(kept.end(), cell.begin(), cell.end());
    }
    return kept;
}

Features* detect(const cv::Mat& sensorGray, int rotation) {
    cv::Mat upright;
    switch (rotation) {
        case 90: cv::rotate(sensorGray, upright, cv::ROTATE_90_CLOCKWISE); break;
        case 180: cv::rotate(sensorGray, upright, cv::ROTATE_180); break;
        case 270: cv::rotate(sensorGray, upright, cv::ROTATE_90_COUNTERCLOCKWISE); break;
        default: upright = sensorGray.clone(); break;
    }
    int longest = std::max(upright.cols, upright.rows);
    if (longest > kMaxSide) {
        double scale = static_cast<double>(kMaxSide) / longest;
        cv::resize(upright, upright, cv::Size(), scale, scale, cv::INTER_AREA);
    }
    // Local contrast equalisation, so dim rooms and shadows still give features.
    static thread_local cv::Ptr<cv::CLAHE> clahe = cv::createCLAHE(2.0, cv::Size(8, 8));
    clahe->apply(upright, upright);
    static thread_local cv::Ptr<cv::ORB> orb = cv::ORB::create(6000, 1.2f, 4, 15, 0, 2, cv::ORB::HARRIS_SCORE, 15, 7);
    std::vector<cv::KeyPoint> keypoints;
    orb->detect(upright, keypoints);
    keypoints = spread(keypoints, upright.cols, upright.rows);
    auto* features = new Features();
    features->width = upright.cols;
    features->height = upright.rows;
    if (!keypoints.empty()) orb->compute(upright, keypoints, features->descriptors);
    features->points.reserve(keypoints.size());
    for (const auto& k : keypoints) features->points.push_back(k.pt);
    return features;
}

// For every feature of a with a prediction, the feature of b within radius pixels of it whose descriptor is closest,
// kept when clearly closer than the next candidate there.
std::vector<int> guidedMatches(const Features& a, const Features& b, const float* predicted, float radius) {
    std::vector<int> best(a.points.size(), -1);
    if (a.descriptors.empty() || b.descriptors.empty()) return best;
    // Bucket b's features on a grid of radius-sized cells, so each query only looks at its neighbourhood.
    const int cols = std::max(1, static_cast<int>(std::ceil(b.width / radius)));
    const int rows = std::max(1, static_cast<int>(std::ceil(b.height / radius)));
    std::vector<std::vector<int>> cells(cols * rows);
    for (int j = 0; j < static_cast<int>(b.points.size()); ++j) {
        int cx = std::min(cols - 1, std::max(0, static_cast<int>(b.points[j].x / radius)));
        int cy = std::min(rows - 1, std::max(0, static_cast<int>(b.points[j].y / radius)));
        cells[cy * cols + cx].push_back(j);
    }
    const float r2 = radius * radius;
    for (int i = 0; i < static_cast<int>(a.points.size()); ++i) {
        float px = predicted[2 * i];
        float py = predicted[2 * i + 1];
        if (!std::isfinite(px) || !std::isfinite(py)) continue;
        int cx = static_cast<int>(std::floor(px / radius));
        int cy = static_cast<int>(std::floor(py / radius));
        int first = INT_MAX;
        int second = INT_MAX;
        int firstIndex = -1;
        for (int y = cy - 1; y <= cy + 1; ++y) {
            if (y < 0 || y >= rows) continue;
            for (int x = cx - 1; x <= cx + 1; ++x) {
                if (x < 0 || x >= cols) continue;
                for (int j : cells[y * cols + x]) {
                    float dx = b.points[j].x - px;
                    float dy = b.points[j].y - py;
                    if (dx * dx + dy * dy > r2) continue;
                    int d = static_cast<int>(cv::norm(a.descriptors.row(i), b.descriptors.row(j), cv::NORM_HAMMING));
                    if (d < first) {
                        second = first;
                        first = d;
                        firstIndex = j;
                    } else if (d < second) {
                        second = d;
                    }
                }
            }
        }
        if (firstIndex < 0 || first > kMaxHamming) continue;
        if (second == INT_MAX ? first > kMaxHammingAlone : first >= kRatio * second) continue;
        best[i] = firstIndex;
    }
    return best;
}

jfloatArray toArray(JNIEnv* env, const std::vector<float>& values) {
    jfloatArray result = env->NewFloatArray(static_cast<jsize>(values.size()));
    if (result != nullptr && !values.empty()) env->SetFloatArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    return result;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_edu_wisc_cameramate_camera_NativeFeatures_nativeDetect(
    JNIEnv* env, jobject, jobject buffer, jint width, jint height, jint rowStride, jint rotation) {
    try {
        auto* data = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));
        jlong capacity = env->GetDirectBufferCapacity(buffer);
        if (data == nullptr || width <= 0 || height <= 0 || rowStride < width ||
            capacity < static_cast<jlong>(rowStride) * (height - 1) + width) {
            return 0;
        }
        cv::Mat gray(height, width, CV_8UC1, data, static_cast<size_t>(rowStride));
        return reinterpret_cast<jlong>(detect(gray, rotation));
    } catch (const std::exception&) {
        return 0;
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_edu_wisc_cameramate_camera_NativeFeatures_nativeSize(JNIEnv* env, jobject, jlong handle) {
    auto* f = reinterpret_cast<Features*>(handle);
    jint size[3] = {f->width, f->height, static_cast<jint>(f->points.size())};
    jintArray out = env->NewIntArray(3);
    if (out != nullptr) env->SetIntArrayRegion(out, 0, 3, size);
    return out;
}

// Feature positions as [x, y, ...] in upright pixels.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_edu_wisc_cameramate_camera_NativeFeatures_nativePoints(JNIEnv* env, jobject, jlong handle) {
    auto* f = reinterpret_cast<Features*>(handle);
    std::vector<float> out;
    out.reserve(f->points.size() * 2);
    for (const auto& p : f->points) {
        out.push_back(p.x);
        out.push_back(p.y);
    }
    return toArray(env, out);
}

namespace {

bool readPrediction(JNIEnv* env, jfloatArray array, size_t count, std::vector<float>& out) {
    if (env->GetArrayLength(array) < static_cast<jsize>(count * 2)) return false;
    out.resize(count * 2);
    if (!out.empty()) env->GetFloatArrayRegion(array, 0, static_cast<jsize>(out.size()), out.data());
    return true;
}

}  // namespace

// Matched pixel positions as [xa, ya, xb, yb, ...] in each frame's upright pixels. aInB holds, for every feature of the
// first frame, where the sensors put it in the second ([x, y, ...], NaN when outside); bInA the other way round.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_edu_wisc_cameramate_camera_NativeFeatures_nativeMatch(
    JNIEnv* env, jobject, jlong first, jlong second, jfloatArray aInB, jfloatArray bInA, jfloat radius) {
    try {
        auto* a = reinterpret_cast<Features*>(first);
        auto* b = reinterpret_cast<Features*>(second);
        std::vector<float> forwardPrediction;
        std::vector<float> backwardPrediction;
        if (radius <= 0 || !readPrediction(env, aInB, a->points.size(), forwardPrediction) ||
            !readPrediction(env, bInA, b->points.size(), backwardPrediction)) {
            return toArray(env, {});
        }
        std::vector<int> forward = guidedMatches(*a, *b, forwardPrediction.data(), radius);
        std::vector<int> backward = guidedMatches(*b, *a, backwardPrediction.data(), radius);
        std::vector<float> out;
        for (int i = 0; i < static_cast<int>(forward.size()); ++i) {
            int j = forward[i];
            if (j < 0 || backward[j] != i) continue;
            out.push_back(a->points[i].x);
            out.push_back(a->points[i].y);
            out.push_back(b->points[j].x);
            out.push_back(b->points[j].y);
        }
        return toArray(env, out);
    } catch (const std::exception&) {
        return toArray(env, {});
    }
}

extern "C" JNIEXPORT void JNICALL
Java_edu_wisc_cameramate_camera_NativeFeatures_nativeRelease(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Features*>(handle);
}
