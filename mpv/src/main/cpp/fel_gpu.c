#include "fel_gpu.h"

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <android/log.h>
#include <libplacebo/dispatch.h>
#include <libplacebo/log.h>
#include <libplacebo/opengl.h>
#include <libplacebo/renderer.h>
#include <stdlib.h>
#include <string.h>

#ifndef EGL_GL_COLORSPACE_BT2020_PQ_EXT
#define EGL_GL_COLORSPACE_BT2020_PQ_EXT 0x3340
#endif

#define TAG "FelGpu"

struct FelGpu {
    ANativeWindow *window;
    EGLDisplay display;
    EGLConfig config;
    EGLContext context;
    EGLSurface surface;
    PFNEGLPRESENTATIONTIMEANDROIDPROC presentation_time;
    bool hdr;
    pl_log log;
    pl_opengl gl;
    pl_renderer renderer;
    uint8_t *upload;
    size_t upload_capacity;
    pl_fmt formats[2];
    pl_tex base[2], enhancement[2], target;
};

// Bind only for the duration of a call. The playback thread can be shared
// with other renderers, and shutdown may run on a different thread.
typedef struct {
    EGLDisplay display;
    EGLContext context;
    EGLSurface draw, read;
} EglBinding;

static EglBinding save_binding(void) {
    return (EglBinding) {
        .display = eglGetCurrentDisplay(),
        .context = eglGetCurrentContext(),
        .draw = eglGetCurrentSurface(EGL_DRAW),
        .read = eglGetCurrentSurface(EGL_READ),
    };
}

