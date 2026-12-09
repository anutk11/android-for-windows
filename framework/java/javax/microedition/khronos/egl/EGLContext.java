package javax.microedition.khronos.egl;

import android.opengl.GLES20;
import javax.microedition.khronos.opengles.GL;
import javax.microedition.khronos.opengles.GL10;

public abstract class EGLContext {
    private static final EGL10 sEgl = new AfwEgl10();

    public static EGL getEGL() {
        return sEgl;
    }

    public abstract GL getGL();

    private static final class AfwEglDisplay extends EGLDisplay {}
    private static final class AfwEglSurface extends EGLSurface {}
    private static final class AfwEglConfig extends EGLConfig {}

    private static final class AfwGl10 implements GL10 {
        @Override public void glViewport(int x, int y, int w, int h) { GLES20.glViewport(x, y, w, h); }
        @Override public void glClearColor(float r, float g, float b, float a) { GLES20.glClearColor(r, g, b, a); }
        @Override public void glClear(int mask) { GLES20.glClear(mask); }
        @Override public String glGetString(int name) { return GLES20.glGetString(name); }
        @Override public void glGetIntegerv(int pname, int[] params, int offset) { GLES20.glGetIntegerv(pname, params, offset); }
    }

    private static final class AfwEglContext extends EGLContext {
        private final GL10 mGl = new AfwGl10();
        @Override public GL getGL() { return mGl; }
    }

    private static final class AfwEgl10 implements EGL10 {
        private final EGLDisplay mDefaultDisplay = new AfwEglDisplay();
        private final EGLConfig mDefaultConfig = new AfwEglConfig();
        private EGLDisplay mCurDisplay = EGL_NO_DISPLAY;
        private EGLSurface mCurDraw = EGL_NO_SURFACE;
        private EGLSurface mCurRead = EGL_NO_SURFACE;
        private EGLContext mCurContext = EGL_NO_CONTEXT;

        @Override
        public boolean eglChooseConfig(EGLDisplay display, int[] attrib_list, EGLConfig[] configs, int config_size, int[] num_config) {
            return eglGetConfigs(display, configs, config_size, num_config);
        }

        @Override
        public boolean eglCopyBuffers(EGLDisplay display, EGLSurface surface, Object native_pixmap) {
            return true;
        }

        @Override
        public EGLContext eglCreateContext(EGLDisplay display, EGLConfig config, EGLContext share_context, int[] attrib_list) {
            return new AfwEglContext();
        }

        @Override
        public EGLSurface eglCreatePbufferSurface(EGLDisplay display, EGLConfig config, int[] attrib_list) {
            return new AfwEglSurface();
        }

        @Override
        public EGLSurface eglCreatePixmapSurface(EGLDisplay display, EGLConfig config, Object native_pixmap, int[] attrib_list) {
            return new AfwEglSurface();
        }

        @Override
        public EGLSurface eglCreateWindowSurface(EGLDisplay display, EGLConfig config, Object native_window, int[] attrib_list) {
            return new AfwEglSurface();
        }

        @Override
        public boolean eglDestroyContext(EGLDisplay display, EGLContext context) {
            if (mCurContext == context) mCurContext = EGL_NO_CONTEXT;
            return true;
        }

        @Override
        public boolean eglDestroySurface(EGLDisplay display, EGLSurface surface) {
            if (mCurDraw == surface) mCurDraw = EGL_NO_SURFACE;
            if (mCurRead == surface) mCurRead = EGL_NO_SURFACE;
            return true;
        }

