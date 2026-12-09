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
