/* Generated with the assistance of Anthropic Claude */
package com.splats.app;

import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;

/**
 * Decodes a video with Android's MediaCodec directly, without FFmpeg: MediaExtractor feeds the phone's decoder, which
 * writes YUV, and only the frames kept are converted to BGR at the size they are saved at.
 *
 * <p>The conversion follows FFmpeg's in VideoDataset's software path, so the frames come out alike: the luma and
 * chroma planes are scaled to the output size first, then turned into BGR with BT.601 limited-range coefficients,
 * which swscale uses when FFmpegFrameGrabber sets no colour space. Of 10-bit video (P010) the top 8 bits are kept.
 * The frame size is read from each decoded image, so a decoder that reports another size in its output format (the
 * iQOO Z1's MediaTek decoder reports 319 × 239 to FFmpeg) is caught only if its frames really are that size.
 */
final class MediaCodecFrames {
    private static final long TIMEOUT_US = 10_000;

    /** What decode() hands the frames to. */
    interface Frames {
        /** Called once, before any frame, with the video's duration in microseconds (0 if unknown). */
        void begin(long durationUs);

        /** Whether to keep the frame at [timestampUs]; called for every decoded frame, in presentation order. */
        boolean keep(long timestampUs);

        /**
         * A kept frame, BGR and unrotated, scaled like VideoDataset.savedSize. Return false to stop decoding.
         * [bgr] is released after the call.
         */
        boolean accept(Mat bgr, long timestampUs) throws IOException;
    }

    private MediaCodecFrames() {}

