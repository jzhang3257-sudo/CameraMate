# Generated with the assistance of Anthropic Claude
"""T-34: resample RawTherapee Film Simulation HaldCLUTs into the small 3D LUT strips the app ships.

Reads level-12 HaldCLUT PNGs (144^3 entries) straight from the RawTherapee HaldCLUT.zip and writes one
33^3 LUT per film roll to app/src/main/assets/film_luts/<roll>.png. A strip is 1089x33 pixels:
blue picks the 33-pixel-wide slice, red runs across a slice and green runs down it, so pixel
(x = b * 33 + r, y = g) holds the output colour for input (r, g, b) / 32.

Usage (from code/):
    python -I tools/film_luts/haldclut_to_lut.py <path to HaldCLUT.zip> app/src/main/assets/film_luts
    python -I tools/film_luts/haldclut_to_lut.py <zip> <out dir> --preview <photo.jpg> <sheet.png> <member> ...

Needs numpy and Pillow. The zip itself is not part of the repository.
"""

import argparse
import io
import pathlib
import zipfile

import numpy as np
from PIL import Image

SIZE = 33

# Roll id in FilmStock -> HaldCLUT inside the zip. Cinema 500T has no source here; the app builds its LUT in code.
ROLLS = {
    "warm_400": "HaldCLUT/Color/Kodak/Kodak Portra 400 2.png",
    "vivid_slide_50": "HaldCLUT/Color/Fuji/Fuji Velvia 50.png",
    "cool_chrome_100": "HaldCLUT/Color/Fuji/Fuji Provia 100F.png",
    "faded_instant": "HaldCLUT/Color/Polaroid/Polaroid 669 3.png",
    "classic_bw_400": "HaldCLUT/Black-and-White/Kodak/Kodak TRI-X 400 2.png",
    "hard_bw_3200": "HaldCLUT/Black-and-White/Ilford/Ilford Delta 3200 3 +.png",
}


def read_hald(data: bytes) -> np.ndarray:
    """Returns the CLUT as a float array indexed [b, g, r, channel] in 0..1."""
    image = Image.open(io.BytesIO(data)).convert("RGB")
    width, height = image.size
    level = round(width ** (1 / 3))
    if width != height or level ** 3 != width:
        raise ValueError(f"not a square HaldCLUT: {width}x{height}")
    n = level * level
    return np.asarray(image, dtype=np.float64).reshape(n, n, n, 3) / 255.0


def resample(cube: np.ndarray, size: int = SIZE) -> np.ndarray:
    """Trilinear resampling of a [b, g, r] cube to size^3 lattice points spanning the same 0..1 range."""
    n = cube.shape[0]
    t = np.linspace(0.0, n - 1.0, size)
    low = np.minimum(np.floor(t).astype(int), n - 2)
    f = t - low
    out = cube
    for axis in range(3):
        a = np.take(out, low, axis=axis)
        b = np.take(out, low + 1, axis=axis)
        shape = [1, 1, 1, 1]
        shape[axis] = size
        w = f.reshape(shape)
        out = a * (1.0 - w) + b * w
    return out


def to_strip(lut: np.ndarray) -> Image.Image:
    size = lut.shape[0]
    strip = np.zeros((size, size * size, 3), dtype=np.uint8)
    values = np.clip(np.rint(lut * 255.0), 0, 255).astype(np.uint8)
    for b in range(size):
        strip[:, b * size:(b + 1) * size, :] = values[b]  # rows are green, columns red
    return Image.fromarray(strip, "RGB")


def apply(lut: np.ndarray, image: Image.Image) -> Image.Image:
    """Trilinear lookup of a [b, g, r] lattice, the same maths as FilmLut in the app."""
    size = lut.shape[0]
    rgb = np.asarray(image.convert("RGB"), dtype=np.float64) / 255.0 * (size - 1)
    low = np.minimum(np.floor(rgb).astype(int), size - 2)
    f = rgb - low
    out = np.zeros_like(rgb)
    for db in (0, 1):
        for dg in (0, 1):
            for dr in (0, 1):
                w = (f[..., 0] if dr else 1 - f[..., 0]) * (f[..., 1] if dg else 1 - f[..., 1]) * (f[..., 2] if db else 1 - f[..., 2])
                out += w[..., None] * lut[low[..., 2] + db, low[..., 1] + dg, low[..., 0] + dr]
    return Image.fromarray(np.clip(np.rint(out * 255), 0, 255).astype(np.uint8), "RGB")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("zip", type=pathlib.Path)
    parser.add_argument("out", type=pathlib.Path)
    parser.add_argument("--preview", nargs="+", metavar=("PHOTO", "SHEET"), help="render members side by side instead")
    args = parser.parse_args()
    with zipfile.ZipFile(args.zip) as archive:
        if args.preview:
            photo, sheet, *members = args.preview
            source = Image.open(photo).convert("RGB")
            source.thumbnail((480, 480))
            tiles = [source] + [apply(resample(read_hald(archive.read(m))), source) for m in members]
            canvas = Image.new("RGB", (source.width * len(tiles), source.height))
            for i, tile in enumerate(tiles):
                canvas.paste(tile, (i * source.width, 0))
            canvas.save(sheet)
            return
        args.out.mkdir(parents=True, exist_ok=True)
        for roll, member in ROLLS.items():
            to_strip(resample(read_hald(archive.read(member)))).save(args.out / f"{roll}.png", optimize=True)
            print(f"{roll}.png <- {member}")


if __name__ == "__main__":
    main()
