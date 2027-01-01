#include <android/native_window_jni.h>
#include <jni.h>
#include <android/log.h>
#include <libplacebo/colorspace.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "fel_gpu.h"
#include "fel_stream.h"

// Decode order can differ from presentation order. Never reuse an RPU from
// another frame, even when the decoder delayed or skipped a picture.
enum { MAX_PENDING = 64 };

typedef struct {
    bool valid;
    int64_t pts_us;
    FelMetadata metadata;
} Pending;

typedef struct {
    FelStream *stream;
    FelGpu *gpu;
    Pending pending[MAX_PENDING];
} Session;

#define FEL(method) Java_com_fongmi_android_tv_player_exo_FelNative_##method

JNIEXPORT jlong JNICALL FEL(nativeCreate)(JNIEnv *env, jobject owner, jint width, jint height,
                                             jboolean combined) {
    (void)env;
    (void)owner;
    Session *session = calloc(1, sizeof(*session));
    if (!session) return 0;
    session->stream = fel_stream_create(width, height, combined);
    if (!session->stream) {
        free(session);
        return 0;
    }
    return (jlong)(intptr_t)session;
}

JNIEXPORT jint JNICALL FEL(nativeRetainBase)(JNIEnv *env, jclass type, jobject buffer,
                                             jint size, jboolean keep_rpu) {
    (void)type;
    if (!buffer || size <= 0 || (*env)->GetDirectBufferCapacity(env, buffer) < size) return 0;
    return fel_retain_base((*env)->GetDirectBufferAddress(env, buffer), size, keep_rpu);
}

JNIEXPORT jboolean JNICALL FEL(nativeSurface)(JNIEnv *env, jobject owner, jlong handle,
                                              jobject surface, jboolean hdr) {
    (void)owner;
    Session *session = (Session *)(intptr_t)handle;
    if (!session) return JNI_FALSE;
    if (session->gpu) fel_gpu_destroy(session->gpu);
    session->gpu = NULL;
    if (!surface) return JNI_TRUE;
    ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
    if (!window) return JNI_FALSE;
    session->gpu = fel_gpu_create(window, hdr);
    ANativeWindow_release(window);
    return session->gpu != NULL;
}

static Pending *find(Session *session, int64_t pts_us) {
    for (int i = 0; i < MAX_PENDING; i++) {
        Pending *entry = &session->pending[i];
        if (entry->valid && entry->pts_us == pts_us) return entry;
    }
    return NULL;
}

JNIEXPORT jlong JNICALL FEL(nativeSplit)(JNIEnv *env, jobject owner, jlong handle,
                                          jobject buffer, jint offset, jint size, jlong pts_us,
                                          jobject enhancement) {
    (void)owner;
    Session *session = (Session *)(intptr_t)handle;
    if (!session || offset < 0 || size <= 0 || !buffer || !enhancement ||
        (*env)->GetDirectBufferCapacity(env, buffer) < (jlong)offset + size ||
        find(session, pts_us)) return 0;
    Pending *slot = NULL;
    for (int i = 0; i < MAX_PENDING; i++) {
        if (!session->pending[i].valid) {
            slot = &session->pending[i];
            break;
        }
    }
    if (!slot) return 0;
    uint8_t *input = (*env)->GetDirectBufferAddress(env, buffer);
    uint8_t *el = (*env)->GetDirectBufferAddress(env, enhancement);
    if (!input || !el) return 0;
    FelSample sample = {0};
    if (!fel_stream_split(session->stream, input + offset, size, pts_us, &sample) ||
        !sample.metadata.dovi.nlq_active || !sample.base || !sample.el ||
        sample.base_size <= 0 || sample.base_size > size || sample.el_size <= 0 ||
        sample.el_size > (*env)->GetDirectBufferCapacity(env, enhancement)) return 0;

    // Both outputs and the metadata are valid. Only now replace the codec input.
    memcpy(el, sample.el, sample.el_size);
    memmove(input + offset, sample.base, sample.base_size);
    slot->metadata = sample.metadata;
    slot->pts_us = pts_us;
    slot->valid = true;
    return ((jlong)sample.base_size << 32) | sample.el_size;
}

