package com.splats.app;

import android.media.MediaMetadataRetriever;

import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.opencv.android.OpenCVLoader;
import org.opencv.calib3d.Calib3d;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.DMatch;
import org.opencv.core.KeyPoint;
import org.opencv.core.Mat;
import org.opencv.core.MatOfDMatch;
import org.opencv.core.MatOfDouble;
import org.opencv.core.MatOfInt;
import org.opencv.core.MatOfKeyPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.MatOfPoint3f;
import org.opencv.core.Point;
import org.opencv.core.Point3;
import org.opencv.core.Size;
import org.opencv.features2d.BFMatcher;
import org.opencv.features2d.SIFT;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Turns a video into a COLMAP dataset that Brush trains on, entirely on the phone.
 *
 * <p>The video is decoded in order and about five frames a second are kept. Each kept frame is
 * placed by sequential structure from motion: SIFT features are matched to the frames placed just
 * before it, the first pair with enough parallax fixes the scale through the essential matrix, and
 * every later frame is placed from the points already seen (PnP) and adds new points by
 * triangulation. There is no bundle adjustment, so long videos drift; the poses only have to be good
 * enough for training to converge. The focal length is assumed, since phone videos carry none.
 *
 * <p>The result is {@code dataset.zip} in the output folder, holding {@code images/} and
 * {@code sparse/0/} with cameras, images and points as COLMAP text files. While it works,
 * {@code progress.txt} holds a label and a fraction on two lines.
 */
final class VideoDataset {
    private static final double TRACK_FPS = 5.0;
    /** Long side of the images features are found in, in pixels. */
    private static final int TRACK_SIDE = 640;
    /** Long side of the images saved for training, in pixels. */
    private static final int SAVE_SIDE = 960;
    private static final int MAX_VIEWS = 300;
    /** Frames placed most recently, which a new frame is matched against. */
    private static final int WINDOW = 6;
    /** Field of view across the long side of a phone's main camera filming video. */
    private static final double LONG_SIDE_FOV_DEGREES = 66.0;
    private static final double MAX_REPROJECTION = 2.5;
    private static final double MIN_PARALLAX_DEGREES = 1.5;

    static {
        // JavaCPP refuses native allocations once the process's resident memory passes four times the Java
        // heap. The Walk In process also holds Brush's GPU buffers, so after one scan trains that limit is
        // passed and FFmpeg could not open the next video. FFmpeg's buffers are bounded by the frames it decodes.
        System.setProperty("org.bytedeco.javacpp.maxPhysicalBytes", "0");
    }

    private VideoDataset() {}

