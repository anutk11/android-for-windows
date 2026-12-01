package android.opengl;

public class Matrix {
    public static void setIdentityM(float[] sm, int smOffset) {
        for (int i = 0; i < 16; i++) sm[smOffset + i] = 0f;
        sm[smOffset] = sm[smOffset + 5] = sm[smOffset + 10] = sm[smOffset + 15] = 1f;
    }

    public static void multiplyMM(float[] result, int resultOffset,
                                  float[] lhs, int lhsOffset,
                                  float[] rhs, int rhsOffset) {
        float[] tmp = new float[16];
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 4; r++) {
                float sum = 0f;
                for (int k = 0; k < 4; k++) {
                    sum += lhs[lhsOffset + k * 4 + r] * rhs[rhsOffset + c * 4 + k];
                }
                tmp[c * 4 + r] = sum;
            }
        }
        System.arraycopy(tmp, 0, result, resultOffset, 16);
    }

    public static void translateM(float[] m, int mOffset, float x, float y, float z) {
        for (int i = 0; i < 4; i++) {
            int mi = mOffset + i;
            m[12 + mi] += m[mi] * x + m[4 + mi] * y + m[8 + mi] * z;
        }
    }

    public static void scaleM(float[] m, int mOffset, float x, float y, float z) {
        for (int i = 0; i < 4; i++) {
            int mi = mOffset + i;
            m[mi] *= x;
            m[4 + mi] *= y;
            m[8 + mi] *= z;
        }
    }

    public static void setRotateM(float[] rm, int rmOffset, float a, float x, float y, float z) {
        setIdentityM(rm, rmOffset);
        float rad = (float) Math.toRadians(a);
        float s = (float) Math.sin(rad);
        float c = (float) Math.cos(rad);
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len > 1e-6f) { x /= len; y /= len; z /= len; }
        float nc = 1f - c;
        rm[rmOffset + 0] = x * x * nc + c;
        rm[rmOffset + 1] = y * x * nc + z * s;
        rm[rmOffset + 2] = z * x * nc - y * s;
        rm[rmOffset + 4] = x * y * nc - z * s;
        rm[rmOffset + 5] = y * y * nc + c;
        rm[rmOffset + 6] = z * y * nc + x * s;
        rm[rmOffset + 8] = x * z * nc + y * s;
        rm[rmOffset + 9] = y * z * nc - x * s;
        rm[rmOffset + 10] = z * z * nc + c;
    }

    public static void orthoM(float[] m, int mOffset, float left, float right,
                              float bottom, float top, float near, float far) {
        setIdentityM(m, mOffset);
        float r_w = 1f / (right - left);
        float r_h = 1f / (top - bottom);
        float r_d = 1f / (far - near);
        m[mOffset + 0] = 2f * r_w;
        m[mOffset + 5] = 2f * r_h;
        m[mOffset + 10] = -2f * r_d;
        m[mOffset + 12] = -(right + left) * r_w;
        m[mOffset + 13] = -(top + bottom) * r_h;
        m[mOffset + 14] = -(far + near) * r_d;
    }

    public static void frustumM(float[] m, int offset, float left, float right,
                                float bottom, float top, float near, float far) {
        for (int i = 0; i < 16; i++) m[offset + i] = 0f;
        float r_w = 1f / (right - left);
        float r_h = 1f / (top - bottom);
        float r_d = 1f / (near - far);
        m[offset + 0] = 2f * near * r_w;
        m[offset + 5] = 2f * near * r_h;
        m[offset + 8] = (right + left) * r_w;
        m[offset + 9] = (top + bottom) * r_h;
        m[offset + 10] = (far + near) * r_d;
        m[offset + 11] = -1f;
        m[offset + 14] = 2f * far * near * r_d;
    }

    public static void setLookAtM(float[] rm, int rmOffset,
                                  float eyeX, float eyeY, float eyeZ,
                                  float centerX, float centerY, float centerZ,
                                  float upX, float upY, float upZ) {
        float fx = centerX - eyeX, fy = centerY - eyeY, fz = centerZ - eyeZ;
        float rlf = 1f / (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx *= rlf; fy *= rlf; fz *= rlf;
        float sx = fy * upZ - fz * upY;
        float sy = fz * upX - fx * upZ;
        float sz = fx * upY - fy * upX;
        float rls = 1f / (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        sx *= rls; sy *= rls; sz *= rls;
        float ux = sy * fz - sz * fy;
        float uy = sz * fx - sx * fz;
        float uz = sx * fy - sy * fx;
        rm[rmOffset + 0] = sx;  rm[rmOffset + 1] = ux;  rm[rmOffset + 2] = -fx; rm[rmOffset + 3] = 0f;
        rm[rmOffset + 4] = sy;  rm[rmOffset + 5] = uy;  rm[rmOffset + 6] = -fy; rm[rmOffset + 7] = 0f;
        rm[rmOffset + 8] = sz;  rm[rmOffset + 9] = uz;  rm[rmOffset + 10] = -fz; rm[rmOffset + 11] = 0f;
        rm[rmOffset + 12] = 0f; rm[rmOffset + 13] = 0f; rm[rmOffset + 14] = 0f; rm[rmOffset + 15] = 1f;
        translateM(rm, rmOffset, -eyeX, -eyeY, -eyeZ);
    }
}
