package javax.microedition.khronos.opengles;

public interface GL10 {
    int GL_COLOR_BUFFER_BIT = 0x00004000;
    int GL_DEPTH_BUFFER_BIT = 0x00000100;
    void glViewport(int x, int y, int width, int height);
    void glClearColor(float r, float g, float b, float a);
    void glClear(int mask);
}
