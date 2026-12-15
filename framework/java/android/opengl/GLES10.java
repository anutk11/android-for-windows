package android.opengl;

import java.nio.IntBuffer;

public class GLES10 {
    public static final int GL_DEPTH_BUFFER_BIT = 0x00000100;
    public static final int GL_COLOR_BUFFER_BIT = 0x00004000;
    public static final int GL_MAX_TEXTURE_SIZE = 0x0D33;
    public static final int GL_VENDOR           = 0x1F00;
    public static final int GL_RENDERER         = 0x1F01;
    public static final int GL_VERSION          = 0x1F02;
    public static final int GL_EXTENSIONS       = 0x1F03;

    public static String glGetString(int name) {
        return GLES20.glGetString(name);
    }

    public static void glGetIntegerv(int pname, int[] params, int offset) {
        GLES20.glGetIntegerv(pname, params, offset);
    }

    public static void glGetIntegerv(int pname, IntBuffer params) {
        GLES20.glGetIntegerv(pname, params);
    }

    public static void glViewport(int x, int y, int width, int height) {
        GLES20.glViewport(x, y, width, height);
    }

    public static void glClearColor(float r, float g, float b, float a) {
        GLES20.glClearColor(r, g, b, a);
    }

    public static void glClear(int mask) {
        GLES20.glClear(mask);
    }
}