// P010 U and V are overlapping views. Android may omit the last V word
// from the U view, so check that both views cover their last visible sample.
static bool planes(JNIEnv *env, FelPlaneSet *out, jobject y, jobject u, jobject v,
                   jint width, jint height, jint y_stride, jint uv_stride) {
    if (!y || !u || !v || width <= 0 || height <= 0 || width > 8192 || height > 8192 ||
        ((width | height | y_stride | uv_stride) & 1) ||
        y_stride < 2 * width || uv_stride < 2 * width) return false;
    const int64_t y_size = (int64_t)(height - 1) * y_stride + width * 2;
    const int64_t c_size = (int64_t)(height / 2 - 1) * uv_stride + width * 2 - 2;
    if ((*env)->GetDirectBufferCapacity(env, y) < y_size ||
        (*env)->GetDirectBufferCapacity(env, u) < c_size ||
        (*env)->GetDirectBufferCapacity(env, v) < c_size) return false;
    __android_log_print(ANDROID_LOG_INFO, "FelGpu", "trace capacity accepted");
    out->y = (*env)->GetDirectBufferAddress(env, y);
    out->uv = (*env)->GetDirectBufferAddress(env, u);
    if (!out->y || !out->uv || out->uv + 2 != (*env)->GetDirectBufferAddress(env, v)) return false;
    __android_log_print(ANDROID_LOG_INFO, "FelGpu", "trace pointers accepted");
    out->y_stride = y_stride;
    out->uv_stride = uv_stride;
    out->width = width;
    out->height = height;
    return true;
}

JNIEXPORT jboolean JNICALL FEL(nativeDraw)(
        JNIEnv *env, jobject owner, jlong handle, jlong pts_us, jlong release_ns,
        jobject by, jobject bu, jobject bv, jint bw, jint bh, jint by_stride, jint buv_stride,
        jobject ey, jobject eu, jobject ev, jint ew, jint eh, jint ey_stride, jint euv_stride) {
    (void)owner;
    Session *session = (Session *)(intptr_t)handle;
    if (!session || !session->gpu) return JNI_FALSE;
    Pending *slot = find(session, pts_us);
    if (!slot) return JNI_FALSE;
    slot->valid = false;
    __android_log_print(ANDROID_LOG_INFO, "FelGpu", "trace draw entered");
    FelPlaneSet base, el;
    return planes(env, &base, by, bu, bv, bw, bh, by_stride, buv_stride) &&
           planes(env, &el, ey, eu, ev, ew, eh, ey_stride, euv_stride) &&
           fel_gpu_draw(session->gpu, &base, &el, &slot->metadata, release_ns);
}

JNIEXPORT void JNICALL FEL(nativeDiscard)(JNIEnv *env, jobject owner, jlong handle, jlong pts_us) {
    (void)env;
    (void)owner;
    Session *session = (Session *)(intptr_t)handle;
    Pending *slot = session ? find(session, pts_us) : NULL;
    if (slot) slot->valid = false;
}

JNIEXPORT void JNICALL FEL(nativeFlush)(JNIEnv *env, jobject owner, jlong handle) {
    (void)env;
    (void)owner;
    Session *session = (Session *)(intptr_t)handle;
    if (!session) return;
    memset(session->pending, 0, sizeof(session->pending));
    fel_stream_flush(session->stream);
}

JNIEXPORT void JNICALL FEL(nativeRelease)(JNIEnv *env, jobject owner, jlong handle) {
    (void)env;
    (void)owner;
    Session *session = (Session *)(intptr_t)handle;
    if (!session) return;
    if (session->gpu) fel_gpu_destroy(session->gpu);
    fel_stream_destroy(session->stream);
    free(session);
}
