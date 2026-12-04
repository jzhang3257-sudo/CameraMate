"""Blend a CameraMate capture with actual OpenPano using pre-aligned CameraMate poses."""

import argparse
import json
import math
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

import cv2
import numpy as np
from PIL import Image, ImageOps


def normalize_exposure(work: Path, frames, tan_h: float, tan_v: float) -> None:
    """Estimate per-channel gains in overlapping regions, then apply them to the OpenPano inputs."""
    cv2.ocl.setUseOpenCL(False)
    width, height = 512, 256
    lon = ((np.arange(width) + 0.5) / width * 2 - 1) * np.pi
    lat = (0.5 - (np.arange(height) + 0.5) / height) * np.pi
    directions = np.stack(
        (np.cos(lat)[:, None] * np.sin(lon),
         np.cos(lat)[:, None] * np.cos(lon),
         np.broadcast_to(np.sin(lat)[:, None], (height, width))),
        axis=-1,
    )
    corners, projected, masks = [], [], []
    for name, rotation in frames:
        image = cv2.imread(str(work / name))
        frame_h, frame_w = image.shape[:2]
        ray = directions @ np.asarray(rotation).reshape(3, 3)
        forward = -ray[:, :, 2]
        divisor = np.maximum(forward, 1e-6)
        x = ray[:, :, 0] / (divisor * tan_h)
        y = -ray[:, :, 1] / (divisor * tan_v)
        valid = (forward > 0) & (abs(x) < 1) & (abs(y) < 1)
        ys, xs = np.nonzero(valid)
        if not xs.size:
            raise ValueError(f"No projected coverage for {name}.")
        selection = np.s_[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
        map_x = ((x[selection] + 1) * frame_w * 0.5 - 0.5).astype(np.float32)
        map_y = ((y[selection] + 1) * frame_h * 0.5 - 0.5).astype(np.float32)
        corners.append((int(xs.min()), int(ys.min())))
        projected.append(cv2.remap(image, map_x, map_y, cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE))
        masks.append(valid[selection].astype(np.uint8) * 255)
    compensator = cv2.detail_ChannelsCompensator(3)
    compensator.feed(corners, projected, masks)
    for (name, _), gain in zip(frames, compensator.getMatGains(), strict=True):
        image = cv2.imread(str(work / name))
        balanced = np.clip(image.astype(np.float32) * gain.ravel()[:3], 0, 255).astype(np.uint8)
        if not cv2.imwrite(str(work / name), balanced):
            raise OSError(f"Could not write normalized frame {name}.")


def restitch(executable: Path, capture_dir: Path, report: Path, output: Path, width: int) -> None:
    if not 64 <= width <= 4096 or width % 32:
        raise ValueError("Output width must be 64–4096 and divisible by 32.")
    if output.suffix.lower() != ".png":
        raise ValueError("OpenPano output must be a PNG file.")
    for path in (executable, capture_dir, report):
        if not path.exists():
            raise FileNotFoundError(path)
    if output.exists():
        raise FileExistsError(output)

    manifest = json.loads((capture_dir / "capture.json").read_text(encoding="utf-8"))
    alignment = json.loads(report.read_text(encoding="utf-8"))
    shots, rotations = manifest["shots"], alignment["rotations"]
    if not manifest["complete"] or len(shots) < 2 or len(shots) != len(rotations):
        raise ValueError("Use a complete capture and its matching CameraMate stitch.json.")
    scale = alignment["focalScale"]
    camera = manifest["camera"]
    tan_h = math.tan(math.radians(camera["horizontalFovDeg"]) / 2) / scale
    tan_v = math.tan(math.radians(camera["verticalFovDeg"]) / 2) / scale
    if not all(math.isfinite(fov) and fov > 0 for fov in (tan_h, tan_v)):
        raise ValueError("Invalid calibrated field of view.")

    with TemporaryDirectory(prefix="cameramate-openpano-", dir=output.parent) as temporary:
        work = Path(temporary)
        rows = [f"{width} {width // 2} {tan_h} {tan_v}"]
        frames = []
        for index, (shot, rotation) in enumerate(zip(shots, rotations, strict=True)):
            name = shot["file"]
            if Path(name).name != name or len(rotation) != 9 or not all(math.isfinite(x) for x in rotation):
                raise ValueError("Invalid shot filename or rotation.")
            prepared = work / f"frame{index:03d}.png"
            with Image.open(capture_dir / name) as original:
                upright = ImageOps.exif_transpose(original).convert("RGB")
                upright.thumbnail((1536, 1536), Image.Resampling.LANCZOS)
                upright.save(prepared, compress_level=1)
            rows.append(f"{prepared.name} {upright.width} {upright.height} " + " ".join(map(str, rotation)))
            frames.append((prepared.name, rotation))
        normalize_exposure(work, frames, tan_h, tan_v)
        (work / "poses.txt").write_text("\n".join(rows) + "\n", encoding="ascii")
        subprocess.run([str(executable), "poses.txt", "output.png"], cwd=work, check=True)
        with Image.open(work / "output.png") as rendered:
            if rendered.size != (width, width // 2):
                raise ValueError(f"Unexpected panorama size: {rendered.size}")
            rendered.verify()
        (work / "output.png").rename(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("executable", type=Path)
    parser.add_argument("capture", type=Path, help="Folder containing capture.json and the original JPEGs")
    parser.add_argument("report", type=Path, help="stitch.json produced by CameraMate for the same capture")
    parser.add_argument("output", type=Path)
    parser.add_argument("--width", type=int, default=2048)
    args = parser.parse_args()
    restitch(args.executable.resolve(), args.capture.resolve(), args.report.resolve(), args.output.resolve(), args.width)