static bool restore_binding(FelGpu *gpu, EglBinding previous) {
    if (previous.context == EGL_NO_CONTEXT || previous.context == gpu->context) {
        return eglMakeCurrent(gpu->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    }
    return eglMakeCurrent(previous.display, previous.draw, previous.read, previous.context);
}

static bool bind_surface(FelGpu *gpu, EGLSurface surface) {
    return eglMakeCurrent(gpu->display, surface, surface, gpu->context);
}

void fel_gpu_destroy(FelGpu *gpu) {
    if (!gpu) return;
    if (gpu->gl) {
        EglBinding previous = save_binding();
        EGLSurface scratch = EGL_NO_SURFACE;
        // The Surface may already have been abandoned by its consumer.
        bool current = bind_surface(gpu, gpu->surface) || bind_surface(gpu, EGL_NO_SURFACE);
        if (!current) {
            const EGLint attrs[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
            scratch = eglCreatePbufferSurface(gpu->display, gpu->config, attrs);
            current = scratch != EGL_NO_SURFACE && bind_surface(gpu, scratch);
        }
        if (current) {
            pl_renderer_destroy(&gpu->renderer);
            pl_tex_destroy(gpu->gl->gpu, &gpu->target);
            for (int i = 0; i < 2; i++) {
                pl_tex_destroy(gpu->gl->gpu, &gpu->base[i]);
                pl_tex_destroy(gpu->gl->gpu, &gpu->enhancement[i]);
            }
            pl_opengl_destroy(&gpu->gl);
            restore_binding(gpu, previous);
        } else {
            // Never run GL destructors against another renderer's context.
            __android_log_print(ANDROID_LOG_ERROR, TAG, "Lost EGL context during cleanup");
        }
        if (scratch != EGL_NO_SURFACE) eglDestroySurface(gpu->display, scratch);
    }
    pl_log_destroy(&gpu->log);
    if (gpu->surface != EGL_NO_SURFACE) eglDestroySurface(gpu->display, gpu->surface);
    if (gpu->context != EGL_NO_CONTEXT) eglDestroyContext(gpu->display, gpu->context);
    if (gpu->display != EGL_NO_DISPLAY) eglTerminate(gpu->display);
    free(gpu->upload);
    ANativeWindow_release(gpu->window);
    free(gpu);
}

static void placebo_log(void *priv, enum pl_log_level level, const char *message) {
    (void) priv;
    __android_log_write(level <= PL_LOG_ERR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, TAG, message);
}

static bool wrap_window(FelGpu *gpu) {
    EGLint w, h;
    if (!eglQuerySurface(gpu->display, gpu->surface, EGL_WIDTH, &w) ||
        !eglQuerySurface(gpu->display, gpu->surface, EGL_HEIGHT, &h) || w <= 0 || h <= 0) {
        return false;
    }
    if (gpu->target && gpu->target->params.w == w && gpu->target->params.h == h) return true;
    pl_tex_destroy(gpu->gl->gpu, &gpu->target);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    pl_tex target = pl_opengl_wrap(gpu->gl->gpu, pl_opengl_wrap_params(.width = w, .height = h));
    if (!target) return false;
    pl_fmt fmt = target->params.format;
    const int depth = gpu->hdr ? 10 : 8;
    if (!target->params.renderable || fmt->num_components < 3 ||
        fmt->component_depth[0] < depth || fmt->component_depth[1] < depth ||
        fmt->component_depth[2] < depth) {
        pl_tex_destroy(gpu->gl->gpu, &target);
        return false;
    }
    gpu->target = target;
    return true;
}

static bool init_placebo(FelGpu *gpu) {
    gpu->log = pl_log_create(PL_API_VER, pl_log_params(
        .log_cb = placebo_log, .log_level = PL_LOG_WARN));
    if (!gpu->log) return false;
    gpu->gl = pl_opengl_create(gpu->log, pl_opengl_params(
        .get_proc_addr = eglGetProcAddress,
        .egl_display = gpu->display,
        .egl_context = gpu->context));
    if (!gpu->gl || gpu->gl->major < 3) return false;
    for (int i = 0; i < 2; i++) {
        // Prefer filterable R16/RG16. GLES 3 devices without EXT_texture_norm16
        // can use R16UI/RG16UI, which libplacebo normalizes in its sampler.
        pl_fmt fmt = pl_find_fmt(gpu->gl->gpu, PL_FMT_UNORM, i + 1, 16, 16,
                                 PL_FMT_CAP_SAMPLEABLE | PL_FMT_CAP_LINEAR);
        if (!fmt) fmt = pl_find_fmt(gpu->gl->gpu, PL_FMT_UINT, i + 1, 16, 16, PL_FMT_CAP_SAMPLEABLE);
        if (!fmt) return false;
        gpu->formats[i] = fmt;
    }
    gpu->renderer = pl_renderer_create(gpu->log, gpu->gl->gpu);
    return gpu->renderer && wrap_window(gpu);
}

static bool init_window(FelGpu *gpu) {
    EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display == EGL_NO_DISPLAY || !eglInitialize(display, NULL, NULL)) return false;
    gpu->display = display;
    const char *extensions = eglQueryString(display, EGL_EXTENSIONS);
    if (gpu->hdr && (!extensions || !strstr(extensions, "EGL_EXT_gl_colorspace_bt2020_pq"))) {
        return false;
    }
    if (extensions && strstr(extensions, "EGL_ANDROID_presentation_time")) {
        gpu->presentation_time = (PFNEGLPRESENTATIONTIMEANDROIDPROC)
            eglGetProcAddress("eglPresentationTimeANDROID");
    }
    // Media3 timestamps every frame. Fail before the first access unit is consumed.
    if (!gpu->presentation_time) return false;
    EGLint bits = gpu->hdr ? 10 : 8;
    const EGLint config_attrs[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
        EGL_RED_SIZE, bits, EGL_GREEN_SIZE, bits, EGL_BLUE_SIZE, bits,
        EGL_ALPHA_SIZE, gpu->hdr ? 2 : 8, EGL_NONE,
    };
    EGLint count;
    if (!eglChooseConfig(display, config_attrs, &gpu->config, 1, &count) || count != 1) return false;
    const EGLint context_attrs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    gpu->context = eglCreateContext(display, gpu->config, EGL_NO_CONTEXT, context_attrs);
    if (gpu->context == EGL_NO_CONTEXT) return false;

    // Android EGL chooses the native pixel format. Leave the SurfaceHolder's
    // requested size intact and re-query it on each frame.
    const EGLint pq_attrs[] = {EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_BT2020_PQ_EXT, EGL_NONE};
    gpu->surface = eglCreateWindowSurface(display, gpu->config, gpu->window, gpu->hdr ? pq_attrs : NULL);
    if (gpu->surface == EGL_NO_SURFACE) return false;
    EGLint actual;
    if (gpu->hdr && (!eglQuerySurface(display, gpu->surface, EGL_GL_COLORSPACE_KHR, &actual) ||
                     actual != EGL_GL_COLORSPACE_BT2020_PQ_EXT)) return false;

    EglBinding previous = save_binding();
    if (!bind_surface(gpu, gpu->surface)) return false;
    bool ready = init_placebo(gpu);
    return restore_binding(gpu, previous) && ready;
}

FelGpu *fel_gpu_create(ANativeWindow *window, bool hdr) {
    if (!window) return NULL;
    FelGpu *gpu = calloc(1, sizeof(*gpu));
    if (!gpu) return NULL;
    ANativeWindow_acquire(window);
    gpu->window = window;
    gpu->hdr = hdr;
    if (init_window(gpu)) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "FEL textures %s/%s, output %s",
                            gpu->formats[0]->name, gpu->formats[1]->name, hdr ? "BT.2020 PQ" : "SDR");
        return gpu;
    }
    fel_gpu_destroy(gpu);
    if (!hdr) return NULL;
    __android_log_print(ANDROID_LOG_INFO, TAG, "BT.2020 PQ surface unavailable, trying SDR");
    return fel_gpu_create(window, false);
}

