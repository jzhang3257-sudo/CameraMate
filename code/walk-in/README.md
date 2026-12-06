# Walk In

Open **More → Walk In** in CameraMate. The Brush screen runs in its own Android process and opens on the scan library.

## Library

- The library lists every scan, newest first: trained scans, the scan that is training, and the scan on screen. In landscape, the scan on screen sits in a large card beside the list.
- **New scan** takes a video of the room from the camera, as recorded, and trains at the chosen quality: Quick (600 steps), Standard (2,500) or Fine (6,000). A `.ply` model can also be opened.
- The video is turned into a dataset on the phone. About five frames a second are decoded with the device's decoders. When none of them reads the video, as with 10-bit HDR or Dolby Vision HEVC from an iPhone on the emulator, FFmpeg decodes it in software. Each frame is placed by sequential structure from motion with OpenCV: SIFT matches against the frames placed just before, the essential matrix for the first pair with enough parallax, then PnP and triangulation for every later frame. Up to 300 placed frames go to training. The focal length is assumed (66° across the long side), and there is no bundle adjustment, so long videos drift. Film slowly and move around the room rather than turning on the spot.
- The **⋯** menu of a scan offers Walk in, Replay training, Train again and Delete. Delete and Stop training ask before they act, and so do leaving Walk In or opening another scan while one trains.
- Only one scan trains at a time. Training stops when the Walk In screen closes. A scan left in training is listed as stopped and can be trained again from its dataset.

## Scene

- **Walk** mode: drag the scene to look. The stick moves, and the up and down buttons rise and sink. Hold the stick for a moment to drag it to another place on the screen. Double-tap it to put it back. Pinch to zoom.
- **Orbit** mode: drag to orbit the model and pinch to zoom.
- The reset button returns to the position, view and field of view at which the scan opened, and to the default splat size.
- The gear opens the view settings: field of view and splat size. Each slider has its own reset button.
- While the view moves and frames come slower than 24 a second, the scene renders at down to half size and scales up; it renders sharp again once the view stops. While a scan trains or loads, the view refreshes at most twice a second, so the GPU stays on the work.
- **Replay training** shows the snapshots kept during training. Drag the slider or press play to watch the model go from blurry to sharp.

## Storage

Each scan is one folder under the app's private `files/walkin/jobs/<id>/`:

| File | Content |
| --- | --- |
| `job.txt` | Name, status and progress as `key=value` lines, rewritten atomically |
| `dataset.zip` | The frames and camera poses found in the video, kept so the scan can be trained again |
| `model.ply` | The newest model |
| `snapshots/step_NNNNN.ply` | The model at about ten steps, denser early in training, for the replay |
| `view.txt` | The starting camera in model coordinates |

## Build on Windows

Use the Android SDK with NDK 27.0.12077973, Git, and a Rust toolchain with the aarch64-linux-android and x86_64-linux-android targets.

```powershell
.\walk-in\build-native.ps1 -SdkRoot $env:ANDROID_HOME
.\gradlew.bat assembleDebug
```

Run these commands from the code directory. The native build pins Brush and its dependencies, applies the patches in this folder, and produces local libraries for ARM64 phones and x86_64 emulators. A checkout that holds an older version of a patch is returned to its pinned revision before the new patch is applied. To build one ABI, pass `-Abi arm64-v8a` or `-Abi x86_64`. The workspace and libraries are Git-ignored. CameraMate can build without those outputs and shows a message when its installed build lacks the current device's library. On-device modeling requires Android 13 or later and Vulkan.

## Android Emulator

Start the emulator with the host GPU (`emulator -avd <name> -gpu host`, the default in Android Studio on a machine with a GPU). Training then runs at full settings, a few minutes for 2,500 steps.

With `-gpu swiftshader`, Vulkan runs on the CPU and has no subgroup operations. The patches handle the missing subgroups. When Walk In finds a CPU adapter, it also:

- trains on the L1 loss alone, because the SSIM convolution fails there,
- loads images at 160 pixels at most, keeps at most 20,000 splats and stops after 40 steps (a step takes about 20 seconds),
- renders the scene at 40% of the screen size and scales it up.

Training quality and speed must be checked on a phone.
