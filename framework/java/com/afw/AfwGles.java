package com.afw;

/**
 * Native bridge to the Android-for-Windows OpenGL ES 2.0 host renderer (src/gles_host.c).
 */
public final class AfwGles {
    private AfwGles() {}

    public static native int createSurface(int width, int height);
    public static native int resizeSurface(int ctx, int width, int height);
    public static native int destroySurface(int ctx);
    public static native int makeCurrent(int ctx);
    public static native int readArgb(int ctx, int[] argbOut);

    public static native void viewport(int x, int y, int width, int height);
    public static native void clearColor(float r, float g, float b, float a);
    public static native void clear(int mask);
    public static native void enable(int cap);
    public static native void disable(int cap);
    public static native int createShader(int type);
    public static native void shaderSource(int shader, String src);
    public static native void compileShader(int shader);
    public static native int createProgram();
    public static native void attachShader(int program, int shader);
    public static native void linkProgram(int program);
    public static native void useProgram(int program);
    public static native int getAttribLocation(int program, String name);
    public static native int getUniformLocation(int program, String name);
    public static native void uniform4f(int loc, float x, float y, float z, float w);
    public static native void uniformMatrix4fv(int loc, int count, boolean transpose, float[] m, int offset);
    public static native int genBuffer();
    public static native void bindBuffer(int target, int buffer);
    public static native void bufferDataFloats(int target, float[] data, int count);
    public static native int genTexture();
    public static native void bindTexture(int target, int texture);
    public static native void texImage2d(int target, int width, int height, byte[] rgba);
    public static native void vertexAttribPointer(int idx, int size, int type, int stride, int offsetBytes);
    public static native void enableVertexAttrib(int idx);
    public static native void disableVertexAttrib(int idx);
    public static native void drawArrays(int mode, int first, int count);
    public static native int getError();
}
