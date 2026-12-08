/* Generated with the assistance of Anthropic Claude */
package com.splats.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.MediaMetadataRetriever;

import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.opencv.android.OpenCVLoader;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfInt;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Turns a video into a COLMAP dataset that Brush trains on, entirely on the phone.
 *
 * <p>The video is decoded in order and about five frames a second are kept, fewer for long videos so at most
 * [MAX_FRAMES] are. COLMAP then places the frames, in {@code libwalkin_colmap.so} (see code/walk-in/colmap): SIFT
 * features, sequential matching with the neighbouring frames, loop detection with a vocabulary tree so a walk that
 * comes back to its start closes, and incremental mapping with bundle adjustment, for one camera whose focal length
 * and radial distortion it estimates. The frames are undistorted to a pinhole camera.
 *
 * <p>The result is {@code dataset.zip} in the output folder, holding {@code images/} and {@code sparse/0/} with
 * cameras, images and points as COLMAP text files. While it works, {@code progress.txt} holds a label and a fraction
 * on two lines.
 */
final class VideoDataset {
    static final double TRACK_FPS = 5.0;
    /** Frames handed to COLMAP at most; a longer video is sampled more sparsely. */
    static final int MAX_FRAMES = 300;
    /** Long side of the frames, in pixels. */
    private static final int SAVE_SIDE = 960;
    /** COLMAP needs this many placed frames for a dataset worth training. */
    static final int MIN_PLACED = 8;
    /** COLMAP's vocabulary tree for loop detection, in the assets when build-colmap.ps1 put it there. */
    static final String VOCAB_TREE_ASSET = "walkin/vocab_tree_flickr100K_words32K.bin";
    /** Share of the progress bar for decoding; COLMAP reports the rest up to [PLACED_END]. */
    private static final float DECODED_END = 0.15f;
    private static final float PLACED_END = 0.95f;
    static final String LOST_MESSAGE = "Could not follow the camera through this video. Film slowly, moving "
            + "around the room rather than turning on the spot.";
    /**
     * How the video is read, for comparing on a phone: {@code adb shell setprop debug.walkin.decoder <value>} with
     * {@code mediacodec} (Android's MediaCodec directly, see MediaCodecFrames, then FFmpeg if that fails; the
     * default), {@code ffmpeg} (FFmpeg through MediaCodec, then in software) or {@code software} (FFmpeg in software
     * only). Read at each import. On the HUAWEI P60 MediaCodec read the backpack video in 30.0 s, FFmpeg through
     * MediaCodec in 39.8 s and FFmpeg in software in 91.7 s, with the same camera poses.
     */
    static final String DECODER_PROPERTY = "debug.walkin.decoder";
    /**
     * Set to 1 to keep a copy of the frames of each import in the app's external files, under
     * {@code walkin-frames/<time>-<decoder>/}, for comparing decoders.
     */
    static final String KEEP_FRAMES_PROPERTY = "debug.walkin.keep_frames";

    /** The ways of reading a video; see [DECODER_PROPERTY]. */
    enum Decoder {
        MEDIACODEC, FFMPEG, SOFTWARE;

        /** The decoder a property value names; anything else is the default, MEDIACODEC. */
        static Decoder parse(String value) {
            if (value == null) return MEDIACODEC;
            switch (value.trim().toLowerCase(Locale.US)) {
                case "ffmpeg": return FFMPEG;
                case "software": return SOFTWARE;
                default: return MEDIACODEC;
            }
        }
    }

    static {
        // JavaCPP refuses native allocations once the process's resident memory passes four times the Java
        // heap. The Walk In process also holds Brush's GPU buffers, so after one scan trains that limit is
        // passed and FFmpeg could not open the next video. FFmpeg's buffers are bounded by the frames it decodes.
        System.setProperty("org.bytedeco.javacpp.maxPhysicalBytes", "0");
    }

    private VideoDataset() {}