        @Override
        public boolean eglGetConfigAttrib(EGLDisplay display, EGLConfig config, int attribute, int[] value) {
            if (value == null || value.length == 0) return false;
            switch (attribute) {
                case EGL_RED_SIZE:
                case EGL_GREEN_SIZE:
                case EGL_BLUE_SIZE:
                case EGL_ALPHA_SIZE:
                    value[0] = 8;
                    break;
                case EGL_BUFFER_SIZE:
                    value[0] = 32;
                    break;
                case EGL_DEPTH_SIZE:
                    value[0] = 24;
                    break;
                case EGL_STENCIL_SIZE:
                    value[0] = 8;
                    break;
                case EGL_SURFACE_TYPE:
                    value[0] = EGL_PBUFFER_BIT | EGL_WINDOW_BIT;
                    break;
                case EGL_RENDERABLE_TYPE:
                    value[0] = 0x0001 | 0x0004 | 0x0040; // GLES1 | GLES2 | GLES3
                    break;
                case EGL_CONFIG_CAVEAT:
                    value[0] = EGL_NONE;
                    break;
                case EGL_CONFIG_ID:
                    value[0] = 1;
                    break;
                case EGL_MAX_PBUFFER_WIDTH:
                case EGL_MAX_PBUFFER_HEIGHT:
                    value[0] = 4096;
                    break;
                case EGL_MAX_PBUFFER_PIXELS:
                    value[0] = 4096 * 4096;
                    break;
                default:
                    value[0] = 0;
                    break;
            }
            return true;
        }

        @Override
        public boolean eglGetConfigs(EGLDisplay display, EGLConfig[] configs, int config_size, int[] num_config) {
            if (configs != null && config_size > 0 && configs.length > 0) {
                configs[0] = mDefaultConfig;
            }
            if (num_config != null && num_config.length > 0) {
                num_config[0] = 1;
            }
            return true;
        }

        @Override public EGLContext eglGetCurrentContext() { return mCurContext; }
        @Override public EGLDisplay eglGetCurrentDisplay() { return mCurDisplay; }
        @Override public EGLSurface eglGetCurrentSurface(int readdraw) {
            return readdraw == EGL_READ ? mCurRead : mCurDraw;
        }

        @Override
        public EGLDisplay eglGetDisplay(Object native_display) {
            return mDefaultDisplay;
        }

        @Override public int eglGetError() { return EGL_SUCCESS; }

        @Override
        public boolean eglInitialize(EGLDisplay display, int[] major_minor) {
            if (major_minor != null && major_minor.length >= 2) {
                major_minor[0] = 1;
                major_minor[1] = 4;
            }
            return true;
        }

        @Override
        public boolean eglMakeCurrent(EGLDisplay display, EGLSurface draw, EGLSurface read, EGLContext context) {
            mCurDisplay = display != null ? display : EGL_NO_DISPLAY;
            mCurDraw = draw != null ? draw : EGL_NO_SURFACE;
            mCurRead = read != null ? read : EGL_NO_SURFACE;
            mCurContext = context != null ? context : EGL_NO_CONTEXT;
            return true;
        }

        @Override
        public boolean eglQueryContext(EGLDisplay display, EGLContext context, int attribute, int[] value) {
            if (value != null && value.length > 0) value[0] = 0;
            return true;
        }

        @Override
        public String eglQueryString(EGLDisplay display, int name) {
            switch (name) {
                case EGL_VENDOR: return "Android";
                case EGL_VERSION: return "1.4 Android META-EGL";
                case EGL_EXTENSIONS: return "EGL_KHR_image EGL_KHR_image_base EGL_KHR_gl_texture_2D_image EGL_ANDROID_image_native_buffer";
                default: return "";
            }
        }

        @Override
        public boolean eglQuerySurface(EGLDisplay display, EGLSurface surface, int attribute, int[] value) {
            if (value != null && value.length > 0) {
                value[0] = (attribute == EGL_WIDTH || attribute == EGL_HEIGHT) ? 1 : 0;
            }
            return true;
        }

        @Override public boolean eglSwapBuffers(EGLDisplay display, EGLSurface surface) { return true; }
        @Override public boolean eglTerminate(EGLDisplay display) { return true; }
        @Override public boolean eglWaitGL() { return true; }
        @Override public boolean eglWaitNative(int engine, Object bindTarget) { return true; }
    }
}
