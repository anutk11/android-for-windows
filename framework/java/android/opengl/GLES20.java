package android.opengl;

import com.afw.AfwGles;
import java.nio.Buffer;
import java.nio.FloatBuffer;

public class GLES20 {
    public static final int GL_NO_ERROR            = 0;
    public static final int GL_DEPTH_BUFFER_BIT    = 0x00000100;
    public static final int GL_COLOR_BUFFER_BIT    = 0x00004000;
    public static final int GL_POINTS              = 0x0000;
    public static final int GL_LINES               = 0x0001;
    public static final int GL_TRIANGLES           = 0x0004;
    public static final int GL_TRIANGLE_STRIP      = 0x0005;
    public static final int GL_TRIANGLE_FAN        = 0x0006;
    public static final int GL_DEPTH_TEST          = 0x0B71;
    public static final int GL_BLEND               = 0x0BE2;
    public static final int GL_SRC_ALPHA           = 0x0302;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    public static final int GL_UNSIGNED_BYTE       = 0x1401;
    public static final int GL_UNSIGNED_SHORT      = 0x1403;
    public static final int GL_FLOAT               = 0x1406;
    public static final int GL_RGBA                = 0x1908;
    public static final int GL_TEXTURE_2D          = 0x0DE1;
    public static final int GL_TEXTURE0            = 0x84C0;
    public static final int GL_TEXTURE_MIN_FILTER  = 0x2801;
    public static final int GL_TEXTURE_MAG_FILTER  = 0x2800;
    public static final int GL_TEXTURE_WRAP_S      = 0x2802;
    public static final int GL_TEXTURE_WRAP_T      = 0x2803;
    public static final int GL_NEAREST             = 0x2600;
    public static final int GL_LINEAR              = 0x2601;
    public static final int GL_CLAMP_TO_EDGE       = 0x812F;
    public static final int GL_ARRAY_BUFFER        = 0x8892;
    public static final int GL_ELEMENT_ARRAY_BUFFER = 0x8893;
    public static final int GL_STATIC_DRAW         = 0x88E4;
    public static final int GL_DYNAMIC_DRAW        = 0x88E8;
    public static final int GL_FRAGMENT_SHADER     = 0x8B30;
    public static final int GL_VERTEX_SHADER       = 0x8B31;
    public static final int GL_COMPILE_STATUS      = 0x8B81;
    public static final int GL_LINK_STATUS         = 0x8B82;

    private static final int[] sClientVbos = new int[8];
    private static int sBoundVbo = 0;

    public static void glViewport(int x, int y, int width, int height) { AfwGles.viewport(x, y, width, height); }
    public static void glClearColor(float r, float g, float b, float a) { AfwGles.clearColor(r, g, b, a); }
    public static void glClear(int mask) { AfwGles.clear(mask); }
    public static void glEnable(int cap) { AfwGles.enable(cap); }
    public static void glDisable(int cap) { AfwGles.disable(cap); }
    public static void glBlendFunc(int sfactor, int dfactor) {}
    public static void glActiveTexture(int texture) {}
    public static void glTexParameteri(int target, int pname, int param) {}
    public static void glGenTextures(int n, int[] textures, int offset) {
        if (textures == null) return;
        for (int i = 0; i < n && offset + i < textures.length; i++) textures[offset + i] = AfwGles.genTexture();
    }
    public static void glBindTexture(int target, int texture) { AfwGles.bindTexture(target, texture); }
    public static void glTexImage2D(int target, int level, int internalformat, int width, int height,
                                    int border, int format, int type, Buffer pixels) {
        if (pixels instanceof java.nio.ByteBuffer) {
            java.nio.ByteBuffer bb = ((java.nio.ByteBuffer) pixels).duplicate();
            byte[] arr = new byte[bb.remaining()];
            bb.get(arr);
            AfwGles.texImage2d(target, width, height, arr);
        } else {
            AfwGles.texImage2d(target, width, height, null);
        }
    }
    public static void glUniform1i(int location, int x) {}

