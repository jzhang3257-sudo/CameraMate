/* Generated with the assistance of Anthropic Claude */
// COLMAP's Bitmap on Android, with stb in place of OpenImageIO.
//
// This replaces colmap/sensor/bitmap.cc in the Walk In build. Walk In only reads and writes plain sRGB JPEG and PNG
// frames, so there is no colour management. Metadata are kept as strings, which covers the JPEG quality COLMAP
// sets. Frames from a video carry no EXIF, so the EXIF queries find nothing, as with OpenImageIO.

#include "colmap/sensor/bitmap.h"

#include "colmap/util/file.h"
#include "colmap/util/logging.h"

#include <algorithm>
#include <fstream>
#include <map>
#include <string>

#define STB_IMAGE_IMPLEMENTATION
#define STBI_ONLY_JPEG
#define STBI_ONLY_PNG
#define STB_IMAGE_WRITE_IMPLEMENTATION
#define STB_IMAGE_RESIZE_IMPLEMENTATION
#include "stb_image.h"
#include "stb_image_resize2.h"
#include "stb_image_write.h"

namespace colmap {
namespace {

struct StbMetaData : public Bitmap::MetaData {
  std::map<std::string, std::string, std::less<>> values;

  static StbMetaData* Upcast(Bitmap::MetaData* meta_data) {
    return THROW_CHECK_NOTNULL(dynamic_cast<StbMetaData*>(meta_data));
  }