static bool upload_layer(FelGpu *gpu, pl_tex textures[2], const FelPlaneSet *src,
                         struct pl_frame *frame) {
    pl_gpu device = gpu->gl->gpu;
    if (src->width <= 0 || src->height <= 0 ||
        (uint32_t) src->width > device->limits.max_tex_2d_dim ||
        (uint32_t) src->height > device->limits.max_tex_2d_dim) return false;
    for (int i = 0; i < 2; i++) {
        const uint8_t *pixels = i ? src->uv : src->y;
        int stride = i ? src->uv_stride : src->y_stride;
        int w = i ? (src->width + 1) / 2 : src->width;
        int h = i ? (src->height + 1) / 2 : src->height;
        int bytes = i ? 4 : 2;
        if (!pixels || stride / bytes < w || stride % bytes || (size_t) stride > SIZE_MAX / h) {
            return false;
        }
        if (!pl_tex_recreate(device, &textures[i], pl_tex_params(
                .w = w, .h = h, .format = gpu->formats[i],
                .sampleable = true, .host_writable = true))) return false;
        // Some GLES implementations stall when given codec-owned shared memory.
        // Upload from a single reusable plane. Without a callback pl_tex_upload
        // consumes the CPU data synchronously, so the next plane can reuse it.
        size_t row = (size_t) w * bytes;
        size_t size = row * h; // bounded by the stride check above
        if (size > gpu->upload_capacity) {
            uint8_t *upload = realloc(gpu->upload, size);
            if (!upload) return false;
            gpu->upload = upload;
            gpu->upload_capacity = size;
        }
        if (row == (size_t) stride) {
            memcpy(gpu->upload, pixels, size);
        } else {
            for (int y = 0; y < h; ++y)
                memcpy(gpu->upload + y * row, pixels + (size_t) y * stride, row);
        }
        if (!pl_tex_upload(device, pl_tex_transfer_params(
                .tex = textures[i], .row_pitch = row, .ptr = gpu->upload))) return false;
    }
    *frame = (struct pl_frame) {
        .num_planes = 2,
        .planes = {
            {.texture = textures[0], .components = 1, .component_mapping = {PL_CHANNEL_Y}},
            {.texture = textures[1], .components = 2, .component_mapping = {PL_CHANNEL_CB, PL_CHANNEL_CR}},
        },
        .crop = {0, 0, src->width, src->height},
        .repr = {
            .sys = PL_COLOR_SYSTEM_BT_2020_NC,
            .levels = PL_COLOR_LEVELS_LIMITED, .alpha = PL_ALPHA_NONE,
            .bits = {.sample_depth = 16, .color_depth = 10, .bit_shift = 6},
        },
        .color = pl_color_space_hdr10,
    };
    pl_frame_set_chroma_location(frame, PL_CHROMA_TOP_LEFT);
    return true;
}

