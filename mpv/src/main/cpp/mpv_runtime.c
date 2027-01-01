/*
 * Runtime selection for the retained libplayer.so JNI bridge. Both mpv builds
 * export the same public client ABI used here (include/mpv/client.h). No mpv
 * object or allocation crosses versions. Java selects a table only while the
 * native player is idle, after the previous event and destroy threads ended.
 */
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdint.h>
#include <stdbool.h>

typedef struct mpv_handle mpv_handle;
typedef struct mpv_node mpv_node;
typedef struct mpv_event mpv_event;

#define MPV_FUNCTIONS(X) \
    X(int, initialize, (mpv_handle *h), (h)) \
    X(void, wakeup, (mpv_handle *h), (h)) \
    X(int, command, (mpv_handle *h, const char **args), (h, args)) \
    X(int, command_node, (mpv_handle *h, mpv_node *args, mpv_node *out), (h, args, out)) \
    X(void, free_node_contents, (mpv_node *node), (node)) \
    X(void, free, (void *data), (data)) \
    X(int, set_option, (mpv_handle *h, const char *name, int format, void *value), (h, name, format, value)) \
    X(int, set_option_string, (mpv_handle *h, const char *name, const char *value), (h, name, value)) \
    X(int, set_property, (mpv_handle *h, const char *name, int format, void *value), (h, name, format, value)) \
    X(int, get_property, (mpv_handle *h, const char *name, int format, void *value), (h, name, format, value)) \
    X(int, observe_property, (mpv_handle *h, uint64_t id, const char *name, int format), (h, id, name, format)) \
    X(mpv_event *, wait_event, (mpv_handle *h, double timeout), (h, timeout)) \
    X(const char *, event_name, (int id), (id)) \
    X(const char *, error_string, (int error), (error)) \
    X(int, event_to_node, (mpv_node *out, mpv_event *event), (out, event)) \
    X(int, request_log_messages, (mpv_handle *h, const char *level), (h, level))

typedef struct {
    void *library;
    void *ffmpeg;
    mpv_handle *(*create)(void);
    void (*terminate_destroy)(mpv_handle *);
#define DECLARE(result, name, params, args) result (*name) params;
    MPV_FUNCTIONS(DECLARE)
#undef DECLARE
} Runtime;

static Runtime compat, fongmi;
static Runtime *active;
static mpv_handle *player;
static jobject osd;
static jobject app;

#define FORWARD(result, name, params, args) result mpv_##name params { return active->name args; }
MPV_FUNCTIONS(FORWARD)
#undef FORWARD

mpv_handle *mpv_create(void) {
    player = active->create();
    return player;
}

void mpv_terminate_destroy(mpv_handle *handle) {
    active->terminate_destroy(handle);
    player = NULL;
}

// The new build has its own combined libffmpeg.so. Neither the bridge's FFmpeg
// nor Media3's split FFmpeg owns the Java VM reference for this separate copy.
static bool init_ffmpeg(JNIEnv *env, jobject context, void *library) {
    int (*set_vm)(void *, void *) = dlsym(library, "av_jni_set_java_vm");
    int (*set_context)(void *, void *) = dlsym(library, "av_jni_set_android_app_ctx");
    JavaVM *vm = NULL;
    if (!set_vm || !set_context || (*env)->GetJavaVM(env, &vm) || set_vm(vm, NULL) < 0)
        return false;
    if (!app)
        app = (*env)->NewGlobalRef(env, context);
    return app && set_context(app, NULL) >= 0;
}

static bool select_runtime(JNIEnv *env, jobject context, Runtime *target, const char *path) {
    if (!target->library) {
        void *library = dlopen(path, RTLD_NOW | RTLD_LOCAL);
        if (!library) {
            __android_log_print(ANDROID_LOG_WARN, "MpvRuntime", "Cannot load %s: %s", path, dlerror());
            return false;
        }
        Runtime functions = {.library = library};
#define LOAD(result, name, params, args) \
        functions.name = dlsym(library, "mpv_" #name); \
        if (!functions.name) goto fail;
        LOAD(mpv_handle *, create, (void), ())
        LOAD(void, terminate_destroy, (mpv_handle *), ())
        MPV_FUNCTIONS(LOAD)
#undef LOAD
        if (target == &fongmi) {
            // libmpv_fongmi.so keeps the official split FFmpeg dependency under
            // libffmpeg.so. Keep this handle resident before mpv creates a decoder.
            functions.ffmpeg = dlopen("libffmpeg.so", RTLD_NOW | RTLD_LOCAL);
            if (!functions.ffmpeg || !init_ffmpeg(env, context, functions.ffmpeg))
                goto fail;
        }
        // Keep both handles resident. mpv and FFmpeg can retain worker TLS.
        *target = functions;
        goto ready;
fail:
        dlclose(library);
        __android_log_print(ANDROID_LOG_WARN, "MpvRuntime", "Cannot initialize %s", path);
        return false;
    }
ready:
    active = target;
    return true;
}

JNIEXPORT jint JNICALL
Java_com_fongmi_android_tv_player_mpv_MpvNativeFeatures_selectRuntimeNative(
        JNIEnv *env, jclass type, jobject context, jboolean modern) {
    (void)type;
    if (player) return -1;
    if (osd) {
        (*env)->DeleteGlobalRef(env, osd);
        osd = NULL;
    }
    if (modern && select_runtime(env, context, &fongmi, "libmpv_fongmi.so"))
        return 1;
    if ((*env)->ExceptionCheck(env)) return -1;
    return select_runtime(env, context, &compat, "libmpv_compat.so") ? 0 : -1;
}

JNIEXPORT jboolean JNICALL
Java_com_fongmi_android_tv_player_mpv_MpvNativeFeatures_setOsdSurfaceNative(
        JNIEnv *env, jclass type, jobject surface) {
    (void)type;
    if (!player) return JNI_FALSE;
    jobject next = surface ? (*env)->NewGlobalRef(env, surface) : NULL;
    if (surface && !next) return JNI_FALSE;
    int64_t wid = (intptr_t)next;
    // MPV_FORMAT_INT64 = 4. mpv retains this Java Surface until the option
    // has been replaced or the core has terminated.
    if (active->set_option(player, "android-osd-wid", 4, &wid) < 0) {
        if (next) (*env)->DeleteGlobalRef(env, next);
        return JNI_FALSE;
    }
    if (osd) (*env)->DeleteGlobalRef(env, osd);
    osd = next;
    return JNI_TRUE;
}
