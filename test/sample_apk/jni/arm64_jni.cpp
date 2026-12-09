/*
 * arm64_jni.cpp - Genuine ARM64 (aarch64-linux-android24) JNI shared library
 * packaged inside sample_music_app.apk at lib/arm64-v8a/libarm64_jni.so and
 * executed in-process on x86_64 Windows by src/arm64_emu.c (zero VM).
 */
#include <jni.h>
#include <stdint.h>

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