    /**
     * Decodes the video track of [path] with the phone's decoder for it and hands the frames to [frames]. Returns the
     * decoder's name, the video's size and the decoded images' format, for the log. Throws when there is no such
     * decoder, it fails, or its frames are not the size the video track records.
     */
    static String decode(String path, Frames frames) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(path);
            int track = -1;
            for (int i = 0; i < extractor.getTrackCount() && track < 0; i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) track = i;
            }
            if (track < 0) throw new IOException("The file has no video track");
            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            int width = format.getInteger(MediaFormat.KEY_WIDTH);
            int height = format.getInteger(MediaFormat.KEY_HEIGHT);
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION) ? format.getLong(MediaFormat.KEY_DURATION) : 0;
            MediaCodecList codecs = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            String name = codecs.findDecoderForFormat(format);
            if (name == null && MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION.equals(format.getString(MediaFormat.KEY_MIME))) {
                // iPhones record Dolby Vision profile 8.4, whose HEVC base layer any HEVC decoder reads (the HUAWEI P60
                // has no Dolby Vision decoder). The extractor still gives the track's HEVC configuration as csd-0.
                format.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC);
                format.removeKey(MediaFormat.KEY_PROFILE);
                format.removeKey(MediaFormat.KEY_LEVEL);
                name = codecs.findDecoderForFormat(format);
            }
            if (name == null) {
                throw new IOException("No MediaCodec decoder for " + format.getString(MediaFormat.KEY_MIME));
            }
            codec = MediaCodec.createByCodecName(name);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            // Not real time: decode as fast as the decoder can.
            format.setInteger(MediaFormat.KEY_PRIORITY, 1);
            try {
                format.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE);
                codec.configure(format, null, null, 0);
            } catch (IllegalArgumentException | IllegalStateException error) {
                // Some decoders refuse an operating rate above what they list; run at their own rate.
                codec.reset();
                format.removeKey(MediaFormat.KEY_OPERATING_RATE);
                codec.configure(format, null, null, 0);
            }
            codec.start();
            frames.begin(durationUs);
            int[] saveSize = VideoDataset.savedSize(width, height);
            String imageFormat = run(extractor, codec, frames, width, height, saveSize[0], saveSize[1]);
            return String.format(Locale.US, "%s %dx%d, %s", name, width, height, imageFormat);
        } catch (IllegalStateException | IllegalArgumentException error) {
            // MediaCodec.CodecException is an IllegalStateException.
            throw new IOException("MediaCodec failed: " + error, error);
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (IllegalStateException ignored) {
                    // Not started, or already in error; release() still frees it.
                }
                codec.release();
            }
            extractor.release();
        }
    }

    /** Feeds [codec] from [extractor] until the end, or until [frames] stops. Returns the images' format. */
    private static String run(MediaExtractor extractor, MediaCodec codec, Frames frames, int width, int height,
            int outWidth, int outHeight) throws IOException {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inputDone = false;
        String imageFormat = "no frames";
        while (true) {
            if (!inputDone) {
                int input = codec.dequeueInputBuffer(TIMEOUT_US);
                if (input >= 0) {
                    ByteBuffer buffer = codec.getInputBuffer(input);
                    int size = buffer != null ? extractor.readSampleData(buffer, 0) : -1;
                    if (size < 0) {
                        codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputDone = true;
                    } else {
                        codec.queueInputBuffer(input, 0, size, extractor.getSampleTime(), 0);
                        extractor.advance();
                    }
                }
            }
            int output = codec.dequeueOutputBuffer(info, TIMEOUT_US);
            if (output < 0) continue;
            boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            boolean more = true;
            if (info.size > 0 && frames.keep(info.presentationTimeUs)) {
                Image image = codec.getOutputImage(output);
                if (image == null) throw new IOException("The decoder gives no image of its frames");
                Mat bgr;
                try {
                    Rect crop = image.getCropRect();
                    if (crop.width() != width || crop.height() != height) {
                        throw new IOException(String.format(Locale.US, "The decoder gives %dx%d frames for a %dx%d video",
                                crop.width(), crop.height(), width, height));
                    }
                    imageFormat = describe(image);
                    bgr = toBgr(image, outWidth, outHeight);
                } finally {
                    image.close();
                }
                try {
                    more = frames.accept(bgr, info.presentationTimeUs);
                } finally {
                    bgr.release();
                }
            }
            codec.releaseOutputBuffer(output, false);
            if (end || !more) return imageFormat;
        }
    }

    /** The image format and plane strides, as "format 0x23, planes 1/3840 2/3840 2/3840" (pixel/row stride). */
    private static String describe(Image image) {
        StringBuilder text = new StringBuilder(String.format(Locale.US, "image format 0x%x, planes", image.getFormat()));
        for (Image.Plane plane : image.getPlanes()) {
            text.append(' ').append(plane.getPixelStride()).append('/').append(plane.getRowStride());
        }
        return text.toString();
    }

    /**
     * Converts a YUV 4:2:0 [image] (8-bit, or 10-bit in 16-bit samples) to BGR at [outWidth] × [outHeight]: each
     * plane is scaled by area averaging, then converted from BT.601 limited range, as swscale does.
     */
    static Mat toBgr(Image image, int outWidth, int outHeight) throws IOException {
        Rect crop = image.getCropRect();
        Image.Plane[] planes = image.getPlanes();
        if (planes.length < 3) throw new IOException("Unsupported image format 0x" + Integer.toHexString(image.getFormat()));
        Image.Plane y = planes[0];
        Image.Plane u = planes[1];
        Image.Plane v = planes[2];
        // Bytes a sample: 1, or 2 for 10-bit video, whose value sits in the top bits.
        int sample = y.getPixelStride();
        if (sample != 1 && sample != 2) throw new IOException("Unsupported luma pixel stride " + sample);
        int depth = sample == 1 ? CvType.CV_8U : CvType.CV_16U;
        int width = crop.width();
        int height = crop.height();
        int chromaWidth = (width + 1) / 2;
        int chromaHeight = (height + 1) / 2;
        int chromaLeft = crop.left / 2;
        int chromaTop = crop.top / 2;

        Mat lumaOut = scaled(wrap(y, crop.left, crop.top, width, height, CvType.makeType(depth, 1)), outWidth,
                outHeight, sample);
        Mat chromaOut;
        boolean vFirst = false;
        if (u.getPixelStride() == 2 * sample && v.getPixelStride() == 2 * sample) {
            // Semi-planar: U and V samples alternate in one buffer, which the two planes view a sample apart.
            long uAddress = address(u.getBuffer());
            long vAddress = address(v.getBuffer());
            Image.Plane first;
            if (vAddress == uAddress + sample) {
                first = u;
            } else if (uAddress == vAddress + sample) {
                first = v;
                vFirst = true;
            } else {
                throw new IOException("Unsupported chroma layout");
            }
            chromaOut = scaled(wrap(first, chromaLeft, chromaTop, chromaWidth, chromaHeight, CvType.makeType(depth, 2)),
                    outWidth / 2, outHeight / 2, sample);
        } else if (u.getPixelStride() == sample && v.getPixelStride() == sample) {
            // Planar: U and V in planes of their own.
            Mat uOut = scaled(wrap(u, chromaLeft, chromaTop, chromaWidth, chromaHeight, CvType.makeType(depth, 1)),
                    outWidth / 2, outHeight / 2, sample);
            Mat vOut = scaled(wrap(v, chromaLeft, chromaTop, chromaWidth, chromaHeight, CvType.makeType(depth, 1)),
                    outWidth / 2, outHeight / 2, sample);
            chromaOut = new Mat();
            Core.merge(Arrays.asList(uOut, vOut), chromaOut);
            uOut.release();
            vOut.release();
        } else {
            throw new IOException("Unsupported chroma pixel strides " + u.getPixelStride() + " and " + v.getPixelStride());
        }

        // NV12 (or NV21): the luma rows, then the interleaved chroma rows.
        Mat yuv = new Mat(outHeight * 3 / 2, outWidth, CvType.CV_8UC1);
        Mat lumaRows = yuv.rowRange(0, outHeight);
        Mat chromaRows = yuv.rowRange(outHeight, outHeight * 3 / 2);
        lumaOut.copyTo(lumaRows);
        Mat chromaFlat = chromaOut.reshape(1, outHeight / 2);
        chromaFlat.copyTo(chromaRows);
        Mat bgr = new Mat();
        Imgproc.cvtColor(yuv, bgr, vFirst ? Imgproc.COLOR_YUV2BGR_NV21 : Imgproc.COLOR_YUV2BGR_NV12);
        for (Mat mat : new Mat[] {lumaOut, chromaOut, chromaFlat, lumaRows, chromaRows, yuv}) mat.release();
        return bgr;
    }

    /** A Mat over the [width] × [height] samples of [plane] from ([left], [top]), without copying them. */
    private static Mat wrap(Image.Plane plane, int left, int top, int width, int height, int type) {
        ByteBuffer buffer = plane.getBuffer().duplicate();
        buffer.position(top * plane.getRowStride() + left * plane.getPixelStride());
        return new Mat(height, width, type, buffer.slice(), plane.getRowStride());
    }

    /** The native address of a direct buffer's first byte. */
    private static long address(ByteBuffer buffer) {
        Mat view = new Mat(1, 1, CvType.CV_8UC1, buffer);
        long address = view.dataAddr();
        view.release();
        return address;
    }

    /** [source] scaled to [width] × [height] by area averaging, as 8-bit samples; [source] is released. */
    private static Mat scaled(Mat source, int width, int height, int sample) {
        Mat target = new Mat();
        Imgproc.resize(source, target, new Size(width, height), 0, 0, Imgproc.INTER_AREA);
        source.release();
        if (sample == 1) return target;
        // 10-bit samples in the top bits of 16: divide by 256 for 8 bits.
        Mat bytes = new Mat();
        target.convertTo(bytes, CvType.makeType(CvType.CV_8U, target.channels()), 1.0 / 256.0);
        target.release();
        return bytes;
    }
}