    static void build(String videoPath, File outDir) throws IOException {
        if (!OpenCVLoader.initLocal()) throw new IOException("OpenCV failed to load");
        File frames = new File(outDir, "frames");
        deleteTree(frames);
        if (!frames.mkdirs()) throw new IOException("Cannot create " + frames);
        Progress progress = new Progress(new File(outDir, "progress.txt"));
        try {
            Tracker tracker = new Tracker();
            decode(videoPath, frames, tracker, progress);
            if (tracker.registered.size() < 8) {
                throw new IOException("Could not follow the camera through this video. Film slowly, moving "
                        + "around the room rather than turning on the spot.");
            }
            progress.set("Packing the dataset", 0.92);
            writeDataset(tracker, frames, new File(outDir, "dataset.zip"));
        } finally {
            deleteTree(frames);
            progress.clear();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Decoding

    /**
     * Decodes [path] with FFmpeg and hands about [TRACK_FPS] frames a second to [tracker]. FFmpeg reads camera
     * videos the same way on every device, including 10-bit HDR and Dolby Vision HEVC from an iPhone, which many
     * Android decoders and the emulator's refuse.
     */
    private static void decode(String path, File frames, Tracker tracker, Progress progress) throws IOException {
        int rotation = rotation(path);
        FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(path);
        try {
            grabber.setPixelFormat(avutil.AV_PIX_FMT_BGR24);
            grabber.setVideoOption("threads", "0");
            grabber.start();
            int sourceWidth = grabber.getImageWidth();
            int sourceHeight = grabber.getImageHeight();
            if (sourceWidth <= 0 || sourceHeight <= 0) throw new IOException("The file has no video track");
            // Frames are saved at SAVE_SIDE at most; scaling while converting saves work.
            double scale = Math.min(1.0, SAVE_SIDE / (double) Math.max(sourceWidth, sourceHeight));
            grabber.setImageWidth((int) Math.round(sourceWidth * scale) & ~1);
            grabber.setImageHeight((int) Math.round(sourceHeight * scale) & ~1);
            long durationUs = grabber.getLengthInTime();
            long stepUs = (long) (1_000_000 / TRACK_FPS);
            long nextUs = 0;
            byte[] row = null;
            Frame frame;
            while ((frame = grabber.grabImage()) != null) {
                if (frame.timestamp < nextUs || frame.image == null) continue;
                nextUs = frame.timestamp + stepUs * 9 / 10;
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
                tracker.add(frame(bgr, tracker.frames++, frames));
                bgr.release();
                if (durationUs > 0) {
                    double done = Math.min(1.0, frame.timestamp / (double) durationUs);
                    progress.set(String.format(Locale.US, "Following the camera · %d placed", tracker.registered.size()),
                            0.9 * done);
                }
            }
            grabber.stop();
        } finally {
            grabber.release();
        }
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

    /** Saves [bgr] for training and finds its features. */
    private static View frame(Mat bgr, int number, File frames) {
        String name = String.format(Locale.US, "frame_%05d.jpg", number);
        Mat saved = scaled(bgr, SAVE_SIDE);
        Imgcodecs.imwrite(new File(frames, name).getPath(), saved, new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 92));
        Size savedSize = saved.size();
        saved.release();
        Mat color = scaled(bgr, TRACK_SIDE);
        Mat gray = new Mat();
        Imgproc.cvtColor(color, gray, Imgproc.COLOR_BGR2GRAY);
        MatOfKeyPoint keys = new MatOfKeyPoint();
        Mat descriptors = new Mat();
        Features.DETECTOR.detectAndCompute(gray, new Mat(), keys, descriptors);
        gray.release();
        return new View(number, name, keys.toArray(), descriptors, color, savedSize);
    }

    private static Mat scaled(Mat image, int longSide) {
        double scale = longSide / (double) Math.max(image.cols(), image.rows());
        Mat out = new Mat();
        if (scale >= 1.0) {
            image.copyTo(out);
        } else {
            Imgproc.resize(image, out, new Size(Math.round(image.cols() * scale), Math.round(image.rows() * scale)), 0, 0,
                    Imgproc.INTER_AREA);
        }
        return out;
    }

    /** Detectors are made once OpenCV has loaded. */
    private static final class Features {
        static final SIFT DETECTOR = SIFT.create(1500);
        static final BFMatcher MATCHER = BFMatcher.create(Core.NORM_L2, false);
    }

    // ---------------------------------------------------------------------------------------------
    // Placing frames

    private static final class View {
        final int number;
        final String name;
        final Size savedSize;
        /** Features, kept while the view can still be matched. */
        KeyPoint[] keys;
        int[] pointIds;
        Mat descriptors;
        Mat color;
        /** World-to-camera rotation (row-major) and translation, once placed. */
        double[] rotation;
        double[] translation;

        View(int number, String name, KeyPoint[] keys, Mat descriptors, Mat color, Size savedSize) {
            this.number = number;
            this.name = name;
            this.keys = keys;
            this.descriptors = descriptors;
            this.color = color;
            this.savedSize = savedSize;
            pointIds = new int[keys.length];
            Arrays.fill(pointIds, -1);
        }

        void release() {
            if (descriptors != null) descriptors.release();
            if (color != null) color.release();
            descriptors = null;
            color = null;
            keys = null;
            pointIds = null;
        }

        double[] centre() {
            double[] r = rotation;
            double[] t = translation;
            return new double[] {
                -(r[0] * t[0] + r[3] * t[1] + r[6] * t[2]),
                -(r[1] * t[0] + r[4] * t[1] + r[7] * t[2]),
                -(r[2] * t[0] + r[5] * t[1] + r[8] * t[2]),
            };
        }
    }

    private static final class Tracker {
        final List<View> registered = new ArrayList<>();
        final ArrayDeque<View> window = new ArrayDeque<>();
        final List<double[]> points = new ArrayList<>();
        final List<int[]> colors = new ArrayList<>();
        View reference;
        int frames;
        Mat camera;
        double focal;
        double cx;
        double cy;
        double trackWidth;
        double trackHeight;

        void add(View view) {
            if (camera == null) {
                trackWidth = view.color.cols();
                trackHeight = view.color.rows();
                focal = Math.max(trackWidth, trackHeight) / 2.0 / Math.tan(Math.toRadians(LONG_SIDE_FOV_DEGREES / 2.0));
                cx = trackWidth / 2.0;
                cy = trackHeight / 2.0;
                camera = new Mat(3, 3, CvType.CV_64F);
                camera.put(0, 0, focal, 0, cx, 0, focal, cy, 0, 0, 1);
            }
            if (registered.isEmpty()) {
                initialise(view);
            } else {
                track(view);
            }
        }

        private void initialise(View view) {
            if (reference == null || reference.keys.length < 50) {
                replaceReference(view);
                return;
            }
            List<int[]> pairs = match(reference, view);
            if (pairs.size() < 60) {
                if (pairs.size() < 20) replaceReference(view); else view.release();
                return;
            }
            double[] flow = new double[pairs.size()];
            MatOfPoint2f first = new MatOfPoint2f();
            MatOfPoint2f second = new MatOfPoint2f();
            Point[] a = new Point[pairs.size()];
            Point[] b = new Point[pairs.size()];
            for (int i = 0; i < pairs.size(); i++) {
                a[i] = reference.keys[pairs.get(i)[0]].pt;
                b[i] = view.keys[pairs.get(i)[1]].pt;
                flow[i] = Math.hypot(a[i].x - b[i].x, a[i].y - b[i].y);
            }
            Arrays.sort(flow);
            if (flow[flow.length / 2] < 0.04 * TRACK_SIDE) {
                view.release();
                return;
            }
            first.fromArray(a);
            second.fromArray(b);
            Mat mask = new Mat();
            Mat essential = Calib3d.findEssentialMat(first, second, camera, Calib3d.RANSAC, 0.999, 1.0, 1000, mask);
            if (essential.rows() != 3 || essential.cols() != 3) {
                view.release();
                return;
            }
            Mat r = new Mat();
            Mat t = new Mat();
            int inliers = Calib3d.recoverPose(essential, first, second, camera, r, t, mask);
            if (inliers < 50) {
                view.release();
                return;
            }
            reference.rotation = new double[] {1, 0, 0, 0, 1, 0, 0, 0, 1};
            reference.translation = new double[] {0, 0, 0};
            view.rotation = new double[9];
            r.get(0, 0, view.rotation);
            view.translation = new double[3];
            t.get(0, 0, view.translation);
            List<int[]> kept = new ArrayList<>();
            byte[] good = new byte[(int) mask.total()];
            mask.convertTo(mask, CvType.CV_8U);
            mask.get(0, 0, good);
            for (int i = 0; i < pairs.size(); i++) if (good[i] != 0) kept.add(pairs.get(i));
            if (triangulate(reference, view, kept) < 30) {
                points.clear();
                colors.clear();
                Arrays.fill(reference.pointIds, -1);
                reference.rotation = null;
                view.rotation = null;
                view.release();
                return;
            }
            register(reference);
            register(view);
            reference = null;
        }

        private void replaceReference(View view) {
            if (reference != null) reference.release();
            reference = view;
        }

        private void track(View view) {
            View base = window.peekFirst();
            for (Iterator<View> it = window.descendingIterator(); it.hasNext(); ) {
                View known = it.next();
                List<int[]> pairs = match(known, view);
                List<Point3> world = new ArrayList<>();
                List<Point> image = new ArrayList<>();
                List<int[]> used = new ArrayList<>();
                for (int[] pair : pairs) {
                    int id = known.pointIds[pair[0]];
                    if (id < 0) continue;
                    double[] x = points.get(id);
                    world.add(new Point3(x[0], x[1], x[2]));
                    image.add(view.keys[pair[1]].pt);
                    used.add(pair);
                }
                if (world.size() < 15) continue;
                MatOfPoint3f objects = new MatOfPoint3f();
                objects.fromList(world);
                MatOfPoint2f pixels = new MatOfPoint2f();
                pixels.fromList(image);
                Mat rvec = new Mat();
                Mat rotation = new Mat(3, 3, CvType.CV_64F);
                rotation.put(0, 0, known.rotation);
                Calib3d.Rodrigues(rotation, rvec);
                Mat tvec = new Mat(3, 1, CvType.CV_64F);
                tvec.put(0, 0, known.translation);
                Mat inliers = new Mat();
                boolean placed = Calib3d.solvePnPRansac(objects, pixels, camera, new MatOfDouble(), rvec, tvec, true, 300,
                        4.0f, 0.99, inliers, Calib3d.SOLVEPNP_ITERATIVE);
                if (!placed || inliers.rows() < 15) continue;
                Calib3d.Rodrigues(rvec, rotation);
                view.rotation = new double[9];
                rotation.get(0, 0, view.rotation);
                view.translation = new double[3];
                tvec.get(0, 0, view.translation);
                int[] inlierRows = new int[inliers.rows()];
                inliers.get(0, 0, inlierRows);
                for (int row : inlierRows) {
                    int[] pair = used.get(row);
                    view.pointIds[pair[1]] = known.pointIds[pair[0]];
                }
                // Grow the map against the oldest view in the window, which gives the widest baseline.
                List<int[]> basePairs = base == known ? pairs : match(base, view);
                triangulate(base, view, basePairs);
                register(view);
                return;
            }
            view.release();
        }

        private void register(View view) {
            registered.add(view);
            window.addLast(view);
            if (window.size() > WINDOW) window.removeFirst().release();
        }

        /** Ratio-tested matches from [a] to [b] as (index in a, index in b), each index used once. */
        private static List<int[]> match(View a, View b) {
            List<int[]> pairs = new ArrayList<>();
            if (a.descriptors == null || b.descriptors == null || a.descriptors.rows() < 2 || b.descriptors.rows() < 2) {
                return pairs;
            }
            List<MatOfDMatch> found = new ArrayList<>();
            Features.MATCHER.knnMatch(a.descriptors, b.descriptors, found, 2);
            int[] bestFor = new int[b.keys.length];
            float[] bestDistance = new float[b.keys.length];
            Arrays.fill(bestFor, -1);
            for (MatOfDMatch candidates : found) {
                DMatch[] m = candidates.toArray();
                candidates.release();
                if (m.length < 2 || m[0].distance > 0.75f * m[1].distance) continue;
                int target = m[0].trainIdx;
                if (bestFor[target] < 0 || m[0].distance < bestDistance[target]) {
                    bestFor[target] = m[0].queryIdx;
                    bestDistance[target] = m[0].distance;
                }
            }
            for (int target = 0; target < bestFor.length; target++) {
                if (bestFor[target] >= 0) pairs.add(new int[] {bestFor[target], target});
            }
            return pairs;
        }

        /** Adds points seen in both views but in no point yet; returns how many were added. */
        private int triangulate(View a, View b, List<int[]> pairs) {
            List<int[]> fresh = new ArrayList<>();
            for (int[] pair : pairs) {
                int known = a.pointIds[pair[0]];
                if (known >= 0 && b.pointIds[pair[1]] < 0) {
                    b.pointIds[pair[1]] = known;
                } else if (known < 0 && b.pointIds[pair[1]] < 0) {
                    fresh.add(pair);
                }
            }
            if (fresh.size() < 8) return 0;
            Point[] pa = new Point[fresh.size()];
            Point[] pb = new Point[fresh.size()];
            for (int i = 0; i < fresh.size(); i++) {
                pa[i] = a.keys[fresh.get(i)[0]].pt;
                pb[i] = b.keys[fresh.get(i)[1]].pt;
            }
            Mat homogeneous = new Mat();
            Calib3d.triangulatePoints(projection(a), projection(b), new MatOfPoint2f(pa), new MatOfPoint2f(pb), homogeneous);
            Mat values = new Mat();
            homogeneous.convertTo(values, CvType.CV_64F);
            double[] h = new double[(int) values.total()];
            values.get(0, 0, h);
            int count = fresh.size();
            double[] ca = a.centre();
            double[] cb = b.centre();
            double minCos = Math.cos(Math.toRadians(MIN_PARALLAX_DEGREES));
            int added = 0;
            for (int i = 0; i < count; i++) {
                double w = h[3 * count + i];
                if (Math.abs(w) < 1e-12) continue;
                double[] x = {h[i] / w, h[count + i] / w, h[2 * count + i] / w};
                if (!visible(a, x, pa[i]) || !visible(b, x, pb[i])) continue;
                double[] ra = {x[0] - ca[0], x[1] - ca[1], x[2] - ca[2]};
                double[] rb = {x[0] - cb[0], x[1] - cb[1], x[2] - cb[2]};
                double cos = (ra[0] * rb[0] + ra[1] * rb[1] + ra[2] * rb[2])
                        / (Math.sqrt(ra[0] * ra[0] + ra[1] * ra[1] + ra[2] * ra[2])
                        * Math.sqrt(rb[0] * rb[0] + rb[1] * rb[1] + rb[2] * rb[2]));
                if (cos > minCos) continue;
                int id = points.size();
                points.add(x);
                colors.add(colorAt(b, pb[i]));
                a.pointIds[fresh.get(i)[0]] = id;
                b.pointIds[fresh.get(i)[1]] = id;
                added++;
            }
            return added;
        }

        private Mat projection(View view) {
            double[] r = view.rotation;
            double[] t = view.translation;
            Mat extrinsic = new Mat(3, 4, CvType.CV_64F);
            extrinsic.put(0, 0, r[0], r[1], r[2], t[0], r[3], r[4], r[5], t[1], r[6], r[7], r[8], t[2]);
            Mat out = new Mat();
            Core.gemm(camera, extrinsic, 1.0, new Mat(), 0.0, out);
            return out;
        }

        /** In front of [view] and projecting within MAX_REPROJECTION pixels of [seen]. */
        private boolean visible(View view, double[] x, Point seen) {
            double[] r = view.rotation;
            double[] t = view.translation;
            double cxCam = r[0] * x[0] + r[1] * x[1] + r[2] * x[2] + t[0];
            double cyCam = r[3] * x[0] + r[4] * x[1] + r[5] * x[2] + t[1];
            double czCam = r[6] * x[0] + r[7] * x[1] + r[8] * x[2] + t[2];
            if (czCam <= 1e-6) return false;
            double u = focal * cxCam / czCam + cx;
            double v = focal * cyCam / czCam + cy;
            return Math.hypot(u - seen.x, v - seen.y) < MAX_REPROJECTION;
        }

        private static int[] colorAt(View view, Point p) {
            int x = (int) Math.min(Math.max(Math.round(p.x), 0), view.color.cols() - 1);
            int y = (int) Math.min(Math.max(Math.round(p.y), 0), view.color.rows() - 1);
            double[] bgr = view.color.get(y, x);
            return new int[] {(int) bgr[2], (int) bgr[1], (int) bgr[0]};
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Writing

    private static void writeDataset(Tracker tracker, File frames, File zip) throws IOException {
        List<View> views = tracker.registered;
        List<View> chosen = new ArrayList<>();
        int count = Math.min(MAX_VIEWS, views.size());
        for (int i = 0; i < count; i++) chosen.add(views.get((int) ((long) i * views.size() / count)));
        Size size = chosen.get(0).savedSize;
        double fx = tracker.focal * size.width / tracker.trackWidth;
        double fy = tracker.focal * size.height / tracker.trackHeight;

        StringBuilder cameras = new StringBuilder("# Camera list: CAMERA_ID MODEL WIDTH HEIGHT PARAMS[]\n");
        cameras.append(String.format(Locale.US, "1 PINHOLE %d %d %.6f %.6f %.6f %.6f\n",
                (int) size.width, (int) size.height, fx, fy, size.width / 2.0, size.height / 2.0));

        StringBuilder images = new StringBuilder("# Image list: IMAGE_ID QW QX QY QZ TX TY TZ CAMERA_ID NAME, then POINTS2D\n");
        for (int i = 0; i < chosen.size(); i++) {
            View view = chosen.get(i);
            double[] q = quaternion(view.rotation);
            double[] t = view.translation;
            images.append(String.format(Locale.US, "%d %.9f %.9f %.9f %.9f %.9f %.9f %.9f 1 %s\n\n",
                    i + 1, q[0], q[1], q[2], q[3], t[0], t[1], t[2], view.name));
        }

        StringBuilder points = new StringBuilder("# 3D point list: POINT3D_ID X Y Z R G B ERROR\n");
        for (int i = 0; i < tracker.points.size(); i++) {
            double[] x = tracker.points.get(i);
            int[] c = tracker.colors.get(i);
            points.append(String.format(Locale.US, "%d %.6f %.6f %.6f %d %d %d 0\n", i + 1, x[0], x[1], x[2], c[0], c[1], c[2]));
        }

        File part = new File(zip.getPath() + ".part");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(part))) {
            for (View view : chosen) {
                out.putNextEntry(new ZipEntry("images/" + view.name));
                try (FileInputStream in = new FileInputStream(new File(frames, view.name))) {
                    copy(in, out);
                }
                out.closeEntry();
            }
            writeText(out, "sparse/0/cameras.txt", cameras);
            writeText(out, "sparse/0/images.txt", images);
            writeText(out, "sparse/0/points3D.txt", points);
        }
        if (!part.renameTo(zip)) throw new IOException("Cannot write " + zip);
    }

    private static void writeText(ZipOutputStream out, String name, CharSequence text) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        writer.append(text);
        writer.flush();
        out.closeEntry();
    }

    private static void copy(FileInputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
    }

    /** (w, x, y, z) of a row-major rotation matrix. */
    private static double[] quaternion(double[] r) {
        double trace = r[0] + r[4] + r[8];
        double w, x, y, z;
        if (trace > 0) {
            double s = Math.sqrt(trace + 1.0) * 2;
            w = 0.25 * s; x = (r[7] - r[5]) / s; y = (r[2] - r[6]) / s; z = (r[3] - r[1]) / s;
        } else if (r[0] > r[4] && r[0] > r[8]) {
            double s = Math.sqrt(1.0 + r[0] - r[4] - r[8]) * 2;
            w = (r[7] - r[5]) / s; x = 0.25 * s; y = (r[1] + r[3]) / s; z = (r[2] + r[6]) / s;
        } else if (r[4] > r[8]) {
            double s = Math.sqrt(1.0 + r[4] - r[0] - r[8]) * 2;
            w = (r[2] - r[6]) / s; x = (r[1] + r[3]) / s; y = 0.25 * s; z = (r[5] + r[7]) / s;
        } else {
            double s = Math.sqrt(1.0 + r[8] - r[0] - r[4]) * 2;
            w = (r[3] - r[1]) / s; x = (r[2] + r[6]) / s; y = (r[5] + r[7]) / s; z = 0.25 * s;
        }
        double n = Math.sqrt(w * w + x * x + y * y + z * z);
        return new double[] {w / n, x / n, y / n, z / n};
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    /** Writes the stage and fraction for the native screen to read. */
    private static final class Progress {
        private final File file;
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
