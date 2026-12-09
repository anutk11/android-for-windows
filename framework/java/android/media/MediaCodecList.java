package android.media;

import java.util.Arrays;

/**
 * Pure-Java android.media.MediaCodecList matching Android API 34.
 */
public final class MediaCodecList {
    public static final int REGULAR_CODECS = 0;
    public static final int ALL_CODECS = 1;

    private static final MediaCodecInfo[] CODECS = new MediaCodecInfo[] {
        new MediaCodecInfo("c2.afw.avc.decoder", false, false, MediaFormat.MIMETYPE_VIDEO_AVC),
        new MediaCodecInfo("c2.afw.hevc.decoder", false, false, MediaFormat.MIMETYPE_VIDEO_HEVC),
        new MediaCodecInfo("c2.afw.vp9.decoder", false, false, MediaFormat.MIMETYPE_VIDEO_VP9),
        new MediaCodecInfo("c2.afw.vp8.decoder", false, false, MediaFormat.MIMETYPE_VIDEO_VP8),
        new MediaCodecInfo("c2.afw.aac.decoder", false, false, MediaFormat.MIMETYPE_AUDIO_AAC),
        new MediaCodecInfo("c2.afw.mp3.decoder", false, false, MediaFormat.MIMETYPE_AUDIO_MPEG),
        new MediaCodecInfo("c2.afw.opus.decoder", false, false, MediaFormat.MIMETYPE_AUDIO_OPUS),
        new MediaCodecInfo("c2.afw.flac.decoder", false, false, MediaFormat.MIMETYPE_AUDIO_FLAC),
        new MediaCodecInfo("c2.afw.raw.decoder", false, false, MediaFormat.MIMETYPE_AUDIO_RAW),
    };

    public MediaCodecList(int kind) {}

    public static int getCodecCount() { return CODECS.length; }

    public static MediaCodecInfo getCodecInfoAt(int index) { return CODECS[index]; }

    public MediaCodecInfo[] getCodecInfos() {
        return Arrays.copyOf(CODECS, CODECS.length);
    }

    public String findDecoderForFormat(MediaFormat format) {
        if (format == null) return null;
        String mime = format.getString(MediaFormat.KEY_MIME);
        if (mime == null) return null;
        for (MediaCodecInfo info : CODECS) {
            if (info.isEncoder()) continue;
            for (String t : info.getSupportedTypes()) {
                if (t.equalsIgnoreCase(mime)) return info.getName();
            }
        }
        return null;
    }

    public String findEncoderForFormat(MediaFormat format) {
        return null;
    }
}