    /** [context] gives the vocabulary tree; without it, or without the asset, loops are not detected. */
    static void build(Context context, String videoPath, File outDir) throws IOException {
        if (!OpenCVLoader.initLocal()) throw new IOException("OpenCV failed to load");
        Colmap.load();
        String vocabTree = vocabTree(context);
        File frames = new File(outDir, "frames");
        File workspace = new File(outDir, "colmap");
        deleteTree(frames);
        deleteTree(workspace);
        if (!frames.mkdirs()) throw new IOException("Cannot create " + frames);
        Progress progress = new Progress(new File(outDir, "progress.txt"));
        try {
            long decodeStart = System.nanoTime();
            Decoder decoder = Decoder.parse(systemProperty(DECODER_PROPERTY));
            int count = decode(videoPath, frames, progress, decoder);
            android.util.Log.i("WalkIn", String.format(Locale.US, "Decoded %d frames in %.1f s (%s)", count,
                    (System.nanoTime() - decodeStart) / 1e9, decoder));
            if ("1".equals(systemProperty(KEEP_FRAMES_PROPERTY))) keepFrames(context, frames, decoder);
            if (count < MIN_PLACED) throw new IOException(LOST_MESSAGE);
            int[] placed;
            try {
                placed = reconstruct(frames.getPath(), workspace.getPath(), progress.file.getPath(), DECODED_END,
                        PLACED_END, vocabTree);
            } catch (IOException error) {
                android.util.Log.w("WalkIn", "COLMAP could not place the frames", error);
                throw new IOException(LOST_MESSAGE, error);
            }
            if (placed[1] < MIN_PLACED) throw new IOException(LOST_MESSAGE);
            progress.set("Packing the dataset", PLACED_END);
            writeDataset(workspace, new File(outDir, "dataset.zip"));
        } finally {
            deleteTree(frames);
            deleteTree(workspace);
            progress.clear();
        }
    }

    /**
     * Places the frames in [frames] with COLMAP and writes {@code images/} and {@code sparse/0/} into [workspace],
     * reporting progress from [progressFrom] to [progressTo] in [progressFile]. A [vocabTree] file enables loop
     * detection; null leaves it off. Returns the number of frames, frames placed and points.
     */
    private static native int[] reconstruct(String frames, String workspace, String progressFile, float progressFrom,
            float progressTo, String vocabTree) throws IOException;

    /**
     * Copies the vocabulary tree from the assets to a file once, as COLMAP reads it from a path. Returns its path,
     * or null when this build has no vocabulary tree.
     */
    private static String vocabTree(Context context) {
        if (context == null) return null;
        File file = new File(context.getNoBackupFilesDir(), VOCAB_TREE_ASSET);
        if (file.isFile()) return file.getPath();
        try (InputStream in = context.getAssets().open(VOCAB_TREE_ASSET)) {
            copyAtomically(in, file);
            return file.getPath();
        } catch (IOException error) {
            android.util.Log.w("WalkIn", "Walk In runs without loop detection: no vocabulary tree", error);
            return null;
        }
    }

