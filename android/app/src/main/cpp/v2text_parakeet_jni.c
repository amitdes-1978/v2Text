// JNI bridge for NVIDIA Parakeet (TDT) via whisper.cpp's parakeet implementation.
// Parakeet v3 covers English and 24 other European languages (no Hindi/Gujarati);
// language is detected by the model, there is no language parameter.
#include <jni.h>
#include <android/log.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "parakeet.h"

#define TAG "v2text-parakeet"

JNIEXPORT jlong JNICALL
Java_com_v2text_app_engine_ParakeetNative_initContext(JNIEnv *env, jclass clazz, jstring path) {
    (void) clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    struct parakeet_context_params cp = parakeet_context_default_params();
    cp.use_gpu = false;
    struct parakeet_context *ctx = parakeet_init_from_file_with_params(p, cp);
    if (!ctx) __android_log_print(ANDROID_LOG_WARN, TAG, "parakeet_init failed for %s", p);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return (jlong) ctx;
}

JNIEXPORT void JNICALL
Java_com_v2text_app_engine_ParakeetNative_freeContext(JNIEnv *env, jclass clazz, jlong ptr) {
    (void) env; (void) clazz;
    if (ptr) parakeet_free((struct parakeet_context *) ptr);
}

// Returns "<t0_ms>\t<t1_ms>\t<text>\n" per segment as UTF-8 bytes, or null on failure.
JNIEXPORT jbyteArray JNICALL
Java_com_v2text_app_engine_ParakeetNative_transcribe(JNIEnv *env, jclass clazz, jlong ptr, jint threads, jfloatArray audio) {
    (void) clazz;
    struct parakeet_context *ctx = (struct parakeet_context *) ptr;
    if (!ctx) return NULL;
    struct parakeet_full_params p = parakeet_full_default_params(PARAKEET_SAMPLING_GREEDY);
    p.n_threads = threads;
    p.no_context = true;
    jsize n = (*env)->GetArrayLength(env, audio);
    jfloat *samples = (*env)->GetFloatArrayElements(env, audio, NULL);
    int rc = parakeet_full(ctx, p, samples, n);
    (*env)->ReleaseFloatArrayElements(env, audio, samples, JNI_ABORT);
    if (rc != 0) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "parakeet_full failed: %d", rc);
        return NULL;
    }
    int segs = parakeet_full_n_segments(ctx);
    size_t cap = 64;
    for (int i = 0; i < segs; i++) cap += strlen(parakeet_full_get_segment_text(ctx, i)) + 48;
    char *buf = (char *) malloc(cap);
    if (!buf) return NULL;
    size_t off = 0;
    for (int i = 0; i < segs; i++) {
        // segment t0/t1 are mel frames of PARAKEET_HOP_LENGTH (160) samples = 10 ms at 16 kHz
        long long t0 = (long long) parakeet_full_get_segment_t0(ctx, i) * 10;
        long long t1 = (long long) parakeet_full_get_segment_t1(ctx, i) * 10;
        off += (size_t) snprintf(buf + off, cap - off, "%lld\t%lld\t%s\n", t0, t1, parakeet_full_get_segment_text(ctx, i));
    }
    jbyteArray out = (*env)->NewByteArray(env, (jsize) off);
    (*env)->SetByteArrayRegion(env, out, 0, (jsize) off, (const jbyte *) buf);
    free(buf);
    return out;
}
