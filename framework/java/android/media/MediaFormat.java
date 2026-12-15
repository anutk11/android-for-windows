package android.media;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java android.media.MediaFormat matching Android API 34.
 */
public final class MediaFormat {
    public static final String MIMETYPE_VIDEO_VP8 = "video/x-vnd.on2.vp8";
    public static final String MIMETYPE_VIDEO_VP9 = "video/x-vnd.on2.vp9";
    public static final String MIMETYPE_VIDEO_AV1 = "video/av01";
    public static final String MIMETYPE_VIDEO_AVC = "video/avc";
    public static final String MIMETYPE_VIDEO_HEVC = "video/hevc";
    public static final String MIMETYPE_VIDEO_MPEG4 = "video/mp4v-es";
    public static final String MIMETYPE_AUDIO_AAC = "audio/mp4a-latm";
    public static final String MIMETYPE_AUDIO_MPEG = "audio/mpeg";
    public static final String MIMETYPE_AUDIO_OPUS = "audio/opus";
    public static final String MIMETYPE_AUDIO_VORBIS = "audio/vorbis";
    public static final String MIMETYPE_AUDIO_FLAC = "audio/flac";
    public static final String MIMETYPE_AUDIO_RAW = "audio/raw";

    public static final String KEY_MIME = "mime";
    public static final String KEY_LANGUAGE = "language";
    public static final String KEY_SAMPLE_RATE = "sample-rate";
    public static final String KEY_CHANNEL_COUNT = "channel-count";
    public static final String KEY_WIDTH = "width";
    public static final String KEY_HEIGHT = "height";
    public static final String KEY_MAX_WIDTH = "max-width";
    public static final String KEY_MAX_HEIGHT = "max-height";
    public static final String KEY_MAX_INPUT_SIZE = "max-input-size";
    public static final String KEY_BIT_RATE = "bitrate";
    public static final String KEY_COLOR_FORMAT = "color-format";
    public static final String KEY_FRAME_RATE = "frame-rate";
    public static final String KEY_I_FRAME_INTERVAL = "i-frame-interval";
    public static final String KEY_DURATION = "durationUs";
    public static final String KEY_IS_ADTS = "is-adts";
    public static final String KEY_CHANNEL_MASK = "channel-mask";
    public static final String KEY_AAC_PROFILE = "aac-profile";
    public static final String KEY_PCM_ENCODING = "pcm-encoding";
    public static final String KEY_ROTATION = "rotation-degrees";
    public static final String KEY_PROFILE = "profile";
    public static final String KEY_LEVEL = "level";

    private final Map<String, Object> mMap = new HashMap<>();

    public MediaFormat() {}

    public MediaFormat(MediaFormat other) {
        if (other != null) mMap.putAll(other.mMap);
    }

    public static MediaFormat createAudioFormat(String mime, int sampleRate, int channelCount) {
        MediaFormat f = new MediaFormat();
        f.setString(KEY_MIME, mime);
        f.setInteger(KEY_SAMPLE_RATE, sampleRate);
        f.setInteger(KEY_CHANNEL_COUNT, channelCount);
        return f;
    }

    public static MediaFormat createVideoFormat(String mime, int width, int height) {
        MediaFormat f = new MediaFormat();
        f.setString(KEY_MIME, mime);
        f.setInteger(KEY_WIDTH, width);
        f.setInteger(KEY_HEIGHT, height);
        return f;
    }

    public static MediaFormat createSubtitleFormat(String mime, String language) {
        MediaFormat f = new MediaFormat();
        f.setString(KEY_MIME, mime);
        f.setString(KEY_LANGUAGE, language);
        return f;
    }

    public boolean containsKey(String name) { return mMap.containsKey(name); }
    public void removeKey(String name) { mMap.remove(name); }

    public int getInteger(String name) {
        Object v = mMap.get(name);
        if (v instanceof Number) return ((Number) v).intValue();
        throw new NullPointerException("Key not found: " + name);
    }

    public int getInteger(String name, int defaultValue) {
        Object v = mMap.get(name);
        return (v instanceof Number) ? ((Number) v).intValue() : defaultValue;
    }

    public long getLong(String name) {
        Object v = mMap.get(name);
        if (v instanceof Number) return ((Number) v).longValue();
        throw new NullPointerException("Key not found: " + name);
    }

    public long getLong(String name, long defaultValue) {
        Object v = mMap.get(name);
        return (v instanceof Number) ? ((Number) v).longValue() : defaultValue;
    }

    public float getFloat(String name) {
        Object v = mMap.get(name);
        if (v instanceof Number) return ((Number) v).floatValue();
        throw new NullPointerException("Key not found: " + name);
    }

    public float getFloat(String name, float defaultValue) {
        Object v = mMap.get(name);
        return (v instanceof Number) ? ((Number) v).floatValue() : defaultValue;
    }

    public String getString(String name) {
        Object v = mMap.get(name);
        return v instanceof String ? (String) v : null;
    }

    public String getString(String name, String defaultValue) {
        Object v = mMap.get(name);
        return v instanceof String ? (String) v : defaultValue;
    }

    public ByteBuffer getByteBuffer(String name) {
        Object v = mMap.get(name);
        return v instanceof ByteBuffer ? (ByteBuffer) v : null;
    }

    public ByteBuffer getByteBuffer(String name, ByteBuffer defaultValue) {
        Object v = mMap.get(name);
        return v instanceof ByteBuffer ? (ByteBuffer) v : defaultValue;
    }

    public void setInteger(String name, int value) { mMap.put(name, value); }
    public void setLong(String name, long value) { mMap.put(name, value); }
    public void setFloat(String name, float value) { mMap.put(name, value); }
    public void setString(String name, String value) { mMap.put(name, value); }
    public void setByteBuffer(String name, ByteBuffer bytes) { mMap.put(name, bytes); }

    @Override
    public String toString() {
        return mMap.toString();
    }
}