    public static int glCreateShader(int type) { return AfwGles.createShader(type); }
    public static void glShaderSource(int shader, String string) { AfwGles.shaderSource(shader, string); }
    public static void glCompileShader(int shader) { AfwGles.compileShader(shader); }
    public static void glDeleteShader(int shader) {}
    public static void glGetShaderiv(int shader, int pname, int[] params, int offset) {
        if (params != null && offset >= 0 && offset < params.length) params[offset] = 1;
    }
    public static String glGetShaderInfoLog(int shader) { return ""; }

    public static int glCreateProgram() { return AfwGles.createProgram(); }
    public static void glAttachShader(int program, int shader) { AfwGles.attachShader(program, shader); }
    public static void glLinkProgram(int program) { AfwGles.linkProgram(program); }
    public static void glUseProgram(int program) { AfwGles.useProgram(program); }
    public static void glDeleteProgram(int program) {}
    public static void glGetProgramiv(int program, int pname, int[] params, int offset) {
        if (params != null && offset >= 0 && offset < params.length) params[offset] = 1;
    }
    public static String glGetProgramInfoLog(int program) { return ""; }

    public static int glGetAttribLocation(int program, String name) { return AfwGles.getAttribLocation(program, name); }
    public static int glGetUniformLocation(int program, String name) { return AfwGles.getUniformLocation(program, name); }
    public static void glUniform4f(int loc, float x, float y, float z, float w) { AfwGles.uniform4f(loc, x, y, z, w); }
    public static void glUniform4fv(int loc, int count, float[] v, int offset) {
        if (v != null && offset + 4 <= v.length) AfwGles.uniform4f(loc, v[offset], v[offset + 1], v[offset + 2], v[offset + 3]);
    }
    public static void glUniformMatrix4fv(int loc, int count, boolean transpose, float[] value, int offset) {
        AfwGles.uniformMatrix4fv(loc, count, transpose, value, offset);
    }

    public static void glGenBuffers(int n, int[] buffers, int offset) {
        if (buffers == null) return;
        for (int i = 0; i < n && offset + i < buffers.length; i++) buffers[offset + i] = AfwGles.genBuffer();
    }
    public static void glBindBuffer(int target, int buffer) {
        if (target == GL_ARRAY_BUFFER) sBoundVbo = buffer;
        AfwGles.bindBuffer(target, buffer);
    }
    public static void glBufferData(int target, int size, Buffer data, int usage) {
        if (data instanceof FloatBuffer) {
            FloatBuffer fb = ((FloatBuffer) data).duplicate();
            int n = Math.min(fb.remaining(), size / 4);
            float[] arr = new float[n];
            fb.get(arr);
            AfwGles.bufferDataFloats(target, arr, n);
        }
    }

    public static void glVertexAttribPointer(int indx, int size, int type, boolean normalized, int stride, int offset) {
        AfwGles.vertexAttribPointer(indx, size, type, stride, offset);
    }

    public static void glVertexAttribPointer(int indx, int size, int type, boolean normalized, int stride, Buffer ptr) {
        if (ptr instanceof FloatBuffer && indx >= 0 && indx < sClientVbos.length) {
            FloatBuffer fb = ((FloatBuffer) ptr).duplicate();
            int n = fb.remaining();
            float[] arr = new float[n];
            fb.get(arr);
            if (sClientVbos[indx] == 0) sClientVbos[indx] = AfwGles.genBuffer();
            int prev = sBoundVbo;
            AfwGles.bindBuffer(GL_ARRAY_BUFFER, sClientVbos[indx]);
            AfwGles.bufferDataFloats(GL_ARRAY_BUFFER, arr, n);
            AfwGles.vertexAttribPointer(indx, size, type, stride, 0);
            AfwGles.bindBuffer(GL_ARRAY_BUFFER, prev);
        } else {
            AfwGles.vertexAttribPointer(indx, size, type, stride, 0);
        }
    }

    public static void glEnableVertexAttribArray(int index) { AfwGles.enableVertexAttrib(index); }
    public static void glDisableVertexAttribArray(int index) { AfwGles.disableVertexAttrib(index); }
    public static void glDrawArrays(int mode, int first, int count) { AfwGles.drawArrays(mode, first, count); }
    public static int glGetError() { return AfwGles.getError(); }
}
