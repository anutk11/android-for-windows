package javax.microedition.khronos.opengles;

public interface GL10 extends GL {
    int GL_DEPTH_BUFFER_BIT = 0x00000100;
    int GL_COLOR_BUFFER_BIT = 0x00004000;
    int GL_MAX_TEXTURE_SIZE = 0x0D33;
    int GL_VENDOR           = 0x1F00;
    int GL_RENDERER         = 0x1F01;
    int GL_VERSION          = 0x1F02;
    int GL_EXTENSIONS       = 0x1F03;

    void glViewport(int x, int y, int width, int height);
    void glClearColor(float r, float g, float b, float a);
    void glClear(int mask);
    String glGetString(int name);
    void glGetIntegerv(int pname, int[] params, int offset);
}
