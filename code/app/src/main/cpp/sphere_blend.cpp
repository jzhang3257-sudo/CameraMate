/* Generated with the assistance of Anthropic Claude */
// Exposure compensation, seam finding and multi-band blending of an aligned 360° shot set (T-21, AC-16), using the
// OpenCV stitching module on the phone. Poses and the field of view come from the Kotlin SphereStitcher.

#include <jni.h>
#include <android/bitmap.h>

#include <algorithm>
#include <cmath>
#include <new>
#include <stdexcept>
#include <string>
#include <vector>

#include <opencv2/core.hpp>
#include <opencv2/core/ocl.hpp>
#include <opencv2/imgproc.hpp>
#include <opencv2/stitching/detail/blenders.hpp>
#include <opencv2/stitching/detail/exposure_compensate.hpp>
#include <opencv2/stitching/detail/seam_finders.hpp>

namespace {

constexpr double kPi = 3.14159265358979323846;
// Seams and exposure are worked out on a canvas about this wide; the result is composed at full width.
constexpr int kSeamWidth = 1024;
// The 360° wrap is cross-faded over this many degrees.
constexpr double kWrapFadeDeg = 20.0;
constexpr int kGapGrey = 128;
// Map coordinate for directions behind a camera; far outside its frame.
constexpr double kFar = 1e4;
// Auto exposure of the finished sphere: its area-weighted median is lifted towards mid-grey (sRGB 118, about 18 %
// linear), by at most 8× (3 stops), and only when that is worth more than 15 %. A set is never darkened.
constexpr double kTargetLinear = 0.18;
constexpr double kMaxGain = 8.0;
constexpr double kMinGain = 1.15;
// Linear level where the highlight shoulder starts; above it values approach white smoothly instead of clipping.
constexpr double kShoulder = 0.7;

/** Pinhole camera of one shot: world = r · device (row-major), looking along device −z. */
struct Camera {
    double r[9];
    double tanH;
    double tanV;
};

/** Normalised frame coordinates (−1..1) of world direction w, or false when the shot does not see it. */
bool project(const Camera& c, double wx, double wy, double wz, double& nx, double& ny) {
    const double* r = c.r;
    const double dz = r[2] * wx + r[5] * wy + r[8] * wz;
    if (dz >= -1e-9) return false;
    const double inv = -1.0 / dz;
    nx = (r[0] * wx + r[3] * wy + r[6] * wz) * inv / c.tanH;
    ny = -(r[1] * wx + r[4] * wy + r[7] * wz) * inv / c.tanV;
    return std::abs(nx) < 1.0 && std::abs(ny) < 1.0;
}

void worldDir(const Camera& c, double nx, double ny, double& lonDeg, double& latDeg) {
    const double dx = nx * c.tanH;
    const double dy = -ny * c.tanV;
    const double dz = -1.0;
    const double* r = c.r;
    const double wx = r[0] * dx + r[1] * dy + r[2] * dz;
    const double wy = r[3] * dx + r[4] * dy + r[5] * dz;
    const double wz = r[6] * dx + r[7] * dy + r[8] * dz;
    const double n = std::sqrt(wx * wx + wy * wy + wz * wz);
    lonDeg = std::atan2(wx, wy) * 180.0 / kPi;
    latDeg = std::asin(std::clamp(wz / n, -1.0, 1.0)) * 180.0 / kPi;
}

/** The part of the sphere one shot covers: a longitude range (or all of it) and a latitude range. */
struct Footprint {
    double lon0 = 0;
    double span = 360;
    double latTop = 90;
    double latBottom = -90;
    bool full = false;
};

Footprint footprint(const Camera& c) {
    Footprint f;
    double nx;
    double ny;
    const bool north = project(c, 0, 0, 1, nx, ny);
    const bool south = project(c, 0, 0, -1, nx, ny);
    // Walk the frame border; latitude and longitude extremes of a frame without a pole lie on it.
    constexpr int kSteps = 64;
    std::vector<std::pair<double, double>> border;
    for (int i = 0; i < kSteps; ++i) border.emplace_back(-1 + 2.0 * i / kSteps, -1);
    for (int i = 0; i < kSteps; ++i) border.emplace_back(1, -1 + 2.0 * i / kSteps);
    for (int i = 0; i < kSteps; ++i) border.emplace_back(1 - 2.0 * i / kSteps, 1);
    for (int i = 0; i < kSteps; ++i) border.emplace_back(-1, 1 - 2.0 * i / kSteps);
    double minLon = 1e9;
    double maxLon = -1e9;
    double minLat = 90;
    double maxLat = -90;
    double previous = 0;
    bool first = true;
    for (const auto& [bx, by] : border) {
        double lon;
        double lat;
        worldDir(c, bx, by, lon, lat);
        if (!first) {
            while (lon - previous > 180) lon -= 360;
            while (lon - previous < -180) lon += 360;
        }
        first = false;
        previous = lon;
        minLon = std::min(minLon, lon);
        maxLon = std::max(maxLon, lon);
        minLat = std::min(minLat, lat);
        maxLat = std::max(maxLat, lat);
    }
    f.latTop = north ? 90.0 : maxLat;
    f.latBottom = south ? -90.0 : minLat;
    f.span = maxLon - minLon;
    f.lon0 = minLon;
    f.full = north || south || f.span > 180.0;
    return f;
}

/** Projects [src] into [rect] of an equirectangular canvas whose 360° is [width] pixels and 180° is [height]. */
void warp(const cv::Mat& src, const Camera& c, const cv::Rect& rect, int width, int height, cv::Mat& dst, cv::Mat& mask) {
    cv::Mat mapX(rect.size(), CV_32F);
    cv::Mat mapY(rect.size(), CV_32F);
    mask.create(rect.size(), CV_8U);
    std::vector<double> sinLon(rect.width);
    std::vector<double> cosLon(rect.width);
    for (int x = 0; x < rect.width; ++x) {
        const double lon = (rect.x + x + 0.5) / width * 2 * kPi - kPi;
        sinLon[x] = std::sin(lon);
        cosLon[x] = std::cos(lon);
    }
    const double w = src.cols;
    const double h = src.rows;
    cv::parallel_for_(cv::Range(0, rect.height), [&](const cv::Range& rows) {
        for (int y = rows.start; y < rows.end; ++y) {
            const double lat = kPi / 2 - (rect.y + y + 0.5) / height * kPi;
            const double sinLat = std::sin(lat);
            const double cosLat = std::cos(lat);
            auto* mx = mapX.ptr<float>(y);
            auto* my = mapY.ptr<float>(y);
            auto* m = mask.ptr<uchar>(y);
            for (int x = 0; x < rect.width; ++x) {
                // Directions outside the frame still get the coordinates the lens would give them, and the picture
                // is mirrored there, so multi-band blending sees plausible content past the mask instead of black,
                // which would show as dark rims and halos along frame edges.
                const double* r = c.r;
                const double wx = sinLon[x] * cosLat;
                const double wy = cosLon[x] * cosLat;
                const double dz = r[2] * wx + r[5] * wy + r[8] * sinLat;
                if (dz < -1e-3) {
                    const double inv = -1.0 / dz;
                    const double nx = (r[0] * wx + r[3] * wy + r[6] * sinLat) * inv / c.tanH;
                    const double ny = -(r[1] * wx + r[4] * wy + r[7] * sinLat) * inv / c.tanV;
                    mx[x] = static_cast<float>(std::clamp((nx + 1) * 0.5 * w - 0.5, -kFar, kFar));
                    my[x] = static_cast<float>(std::clamp((ny + 1) * 0.5 * h - 0.5, -kFar, kFar));
                    m[x] = std::abs(nx) < 1.0 && std::abs(ny) < 1.0 ? 255 : 0;
                } else {
                    mx[x] = static_cast<float>(-kFar);
                    my[x] = static_cast<float>(-kFar);
                    m[x] = 0;
                }
            }
        }
    });
    cv::remap(src, dst, mapX, mapY, cv::INTER_LINEAR, cv::BORDER_REFLECT);
}

double toLinear(double v) { return std::pow(v / 255.0, 2.2); }

/**
 * Brightens [image] (8-bit BGR, rows = latitudes of the full sphere) when its median is dark, as when the exposure was
 * locked facing a bright window. Works in linear light with a soft shoulder so highlights roll off. Returns the gain.
 */
double autoExpose(cv::Mat& image, const cv::Mat& mask) {
    // Median luminance weighted by each row's area on the sphere.
    std::vector<double> histogram(256, 0.0);
    double total = 0;
    for (int y = 0; y < image.rows; ++y) {
        const double weight = std::cos(((y + 0.5) / image.rows - 0.5) * kPi);
        const auto* px = image.ptr<uchar>(y);
        const auto* m = mask.ptr<uchar>(y);
        for (int x = 0; x < image.cols; ++x) {
            if (m[x] == 0) continue;
            const int luma = (114 * px[3 * x] + 587 * px[3 * x + 1] + 299 * px[3 * x + 2] + 500) / 1000;
            histogram[luma] += weight;
            total += weight;
        }
    }
    if (total <= 0) return 1.0;
    double seen = 0;
    int median = 0;
    while (median < 255 && seen + histogram[median] < total / 2) seen += histogram[median++];
    const double gain = std::min(kMaxGain, kTargetLinear / std::max(toLinear(median), 1e-4));
    if (gain < kMinGain) return 1.0;
    cv::Mat lut(1, 256, CV_8U);
    for (int v = 0; v < 256; ++v) {
        double x = toLinear(v) * gain;
        if (x > kShoulder) x = kShoulder + (1 - kShoulder) * (1 - std::exp(-(x - kShoulder) / (1 - kShoulder)));
        lut.at<uchar>(v) = cv::saturate_cast<uchar>(255.0 * std::pow(x, 1 / 2.2));
    }
    cv::LUT(image, lut, image);
    return gain;
}

/** One placement of a shot on the canvas; shots near longitude −180° are placed twice so the wrap is covered. */
struct Copy {
    int shot;
    cv::Rect rect;  // on the seam canvas
};

class Cancelled {};

struct Progress {
    JNIEnv* env;
    jobject callback;
    jmethodID method;