  static std::unique_ptr<Bitmap::MetaData> Clone(
      const std::unique_ptr<Bitmap::MetaData>& meta_data) {
    auto cloned = std::make_unique<StbMetaData>();
    if (meta_data) {
      cloned->values = Upcast(meta_data.get())->values;
    }
    return cloned;
  }
};

void WriteToVector(void* context, void* data, int size) {
  auto* out = static_cast<std::vector<uint8_t>*>(context);
  const auto* bytes = static_cast<const uint8_t*>(data);
  out->insert(out->end(), bytes, bytes + size);
}

}  // namespace

Bitmap::Bitmap()
    : width_(0),
      height_(0),
      channels_(0),
      linear_colorspace_(false),
      meta_data_(std::make_unique<StbMetaData>()) {}

Bitmap::Bitmap(const int width,
               const int height,
               const bool as_rgb,
               const bool linear_colorspace)
    : width_(width),
      height_(height),
      channels_(as_rgb ? 3 : 1),
      linear_colorspace_(linear_colorspace),
      meta_data_(std::make_unique<StbMetaData>()) {
  data_.resize(static_cast<size_t>(width_) * height_ * channels_);
}

Bitmap::Bitmap(const Bitmap& other)
    : width_(other.width_),
      height_(other.height_),
      channels_(other.channels_),
      linear_colorspace_(other.linear_colorspace_),
      data_(other.data_),
      meta_data_(StbMetaData::Clone(other.meta_data_)) {}

Bitmap::Bitmap(Bitmap&& other) noexcept
    : width_(other.width_),
      height_(other.height_),
      channels_(other.channels_),
      linear_colorspace_(other.linear_colorspace_),
      data_(std::move(other.data_)),
      meta_data_(std::move(other.meta_data_)) {
  other.width_ = 0;
  other.height_ = 0;
  other.channels_ = 0;
}

Bitmap& Bitmap::operator=(const Bitmap& other) {
  if (this != &other) {
    width_ = other.width_;
    height_ = other.height_;
    channels_ = other.channels_;
    linear_colorspace_ = other.linear_colorspace_;
    data_ = other.data_;
    meta_data_ = StbMetaData::Clone(other.meta_data_);
  }
  return *this;
}

Bitmap& Bitmap::operator=(Bitmap&& other) noexcept {
  if (this != &other) {
    width_ = other.width_;
    height_ = other.height_;
    channels_ = other.channels_;
    linear_colorspace_ = other.linear_colorspace_;
    data_ = std::move(other.data_);
    meta_data_ = std::move(other.meta_data_);
    other.width_ = 0;
    other.height_ = 0;
    other.channels_ = 0;
  }
  return *this;
}

void Bitmap::Fill(const BitmapColor<uint8_t>& color) {
  if (IsGrey()) {
    std::fill(data_.begin(), data_.end(), color.r);
  } else {
    for (size_t i = 0; i + 2 < data_.size(); i += 3) {
      data_[i] = color.r;
      data_[i + 1] = color.g;
      data_[i + 2] = color.b;
    }
  }
}

std::optional<int> Bitmap::ExifOrientation() const { return std::nullopt; }
std::optional<std::string> Bitmap::ExifCameraModel() const {
  return std::nullopt;
}
std::optional<double> Bitmap::ExifFocalLength() const { return std::nullopt; }
std::optional<double> Bitmap::ExifLatitude() const { return std::nullopt; }
std::optional<double> Bitmap::ExifLongitude() const { return std::nullopt; }
std::optional<double> Bitmap::ExifAltitude() const { return std::nullopt; }

bool Bitmap::Read(const std::filesystem::path& path,
                  const bool as_rgb,
                  const bool /*linearize_colorspace*/) {
  if (!ExistsFile(path)) {
    VLOG(3) << "Failed to read bitmap, because file does not exist";
    return false;
  }
  int width = 0;
  int height = 0;
  int file_channels = 0;
  // Always decode as RGB, so grey images come from COLMAP's own conversion below, as with OpenImageIO.
  uint8_t* pixels =
      stbi_load(path.string().c_str(), &width, &height, &file_channels, 3);
  if (pixels == nullptr) {
    VLOG(3) << "Failed to read bitmap: " << stbi_failure_reason();
    return false;
  }
  width_ = width;
  height_ = height;
  channels_ = 3;
  linear_colorspace_ = false;
  data_.assign(pixels, pixels + static_cast<size_t>(width) * height * 3);
  stbi_image_free(pixels);
  meta_data_ = std::make_unique<StbMetaData>();
  if (!as_rgb) {
    *this = CloneAsGrey();
  }
  return true;
}

bool Bitmap::Write(const std::filesystem::path& path,
                   const bool /*delinearize_colorspace*/) const {
  std::vector<uint8_t> encoded;
  bool ok = false;
  if (HasFileExtension(path, ".jpg") || HasFileExtension(path, ".jpeg")) {
    int quality = 100;
    const std::optional<std::string> compression = GetMetaData("Compression");
    if (compression.has_value() && compression->rfind("jpeg:", 0) == 0) {
      quality = std::clamp(std::stoi(compression->substr(5)), 1, 100);
    }
    ok = stbi_write_jpg_to_func(WriteToVector,
                                &encoded,
                                width_,
                                height_,
                                channels_,
                                data_.data(),
                                quality) != 0;
  } else if (HasFileExtension(path, ".png")) {
    ok = stbi_write_png_to_func(WriteToVector,
                                &encoded,
                                width_,
                                height_,
                                channels_,
                                data_.data(),
                                width_ * channels_) != 0;
  } else {
    VLOG(3) << "Unsupported image format: " << path;
    return false;
  }
  if (!ok) {
    return false;
  }
  std::ofstream file(path, std::ios::binary);
  file.write(reinterpret_cast<const char*>(encoded.data()), encoded.size());
  return file.good();
}

void Bitmap::Rescale(const int new_width,
                     const int new_height,
                     RescaleFilter filter) {
  std::vector<uint8_t> new_data(static_cast<size_t>(new_width) * new_height *
                                channels_);
  const stbir_pixel_layout layout = channels_ == 3 ? STBIR_RGB : STBIR_1CHANNEL;
  THROW_CHECK(stbir_resize(data_.data(),
                           width_,
                           height_,
                           width_ * channels_,
                           new_data.data(),
                           new_width,
                           new_height,
                           new_width * channels_,
                           layout,
                           STBIR_TYPE_UINT8_SRGB,
                           STBIR_EDGE_CLAMP,
                           filter == RescaleFilter::kBox
                               ? STBIR_FILTER_BOX
                               : STBIR_FILTER_TRIANGLE) != nullptr);
  width_ = new_width;
  height_ = new_height;
  data_ = std::move(new_data);
}

double Bitmap::Thumbnail(const int max_image_size, RescaleFilter filter) {
  THROW_CHECK_GT(max_image_size, 0);
  if (width_ <= max_image_size && height_ <= max_image_size) {
    return 1.0;
  }
  const double scale =
      static_cast<double>(max_image_size) / std::max(width_, height_);
  Rescale(static_cast<int>(std::round(width_ * scale)),
          static_cast<int>(std::round(height_ * scale)),
          filter);
  return scale;
}

void Bitmap::Rot90(int k) {
  if (IsEmpty()) {
    return;
  }
  k = ((k % 4) + 4) % 4;
  if (k == 0) {
    return;
  }
  const bool swap = k == 1 || k == 3;
  const int new_width = swap ? height_ : width_;
  const int new_height = swap ? width_ : height_;
  std::vector<uint8_t> new_data(data_.size());
  for (int y = 0; y < height_; ++y) {
    for (int x = 0; x < width_; ++x) {
      // Counter-clockwise, as COLMAP's own implementation.
      int nx = x;
      int ny = y;
      if (k == 1) {
        nx = y;
        ny = width_ - 1 - x;
      } else if (k == 2) {
        nx = width_ - 1 - x;
        ny = height_ - 1 - y;
      } else {
        nx = height_ - 1 - y;
        ny = x;
      }
      std::copy_n(&data_[(static_cast<size_t>(y) * width_ + x) * channels_],
                  channels_,
                  &new_data[(static_cast<size_t>(ny) * new_width + nx) *
                            channels_]);
    }
  }
  width_ = new_width;
  height_ = new_height;
  data_ = std::move(new_data);
}

Bitmap Bitmap::Clone() const { return *this; }

Bitmap Bitmap::CloneAsGrey() const {
  if (IsGrey()) {
    return Clone();
  }
  Bitmap cloned;
  cloned.width_ = width_;
  cloned.height_ = height_;
  cloned.channels_ = 1;
  cloned.linear_colorspace_ = linear_colorspace_;
  cloned.data_.resize(static_cast<size_t>(width_) * height_);
  for (size_t i = 0; i < cloned.data_.size(); ++i) {
    // NOLINTNEXTLINE(bugprone-incorrect-roundings)
    cloned.data_[i] = static_cast<uint8_t>(.2126f * data_[3 * i + 0] +
                                           .7152f * data_[3 * i + 1] +
                                           .0722f * data_[3 * i + 2] + .5f);
  }
  cloned.meta_data_ = StbMetaData::Clone(meta_data_);
  return cloned;
}

Bitmap Bitmap::CloneAsRGB() const {
  if (IsRGB()) {
    return Clone();
  }
  THROW_CHECK_EQ(channels_, 1);
  Bitmap cloned;
  cloned.width_ = width_;
  cloned.height_ = height_;
  cloned.channels_ = 3;
  cloned.linear_colorspace_ = linear_colorspace_;
  cloned.data_.resize(data_.size() * 3);
  for (size_t i = 0; i < data_.size(); ++i) {
    cloned.data_[3 * i + 0] = data_[i];
    cloned.data_[3 * i + 1] = data_[i];
    cloned.data_[3 * i + 2] = data_[i];
  }
  cloned.meta_data_ = StbMetaData::Clone(meta_data_);
  return cloned;
}

void Bitmap::SetJpegQuality(int quality) {
  THROW_CHECK_GT(quality, 0);
  THROW_CHECK_LE(quality, 100);
  SetMetaData("Compression", "jpeg:" + std::to_string(quality));
}

void Bitmap::SetMetaData(const std::string_view& /*name*/,
                         const std::string_view& type,
                         const void* /*value*/) {
  // Typed metadata (EXIF) is not written to the output files.
  THROW_CHECK_NE(type, "string");
}

void Bitmap::SetMetaData(const std::string_view& name,
                         const std::string_view& value) {
  if (!meta_data_) {
    meta_data_ = std::make_unique<StbMetaData>();
  }
  StbMetaData::Upcast(meta_data_.get())->values[std::string(name)] =
      std::string(value);
}

bool Bitmap::GetMetaData(const std::string_view& /*name*/,
                         const std::string_view& type,
                         void* /*value*/) const {
  THROW_CHECK_NE(type, "string");
  return false;
}

std::optional<std::string> Bitmap::GetMetaData(
    const std::string_view& name) const {
  if (!meta_data_) {
    return std::nullopt;
  }
  const auto& values = StbMetaData::Upcast(meta_data_.get())->values;
  const auto it = values.find(name);
  if (it == values.end()) {
    return std::nullopt;
  }
  return it->second;
}

void Bitmap::CloneMetadata(Bitmap* target) const {
  THROW_CHECK_NOTNULL(target);
  target->meta_data_ = StbMetaData::Clone(meta_data_);
}

std::ostream& operator<<(std::ostream& stream, const Bitmap& bitmap) {
  stream << "Bitmap(width=" << bitmap.Width() << ", height=" << bitmap.Height()
         << ", channels=" << bitmap.Channels() << ")";
  return stream;
}

float JetColormap::Red(const float gray) { return Base(gray - 0.25f); }

float JetColormap::Green(const float gray) { return Base(gray); }

float JetColormap::Blue(const float gray) { return Base(gray + 0.25f); }

float JetColormap::Base(const float val) {
  if (val <= 0.125f) {
    return 0.0f;
  } else if (val <= 0.375f) {
    return Interpolate(2.0f * val - 1.0f, 0.0f, -0.75f, 1.0f, -0.25f);
  } else if (val <= 0.625f) {
    return 1.0f;
  } else if (val <= 0.87f) {
    return Interpolate(2.0f * val - 1.0f, 1.0f, 0.25f, 0.0f, 0.75f);
  } else {
    return 0.0f;
  }
}

float JetColormap::Interpolate(const float val,
                               const float y0,
                               const float x0,
                               const float y1,
                               const float x1) {
  return (val - x0) * (y1 - y0) / (x1 - x0) + y0;
}

}  // namespace colmap
