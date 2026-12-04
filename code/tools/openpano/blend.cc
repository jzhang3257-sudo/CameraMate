// Generated with the assistance of OpenAI Codex.
// Adapts CameraMate's known camera rotations to OpenPano's MIT-licensed MultiBandBlender.
#include <algorithm>
#include <array>
#include <cmath>
#include <fstream>
#include <iostream>
#include <memory>
#include <stdexcept>
#include <vector>

#include "stitch/multiband.hh"

namespace {
constexpr double pi = 3.14159265358979323846;

struct Shot {
    std::string path;
    int width, height;
    std::array<double, 9> rotation;
};

struct Canvas {
    int width, height;
    double tanH, tanV;
};

Vec2D sourcePixel(const Shot& shot, const Canvas& canvas, const Coor point) {
    const double lon = ((point.x + 0.5) / canvas.width * 2 - 1) * pi;
    const double lat = (0.5 - (point.y + 0.5) / canvas.height) * pi;
    const double x = std::sin(lon) * std::cos(lat), y = std::cos(lon) * std::cos(lat), z = std::sin(lat);
    const auto& r = shot.rotation;
    const double forward = -(r[2] * x + r[5] * y + r[8] * z);
    if (forward <= 1e-9) return Vec2D{-10, -10};
    const double nx = (r[0] * x + r[3] * y + r[6] * z) / (forward * canvas.tanH);
    const double ny = -(r[1] * x + r[4] * y + r[7] * z) / (forward * canvas.tanV);
    if (std::abs(nx) >= 1 || std::abs(ny) >= 1) return Vec2D{-10, -10};
    return Vec2D{std::clamp((nx + 1) * shot.width / 2 - 0.5, 0.0, shot.width - 1.0),
                 std::clamp((ny + 1) * shot.height / 2 - 0.5, 0.0, shot.height - 1.0)};
}

void addShot(pano::MultiBandBlender& blender, std::vector<std::unique_ptr<pano::ImageRef>>& refs,
             const Shot& shot, const Canvas& canvas, int left, int right) {
    constexpr int stride = 8;
    int xmin = right, xmax = left, ymin = canvas.height, ymax = 0;
    for (int y = 0; y <= canvas.height; y += stride) {
        for (int x = left; x <= right; x += stride) {
            if (sourcePixel(shot, canvas, Coor{x, y}).x < 0) continue;
            xmin = std::min(xmin, x);
            xmax = std::max(xmax, x);
            ymin = std::min(ymin, y);
            ymax = std::max(ymax, y);
        }
    }
    if (ymin > ymax) return;
    refs.emplace_back(std::make_unique<pano::ImageRef>(shot.path));
    blender.add_image(Coor{std::max(left, xmin - stride), std::max(0, ymin - stride)},
                      Coor{std::min(right, xmax + stride), std::min(canvas.height, ymax + stride)},
                      *refs.back(), [=](Coor pixel) { return sourcePixel(shot, canvas, pixel); });
}
}

int main(int argc, char** argv) {
    try {
        if (argc != 3) throw std::runtime_error("Usage: cameramate-openpano poses.txt output.png");
        std::ifstream in(argv[1]);
        Canvas canvas{};
        if (!(in >> canvas.width >> canvas.height >> canvas.tanH >> canvas.tanV) ||
            canvas.width < 64 || canvas.width > 4096 || canvas.width != 2 * canvas.height ||
            canvas.width % 32 != 0 || canvas.tanH <= 0 || canvas.tanV <= 0)
            throw std::runtime_error("Invalid panorama dimensions or field of view.");
        pano::MultiBandBlender blender(5);
        std::vector<std::unique_ptr<pano::ImageRef>> images;
        Shot shot{};
        while (in >> shot.path >> shot.width >> shot.height) {
            if (shot.width < 2 || shot.height < 2) throw std::runtime_error("Invalid shot size.");
            for (double& entry : shot.rotation)
                if (!(in >> entry) || !std::isfinite(entry)) throw std::runtime_error("Invalid camera rotation.");
            // Each half gets its own reference so OpenPano can load/release both in parallel, including seam-crossing shots.
            addShot(blender, images, shot, canvas, 0, canvas.width / 2);
            addShot(blender, images, shot, canvas, canvas.width / 2, canvas.width);
        }
        if (images.size() < 2) throw std::runtime_error("Insufficient projected images.");
        const auto result = blender.run();
        if (result.width() != canvas.width || result.height() != canvas.height)
            throw std::runtime_error("The photos did not reach the full equirectangular canvas.");
        int uncovered = 0;
        for (int y = 0; y < result.height(); ++y)
            for (int x = 0; x < result.width(); ++x)
                if (result.ptr(y, x)[0] < 0) ++uncovered;
        std::cout << "Uncovered pixels: " << uncovered << " / " << canvas.width * canvas.height << '\n';
        pano::write_rgb(argv[2], result);
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
