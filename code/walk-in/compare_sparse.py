"""Compares two COLMAP text models of the same frames, for checking that a faster Walk In setting places them alike.

usage: python compare_sparse.py <reference sparse/0> <candidate sparse/0>

The frames both models placed are paired by name. The candidate's camera centres are aligned to the reference's with
a similarity transform (Umeyama), then for each frame it reports the rotation error (degrees) and the position error,
relative to the median distance from the reference cameras to the scene centre (the median of its 3D points).

Generated with the assistance of Anthropic Claude.
"""

import sys
from pathlib import Path

import numpy as np


def quaternion_to_matrix(qw, qx, qy, qz):
    q = np.array([qw, qx, qy, qz], dtype=float)
    q /= np.linalg.norm(q)
    w, x, y, z = q
    return np.array([
        [1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y)],
        [2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x)],
        [2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)],
    ])


def read_images(sparse):
    """Frame name -> (world-to-camera rotation, camera centre)."""
    poses = {}
    lines = [l for l in (Path(sparse) / "images.txt").read_text().splitlines() if l and not l.startswith("#")]
    # Each image takes two lines: the pose, then its 2D points.
    for line in lines[0::2]:
        fields = line.split()
        qw, qx, qy, qz, tx, ty, tz = map(float, fields[1:8])
        rotation = quaternion_to_matrix(qw, qx, qy, qz)
        centre = -rotation.T @ np.array([tx, ty, tz])
        poses[fields[9]] = (rotation, centre)
    return poses


def read_points(sparse):
    path = Path(sparse) / "points3D.txt"
    if not path.exists():
        return None
    xyz = [list(map(float, l.split()[1:4])) for l in path.read_text().splitlines() if l and not l.startswith("#")]
    return np.array(xyz) if xyz else None


def umeyama(source, target):
    """Scale, rotation and translation that map source points onto target points (least squares)."""
    mu_s, mu_t = source.mean(0), target.mean(0)
    s, t = source - mu_s, target - mu_t
    covariance = t.T @ s / len(source)
    u, d, vt = np.linalg.svd(covariance)
    sign = np.eye(3)
    if np.linalg.det(u) * np.linalg.det(vt) < 0:
        sign[2, 2] = -1
    rotation = u @ sign @ vt
    scale = np.trace(np.diag(d) @ sign) / s.var(0).sum()
    translation = mu_t - scale * rotation @ mu_s
    return scale, rotation, translation


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    reference, candidate = read_images(sys.argv[1]), read_images(sys.argv[2])
    names = sorted(set(reference) & set(candidate))
    print(f"placed: reference {len(reference)}, candidate {len(candidate)}, both {len(names)}")
    only = sorted(set(reference) - set(candidate))
    if only:
        print(f"only in the reference: {len(only)} ({', '.join(only[:5])}{' ...' if len(only) > 5 else ''})")
    if len(names) < 3:
        sys.exit("too few frames in common to compare")
    ref_centres = np.array([reference[n][1] for n in names])
    cand_centres = np.array([candidate[n][1] for n in names])
    scale, rotation, translation = umeyama(cand_centres, ref_centres)

    rotation_errors, position_errors = [], []
    for name in names:
        ref_r, ref_c = reference[name]
        cand_r, cand_c = candidate[name]
        # The candidate's world, mapped into the reference's: x_ref = s R x_cand + t, so its world-to-camera
        # rotation becomes cand_r R^T.
        aligned_r = cand_r @ rotation.T
        cosine = (np.trace(ref_r @ aligned_r.T) - 1) / 2
        rotation_errors.append(np.degrees(np.arccos(np.clip(cosine, -1.0, 1.0))))
        position_errors.append(np.linalg.norm(ref_c - (scale * rotation @ cand_c + translation)))

    points = read_points(sys.argv[1])
    centre = np.median(points, axis=0) if points is not None else ref_centres.mean(0)
    scene_distance = np.median(np.linalg.norm(ref_centres - centre, axis=1))
    rotation_errors = np.array(rotation_errors)
    relative = np.array(position_errors) / scene_distance * 100
    print(f"rotation error: median {np.median(rotation_errors):.4f} deg, max {rotation_errors.max():.4f} deg")
    print(f"position error: median {np.median(relative):.3f} %, max {relative.max():.3f} % "
          f"(of the median camera-to-scene distance {scene_distance:.3f})")


if __name__ == "__main__":
    main()
