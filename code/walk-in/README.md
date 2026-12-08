# Walk In

Open **More → Walk In** in CameraMate. The Brush screen runs in its own Android process and opens on the scan library.

## Library

- The library lists every scan, newest first: trained scans, the scan that is training, and the scan on screen. In landscape, the scan on screen sits in a large card beside the list.
- **New scan** takes a video of the room from the camera, as recorded, and trains at the chosen quality: Quick (600 steps), Standard (2,500) or Fine (6,000). **Record** films the walk now in CameraMate's own camera (see [Recording a scan](#recording-a-scan)); **Choose file** picks a video already on the phone. A `.ply` model can also be opened.
- The video is turned into a dataset on the phone. Android's MediaCodec decodes it (`MediaCodecFrames`); when that fails or reports another size than the video's (the iQOO Z1's MediaTek decoder reports 319 × 239), FFmpeg decodes it through MediaCodec (`hevc_mediacodec` or `h264_mediacodec`), then in software. It keeps about five frames a second at 960 pixels on the long side, fewer for a video over a minute so at most 300 frames are kept; only the kept frames are converted and scaled. On the S24 Ultra this reads the 67 s 4K backpack video in about 17 s (about 95 s in software). COLMAP 4.2.1 places them on the device: SIFT features (2,000 a frame), sequential matching of each frame with the frames 1, 2, 4, … 128 after it, loop detection with a vocabulary tree so a walk that comes back to its start closes, then incremental mapping with bundle adjustment for one camera whose focal length and radial distortion it estimates. Mapping runs in two passes: every third frame first, then the rest added to that model with one global bundle adjustment at the end, which on the S24 Ultra maps the backpack video's 300 frames in about 250 s instead of 360 s with the same camera path. The largest model is undistorted to a pinhole camera and goes to training. Too few placed frames, as when the camera never moves, ends with a message to film again.
- The **⋯** menu of a scan offers Walk in, Replay training, Continue training (a stopped or paused scan), Train more (a finished scan), Train again and Delete. Delete and Stop training ask before they act, and so does opening another scan while one trains.
- Only one scan trains at a time. It keeps training after the user leaves Walk In or switches to another app. Leaving with Back or the library's back button while a scan trains or a video is read and placed asks **Leave Walk In?**, which says the work carries on in the background while the phone allows it; **Leave** plays the closing animation and moves Walk In's activity to the background (`moveTaskToBack`; the activity has its own task, `singleTask` with its own `taskAffinity`, so the camera comes back) instead of closing it. Home leaves without asking, and the work carries on the same way. Opening Walk In again returns to the same activity, in the library. While work is in progress, `WalkInTrainingService`, a foreground service in the `:walkin` process (type `mediaProcessing` on Android 15, `dataSync` before), shows a silent notification such as **Training Scan 14 · 320/600** with a progress bar and **Stop**, holds a partial wake lock, and opens Walk In when tapped. When the work ends the service stops; a scan that finished while Walk In was in the background leaves a **Scan 14 is ready** notification, and an activity that was left closes then, so its process ends. In the background eframe draws nothing (it has no window), so Brush's `App::background` hook, added by `eframe-background.patch`, takes the training messages about 65 times a second in place of frames. **Stop** in the notification, or **Stop training?** in the scene, saves the newest model and its step, and the scan is listed as **Paused · 300/600** with a **Continue training** button. A scan whose process ended while it trained (a crash, or Android ending it in the background) comes back paused at the model saved last. Some phones stop the work anyway, with the same code for every phone: on the HUAWEI P60 (HarmonyOS 4.2) the power manager freezes the process about 3 s after Walk In leaves the screen, foreground service, wake lock and battery optimization exemption notwithstanding, unless the user allows background activity for CameraMate under App launch. Training then waits at its step and carries on when Walk In is opened again (from the notification or the camera).
- **Continue training** starts again from the saved model at its step and trains up to the scan's total; the step count, the training time and the replay snapshots carry on. **Stop** keeps the model trained so far (saved as it stops), listed as **Stopped · 300/600**, which can continue the same way.
- **Train more** on a finished scan adds +600, +1,000, +2,000 or a custom number of steps and continues from its model and step to the new total (600 + 1,000 trains steps 601 to 1,600). The finished model stays in `previous/` and is the one shown and opened until the new steps are done; stopping keeps the model trained further, and pausing keeps both until training continues. **Train again** trains a new model from the dataset's points at the chosen quality, ignoring any saved model, and the finished model comes back if it stops.

## Recording a scan

**Record** in the New scan sheet opens CameraMate's camera screen in scan mode (`MainActivity` with the action `edu.wisc.cameramate.action.RECORD_SCAN`, started for a result from the Walk In process). It is the same camera and the same recorder (`VideoRecorder`, CameraX `camera-video`) as the camera's Video mode, with the format fixed for COLMAP: the back main camera (never the ultrawide or the front camera), 1080p, 30 fps, SDR (no HDR or Dolby Vision), video stabilisation off, no sound, no film look and zoom 1×. The screen asks the user to walk through the space rather than turn on the spot, shows **Turning too fast. Slow down.** while the gyroscope reads more than 60° a second across the view (`TurnRateCheck`, which explains the limit), and stops at 2 minutes, as Walk In keeps at most 300 frames. A recording shorter than 3 seconds is not returned. The hint also says the video is only used for the scan and is not saved to the Gallery. Before recording, Cancel and Back leave at once; while recording, they ask **Discard this recording?** first. Discard deletes the recording and Walk In reopens the New scan sheet with the same quality, importing nothing. Scan mode's header (**Scan for Walk In**), hint and discard prompt are drawn in Walk In's own style (`WalkInStyle`: its colours, its font, Ubuntu Light, and its pills), so they read as part of Walk In rather than the camera; the camera's Video mode has none of them and keeps the Photo mode toolbar.

The video goes to the app's private `files/walkin-recordings/scan-<time>.mp4`, never the gallery, and the camera returns its path. Walk In imports it with the quality chosen in the sheet, exactly as a chosen file. After a successful import the recording and its JSON are deleted; `adb shell setprop debug.walkin.keep_recording 1` keeps them. A recording whose import failed stays until the next **Record**.

Beside the video, `scan-<time>.json` holds the camera's focal length in pixels for the recorded size, and the facts it came from: `focalPx` (from Camera2's `LENS_INTRINSIC_CALIBRATION` when the camera reports it, otherwise from `LENS_INFO_AVAILABLE_FOCAL_LENGTHS`, `SENSOR_INFO_PHYSICAL_SIZE`, `SENSOR_INFO_PIXEL_ARRAY_SIZE` and the active array, for the centred crop the video is cut from), `focalPxAt960` (the same at Walk In's 960-pixel frames), the lens distortion when reported, and the duration. The `CameraMate` log line `Scan scan-<time>.mp4: 1920 x 1080, focal … px (… px at 960, …)` gives the same.

Walk In does not use this focal length yet. COLMAP estimates the focal length of its single SIMPLE_RADIAL camera from the frames, and about one run of the room video (IMG_8726) in five settles on a wrong one, about 920-1460 px instead of about 806 px at 960 × 540. To use the recorded one: `VideoDataset.build` would read `focalPxAt960` from the JSON beside the recording (the frames are saved at 960 pixels on the long side, so the value holds for portrait and landscape frames), pass it through `reconstruct` in `colmap/jni.cc` into the settings of `colmap/reconstruct.h`, and `colmap/reconstruct.cc` would set it where the frames are read (about line 405): `reader.camera_params = "f,cx,cy,0"` with the frame centre, which also marks the camera as having a prior focal length. Mapping then starts from it, and whether bundle adjustment should still refine it (`ba_refine_focal_length`) is to be measured on the phone with the room video.

The recorded value describes CameraMate's own recordings only, not videos from other camera apps. On the HUAWEI P60 (2026-12-07) scan mode gives 625 px at 960 (calibration fx 2605.5 on the 4000-pixel active array, matching the 6.35 mm lens over the 9.75 mm sensor), about 75° across the long side. The 806 px COLMAP finds for IMG_8726, recorded with the phone's own camera app, is about 62°: that app crops its video, probably for stabilisation. On a 22-second scan-mode recording of a desk COLMAP settled on 695 px, so the prior has to be checked against COLMAP on a real walk through a room before Walk In uses it. The P60 also reports an 8000-pixel array around a 4000-pixel active array of binned pixels; `VideoFocal.fromLens` counts the binned pixels in that case.

## Scene

- **Walk** mode: drag the scene to look. The stick moves, and the up and down buttons rise and sink. Hold the stick for a moment to drag it to another place on the screen. Double-tap it to put it back. Pinch to zoom.
- **Orbit** mode: drag to orbit the model and pinch to zoom. The first time Orbit opens a scan it turns to the point the video's camera kept aiming at (`pivot.txt`) and steps back to 1.6 times its distance from it, so the whole object shows; switching back to Orbit returns to that distance, or keeps a camera that is farther.
- The reset button returns to the position, view and field of view at which the scan opened, and to the default splat size.
- The gear opens the view settings: field of view and splat size. Each slider has its own reset button.
- While the view moves and frames come slower than 24 a second, the scene renders at down to half size and scales up; it renders sharp again 180 ms after the view stops, and at the first frame after that for any reason (a tap, a training refresh), whichever comes first. Orbit's inertia after a flick and the spring back from the zoom limits draw every frame until they stop, and stop once they move the view by less than a fortieth of a pixel: before T-40 they never quite stopped, so the view stayed at half size after a flick. While a scan trains or loads, the view refreshes at most twice a second, so the GPU stays on the work.
- **Replay training** shows the snapshots kept during training. Drag the slider or press play to watch the model go from blurry to sharp.

## Storage

Each scan is one folder under the app's private `files/walkin/jobs/<id>/`:

| File | Content |
| --- | --- |
| `job.txt` | Name, status (`training`, `paused`, `stopped`, `done`, `failed`) and progress as `key=value` lines, rewritten atomically; `saved` and `saved_seconds` give the step and training time of `model.ply`, `extends=1` marks a Train more in progress |
| `dataset.zip` | The frames and camera poses found in the video, kept so the scan can be trained again |
| `model.ply` | The newest model, saved every 50 steps, at every snapshot, when training stops or pauses, and at the last step |
| `snapshots/step_NNNNN.ply` | The model at about ten steps of each training, denser early, for the replay |
| `previous/` | While a finished scan trains again or more: its `job.txt` and `model.ply` (and its `snapshots/` when training from the start) |
| `view.txt` | The starting camera in model coordinates |
| `up.txt`, `pivot.txt` | The model's up direction and the point Orbit turns around, in model coordinates |

An import writes `job.txt` only when its dataset or model is in place. When Walk In opens, it removes every folder without `job.txt`: what is left of an import whose process ended (the copied video, the frames and COLMAP's workspace). Scans are never removed this way.

## Continuing a training

Brush starts a training from the model in `load_config.init_ply` (a path on disk, used instead of the dataset's points) at step `process_config.start_iter`. The patch also makes `SplatTrainer::resume_at` move its two learning-rate schedules (means and scales, which decay exponentially over the total) on to that step, so they continue rather than start over. What is not kept:

- Adam's moments. Without them, its first steps move every value by about its whole learning rate, so after continuing the learning rates ramp up from 1/25 over 25 steps (`RESUME_WARMUP`).
- The refine statistics. Brush refines (prunes and grows splats) every 200 steps from the gradients gathered since the last refine; a refine due within the first 25 steps after continuing waits for the next one.
- The image order: the dataset is shuffled again from the start.

A continued training sends its starting model to the viewer without an up axis: otherwise Brush's dataset panel would turn the model to an estimated up, overriding the scan's `up.txt`, and the first photo's view would look at empty space (the scene went black on the phone until this was fixed). The SH degree is 0 in Walk In, so there is nothing to restore there. Splat growth stops at three quarters of the total, so Train more grows splats again up to the larger total's limit. Brush logs the mean training loss every 50 steps (`Training loss … over steps …`) to compare the steps before and after continuing.

## Build on Windows

Use the Android SDK with NDK 27.0.12077973 and CMake 3.22.1, Git, and a Rust toolchain with the aarch64-linux-android and x86_64-linux-android targets.

```powershell
.\walk-in\build-native.ps1 -SdkRoot $env:ANDROID_HOME
.\walk-in\build-colmap.ps1 -SdkRoot $env:ANDROID_HOME
.\gradlew.bat assembleDebug
```

Run these commands from the code directory. The native build pins Brush and its dependencies, applies the patches in this folder, and produces local libraries for ARM64 phones and x86_64 emulators. A checkout that holds an older version of a patch is returned to its pinned revision before the new patch is applied. To build one ABI, pass `-Abi arm64-v8a` or `-Abi x86_64`. The workspace and libraries are Git-ignored. CameraMate can build without those outputs and shows a message when its installed build lacks the current device's library. On-device modeling requires Android 12 or later and Vulkan.

`build-colmap.ps1` downloads pinned, checksummed releases of CMake, Eigen, glog, Ceres, OpenBLAS, SQLite, Boost (headers only) and stb, and COLMAP 4.2.1 with `colmap-android.patch`. It also puts COLMAP's 32K-word vocabulary tree (9.5 MB) into the app's assets; a build without it runs without loop detection. The patch builds COLMAP without OpenImageIO, CHOLMOD, Metis and OpenGL. `colmap/bitmap_stb.cc` reads and writes frames with stb, and sparse Cholesky uses Eigen. COLMAP fetches PoseLib and faiss itself. Everything is built under `code/.walk-in/colmap-android/` into `libwalkin_colmap.so` for `app/src/main/jniLibs/<abi>/`, and into `walkin_colmap_test`, a command-line runner for measuring a device through adb.

COLMAP and faiss run in parallel with OpenMP from the NDK's shared `libomp.so`, which the script copies beside `libwalkin_colmap.so` and `VideoDataset` loads first. The static `libomp.a` shuts the OpenMP runtime down when the last thread that used it exits; loop detection runs OpenMP on short-lived pool threads, and the second scan of a Walk In session aborted in `___kmp_free`.

The test runner needs `libomp.so` beside it. `--repeat N` runs the reconstruction N times in one process, each on its own thread, as the app does for the scans of a session; `--keyframe-step N` sets the two-pass mapping (0 maps in one pass); `--reuse-database` keeps `database.db` from an earlier run of the same frames and times the mapping alone. `test_main.cc` lists every option.

```powershell
adb push .walk-in\colmap-android\build\arm64-v8a\walkin\walkin_colmap_test /data/local/tmp/walkin/
adb push app\src\main\jniLibs\arm64-v8a\libomp.so /data/local/tmp/walkin/
adb shell "cd /data/local/tmp/walkin && LD_LIBRARY_PATH=. ./walkin_colmap_test frames workspace --vocab vocab.bin"
```

`compare_sparse.py <reference sparse/0> <candidate sparse/0>` (Python with NumPy) checks that a setting places the frames alike: it pairs the frames by name, aligns the camera centres with a similarity transform and prints the rotation and position errors.

## Measuring the import on a phone

The `WalkInColmap` log line and `walkin_colmap_test` split the time: matching into indexing the frames for loop detection, the sequential pairs, the loop detection pairs, and the thread time the matcher and verifier workers spent (they run at the same time, so only these sums split matching from verification); each mapping pass into loading the matches, the initial pair, choosing and registering frames, triangulation, local bundle adjustment (how many), global bundle adjustment (how many, and the last one), and reading colours. They also list the pairs by frame distance as `distance:verified/matched/median inliers`, with the pairs at other distances (loop detection) as `loop:`, and the Ceres solvers the bundle adjustments used. Note that with `quadratic_overlap` COLMAP 4.2.1 pairs each frame with the frames 1, 2, 4, …, 128 after it, not with the 8 that follow as well.

What the build uses, read from `build-colmap.ps1` and COLMAP: Ceres is built without SuiteSparse, LAPACK and CUDA, with Eigen's sparse algebra. A bundle adjustment of up to 50 frames uses `DENSE_SCHUR` (Eigen's dense Cholesky), a larger one `SPARSE_SCHUR` with `EIGEN_SPARSE` (no METIS ordering). Ceres runs on several threads only for problems of at least 50,000 residuals, so the local adjustments run on one thread whatever `mapper_threads` is. OpenBLAS is built single-threaded, and COLMAP sets faiss's OpenMP threads itself (one per matcher worker and per retrieval query, all of them for indexing the vocabulary tree), so nothing is oversubscribed by default; on a big.LITTLE phone, every core still gets an equal share of each batch.

Settings for comparing (`test_main.cc` lists the flags; `--ba-dense-max 400` is the default since the HUAWEI P60 runs of 2026-12-07, and `-1` gives COLMAP's 50; the rest are off by default): `--match-threads N` and `--mapper-threads N` (fewer than the cores keeps work on the big cores), `--match-batch N` (hands the matcher the pairs of N frames at once; COLMAP waits for each call's slowest pair), `--match-cache N` (frames whose features and descriptor index stay in memory; COLMAP's 100 is fewer than the 129 frames the quadratic pairs span), `--ba-dense-max N` (dense Schur up to N frames), `--rest-local-ba-images N`, `--rest-local-ba-iterations N` and `--rest-local-ba-refinements N` (lighter local adjustment in the second mapping pass; COLMAP's are 6, 25 and 2), `--reuse-features` (match again from an earlier run's features, to time matching alone) and `--reuse-database` (map again from its matches). The app runs with the defaults; a setting that wins on the phone becomes a default in `reconstruct.h`.

The video is read with Android's MediaCodec directly (`MediaCodecFrames`), with FFmpeg as the fallback; `adb shell setprop debug.walkin.decoder <value>` picks another way. `mediacodec` is the default since the P60 runs of 2026-12-07 (30.0 s for the backpack video, against 39.8 s for `ffmpeg`), `ffmpeg` reads through MediaCodec, then in software, and `software` in software only. `adb shell setprop debug.walkin.keep_frames 1` keeps each import's frames under the app's external files (`walkin-frames/<time>-<decoder>/`).

### Test plan (iQOO Z1, backpack video IMG_8767)

Keep the phone on USB, cool and idle; note `adb shell dumpsys battery` (temperature) and `adb shell dumpsys thermalservice` (status) before each run, alternate settings with the baseline, and run each at least twice. Find the big cores with `adb shell cat /sys/devices/system/cpu/cpu*/cpufreq/cpuinfo_max_freq`.

1. Build both libraries for arm64-v8a, `.\gradlew.bat installDebug`, and push the runner as above with `libomp.so` and the vocabulary tree (`adb push app\src\main\assets\walkin\vocab_tree_flickr100K_words32K.bin /data/local/tmp/walkin/vocab.bin`).
2. In the app, with `debug.walkin.decoder software` and `debug.walkin.keep_frames 1`, import the backpack video at Quick. `adb logcat -d -s WalkIn WalkInColmap` gives the reading time and the split timings of the baseline. Copy the kept frames for the runner: `adb shell cp -r /sdcard/Android/data/edu.wisc.cameramate/files/walkin-frames/<folder> /data/local/tmp/walkin/backpack`.
3. Import again with `debug.walkin.decoder mediacodec`. The log names the decoder (`Decoder: MediaCodec c2.mtk.hevc.decoder 3840x2160, image format …`) or why it fell back to FFmpeg. Compare the reading time with step 2 (131.9 s in software before). Pull both frame folders (`adb pull /sdcard/Android/data/edu.wisc.cameramate/files/walkin-frames`) and check that both have 300 frames and that they match: `ffmpeg -i <software>\frame_%05d.jpg -i <mediacodec>\frame_%05d.jpg -lavfi "[0][1]psnr=stats_file=psnr.txt" -f null -` (the S24 Ultra's MediaCodec frames were at least 41.2 dB, median 42.1). Then place both sets with the runner and compare the models with `compare_sparse.py`.
4. Baseline with the runner, twice: `LD_LIBRARY_PATH=. ./walkin_colmap_test backpack ws-a --vocab vocab.bin`, then `ws-b`; keep each `sparse/0` (`cp -r ws-a/sparse/0 ref-a`). Their difference is the run-to-run spread (Eric measured 0.005° median and 0.012° largest rotation difference on the S24 Ultra).
5. Matching alone, on a copy of the baseline workspace (`cp -r ws-a ws-m`, as `--reuse-features` clears its matches): defaults, then `--match-batch 8`, `--match-batch 32`, `--match-threads 4` (the big cores), `--match-cache 300`, and the best of them together. Matching time should drop with the same pair counts and verified pairs as the baseline. The pair counts also show which distances are useless; if the farthest give few verified pairs, try `--overlap 7` or `6` with a full run and check the model.
6. Mapping alone, from the baseline's matches (`--reuse-database` on `ws-a`, copying `sparse/0` after each run): defaults, `--mapper-threads 4`, `--ba-dense-max 400`, and `--rest-local-ba-images 4`, `--rest-local-ba-iterations 10`, `--rest-local-ba-refinements 1`, each alone. The split timings show which part each changes.
7. Keep a setting only if all 300 frames are placed, the reprojection error stays at 0.49 px, and `compare_sparse.py` puts the cameras within the spread of step 4 (and the two-pass mapping's 0.0073° median and 0.0241° largest rotation, 0.012% position). Then import once in the app with the winners as defaults and record the times in docs/TESTING.md.

## Test videos

`test-videos/` holds the two videos used in docs/TESTING.md, stored with Git LFS: `IMG_8767.MOV` (4K, 67 s, walking once around a backpack on a carpet) and `IMG_8726.MOV` (1080p, 142 s, walking through rooms). A clone skips them; fetch them with:

```powershell
git lfs pull --include="code/walk-in/test-videos/*" --exclude=""
```

Copy them to the phone or emulator with `adb push <file> /sdcard/Movies/`, then pick them in New scan.

## Android Emulator

Start the emulator with the host GPU (`emulator -avd <name> -gpu host`, the default in Android Studio on a machine with a GPU). Training then runs at full settings, a few minutes for 2,500 steps.

With `-gpu swiftshader`, Vulkan runs on the CPU and has no subgroup operations. The patches handle the missing subgroups. When Walk In finds a CPU adapter, it also:

- trains on the L1 loss alone, because the SSIM convolution fails there,
- loads images at 160 pixels at most, keeps at most 20,000 splats and stops after 40 steps (a step takes about 20 seconds),
- renders the scene at 40% of the screen size and scales it up.

Training quality and speed must be checked on a phone.