    /** Writes [in] to [file] through a {@code .part} file, so a cut-off copy is never taken for the whole. */
    static void copyAtomically(InputStream in, File file) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        File part = new File(file.getPath() + ".part");
        try (OutputStream out = new FileOutputStream(part)) {
            copy(in, out);
        }
        if (!part.renameTo(file)) throw new IOException("Cannot write " + file);
    }

    /** An Android system property, or "" when it is unset or cannot be read. */
    @SuppressLint("PrivateApi") // android.os.SystemProperties: the one way to read a debug.* property set with adb.
    static String systemProperty(String key) {
        try {
            Method get = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            Object value = get.invoke(null, key, "");
            return value != null ? value.toString() : "";
        } catch (ReflectiveOperationException | RuntimeException error) {
            return "";
        }
    }

    /** Copies the frames to the app's external files, for comparing decoders (see [KEEP_FRAMES_PROPERTY]). */
    private static void keepFrames(Context context, File frames, Decoder decoder) {
        File root = context != null ? context.getExternalFilesDir(null) : null;
        File[] files = frames.listFiles(File::isFile);
        if (root == null || files == null) return;
        File copy = new File(root, String.format(Locale.US, "walkin-frames/%tY%<tm%<td-%<tH%<tM%<tS-%s",
                System.currentTimeMillis(), decoder.name().toLowerCase(Locale.US)));
        try {
            for (File file : files) {
                try (InputStream in = new FileInputStream(file)) {
                    copyAtomically(in, new File(copy, file.getName()));
                }
            }
            android.util.Log.i("WalkIn", "Kept " + files.length + " frames in " + copy);
        } catch (IOException error) {
            android.util.Log.w("WalkIn", "Could not keep the frames", error);
        }
    }

    /** Loads the COLMAP library once, with a clear message when this build lacks it. */
    private static final class Colmap {
        private static boolean loaded;

        static synchronized void load() throws IOException {
            if (loaded) return;
            try {
                // libwalkin_colmap.so links the NDK's shared OpenMP runtime, which ships beside it; load it first.
                System.loadLibrary("omp");
                System.loadLibrary("walkin_colmap");
            } catch (UnsatisfiedLinkError error) {
                throw new IOException("This build of CameraMate lacks Walk In's COLMAP library. Build it with "
                        + "walk-in/build-colmap.ps1.", error);
            }
            loaded = true;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Decoding

    /** Microseconds between kept frames: [TRACK_FPS] a second, or fewer so a long video keeps [MAX_FRAMES]. */
    static long frameStepUs(long durationUs) {
        long step = (long) (1_000_000 / TRACK_FPS);
        if (durationUs > 0) step = Math.max(step, (durationUs + MAX_FRAMES - 1) / MAX_FRAMES);
        return step;
    }

    /**
     * The size frames are converted to before they are rotated and saved: [SAVE_SIDE] on the long side at most, each
     * side rounded to an even number of pixels.
     */
    static int[] savedSize(int width, int height) {
        double scale = Math.min(1.0, SAVE_SIDE / (double) Math.max(width, height));
        return new int[] {(int) Math.round(width * scale) & ~1, (int) Math.round(height * scale) & ~1};
    }

    /**
     * Decodes [path] and saves about one frame every [frameStepUs] into [frames], named in order, the way [choice]
     * says. FFmpeg reads camera videos the same way on every device, including 10-bit HDR and Dolby Vision HEVC from
     * an iPhone, which many Android decoders and the emulator's refuse, so it stays the fallback. Returns the number
     * of frames saved.
     */
    private static int decode(String path, File frames, Progress progress, Decoder choice) throws IOException {
        if (choice == Decoder.MEDIACODEC) {
            try {
                int count = decodeWithMediaCodec(path, frames, progress);
                if (count > 0) return count;
                android.util.Log.w("WalkIn", "MediaCodec gave no frames; decoding with FFmpeg");
            } catch (IOException | RuntimeException error) {
                android.util.Log.w("WalkIn", "MediaCodec failed; decoding with FFmpeg", error);
            }
            File[] saved = frames.listFiles();
            if (saved != null) for (File file : saved) deleteTree(file);
        }
        String decoder = choice == Decoder.SOFTWARE ? null : hardwareDecoder(path);
        if (decoder != null) {
            try {
                int count = decodeWithFfmpeg(path, frames, progress, decoder);
                if (count > 0) return count;
                android.util.Log.w("WalkIn", decoder + " gave no frames; decoding in software");
            } catch (IOException | RuntimeException error) {
                android.util.Log.w("WalkIn", decoder + " failed; decoding in software", error);
            }
            File[] saved = frames.listFiles();
            if (saved != null) for (File file : saved) deleteTree(file);
        }
        return decodeWithFfmpeg(path, frames, progress, null);
    }

    /**
     * Decodes [path] with Android's MediaCodec directly (MediaCodecFrames) and saves the frames as the FFmpeg path
     * does: the same frames kept, the same size, rotation and names.
     */
    private static int decodeWithMediaCodec(String path, File frames, Progress progress) throws IOException {
        int rotation = rotation(path);
        int[] count = {0};
        String decoder = MediaCodecFrames.decode(path, new MediaCodecFrames.Frames() {
            private FrameSampler sampler;
            private long durationUs;

            @Override
            public void begin(long durationUs) {
                this.durationUs = durationUs;
                sampler = new FrameSampler(frameStepUs(durationUs));
            }

            @Override
            public boolean keep(long timestampUs) {
                return sampler.keep(timestampUs);
            }

            @Override
            public boolean accept(Mat bgr, long timestampUs) {
                rotate(bgr, rotation);
                save(bgr, new File(frames, frameName(count[0]++)));
                if (durationUs > 0) {
                    double done = Math.min(1.0, timestampUs / (double) durationUs);
                    progress.set(String.format(Locale.US, "Reading the video · %d frames", count[0]),
                            DECODED_END * done);
                }
                return count[0] < MAX_FRAMES;
            }
        });
        android.util.Log.i("WalkIn", "Decoder: MediaCodec " + decoder);
        return count[0];
    }

    /**
     * FFmpeg's decoder through the phone's MediaCodec for the video's codec, or null when there is none. FFmpeg then
     * hands the decoded picture to the same conversion as its own decoder.
     */
    private static String hardwareDecoder(String path) {
        android.media.MediaExtractor extractor = new android.media.MediaExtractor();
        try {
            extractor.setDataSource(path);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME);
                if ("video/hevc".equals(mime)) return "hevc_mediacodec";
                if ("video/avc".equals(mime)) return "h264_mediacodec";
            }
        } catch (IOException | RuntimeException ignored) {
            // FFmpeg's own decoder reads it, or reports why not.
        } finally {
            extractor.release();
        }
        return null;
    }

    /** The video track's width and height as the file records them, before rotation, or null if unknown. */
    private static int[] trackSize(String path) {
        android.media.MediaExtractor extractor = new android.media.MediaExtractor();
        try {
            extractor.setDataSource(path);
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                android.media.MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(android.media.MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    return new int[] {
                        format.getInteger(android.media.MediaFormat.KEY_WIDTH),
                        format.getInteger(android.media.MediaFormat.KEY_HEIGHT)
                    };
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // The size cannot be checked; trust the decoder.
        } finally {
            extractor.release();
        }
        return null;
    }

    private static boolean javaVmGiven;

    /** Decodes [path] with FFmpeg, through [decoder] or in software when it is null, and saves the frames. */
    private static int decodeWithFfmpeg(String path, File frames, Progress progress, String decoder)
            throws IOException {
        int rotation = rotation(path);
        FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(path);
        int count = 0;
        try {
            if (decoder != null) {
                synchronized (VideoDataset.class) {
                    if (!javaVmGiven) {
                        org.bytedeco.ffmpeg.global.avcodec.av_jni_set_java_vm(org.bytedeco.javacpp.Loader.getJavaVM(),
                                null);
                        javaVmGiven = true;
                    }
                }
                grabber.setVideoCodecName(decoder);
            }
            grabber.setPixelFormat(avutil.AV_PIX_FMT_BGR24);
            grabber.setVideoOption("threads", "0");
            grabber.start();
            int sourceWidth = grabber.getImageWidth();
            int sourceHeight = grabber.getImageHeight();
            if (sourceWidth <= 0 || sourceHeight <= 0) throw new IOException("The file has no video track");
            if (decoder != null) {
                // The MediaTek decoder of the iQOO Z1 reports a 1920 × 1080 HEVC video as 319 × 239, and its frames
                // come out that small; decoding in software then gives the full frames.
                int[] track = trackSize(path);
                if (track != null && (track[0] != sourceWidth || track[1] != sourceHeight)) {
                    throw new IOException(decoder + " reports " + sourceWidth + "x" + sourceHeight + " for a "
                            + track[0] + "x" + track[1] + " video");
                }
            }
            // Frames are saved at SAVE_SIDE at most; scaling while converting saves work.
            int[] size = savedSize(sourceWidth, sourceHeight);
            grabber.setImageWidth(size[0]);
            grabber.setImageHeight(size[1]);
            long durationUs = grabber.getLengthInTime();
            FrameSampler sampler = new FrameSampler(frameStepUs(durationUs));
            Method convert = IMAGE_CONVERSION;
            byte[] row = null;
            Frame frame;
            // Every frame is decoded, but only the kept ones (about one in six of a 30 fps video) are converted and
            // scaled; grabImage() would convert each one.
            while ((frame = grabber.grabFrame(false, true, convert == null, false, false)) != null) {
                if (frame.image == null || !sampler.keep(frame.timestamp)) continue;
                if (count >= MAX_FRAMES) break;
                if (convert != null) {
                    try {
                        convert.invoke(grabber);
                    } catch (ReflectiveOperationException error) {
                        throw new IOException("Cannot convert the video frame", error);
                    }
                }
                int width = frame.imageWidth;
                int height = frame.imageHeight;
                ByteBuffer buffer = (ByteBuffer) frame.image[0];
                if (row == null || row.length != width * 3) row = new byte[width * 3];
                Mat bgr = new Mat(height, width, CvType.CV_8UC3);
                for (int y = 0; y < height; y++) {
                    buffer.position(y * frame.imageStride);
                    buffer.get(row);
                    bgr.put(y, 0, row);
                }
                rotate(bgr, rotation);
                save(bgr, new File(frames, frameName(count++)));
                bgr.release();
                if (durationUs > 0) {
                    double done = Math.min(1.0, frame.timestamp / (double) durationUs);
                    progress.set(String.format(Locale.US, "Reading the video · %d frames", count),
                            DECODED_END * done);
                }
            }
            grabber.stop();
            android.util.Log.i("WalkIn", "Decoder: " + (decoder != null ? decoder : "FFmpeg (software)") + ", "
                    + grabber.getVideoCodecName() + " " + sourceWidth + "x" + sourceHeight);
        } finally {
            grabber.release();
        }
        return count;
    }

    /**
     * JavaCV's own conversion of a decoded picture into the grabber's pixel format and size, which grabImage() runs
     * for every frame. Running it only for the frames kept saves the same images. Null if this JavaCV version has no
     * such method, and then every frame is converted as before.
     */
    private static final Method IMAGE_CONVERSION = imageConversion();

    private static Method imageConversion() {
        try {
            Method method = FFmpegFrameGrabber.class.getDeclaredMethod("processImage");
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException error) {
            android.util.Log.w("WalkIn", "Converting every video frame: JavaCV's processImage is unavailable", error);
            return null;
        }
    }

    /**
     * Picks the frames to keep from their timestamps, in decoding order: the first, then the first frame in each later
     * slot of [stepUs], counted from the first frame. A frame up to 10% of a step early still fills its slot. The
     * slots are counted from the start rather than from the last kept frame, so frames do not drift closer than the
     * step and [MAX_FRAMES] of them reach the end of a long video.
     */
    static final class FrameSampler {
        private final long stepUs;
        private final long earlyUs;
        private boolean started;
        private long nextUs;

        FrameSampler(long stepUs) {
            this.stepUs = stepUs;
            this.earlyUs = stepUs / 10;
        }

        boolean keep(long timestampUs) {
            if (!started) {
                started = true;
                nextUs = timestampUs + stepUs;
                return true;
            }
            if (timestampUs < nextUs - earlyUs) return false;
            // Skip the slots a gap in the video left empty, so the frames after it are not kept in a burst.
            while (nextUs - earlyUs <= timestampUs) nextUs += stepUs;
            return true;
        }
    }

    /** Frame names sort in video order, which COLMAP's sequential matching follows. */
    static String frameName(int number) {
        return String.format(Locale.US, "frame_%05d.jpg", number);
    }

    private static int rotation(String path) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(path);
            String degrees = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            return degrees != null ? Integer.parseInt(degrees) : 0;
        } catch (RuntimeException ignored) {
            // A video the retriever cannot read may still decode; keep it unrotated.
            return 0;
        } finally {
            try {
                retriever.release();
            } catch (IOException ignored) {
                // Nothing to release.
            }
        }
    }

    private static void rotate(Mat image, int degrees) {
        int code;
        switch (((degrees % 360) + 360) % 360) {
            case 90: code = Core.ROTATE_90_CLOCKWISE; break;
            case 180: code = Core.ROTATE_180; break;
            case 270: code = Core.ROTATE_90_COUNTERCLOCKWISE; break;
            default: return;
        }
        Core.rotate(image, image, code);
    }

    /** Saves [bgr] at [SAVE_SIDE] on its long side at most. */
    private static void save(Mat bgr, File file) {
        double scale = SAVE_SIDE / (double) Math.max(bgr.cols(), bgr.rows());
        Mat saved = bgr;
        if (scale < 1.0) {
            saved = new Mat();
            Imgproc.resize(bgr, saved, new Size(Math.round(bgr.cols() * scale), Math.round(bgr.rows() * scale)), 0,
                    0, Imgproc.INTER_AREA);
        }
        Imgcodecs.imwrite(file.getPath(), saved, new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 92));
        if (saved != bgr) saved.release();
    }

    // ---------------------------------------------------------------------------------------------
    // Writing

    /** Packs [workspace]'s {@code images/} and the COLMAP text files of {@code sparse/0/} into [zip]. */
    static void writeDataset(File workspace, File zip) throws IOException {
        File[] images = new File(workspace, "images").listFiles(File::isFile);
        if (images == null || images.length == 0) throw new IOException("COLMAP wrote no frames");
        Arrays.sort(images);
        File sparse = new File(workspace, "sparse/0");
        File part = new File(zip.getPath() + ".part");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(part))) {
            for (File image : images) copyEntry(out, "images/" + image.getName(), image);
            for (String name : new String[] {"cameras.txt", "images.txt", "points3D.txt"}) {
                File file = new File(sparse, name);
                if (!file.isFile()) throw new IOException("COLMAP wrote no " + name);
                copyEntry(out, "sparse/0/" + name, file);
            }
        }
        if (!part.renameTo(zip)) throw new IOException("Cannot write " + zip);
    }

    private static void copyEntry(ZipOutputStream out, String name, File file) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        try (InputStream in = new FileInputStream(file)) {
            copy(in, out);
        }
        out.closeEntry();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
    }

    static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    /** Writes the stage and fraction for the native screen to read. COLMAP writes the same file while it runs. */
    private static final class Progress {
        final File file;
        private long lastWrite;

        Progress(File file) {
            this.file = file;
        }

        void set(String label, double fraction) {
            long now = System.currentTimeMillis();
            if (now - lastWrite < 300) return;
            lastWrite = now;
            File part = new File(file.getPath() + ".part");
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(part), StandardCharsets.UTF_8)) {
                writer.write(label + "\n" + String.format(Locale.US, "%.4f", fraction) + "\n");
            } catch (IOException ignored) {
                return;
            }
            //noinspection ResultOfMethodCallIgnored
            part.renameTo(file);
        }

        void clear() {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
