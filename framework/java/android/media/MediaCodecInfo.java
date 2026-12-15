package android.media;

import java.util.Arrays;

/**
 * Pure-Java android.media.MediaCodecInfo matching Android API 34.
 */
public final class MediaCodecInfo {
    public static final class CodecProfileLevel {
        public static final int AVCProfileBaseline = 0x01;
        public static final int AVCProfileMain = 0x02;
        public static final int AVCProfileHigh = 0x08;
        public static final int AVCLevel41 = 0x1000;
        public static final int AACObjectLC = 2;
        public int profile;
        public int level;
    }

    public static final class VideoCapabilities {
        public boolean isSizeSupported(int width, int height) {
            return width > 0 && height > 0 && width <= 3840 && height <= 2160;
        }
        public boolean areSizeAndRateSupported(int width, int height, double frameRate) {
            return isSizeSupported(width, height) && frameRate > 0.0 && frameRate <= 120.0;
        }
    }

    public static final class AudioCapabilities {
        public int getMaxInputChannelCount() { return 8; }
        public boolean isSampleRateSupported(int sampleRate) {
            return sampleRate >= 8000 && sampleRate <= 192000;
        }
    }

    public static final class CodecCapabilities {
        public static final int COLOR_FormatSurface = 0x7F000789;
        public static final int COLOR_FormatYUV420Flexible = 0x7F420888;
        public static final int COLOR_FormatYUV420Planar = 19;
        public static final int COLOR_FormatYUV420SemiPlanar = 21;
        public static final String FEATURE_AdaptivePlayback = "adaptive-playback";
        public static final String FEATURE_SecurePlayback = "secure-playback";

        public int[] colorFormats = new int[] { COLOR_FormatYUV420Flexible, COLOR_FormatSurface };
        public CodecProfileLevel[] profileLevels = new CodecProfileLevel[0];
        private final String mMime;
        private final VideoCapabilities mVideoCaps;
        private final AudioCapabilities mAudioCaps;

        CodecCapabilities(String mime) {
            mMime = mime;
            mVideoCaps = (mime != null && mime.startsWith("video/")) ? new VideoCapabilities() : null;
            mAudioCaps = (mime != null && mime.startsWith("audio/")) ? new AudioCapabilities() : null;
        }

        public String getMimeType() { return mMime; }
        public VideoCapabilities getVideoCapabilities() { return mVideoCaps; }
        public AudioCapabilities getAudioCapabilities() { return mAudioCaps; }
        public boolean isFeatureSupported(String name) {
            return FEATURE_AdaptivePlayback.equals(name);
        }
        public boolean isFeatureRequired(String name) { return false; }
        public boolean isFormatSupported(MediaFormat format) {
            return format != null && mMime != null && mMime.equalsIgnoreCase(format.getString(MediaFormat.KEY_MIME));
        }
        public int getMaxSupportedInstances() { return 16; }
    }

    private final String mName;
    private final boolean mEncoder;
    private final boolean mHardware;
    private final String[] mTypes;

    MediaCodecInfo(String name, boolean encoder, boolean hardware, String... types) {
        mName = name;
        mEncoder = encoder;
        mHardware = hardware;
        mTypes = types != null ? types : new String[0];
    }

    public String getName() { return mName; }
    public String getCanonicalName() { return mName; }
    public boolean isAlias() { return false; }
    public boolean isEncoder() { return mEncoder; }
    public boolean isVendor() { return false; }
    public boolean isSoftwareOnly() { return !mHardware; }
    public boolean isHardwareAccelerated() { return mHardware; }
    public String[] getSupportedTypes() { return Arrays.copyOf(mTypes, mTypes.length); }

    public CodecCapabilities getCapabilitiesForType(String type) {
        if (type != null) {
            for (String t : mTypes) {
                if (t.equalsIgnoreCase(type)) return new CodecCapabilities(t);
            }
        }
        throw new IllegalArgumentException("Codec " + mName + " does not support " + type);
    }
}
