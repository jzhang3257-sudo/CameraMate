# CameraMate + OpenPano experiment

This desktop tool takes a CameraMate shot set and its corresponding `stitch.json`. It uses CameraMate's calibrated per-shot rotations and field of view, normalizes source brightness and color from overlaps, and blends a full equirectangular canvas with OpenPano's `MultiBandBlender`. It does not substitute OpenPano's feature matching for CameraMate's alignment. Android's normal render path continues to use its existing OpenCV blender.

Build [OpenPano](https://github.com/ppwwyyxx/OpenPano) as static libraries with its upstream CMake instructions and `-DBUILD_SHARED_LIBS=OFF`, then configure this adapter with the same compiler. On Windows, check out OpenPano `f9b2469`, apply `msvc-compat.patch` to that checkout and configure it with `-DCMAKE_CXX_STANDARD=17` and `-DCMAKE_CXX_FLAGS=/permissive-`. Use the OpenPano [MIT license](https://github.com/ppwwyyxx/OpenPano/blob/master/LICENSE) when redistributing its binary.

```sh
cmake -S . -B build -DOPENPANO_SOURCE=/path/to/OpenPano -DOPENPANO_BUILD=/path/to/OpenPano/build
cmake --build build --config Release
python restitch.py /path/to/cameramate-openpano /path/to/capture /path/to/same-capture/stitch.json trial.png --width 4096
```

Run these commands from `code/tools/openpano`. The Python helper requires Pillow, NumPy and OpenCV. On Windows with a multi-config generator the adapter executable is in `build/Release`. Extract the CameraMate shot set first. The report must be from a completed CameraMate stitch of that exact set, in the original manifest order. The PNG and uncovered-pixel count are for side-by-side evaluation. The tool leaves the original images unchanged.
