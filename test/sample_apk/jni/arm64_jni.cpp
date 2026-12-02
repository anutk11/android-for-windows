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
