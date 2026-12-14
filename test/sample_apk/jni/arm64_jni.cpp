/*
 * arm64_jni.cpp - Genuine ARM64 (aarch64-linux-android24) JNI shared library
 * packaged inside sample_music_app.apk at lib/arm64-v8a/libarm64_jni.so and
 * executed in-process on x86_64 Windows by src/arm64_emu.c (zero VM).
 */
#include <jni.h>
#include <android/bitmap.h>
#include <stdint.h>
#include <stdlib.h>
#include <zlib.h>

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Checksum(JNIEnv *, jclass, jint a, jint b) {
    /* Exercise ARM64 loop, branches, shifts, and integer arithmetic */
    int32_t acc = 0;
    for (int32_t i = 0; i < 4; i++) {
        acc += (a + b);
    }
    return acc / 4;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Tag(JNIEnv *env, jclass) {
    /* Exercise real AArch64 JNIEnv vtable callback -> x86_64 ART NewStringUTF */
    return env->NewStringUTF("AFW-ARM64-OK");
}


/* Seven integer-class arguments after env/class exhaust X2..X7;
 * the final i is passed at [SP]. F and D occupy the independent FP bank. */
extern "C" JNIEXPORT jdouble JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Mixed(JNIEnv *, jclass, jint, jfloat b,
    jdouble c, jlong, jint, jint, jint, jint, jint i) {
    return c + static_cast<jdouble>(b) + static_cast<jdouble>(i);
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Float(JNIEnv *, jclass, jfloat f) {
    return f;
}


extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Reference(JNIEnv *env, jclass,
        jintArray array, jstring input, jint value) {
    if (env->GetArrayLength(array) != 2) return nullptr;
    env->SetIntArrayRegion(array, 1, 1, &value);
    return input;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64NewReference(JNIEnv *env, jclass) {
    return env->NewStringUTF("ARM64-REFERENCE-OK");
}

/* Intentional invalid guest return, to test rejection before ART dereference. */
extern "C" JNIEXPORT jobject JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64BadReference(JNIEnv *, jclass) {
    return reinterpret_cast<jobject>(static_cast<uintptr_t>(0x1234));
}


extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ArrayLength(JNIEnv *env, jclass,
        jintArray array, jint bias) {
    return env->GetArrayLength(array) + bias;
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64StringDouble(JNIEnv *env, jclass,
        jstring input, jdouble value) {
    return value + static_cast<jdouble>(env->GetStringUTFLength(input));
}

extern "C" JNIEXPORT void JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64SetInt(JNIEnv *env, jclass,
        jintArray array, jint value) {
    env->SetIntArrayRegion(array, 0, 1, &value);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Nullable(JNIEnv *, jclass, jstring input) {
    return input;
}


extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ObjectArray(JNIEnv *env, jclass,
        jobjectArray input, jobject value) {
    jobject first = env->GetObjectArrayElement(input, 0);
    if (!env->IsSameObject(first, value)) return nullptr;
    jclass cls = env->GetObjectClass(value);
    if (!env->IsInstanceOf(first, cls)) return nullptr;
    jobjectArray result = env->NewObjectArray(2, cls, first);
    if (!result) return nullptr;
    env->SetObjectArrayElement(result, 1, nullptr);
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Bytes(JNIEnv *env, jclass,
        jbyteArray input) {
    jbyte bytes[3];
    env->GetByteArrayRegion(input, 0, 3, bytes);
    bytes[1] = -7;
    jbyteArray result = env->NewByteArray(3);
    if (!result) return nullptr;
    env->SetByteArrayRegion(result, 0, 3, bytes);
    return result;
}

/* Exercise actual guest JNI calls, not a mock of the host dispatch. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ByteLeases(JNIEnv *env, jclass,
        jbyteArray input, jbyteArray empty) {
    jboolean copied = JNI_FALSE;
    jbyte *p = env->GetByteArrayElements(input, &copied);
    if (!p || copied != JNI_TRUE || p[0] != 1 || p[1] != 2) return -1;
    p[0] = 11;
    env->ReleaseByteArrayElements(input, p, JNI_COMMIT);
    jbyte observed = 0;
    env->GetByteArrayRegion(input, 0, 1, &observed);
    if (observed != 11) return -2;
    p[0] = 22;
    env->ReleaseByteArrayElements(input, p, JNI_ABORT);
    env->GetByteArrayRegion(input, 0, 1, &observed);
    if (observed != 11) return -3;
    p = env->GetByteArrayElements(input, nullptr);
    if (!p || p[0] != 11) return -4;
    p[1] = -9;
    env->ReleaseByteArrayElements(input, p, 0);
    p = env->GetByteArrayElements(empty, nullptr);
    if (!p) return -5;
    env->ReleaseByteArrayElements(empty, p, JNI_ABORT);
    // More than the slot limit across sequential, properly released leases.
    for (int i = 0; i < 130; ++i) {
        p = env->GetByteArrayElements(input, nullptr);
        if (!p || p[1] != -9) return -6;
        env->ReleaseByteArrayElements(input, p, JNI_ABORT);
    }
    // AFW's invocation-scoped cleanup must discard an outstanding copy.
    p = env->GetByteArrayElements(input, nullptr);
    if (!p) return -7;
    p[0] = 99;
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongByteLease(JNIEnv *env, jclass,
        jbyteArray input, jbyteArray other) {
    jbyte *p = env->GetByteArrayElements(input, nullptr);
    if (!p) return -1;
    p[0] = 77;
    // Deliberate invalid release: pointer belongs to input, not other.
    env->ReleaseByteArrayElements(other, p, 0);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64BooleanLeases(JNIEnv *env, jclass) {
    jboolean initial = JNI_TRUE, committed = JNI_FALSE, final_value = JNI_TRUE, observed = {};
    jbooleanArray array = env->NewBooleanArray(1);
    if (!array) return -1;
    env->SetBooleanArrayRegion(array, 0, 1, &initial);
    jboolean copy = JNI_FALSE;
    jboolean *p = env->GetBooleanArrayElements(array, &copy);
    if (!p || copy != JNI_TRUE || p[0] != initial) return -2;
    p[0] = committed;
    env->ReleaseBooleanArrayElements(array, p, JNI_COMMIT);
    env->GetBooleanArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -3;
    p[0] = final_value;
    env->ReleaseBooleanArrayElements(array, p, JNI_ABORT);
    env->GetBooleanArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -4;
    p = env->GetBooleanArrayElements(array, nullptr);
    if (!p || p[0] != committed) return -5;
    p[0] = final_value;
    env->ReleaseBooleanArrayElements(array, p, 0);
    env->GetBooleanArrayRegion(array, 0, 1, &observed);
    if (observed != final_value) return -6;
    env->DeleteLocalRef(array);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CharLeases(JNIEnv *env, jclass) {
    jchar initial = 0x1234, committed = 0xabcd, final_value = 0x4321, observed = {};
    jcharArray array = env->NewCharArray(1);
    if (!array) return -1;
    env->SetCharArrayRegion(array, 0, 1, &initial);
    jboolean copy = JNI_FALSE;
    jchar *p = env->GetCharArrayElements(array, &copy);
    if (!p || copy != JNI_TRUE || p[0] != initial) return -2;
    p[0] = committed;
    env->ReleaseCharArrayElements(array, p, JNI_COMMIT);
    env->GetCharArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -3;
    p[0] = final_value;
    env->ReleaseCharArrayElements(array, p, JNI_ABORT);
    env->GetCharArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -4;
    p = env->GetCharArrayElements(array, nullptr);
    if (!p || p[0] != committed) return -5;
    p[0] = final_value;
    env->ReleaseCharArrayElements(array, p, 0);
    env->GetCharArrayRegion(array, 0, 1, &observed);
    if (observed != final_value) return -6;
    env->DeleteLocalRef(array);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ShortLeases(JNIEnv *env, jclass) {
    jshort initial = -1234, committed = -2345, final_value = 2345, observed = {};
    jshortArray array = env->NewShortArray(1);
    if (!array) return -1;
    env->SetShortArrayRegion(array, 0, 1, &initial);
    jboolean copy = JNI_FALSE;
    jshort *p = env->GetShortArrayElements(array, &copy);
    if (!p || copy != JNI_TRUE || p[0] != initial) return -2;
    p[0] = committed;
    env->ReleaseShortArrayElements(array, p, JNI_COMMIT);
    env->GetShortArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -3;
    p[0] = final_value;
    env->ReleaseShortArrayElements(array, p, JNI_ABORT);
    env->GetShortArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -4;
    p = env->GetShortArrayElements(array, nullptr);
    if (!p || p[0] != committed) return -5;
    p[0] = final_value;
    env->ReleaseShortArrayElements(array, p, 0);
    env->GetShortArrayRegion(array, 0, 1, &observed);
    if (observed != final_value) return -6;
    env->DeleteLocalRef(array);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64IntLeases(JNIEnv *env, jclass) {
    jint initial = 0x12345678, committed = -1234567, final_value = 8765432, observed = {};
    jintArray array = env->NewIntArray(1);
    if (!array) return -1;
    env->SetIntArrayRegion(array, 0, 1, &initial);
    jboolean copy = JNI_FALSE;
    jint *p = env->GetIntArrayElements(array, &copy);
    if (!p || copy != JNI_TRUE || p[0] != initial) return -2;
    p[0] = committed;
    env->ReleaseIntArrayElements(array, p, JNI_COMMIT);
    env->GetIntArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -3;
    p[0] = final_value;
    env->ReleaseIntArrayElements(array, p, JNI_ABORT);
    env->GetIntArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -4;
    p = env->GetIntArrayElements(array, nullptr);
    if (!p || p[0] != committed) return -5;
    p[0] = final_value;
    env->ReleaseIntArrayElements(array, p, 0);
    env->GetIntArrayRegion(array, 0, 1, &observed);
    if (observed != final_value) return -6;
    env->DeleteLocalRef(array);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64LongLeases(JNIEnv *env, jclass) {
    jlong initial = 0x123456789abcdefLL, committed = -0x123456789abLL, final_value = 0x56789abcdefLL, observed = {};
    jlongArray array = env->NewLongArray(1);
    if (!array) return -1;
    env->SetLongArrayRegion(array, 0, 1, &initial);
    jboolean copy = JNI_FALSE;
    jlong *p = env->GetLongArrayElements(array, &copy);
    if (!p || copy != JNI_TRUE || p[0] != initial) return -2;
    p[0] = committed;
    env->ReleaseLongArrayElements(array, p, JNI_COMMIT);
    env->GetLongArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -3;
    p[0] = final_value;
    env->ReleaseLongArrayElements(array, p, JNI_ABORT);
    env->GetLongArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -4;
    p = env->GetLongArrayElements(array, nullptr);
    if (!p || p[0] != committed) return -5;
    p[0] = final_value;
    env->ReleaseLongArrayElements(array, p, 0);
    env->GetLongArrayRegion(array, 0, 1, &observed);
    if (observed != final_value) return -6;
    env->DeleteLocalRef(array);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64FloatLeases(JNIEnv *env, jclass) {
    jfloat initial = 1.25f, committed = -2.5f, final_value = 3.75f, observed = {};
    jfloatArray array = env->NewFloatArray(1);
    if (!array) return -1;
    env->SetFloatArrayRegion(array, 0, 1, &initial);
    jboolean copy = JNI_FALSE;
    jfloat *p = env->GetFloatArrayElements(array, &copy);
    if (!p || copy != JNI_TRUE || p[0] != initial) return -2;
    p[0] = committed;
    env->ReleaseFloatArrayElements(array, p, JNI_COMMIT);
    env->GetFloatArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -3;
    p[0] = final_value;
    env->ReleaseFloatArrayElements(array, p, JNI_ABORT);
    env->GetFloatArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -4;
    p = env->GetFloatArrayElements(array, nullptr);
    if (!p || p[0] != committed) return -5;
    p[0] = final_value;
    env->ReleaseFloatArrayElements(array, p, 0);
    env->GetFloatArrayRegion(array, 0, 1, &observed);
    if (observed != final_value) return -6;
    env->DeleteLocalRef(array);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64DoubleLeases(JNIEnv *env, jclass) {
    jdouble initial = -1.25, committed = 2.5, final_value = -3.75, observed = {};
    jdoubleArray array = env->NewDoubleArray(1);
    if (!array) return -1;
    env->SetDoubleArrayRegion(array, 0, 1, &initial);
    jboolean copy = JNI_FALSE;
    jdouble *p = env->GetDoubleArrayElements(array, &copy);
    if (!p || copy != JNI_TRUE || p[0] != initial) return -2;
    p[0] = committed;
    env->ReleaseDoubleArrayElements(array, p, JNI_COMMIT);
    env->GetDoubleArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -3;
    p[0] = final_value;
    env->ReleaseDoubleArrayElements(array, p, JNI_ABORT);
    env->GetDoubleArrayRegion(array, 0, 1, &observed);
    if (observed != committed) return -4;
    p = env->GetDoubleArrayElements(array, nullptr);
    if (!p || p[0] != committed) return -5;
    p[0] = final_value;
    env->ReleaseDoubleArrayElements(array, p, 0);
    env->GetDoubleArrayRegion(array, 0, 1, &observed);
    if (observed != final_value) return -6;
    env->DeleteLocalRef(array);
    return 42;
}


/* Critical access may return a copy. Do not call unrelated JNI methods while
 * a critical lease is held. COMMIT on a copy retains it until final release. */
template<class T>
static jint critical_roundtrip(JNIEnv *env, jarray array, T original, T changed) {
    jboolean copy = JNI_FALSE;
    auto *p = static_cast<T *>(env->GetPrimitiveArrayCritical(array, &copy));
    if (!p || copy != JNI_TRUE || p[0] != original) return -1;
    p[0] = changed;
    env->ReleasePrimitiveArrayCritical(array, p, JNI_COMMIT);
    p[0] = original;
    env->ReleasePrimitiveArrayCritical(array, p, JNI_ABORT);
    p = static_cast<T *>(env->GetPrimitiveArrayCritical(array, nullptr));
    if (!p || p[0] != changed) return -2;
    p[0] = original;
    env->ReleasePrimitiveArrayCritical(array, p, 0);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalBoolean(JNIEnv *env, jclass, jbooleanArray array) {
    return critical_roundtrip<jboolean>(env, array, JNI_TRUE, JNI_FALSE);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalByte(JNIEnv *env, jclass, jbyteArray array) {
    return critical_roundtrip<jbyte>(env, array, -17, 23);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalChar(JNIEnv *env, jclass, jcharArray array) {
    return critical_roundtrip<jchar>(env, array, 0x1234, 0xabcd);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalShort(JNIEnv *env, jclass, jshortArray array) {
    return critical_roundtrip<jshort>(env, array, -1234, 2345);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalInt(JNIEnv *env, jclass, jintArray array) {
    return critical_roundtrip<jint>(env, array, 1234567, -8765432);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalLong(JNIEnv *env, jclass, jlongArray array) {
    return critical_roundtrip<jlong>(env, array, 0x123456789abcdefLL, -0x123456789abLL);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalFloat(JNIEnv *env, jclass, jfloatArray array) {
    return critical_roundtrip<jfloat>(env, array, 1.25f, -2.5f);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalDouble(JNIEnv *env, jclass, jdoubleArray array) {
    return critical_roundtrip<jdouble>(env, array, -1.25, 2.5);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalNested(JNIEnv *env, jclass, jintArray array, jbyteArray empty) {
    auto *a = static_cast<jint *>(env->GetPrimitiveArrayCritical(array, nullptr));
    if (!a) return -1;
    void *b = env->GetPrimitiveArrayCritical(empty, nullptr);
    if (!b || b == a) return -2;
    a[0] = 99;
    env->ReleasePrimitiveArrayCritical(empty, b, JNI_ABORT);
    env->ReleasePrimitiveArrayCritical(array, a, JNI_ABORT);
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalWrongFamily(JNIEnv *env, jclass, jintArray array) {
    jint *p = static_cast<jint *>(env->GetPrimitiveArrayCritical(array, nullptr));
    if (!p) return -1;
    p[0] = 99;
    env->ReleaseIntArrayElements(array, p, 0);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64CriticalWrongType(JNIEnv *env, jclass, jobject input) {
    return env->GetPrimitiveArrayCritical(reinterpret_cast<jarray>(input), nullptr) ? 1 : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64StringLeases(JNIEnv *env, jclass,
        jstring input, jstring empty, jstring surrogate) {
    if (env->GetStringLength(input) != 3 || env->GetStringUTFLength(input) != 5) return -1;
    jboolean copy = JNI_FALSE;
    const jchar *w = env->GetStringChars(input, &copy);
    if (!w || copy != JNI_TRUE || w[0] != 65 || w[1] != 0 || w[2] != 0x05d0) return -2;
    env->ReleaseStringChars(input, w);
    copy = JNI_FALSE;
    const char *u = env->GetStringUTFChars(input, &copy);
    if (!u || copy != JNI_TRUE || u[0] != 65 ||
        (uint8_t)u[1] != 0xc0 || (uint8_t)u[2] != 0x80 ||
        (uint8_t)u[3] != 0xd7 || (uint8_t)u[4] != 0x90 || u[5] != 0) return -3;
    env->ReleaseStringUTFChars(input, u);
    jchar wide[3] = {0, 0, 0x1234};
    env->GetStringRegion(input, 1, 2, wide);
    if (wide[0] != 0 || wide[1] != 0x05d0 || wide[2] != 0x1234) return -4;
    char utf[8] = {};
    env->GetStringUTFRegion(input, 1, 2, utf);
    if ((uint8_t)utf[0] != 0xc0 || (uint8_t)utf[1] != 0x80 ||
        (uint8_t)utf[2] != 0xd7 || (uint8_t)utf[3] != 0x90) return -5;
    copy = JNI_FALSE;
    w = env->GetStringCritical(surrogate, &copy);
    if (!w || copy != JNI_TRUE || w[0] != 0xd83d || w[1] != 0xde00) return -6;
    env->ReleaseStringCritical(surrogate, w);
    u = env->GetStringUTFChars(empty, nullptr);
    if (!u || u[0] != 0) return -7;
    env->ReleaseStringUTFChars(empty, u);
    w = env->GetStringChars(empty, nullptr);
    if (!w) return -8;
    env->ReleaseStringChars(empty, w);
    for (int i = 0; i < 130; ++i) {
        w = env->GetStringChars(input, nullptr);
        if (!w) return -9;
        env->ReleaseStringChars(input, w);
    }
    // Abandoned read-only copy is reclaimed at the end of the invocation.
    return env->GetStringUTFChars(input, nullptr) ? 42 : -10;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64StringWrongRelease(JNIEnv *env, jclass,
        jstring input, jstring other, jint mode) {
    const jchar *w = env->GetStringChars(input, nullptr);
    if (!w) return -1;
    if (mode == 0) env->ReleaseStringChars(other, w);
    else env->ReleaseStringCritical(input, w);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64StringBounds(JNIEnv *env, jclass, jstring input) {
    jchar out[2] = {};
    env->GetStringRegion(input, 2, 2, out);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64DirectBuffers(JNIEnv *env, jclass,
        jobject direct, jobject slice, jobject heap, jobject typed) {
    if (env->GetDirectBufferCapacity(direct) != 16 ||
        env->GetDirectBufferCapacity(slice) != 8 ||
        env->GetDirectBufferCapacity(heap) != -1 ||
        env->GetDirectBufferAddress(heap) != nullptr ||
        env->GetDirectBufferCapacity(typed) != 4) return -1;
    auto *p = static_cast<uint8_t *>(env->GetDirectBufferAddress(direct));
    auto *s = static_cast<uint8_t *>(env->GetDirectBufferAddress(slice));
    auto *t = static_cast<jint *>(env->GetDirectBufferAddress(typed));
    if (!p || !s || !t || s != p + 4 || reinterpret_cast<void *>(t) != p) return -2;
    if (p[0] != 11 || s[0] != 22) return -3;
    for (int i = 0; i < 130; ++i)
        if (env->GetDirectBufferAddress(direct) != p) return -4;
    jobject local = env->NewLocalRef(slice);
    if (!local || env->GetDirectBufferAddress(local) != s) return -5;
    env->DeleteLocalRef(local);
    s[1] = 77;
    p[15] = 99;
    t[2] = 0x12345678;
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64DirectWrongType(JNIEnv *env, jclass, jobject object) {
    return env->GetDirectBufferAddress(object) == nullptr &&
           env->GetDirectBufferCapacity(object) == -1 ? 42 : -1;
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64DirectView(JNIEnv *env, jclass, jobject owner) {
    auto *p = static_cast<uint8_t *>(env->GetDirectBufferAddress(owner));
    if (!p || env->GetDirectBufferCapacity(owner) != 16) return nullptr;
    jobject view = env->NewDirectByteBuffer(p + 3, 5);
    if (!view || env->GetDirectBufferCapacity(view) != 5 ||
            env->GetDirectBufferAddress(view) != p + 3) return nullptr;
    uint8_t stack_byte = 0;
    if (env->NewDirectByteBuffer(&stack_byte, 1) ||
        env->NewDirectByteBuffer(p + 15, 2) ||
        env->NewDirectByteBuffer(p, -1) ||
        env->NewDirectByteBuffer(p, 0x80000000LL)) return nullptr;
    jobject zero = env->NewDirectByteBuffer(p + 16, 0);
    if (!zero || env->GetDirectBufferCapacity(zero) != 0) return nullptr;
    p[3] = 81;
    return view;
}

/* Named JNI exports: exercise the actual ART-to-guest thunk rather than
 * explicit AfwArm64.callTyped/Reference invocation. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_criticalInt(JNIEnv *env, jclass cls, jintArray input) {
    return Java_com_afw_sample_PlayerActivity_nativeArm64CriticalInt(env, cls, input);
}
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_stringLeases(JNIEnv *env, jclass cls,
        jstring input, jstring empty, jstring surrogate) {
    return Java_com_afw_sample_PlayerActivity_nativeArm64StringLeases(env, cls, input, empty, surrogate);
}
extern "C" JNIEXPORT jobject JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_directView(JNIEnv *env, jclass cls, jobject owner) {
    return Java_com_afw_sample_PlayerActivity_nativeArm64DirectView(env, cls, owner);
}
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_wrongStringRelease(JNIEnv *env, jclass cls,
        jstring input, jstring other) {
    return Java_com_afw_sample_PlayerActivity_nativeArm64StringWrongRelease(env, cls, input, other, 0);
}

/* A genuine NDK LP64 z_stream and Android libz DT_NEEDED.
 * The allocator and free functions run as ARM64 callbacks. */
struct ZlibCounts { unsigned allocs, frees; };
static voidpf afw_zalloc(voidpf opaque, uInt items, uInt size) {
    auto *counts = static_cast<ZlibCounts *>(opaque);
    void *p = calloc(items, size);
    if (p) ++counts->allocs;
    return p;
}
static void afw_zfree(voidpf opaque, voidpf p) {
    auto *counts = static_cast<ZlibCounts *>(opaque);
    if (p) ++counts->frees;
    free(p);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_zlibRoundtrip(JNIEnv *, jclass) {
    static const unsigned char input[] = "Android ARM64 real zlib ABI";
    unsigned char packed[128], output[128];
    uLongf packedSize = sizeof packed;
    if (sizeof(z_stream) != 112 || sizeof(uLong) != 8) return -1;
    if (compress2(packed, &packedSize, input, sizeof input, 6) != Z_OK ||
        packedSize == 0 || packedSize > sizeof packed) return -2;
    uLongf outputSize = sizeof output;
    if (uncompress(output, &outputSize, packed, packedSize) != Z_OK ||
        outputSize != sizeof input) return -3;
    for (unsigned i = 0; i < sizeof input; ++i)
        if (output[i] != input[i]) return -4;
    if (crc32(0, reinterpret_cast<const Bytef *>("123456789"), 9) != 0xcbf43926UL)
        return -5;
    ZlibCounts counts{0, 0};
    z_stream stream{};
    stream.zalloc = afw_zalloc;
    stream.zfree = afw_zfree;
    stream.opaque = &counts;
    if (inflateInit(&stream) != Z_OK) return -6;
    stream.next_in = packed;
    stream.avail_in = static_cast<uInt>(packedSize);
    stream.next_out = output;
    stream.avail_out = sizeof output;
    int rc = inflate(&stream, Z_FINISH);
    bool match = rc == Z_STREAM_END && stream.total_in == packedSize &&
                 stream.total_out == sizeof input;
    for (unsigned i = 0; i < sizeof input; ++i)
        if (output[i] != input[i]) match = false;
    int end = inflateEnd(&stream);
    if (!match || end != Z_OK || !counts.allocs || counts.allocs != counts.frees) return -7;
    return 42;
}

/* Use the real NDK libjnigraphics ABI and DT_NEEDED, not mock selectors. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64BitmapPixels(JNIEnv *env, jclass,
        jobject bitmap) {
    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, bitmap, &info) != 0) return -11;
    if (info.width != 2 || info.height != 1 || info.stride != 8) return -12;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return -13;
    if ((info.flags & ANDROID_BITMAP_FLAGS_ALPHA_MASK) != ANDROID_BITMAP_FLAGS_ALPHA_PREMUL)
        return -14;
    void *raw = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &raw) != 0 || !raw) return -2;
    auto *p = static_cast<uint8_t *>(raw);
    if (p[0] != 32 || p[1] != 16 || p[2] != 8 || p[3] != 128) return -3;
    void *duplicate = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &duplicate) == 0) return -4;
    p[0] = 17; p[1] = 34; p[2] = 51; p[3] = 255;
    p[4] = 128; p[5] = 0; p[6] = 0; p[7] = 128;
    if (AndroidBitmap_unlockPixels(env, bitmap) != 0) return -5;
    if (AndroidBitmap_unlockPixels(env, bitmap) == 0) return -6;
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64BitmapOpaque(JNIEnv *env, jclass,
        jobject bitmap) {
    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, bitmap, &info) != 0) return -1;
    if ((info.flags & ANDROID_BITMAP_FLAGS_ALPHA_MASK) != ANDROID_BITMAP_FLAGS_ALPHA_OPAQUE)
        return -2;
    void *raw = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &raw) != 0 || !raw) return -3;
    auto *p = static_cast<uint8_t *>(raw);
    if (p[0] != 64 || p[1] != 32 || p[2] != 16 || p[3] != 255) return -4;
    p[0] = 17; p[1] = 34; p[2] = 51; p[3] = 0;
    if (AndroidBitmap_unlockPixels(env, bitmap) != 0) return -5;
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64BitmapAbandon(JNIEnv *env, jclass,
        jobject bitmap) {
    void *raw = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &raw) != 0 || !raw) return -1;
    static_cast<uint8_t *>(raw)[0] = 99;
    // AFW scoped invocation cleanup must discard the copy and release the pin.
    return 42;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64BitmapReject(JNIEnv *env, jclass,
        jobject bitmap, jint mode) {
    AndroidBitmapInfo info{};
    if (mode == 0 && AndroidBitmap_getInfo(env, bitmap, &info) == 0) return -1;
    void *raw = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &raw) == 0) return -2;
    return 42;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Utf16(JNIEnv *env, jclass, jstring input) {
    if (env->GetStringLength(input) != 2) return nullptr;
    const jchar text[] = {0x05d0, 0x05d1, 0x0000};
    return env->NewString(text, 3);
}

/* Wrong JNI type even though this reference is a known, real Java object. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongArray(JNIEnv *env, jclass, jobject input) {
    return env->GetArrayLength(reinterpret_cast<jarray>(input));
}


/* Explicit A calls (jvalue array), not the variadic/V ABI. */
extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64MethodA(JNIEnv *env, jclass, jstring input) {
    jclass cls = env->GetObjectClass(input);
    jmethodID length = env->GetMethodID(cls, "length", "()I");
    if (!length || env->CallIntMethodA(input, length, nullptr) != 5) return nullptr;
    jmethodID slice = env->GetMethodID(cls, "substring", "(II)Ljava/lang/String;");
    if (!slice) return nullptr;
    jvalue args[2] = {};
    args[0].i = 1;
    args[1].i = 4;
    return static_cast<jstring>(env->CallObjectMethodA(input, slice, args));
}

extern "C" JNIEXPORT jdouble JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64MethodDouble(JNIEnv *env, jclass, jobject input) {
    jclass cls = env->GetObjectClass(input);
    jmethodID method = env->GetMethodID(cls, "doubleValue", "()D");
    if (!method) return 0.0;
    return env->CallDoubleMethodA(input, method, nullptr);
}

extern "C" JNIEXPORT void JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64MethodVoid(JNIEnv *env, jclass, jobject input) {
    jclass cls = env->GetObjectClass(input);
    jmethodID method = env->GetMethodID(cls, "setLength", "(I)V");
    if (!method) return;
    jvalue arg = {};
    arg.i = 2;
    env->CallVoidMethodA(input, method, &arg);
}

/* Intentionally request the wrong return ABI for a valid method ID. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64MethodWrong(JNIEnv *env, jclass, jstring input) {
    jclass cls = env->GetObjectClass(input);
    jmethodID method = env->GetMethodID(cls, "length", "()I");
    return static_cast<jint>(env->CallLongMethodA(input, method, nullptr));
}

/* A Java exception must leave the translated call as an exception, not 0. */
extern "C" JNIEXPORT jchar JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64MethodThrows(JNIEnv *env, jclass, jstring input) {
    jclass cls = env->GetObjectClass(input);
    jmethodID method = env->GetMethodID(cls, "charAt", "(I)C");
    jvalue arg = {};
    arg.i = 999;
    return env->CallCharMethodA(input, method, &arg);
}


extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64StaticParse(JNIEnv *env, jclass,
        jclass integer_class, jstring input) {
    jmethodID method = env->GetStaticMethodID(integer_class, "parseInt", "(Ljava/lang/String;)I");
    if (!method) return 0;
    jvalue arg = {};
    arg.l = input;
    return env->CallStaticIntMethodA(integer_class, method, &arg);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Concat(JNIEnv *env, jclass,
        jstring input, jobject suffix) {
    jclass cls = env->GetObjectClass(input);
    jmethodID method = env->GetMethodID(cls, "concat", "(Ljava/lang/String;)Ljava/lang/String;");
    if (!method) return nullptr;
    jvalue arg = {};
    arg.l = suffix;
    return static_cast<jstring>(env->CallObjectMethodA(input, method, &arg));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64StaticString(JNIEnv *env, jclass,
        jclass string_class, jint input) {
    jmethodID method = env->GetStaticMethodID(string_class, "valueOf", "(I)Ljava/lang/String;");
    if (!method) return nullptr;
    jvalue arg = {};
    arg.i = input;
    return static_cast<jstring>(env->CallStaticObjectMethodA(string_class, method, &arg));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64EqualsNull(JNIEnv *env, jclass, jstring input) {
    jclass cls = env->GetObjectClass(input);
    jmethodID method = env->GetMethodID(cls, "equals", "(Ljava/lang/Object;)Z");
    if (!method) return JNI_TRUE;
    jvalue arg = {};
    return env->CallBooleanMethodA(input, method, &arg);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongStatic(JNIEnv *env, jclass, jclass cls, jstring input) {
    jmethodID method = env->GetStaticMethodID(cls, "parseInt", "(Ljava/lang/String;)I");
    if (!method) return 0;
    jvalue arg = {};
    arg.l = input;
    return env->CallIntMethodA(input, method, &arg);
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Construct(JNIEnv *env, jclass,
        jclass cls, jobject input) {
    jmethodID ctor = env->GetMethodID(cls, "<init>", "(Ljava/lang/String;)V");
    if (!ctor) return nullptr;
    jvalue arg = {};
    arg.l = input;
    return env->NewObjectA(cls, ctor, &arg);
}

extern "C" JNIEXPORT void JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongConstructor(JNIEnv *env, jclass,
        jclass cls, jobject receiver, jstring input) {
    jmethodID ctor = env->GetMethodID(cls, "<init>", "(Ljava/lang/String;)V");
    if (!ctor) return;
    jvalue arg = {};
    arg.l = input;
    env->CallVoidMethodA(receiver, ctor, &arg);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Nonvirtual(JNIEnv *env, jclass,
        jclass base, jobject receiver, jint input) {
    jmethodID method = env->GetMethodID(base, "value", "(I)I");
    if (!method) return 0;
    jvalue arg = {};
    arg.i = input;
    jint virtual_value = env->CallIntMethodA(receiver, method, &arg);
    if (env->ExceptionCheck()) return 0;
    jint base_value = env->CallNonvirtualIntMethodA(receiver, base, method, &arg);
    return virtual_value * 100 + base_value;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongNonvirtual(JNIEnv *env, jclass,
        jclass base, jclass wrong, jobject receiver) {
    jmethodID method = env->GetMethodID(base, "value", "(I)I");
    if (!method) return 0;
    jvalue arg = {};
    return env->CallNonvirtualIntMethodA(receiver, wrong, method, &arg);
}

/* Both direct ellipsis and the C++ JNI wrapper's va_list path must
 * preserve register classes, stack spills and C default promotions. */
extern "C" JNIEXPORT jdouble JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Variadic(JNIEnv *env, jclass cls, jstring input) {
    jmethodID method = env->GetStaticMethodID(cls, "arm64VariadicTarget",
            "(IIIIIIDDDDDDDDDFLjava/lang/String;)D");
    if (!method) return -1.0;
    jdouble direct = env->functions->CallStaticDoubleMethod(env, cls, method,
            1, 2, 3, 4, 5, 6,
            1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 0.5, input);
    if (direct != 385.0) return -2.0;
    return env->CallStaticDoubleMethod(cls, method,
            1, 2, 3, 4, 5, 6,
            1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 0.5, input);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64LocalRefs(JNIEnv *env, jclass, jobject input) {
    // Exceed the live-reference table size in total, but not concurrently.
    for (int i = 0; i < 600; ++i) {
        jobject copy = env->NewLocalRef(input);
        if (!copy || !env->IsSameObject(copy, input)) return -1;
        env->DeleteLocalRef(copy);
    }
    env->DeleteLocalRef(nullptr);
    return 600;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64DeletedRef(JNIEnv *env, jclass, jobject input) {
    jobject copy = env->NewLocalRef(input);
    if (!copy) return JNI_FALSE;
    env->DeleteLocalRef(copy);
    // No intervening allocations: a stale handle must be rejected.
    return env->IsSameObject(copy, input);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64FindClass(JNIEnv *env, jclass cls, jclass array_cls) {
    jclass app = env->FindClass("com/afw/sample/PlayerActivity");
    if (!app || !env->IsSameObject(app, cls)) return JNI_FALSE;
    jclass array = env->FindClass("[Lcom/afw/sample/PlayerActivity;");
    if (!array || !env->IsSameObject(array, array_cls)) return JNI_FALSE;
    jclass string = env->FindClass("java/lang/String");
    if (!string) return JNI_FALSE;
    env->DeleteLocalRef(app);
    env->DeleteLocalRef(array);
    env->DeleteLocalRef(string);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64MissingClass(JNIEnv *env, jclass) {
    return env->FindClass("com/afw/sample/MissingArm64ClassProbe");
}

/* Exercise pending-exception recovery without changing the Java caller. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ExceptionRecovery(JNIEnv *env, jclass, jstring input) {
    jclass cls = env->GetObjectClass(input);
    jmethodID bad = env->GetMethodID(cls, "missingMethodForArm64Probe", "()I");
    if (bad || !env->ExceptionCheck()) return -1;
    jthrowable missing = env->ExceptionOccurred();
    if (!missing) return -2;
    env->DeleteLocalRef(missing); // valid even with a pending exception
    env->ExceptionClear();
    if (env->ExceptionCheck() || env->ExceptionOccurred()) return -3;

    jmethodID char_at = env->GetMethodID(cls, "charAt", "(I)C");
    if (!char_at) return -4;
    jvalue arg = {};
    arg.i = 999;
    env->CallCharMethodA(input, char_at, &arg);
    if (!env->ExceptionCheck()) return -5;
    jthrowable ex = env->ExceptionOccurred();
    if (!ex) return -6;
    env->ExceptionClear();
    if (env->Throw(ex) != JNI_OK || !env->ExceptionCheck()) return -7;
    env->ExceptionClear();
    env->DeleteLocalRef(ex);

    if (env->FindClass("com/afw/sample/MissingArm64RecoveryClass") ||
        !env->ExceptionCheck()) return -8;
    env->ExceptionClear();

    jclass exception = env->FindClass("java/lang/IllegalArgumentException");
    if (!exception || env->ThrowNew(exception, "native recovery") != JNI_OK ||
        !env->ExceptionCheck()) return -9;
    env->ExceptionClear();
    env->DeleteLocalRef(exception);
    return env->GetStringLength(input);
}

extern "C" JNIEXPORT void JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ThrowNew(JNIEnv *env, jclass) {
    jclass exception = env->FindClass("java/lang/IllegalArgumentException");
    if (exception) env->ThrowNew(exception, "native propagation");
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ArrayTypes(JNIEnv *env, jclass, jobjectArray arrays) {
    if (env->GetArrayLength(arrays) != 9) return -1;
    int count = 0;
    for (int round = 0; round < 16; ++round) {
        for (jsize i = 0; i < 9; ++i) {
            jobject item = env->GetObjectArrayElement(arrays, i);
            if (!item || env->GetArrayLength(static_cast<jarray>(item)) != i + 1)
                return -2;
            env->DeleteLocalRef(item);
            ++count;
        }
    }
    return count;
}

/* Separate exported functions intentionally cross Java/native call frames. */
static jobject arm64_saved_global;
static jobject arm64_deleted_global;

extern "C" JNIEXPORT jboolean JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64GlobalSave(JNIEnv *env, jclass, jobject input) {
    if (arm64_saved_global) return JNI_FALSE;
    arm64_saved_global = env->NewGlobalRef(input);
    return arm64_saved_global != nullptr && env->NewGlobalRef(nullptr) == nullptr;
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64GlobalGet(JNIEnv *env, jclass, jobject expected) {
    if (!arm64_saved_global || !env->IsSameObject(arm64_saved_global, expected)) return nullptr;
    jclass cls = env->GetObjectClass(arm64_saved_global);
    jmethodID equals = env->GetMethodID(cls, "equals", "(Ljava/lang/Object;)Z");
    jvalue arg = {};
    arg.l = arm64_saved_global;
    if (!equals || !env->CallBooleanMethodA(expected, equals, &arg)) return nullptr;
    env->DeleteLocalRef(env->NewLocalRef(arm64_saved_global));
    return arm64_saved_global;
}

extern "C" JNIEXPORT void JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64GlobalDelete(JNIEnv *env, jclass) {
    arm64_deleted_global = arm64_saved_global;
    env->DeleteGlobalRef(arm64_saved_global);
    env->DeleteGlobalRef(nullptr);
    arm64_saved_global = nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64GlobalStale(JNIEnv *env, jclass, jobject expected) {
    return env->IsSameObject(arm64_deleted_global, expected);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64Fields(JNIEnv *env, jclass,
        jobject input, jstring text) {
    jclass cls = env->GetObjectClass(input);
    if (!cls) return -1;
    int count = 0;
#define AFW_FIELD_TEST(Name, Sig, Value) do { \
    jfieldID f = env->GetFieldID(cls, "v" #Name, Sig); \
    jfieldID s = env->GetStaticFieldID(cls, "s" #Name, Sig); \
    if (!f || !s) return -2; \
    env->Set##Name##Field(input, f, Value); \
    env->SetStatic##Name##Field(cls, s, Value); \
    if (env->Get##Name##Field(input, f) != Value || \
        env->GetStatic##Name##Field(cls, s) != Value) return -3; \
    count += 2; \
} while (0)
    AFW_FIELD_TEST(Boolean, "Z", JNI_TRUE);
    AFW_FIELD_TEST(Byte, "B", static_cast<jbyte>(-17));
    AFW_FIELD_TEST(Char, "C", static_cast<jchar>(0x1234));
    AFW_FIELD_TEST(Short, "S", static_cast<jshort>(-1234));
    AFW_FIELD_TEST(Int, "I", -987654);
    AFW_FIELD_TEST(Long, "J", INT64_C(0x123456789abcdef));
    AFW_FIELD_TEST(Float, "F", -1.25f);
    AFW_FIELD_TEST(Double, "D", 3.125);
#undef AFW_FIELD_TEST
    jfieldID f = env->GetFieldID(cls, "vObject", "Ljava/lang/String;");
    jfieldID s = env->GetStaticFieldID(cls, "sObject", "Ljava/lang/String;");
    if (!f || !s) return -4;
    env->SetObjectField(input, f, text);
    env->SetStaticObjectField(cls, s, text);
    if (!env->IsSameObject(env->GetObjectField(input, f), text) ||
        !env->IsSameObject(env->GetStaticObjectField(cls, s), text)) return -5;
    return count + 2;
}

extern "C" JNIEXPORT void JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongField(JNIEnv *env, jclass, jobject input) {
    jclass cls = env->GetObjectClass(input);
    jfieldID field = env->GetFieldID(cls, "vInt", "I");
    if (field) env->SetLongField(input, field, 123);
}

extern "C" JNIEXPORT void JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongFieldObject(JNIEnv *env, jclass,
        jobject input, jobject value) {
    jclass cls = env->GetObjectClass(input);
    jfieldID field = env->GetFieldID(cls, "vObject", "Ljava/lang/String;");
    if (field) env->SetObjectField(input, field, value);
}

/* Actual registered methods: deliberately not JNI-exported symbols. */
static jint JNICALL registered_zero(JNIEnv *, jclass) { return 314; }
static jint JNICALL registered_int(JNIEnv *env, jobject self, jint arg) {
    jclass cls = env->GetObjectClass(self);
    jfieldID f = cls ? env->GetFieldID(cls, "value", "I") : nullptr;
    return f ? env->GetIntField(self, f) + arg : -1;
}
static jdouble JNICALL registered_double(JNIEnv *, jclass, jint a, jdouble b) {
    return a + b;
}
static jstring JNICALL registered_string(JNIEnv *, jclass, jstring str) {
    return str;
}
static void JNICALL registered_void(JNIEnv *env, jclass cls) {
    jfieldID field = env->GetStaticFieldID(cls, "flag", "I");
    if (field) env->SetStaticIntField(cls, field, 99);
}

/* Distinct weights catch register/stack permutation, including the
 * differing integer register capacities of SysV and AAPCS64. */
static jdouble JNICALL registered_spills(JNIEnv *env, jclass,
        jint a, jdouble p, jint b, jdouble q, jint c, jdouble r,
        jint d, jdouble s, jint e, jdouble t, jint f, jdouble u,
        jint g, jdouble v, jint h, jdouble w, jint i, jdouble x,
        jfloat y, jobject obj) {
    return a + 2*b + 3*c + 4*d + 5*e + 6*f + 7*g + 8*h + 9*i +
           p + 2*q + 3*r + 4*s + 5*t + 6*u + 7*v + 8*w + 9*x +
           4*y + (obj && env->GetArrayLength(static_cast<jarray>(obj)) == 3 ? 100 : -100);
}
static jfloat JNICALL registered_float(JNIEnv *, jclass, jfloat value) { return value; }
static jlong JNICALL registered_long(JNIEnv *, jclass, jlong value) { return value; }
static jbyte JNICALL registered_byte(JNIEnv *, jclass, jbyte value) { return value; }
static jboolean JNICALL registered_bool(JNIEnv *, jclass, jboolean value) { return value; }
static jobject JNICALL registered_array(JNIEnv *, jclass, jobject array) { return array; }
static jobject JNICALL registered_bad_return(JNIEnv *, jclass, jobject wrong) { return wrong; }

static jint JNICALL registered_retire(JNIEnv *env, jclass cls) {
    // Retire the binding while its own guest invocation is still active.
    jclass other = env->FindClass("com/afw/sample/PlayerActivity$Arm64SecondRegistered");
    if (!other || env->UnregisterNatives(other) != JNI_OK) return -2;
    env->DeleteLocalRef(other);
    jclass large = env->FindClass("com/afw/sample/PlayerActivity$Arm64LargeRegistered");
    if (!large || env->UnregisterNatives(large) != JNI_OK) return -3;
    env->DeleteLocalRef(large);
    if (env->UnregisterNatives(cls) != JNI_OK) return -1;
    return 1234;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64WrongUnregister(JNIEnv *env, jclass) {
    jclass unrelated = env->FindClass("java/lang/String");
    return unrelated ? env->UnregisterNatives(unrelated) : JNI_ERR;
}

/* Resolve member IDs in one invocation, release the lookup class and
 * exercise the IDs later with fresh local references. */
static jmethodID persistent_concat;
static jfieldID persistent_int;
static jfieldID persistent_object;
static jfieldID persistent_static;

extern "C" JNIEXPORT jboolean JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64SaveMembers(JNIEnv *env, jclass,
        jstring text, jobject fields) {
    jclass str = env->GetObjectClass(text);
    jclass cls = env->GetObjectClass(fields);
    if (!str || !cls) return JNI_FALSE;
    persistent_concat = env->GetMethodID(str, "concat", "(Ljava/lang/String;)Ljava/lang/String;");
    persistent_int = env->GetFieldID(cls, "vInt", "I");
    persistent_object = env->GetFieldID(cls, "vObject", "Ljava/lang/String;");
    persistent_static = env->GetStaticFieldID(cls, "sInt", "I");
    env->DeleteLocalRef(str);
    env->DeleteLocalRef(cls);
    return persistent_concat && persistent_int && persistent_object && persistent_static;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64UseMembers(JNIEnv *env, jclass,
        jstring text, jstring suffix, jobject fields) {
    jclass str = env->GetObjectClass(text);
    jclass cls = env->GetObjectClass(fields);
    if (!str || !cls || env->GetMethodID(str, "concat", "(Ljava/lang/String;)Ljava/lang/String;") != persistent_concat ||
        env->GetFieldID(cls, "vInt", "I") != persistent_int) return nullptr;
    env->SetIntField(fields, persistent_int, 2468);
    env->SetStaticIntField(cls, persistent_static, 1357);
    env->SetObjectField(fields, persistent_object, suffix);
    if (env->GetIntField(fields, persistent_int) != 2468 ||
        env->GetStaticIntField(cls, persistent_static) != 1357 ||
        !env->IsSameObject(env->GetObjectField(fields, persistent_object), suffix)) return nullptr;
    jvalue arg = {};
    arg.l = suffix;
    return static_cast<jstring>(env->CallObjectMethodA(text, persistent_concat, &arg));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64MisuseMember(JNIEnv *env, jclass, jobject wrong) {
    return env->GetIntField(wrong, persistent_int);
}
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64ForgedMember(JNIEnv *env, jclass, jobject fields) {
    return env->GetIntField(fields, reinterpret_cast<jfieldID>(UINT64_C(0xaf6600000000ffff)));
}

// Match the observed real Conscrypt registration count in one JNI call.
static jint JNICALL registered_large(JNIEnv *, jclass, jint value) { return value + 288; }
static jint JNICALL registered_second_a(JNIEnv *, jclass) { return 765; }
static jint JNICALL registered_second_b(JNIEnv *, jclass, jint n) { return n + 432; }

static JavaVM *arm64_loaded_vm;
static jclass arm64_cleanup_class;
static jfieldID arm64_cleanup_count;
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env = nullptr;
    if (reserved || !vm || vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK || !env)
        return JNI_ERR;
    JavaVM *from_env = nullptr;
    if (env->GetJavaVM(&from_env) != JNI_OK || from_env != vm) return JNI_ERR;
    jclass cls = env->FindClass("com/afw/sample/PlayerActivity");
    if (!cls) return JNI_ERR;
    env->DeleteLocalRef(cls);
    jclass owner = env->FindClass("com/afw/sample/PlayerActivity$Arm64Registered");
    if (!owner) return JNI_ERR;
    const JNINativeMethod methods[] = {
        {"zero", "()I", reinterpret_cast<void *>(registered_zero)},
        {"plus", "(I)I", reinterpret_cast<void *>(registered_int)},
        {"mixed", "(ID)D", reinterpret_cast<void *>(registered_double)},
        {"identity", "(Ljava/lang/String;)Ljava/lang/String;", reinterpret_cast<void *>(registered_string)},
        {"setFlag", "()V", reinterpret_cast<void *>(registered_void)},
        {"spills", "(IDIDIDIDIDIDIDIDIDFLjava/lang/Object;)D", reinterpret_cast<void *>(registered_spills)},
        {"floatBits", "(F)F", reinterpret_cast<void *>(registered_float)},
        {"longBits", "(J)J", reinterpret_cast<void *>(registered_long)},
        {"byteBits", "(B)B", reinterpret_cast<void *>(registered_byte)},
        {"boolBits", "(Z)Z", reinterpret_cast<void *>(registered_bool)},
        {"arrayIdentity", "([I)[I", reinterpret_cast<void *>(registered_array)},
        {"wrongReturn", "(Ljava/lang/Object;)[I", reinterpret_cast<void *>(registered_bad_return)},
        {"retire", "()I", reinterpret_cast<void *>(registered_retire)}
    };
    arm64_cleanup_count = env->GetStaticFieldID(owner, "unloadCount", "I");
    if (!arm64_cleanup_count) return JNI_ERR;
    arm64_cleanup_class = static_cast<jclass>(env->NewGlobalRef(owner));
    if (!arm64_cleanup_class) return JNI_ERR;
    if (env->RegisterNatives(owner, methods, sizeof methods / sizeof methods[0]) != JNI_OK) return JNI_ERR;
    env->DeleteLocalRef(owner);
    jclass other = env->FindClass("com/afw/sample/PlayerActivity$Arm64SecondRegistered");
    if (!other) return JNI_ERR;
    const JNINativeMethod first[] = {{"secondA", "()I", reinterpret_cast<void *>(registered_second_a)}};
    const JNINativeMethod second[] = {{"secondB", "(I)I", reinterpret_cast<void *>(registered_second_b)}};
    if (env->RegisterNatives(other, first, 1) != JNI_OK ||
        env->RegisterNatives(other, second, 1) != JNI_OK) return JNI_ERR;
    env->DeleteLocalRef(other);
    jclass large = env->FindClass("com/afw/sample/PlayerActivity$Arm64LargeRegistered");
    if (!large) return JNI_ERR;
    char names[288][16];
    JNINativeMethod many[288];
    for (int i = 0; i < 288; ++i) {
        // Fixed-width decimal names avoid adding a printf import to this
        // ABI test. All table pointers remain valid until registration returns.
        char *name = names[i];
        name[0] = 'p'; name[1] = 'r'; name[2] = 'o'; name[3] = 'b'; name[4] = 'e';
        name[5] = static_cast<char>('0' + i / 100);
        name[6] = static_cast<char>('0' + (i / 10) % 10);
        name[7] = static_cast<char>('0' + i % 10);
        name[8] = 0;
        many[i] = {name, "(I)I", reinterpret_cast<void *>(registered_large)};
    }
    if (env->RegisterNatives(large, many, 288) != JNI_OK) return JNI_ERR;
    env->DeleteLocalRef(large);
    arm64_loaded_vm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved) {
    JNIEnv *env = nullptr;
    if (reserved || vm != arm64_loaded_vm ||
        vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK ||
        !env || !arm64_cleanup_class || !arm64_cleanup_count) return;
    // The callback has no app declaring loader; use the class captured
    // during OnLoad, not FindClass on an application class.
    jint count = env->GetStaticIntField(arm64_cleanup_class, arm64_cleanup_count);
    env->SetStaticIntField(arm64_cleanup_class, arm64_cleanup_count, count + 1);
    env->DeleteGlobalRef(arm64_cleanup_class);
    arm64_cleanup_class = nullptr;
    arm64_cleanup_count = nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_afw_sample_PlayerActivity_nativeArm64LoadedVM(JNIEnv *env, jclass) {
    JavaVM *vm = nullptr;
    JNIEnv *current = nullptr;
    if (!arm64_loaded_vm || env->GetJavaVM(&vm) != JNI_OK || vm != arm64_loaded_vm ||
        vm->GetEnv(reinterpret_cast<void **>(&current), JNI_VERSION_1_6) != JNI_OK ||
        current != env) return JNI_FALSE;
    return JNI_TRUE;
}

/* These methods are never passed to RegisterNatives by JNI_OnLoad.
 * Test nested-class escaping, literal underscore and overload descriptors. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_add_1one(JNIEnv *, jclass, jint n) {
    return n + 1;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_overloaded__I(JNIEnv *, jclass, jint n) {
    return n + 100;
}
extern "C" JNIEXPORT jlong JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_overloaded__J(JNIEnv *, jclass, jlong n) {
    return n + 200;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Exports_arrayLength___3I(JNIEnv *env, jobject, jintArray array) {
    return env->GetArrayLength(array);
}

/* More than 16 named methods in one class: exercise real-library batch sizing. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe0(JNIEnv *, jclass) { return 1000; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe1(JNIEnv *, jclass) { return 1001; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe2(JNIEnv *, jclass) { return 1002; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe3(JNIEnv *, jclass) { return 1003; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe4(JNIEnv *, jclass) { return 1004; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe5(JNIEnv *, jclass) { return 1005; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe6(JNIEnv *, jclass) { return 1006; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe7(JNIEnv *, jclass) { return 1007; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe8(JNIEnv *, jclass) { return 1008; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe9(JNIEnv *, jclass) { return 1009; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe10(JNIEnv *, jclass) { return 1010; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe11(JNIEnv *, jclass) { return 1011; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe12(JNIEnv *, jclass) { return 1012; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe13(JNIEnv *, jclass) { return 1013; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe14(JNIEnv *, jclass) { return 1014; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe15(JNIEnv *, jclass) { return 1015; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe16(JNIEnv *, jclass) { return 1016; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe17(JNIEnv *, jclass) { return 1017; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe18(JNIEnv *, jclass) { return 1018; }

extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64ManyExports_probe19(JNIEnv *, jclass) { return 1019; }


/* Same class and library mix explicit registration with a named export.
 * The explicit zero() binding must win over this deliberately different
 * symbol, while namedOnly() must be bound through the export path. */
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Registered_zero(JNIEnv *, jclass) {
    return -999;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_afw_sample_PlayerActivity_00024Arm64Registered_namedOnly(JNIEnv *, jclass, jint n) {
    return n + 77;
}