    void report(float fraction) const {
        const jboolean keepGoing = env->CallBooleanMethod(callback, method, fraction);
        if (env->ExceptionCheck() || !keepGoing) throw Cancelled();
    }
};

/** Reads shot [index] (packed 0xRRGGBB ints) into a BGR image. */
cv::Mat readShot(JNIEnv* env, jobjectArray images, const jint* widths, const jint* heights, int index) {
    auto array = static_cast<jintArray>(env->GetObjectArrayElement(images, index));
    const int w = widths[index];
    const int h = heights[index];
    cv::Mat out(h, w, CV_8UC3);
    jint* pixels = env->GetIntArrayElements(array, nullptr);
    for (int y = 0; y < h; ++y) {
        auto* row = out.ptr<uchar>(y);
        const jint* src = pixels + static_cast<size_t>(y) * w;
        for (int x = 0; x < w; ++x) {
            const auto p = static_cast<uint32_t>(src[x]);
            row[3 * x] = p & 0xFF;
            row[3 * x + 1] = (p >> 8) & 0xFF;
            row[3 * x + 2] = (p >> 16) & 0xFF;
        }
    }
    env->ReleaseIntArrayElements(array, pixels, JNI_ABORT);
    env->DeleteLocalRef(array);
    return out;
}

double blendSphere(JNIEnv* env, jobjectArray images, jintArray widthArray, jintArray heightArray, jdoubleArray rotationArray,
                 double tanH, double tanV, jobject bitmap, const Progress& progress) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width != 2 * info.height) {
        throw std::invalid_argument("The output must be a 2:1 ARGB_8888 bitmap.");
    }
    const int outW = static_cast<int>(info.width);
    const int outH = static_cast<int>(info.height);
    const int count = env->GetArrayLength(images);
    if (count < 2) throw std::invalid_argument("At least two shots are needed.");

    std::vector<jint> widths(count);
    std::vector<jint> heights(count);
    std::vector<jdouble> rotations(9 * count);
    env->GetIntArrayRegion(widthArray, 0, count, widths.data());
    env->GetIntArrayRegion(heightArray, 0, count, heights.data());
    env->GetDoubleArrayRegion(rotationArray, 0, 9 * count, rotations.data());
    std::vector<Camera> cameras(count);
    for (int i = 0; i < count; ++i) {
        std::copy_n(rotations.data() + 9 * i, 9, cameras[i].r);
        cameras[i].tanH = tanH;
        cameras[i].tanV = tanV;
    }

    // Seam canvas: exactly 1/k of the output, so seam masks scale up without drift.
    int k = std::max(1, outW / kSeamWidth);
    while (outW % k != 0 || outH % k != 0) --k;
    const int seamW = outW / k;
    const int seamH = outH / k;

    // Place every shot. Columns at or past seamW repeat longitudes from −180°, so the canvas is wider than 360° and
    // the columns [pad, pad + seamW + fade) hold every shot that covers them, without a break at the wrap.
    std::vector<Footprint> prints(count);
    int pad = 0;
    std::vector<cv::Rect> rects(count);
    for (int i = 0; i < count; ++i) {
        prints[i] = footprint(cameras[i]);
        const Footprint& f = prints[i];
        const int y0 = std::max(0, static_cast<int>(std::floor((90 - f.latTop) / 180 * seamH)) - 2);
        const int y1 = std::min(seamH, static_cast<int>(std::ceil((90 - f.latBottom) / 180 * seamH)) + 2);
        if (f.full) {
            rects[i] = cv::Rect(0, y0, 0, y1 - y0);
        } else {
            int x0 = static_cast<int>(std::floor((f.lon0 + 180) / 360 * seamW)) - 2;
            x0 = ((x0 % seamW) + seamW) % seamW;
            const int w = static_cast<int>(std::ceil(f.span / 360 * seamW)) + 5;
            rects[i] = cv::Rect(x0, y0, w, y1 - y0);
            pad = std::max(pad, w);
        }
    }
    const int fade = static_cast<int>(std::ceil(kWrapFadeDeg / 360 * seamW));
    const int canvasW = seamW + 2 * pad + fade;
    std::vector<Copy> copies;
    for (int i = 0; i < count; ++i) {
        cv::Rect r = rects[i];
        if (prints[i].full) {
            r.width = canvasW;
            copies.push_back({i, r});
            continue;
        }
        copies.push_back({i, r});
        if (r.x < pad + fade) copies.push_back({i, cv::Rect(r.x + seamW, r.y, r.width, r.height)});
    }
    const int copyCount = static_cast<int>(copies.size());

    // 1. Small projections for exposure and seams.
    std::vector<cv::UMat> small(copyCount);
    std::vector<cv::UMat> masks(copyCount);
    std::vector<cv::Point> corners(copyCount);
    for (int i = 0; i < count; ++i) {
        cv::Mat shot = readShot(env, images, widths.data(), heights.data(), i);
        if (k > 1) cv::resize(shot, shot, cv::Size(), 1.0 / k, 1.0 / k, cv::INTER_AREA);
        for (int c = 0; c < copyCount; ++c) {
            if (copies[c].shot != i) continue;
            cv::Mat img;
            cv::Mat mask;
            warp(shot, cameras[i], copies[c].rect, seamW, seamH, img, mask);
            img.copyTo(small[c]);
            mask.copyTo(masks[c]);
            corners[c] = copies[c].rect.tl();
        }
        progress.report(0.25f * (i + 1) / count);
    }

    // 2. Exposure and white balance: one gain per shot and colour channel from the mean colour of every overlap,
    //    whether or not it has texture. (Gains per block were tried; they followed local differences and left the
    //    plain ceiling less even.) Three feeds re-estimate on the corrected images, which halves what one leaves.
    cv::detail::ChannelsCompensator compensator(3);
    // The overload taking plain masks lives in the base class.
    static_cast<cv::detail::ExposureCompensator&>(compensator).feed(corners, small, masks);
    progress.report(0.3f);
    for (int c = 0; c < copyCount; ++c) compensator.apply(c, corners[c], small[c], masks[c]);

    // 3. Seams on the compensated images, cut where colour and gradient agree.
    {
        std::vector<cv::UMat> floats(copyCount);
        for (int c = 0; c < copyCount; ++c) small[c].convertTo(floats[c], CV_32F);
        small.clear();
        cv::detail::GraphCutSeamFinder seams(cv::detail::GraphCutSeamFinderBase::COST_COLOR_GRAD);
        seams.find(floats, corners, masks);
    }
    progress.report(0.5f);

    // 4. Full-size composition over the columns that hold the whole sphere plus the wrap fade.
    const cv::Rect target(pad * k, 0, (seamW + fade) * k, outH);
    const double blendWidth = std::sqrt(static_cast<double>(target.area())) * 0.05;
    const int bands = std::clamp(static_cast<int>(std::ceil(std::log2(blendWidth))) - 1, 1, 8);
    cv::detail::MultiBandBlender blender(false, bands);
    blender.prepare(target);
    for (int i = 0; i < count; ++i) {
        cv::Mat shot;
        for (int c = 0; c < copyCount; ++c) {
            if (copies[c].shot != i) continue;
            const cv::Rect full(copies[c].rect.x * k, copies[c].rect.y * k, copies[c].rect.width * k, copies[c].rect.height * k);
            const cv::Rect inside = full & target;
            if (inside.empty()) continue;
            if (shot.empty()) shot = readShot(env, images, widths.data(), heights.data(), i);
            cv::Mat img;
            cv::Mat mask;
            warp(shot, cameras[i], full, outW, outH, img, mask);
            compensator.apply(c, full.tl(), img, mask);
            cv::Mat seam;
            cv::Mat dilated;
            cv::dilate(masks[c], dilated, cv::Mat());
            cv::resize(dilated, seam, mask.size(), 0, 0, cv::INTER_LINEAR_EXACT);
            mask &= seam;
            const cv::Rect local(inside.x - full.x, inside.y - full.y, inside.width, inside.height);
            cv::Mat img16;
            img(local).convertTo(img16, CV_16S);
            blender.feed(img16, mask(local), inside.tl());
        }
        progress.report(0.5f + 0.4f * (i + 1) / count);
    }
    cv::Mat result;
    cv::Mat resultMask;
    blender.blend(result, resultMask);
    result.convertTo(result, CV_8U);
    const double gain = autoExpose(result, resultMask);
    progress.report(0.95f);

    // 5. Fold the canvas back to 360°, cross-fading the two copies of the wrap columns.
    void* raw = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &raw) != ANDROID_BITMAP_RESULT_SUCCESS) {
        throw std::runtime_error("Could not write the 360° photo.");
    }
    const int padFull = pad * k;
    const int fadeFull = fade * k;
    cv::parallel_for_(cv::Range(0, outH), [&](const cv::Range& rows) {
        for (int y = rows.start; y < rows.end; ++y) {
            auto* out = static_cast<uchar*>(raw) + static_cast<size_t>(y) * info.stride;
            const auto* px = result.ptr<uchar>(y);
            const auto* m = resultMask.ptr<uchar>(y);
            for (int x = 0; x < outW; ++x) {
                // Canvas column a holds longitude x on the left, b holds it again after one full turn.
                const int a = x - padFull;
                const int b = x + outW - padFull;
                const bool hasA = a >= 0 && a < target.width && m[a] != 0;
                const bool hasB = b >= 0 && b < target.width && m[b] != 0;
                double t;
                if (x < padFull) t = 0;
                else if (x >= padFull + fadeFull) t = 1;
                else t = (x - padFull + 0.5) / fadeFull;
                if (!hasA) t = 0;
                if (!hasB) t = 1;
                uchar* o = out + 4 * x;
                if (!hasA && !hasB) {
                    o[0] = o[1] = o[2] = kGapGrey;
                } else {
                    for (int ch = 0; ch < 3; ++ch) {
                        const double va = hasA ? px[3 * a + 2 - ch] : 0;
                        const double vb = hasB ? px[3 * b + 2 - ch] : 0;
                        o[ch] = static_cast<uchar>(std::lround(t * va + (1 - t) * vb));
                    }
                }
                o[3] = 255;
            }
        }
    });
    AndroidBitmap_unlockPixels(env, bitmap);
    return gain;
}

}  // namespace

extern "C" JNIEXPORT jdouble JNICALL
Java_edu_wisc_cameramate_data_local_NativeSphereBlend_nativeBlend(JNIEnv* env, jobject /* this */, jobjectArray images,
                                                            jintArray widths, jintArray heights, jdoubleArray rotations,
                                                            jdouble tanH, jdouble tanV, jobject bitmap, jobject callback) {
    jclass type = env->GetObjectClass(callback);
    Progress progress{env, callback, env->GetMethodID(type, "onProgress", "(F)Z")};
    env->DeleteLocalRef(type);
    try {
        // Phone GPUs' OpenCL drivers vary; the CPU path is predictable.
        cv::ocl::setUseOpenCL(false);
        return blendSphere(env, images, widths, heights, rotations, tanH, tanV, bitmap, progress);
    } catch (const Cancelled&) {
        return -1;
    } catch (const std::bad_alloc&) {
        if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/OutOfMemoryError"), "Not enough memory to stitch.");
    } catch (const std::exception& e) {
        if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), e.what());
    }
    return -1;
}