static void check_composition(void *priv, const struct pl_render_info *info) {
    // In the pinned FongMi API 373, merging the EL subshader adds this step
    // to the dispatched pass. A failed merge can still render a BL-only image.
    pl_shader_info shader = info->pass->shader;
    for (int i = 0; i < shader->num_steps; i++) {
        if (strcmp(shader->steps[i], "enhancement layer") == 0) {
            *(bool *) priv = true;
            return;
        }
    }
}

static bool render(FelGpu *gpu, const FelPlaneSet *base, const FelPlaneSet *el,
                   const FelMetadata *metadata) {
    struct pl_frame source, enhancement, target;
    if (!wrap_window(gpu) || !upload_layer(gpu, gpu->base, base, &source) ||
        !upload_layer(gpu, gpu->enhancement, el, &enhancement)) return false;
    source.repr.sys = PL_COLOR_SYSTEM_DOLBYVISION;
    source.repr.dovi = &metadata->dovi;
    source.color.hdr = metadata->hdr;
    // The BL carries limited-range PQ. NLQ offsets use the entire EL code range.
    enhancement.repr.levels = PL_COLOR_LEVELS_FULL;
    source.enhancement_layer = &enhancement;

    int depth = gpu->target->params.format->component_depth[0];
    pl_frame_from_swapchain(&target, &(struct pl_swapchain_frame) {
        .fbo = gpu->target, .flipped = true,
        .color_repr = {
            .sys = PL_COLOR_SYSTEM_RGB, .levels = PL_COLOR_LEVELS_FULL, .alpha = PL_ALPHA_NONE,
            .bits = {.sample_depth = depth, .color_depth = depth},
        },
        .color_space = gpu->hdr ? pl_color_space_hdr10 : pl_color_space_srgb,
    });
    pl_rect2df_aspect_copy(&target.crop, &source.crop, 0.0f);
    bool composed = false;
    struct pl_render_params params = pl_render_fast_params;
    params.info_callback = check_composition;
    params.info_priv = &composed;
    return pl_render_image(gpu->renderer, &source, &target, &params) && composed &&
           !(pl_renderer_get_errors(gpu->renderer).errors & PL_RENDER_ERR_SAMPLING) &&
           !pl_gpu_is_failed(gpu->gl->gpu);
}

bool fel_gpu_draw(FelGpu *gpu, const FelPlaneSet *base, const FelPlaneSet *el,
                  const FelMetadata *metadata, int64_t release_ns) {
    if (!gpu || !base || !el || !metadata || !metadata->dovi.nlq_active) return false;
    // Check the actual codec crops too. The EL sampler assumes integer scale ratios.
    bool full = el->width == base->width && el->height == base->height;
    bool half = el->width * 2LL == base->width && el->height * 2LL == base->height;
    if (!full && !half) return false;
    // Missing DM can leave placeholder chroma offsets outside the normalized
    // code range in the pinned parser. Never present those frames as black.
    for (int i = 0; i < 3; ++i) {
        float offset = metadata->dovi.nonlinear_offset[i];
        if (offset < 0.0f || offset > 1.0f) return false;
    }
    EglBinding previous = save_binding();
    if (!bind_surface(gpu, gpu->surface)) return false;
    bool ok = render(gpu, base, el, metadata);
    if (ok) {
        ok = gpu->presentation_time(gpu->display, gpu->surface, release_ns > 0 ? release_ns : 0);
    }
    if (ok) ok = eglSwapBuffers(gpu->display, gpu->surface);
    return restore_binding(gpu, previous) && ok;
}
