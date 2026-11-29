/*
 * X20/Mali offscreen-to-default framebuffer regression using the actual libmpv.
 * Build with NDK clang, pinned mpv headers, -lmpv -lEGL -lGLESv3 and
 * -Wl,--allow-shlib-undefined. Run with the bundled libraries on LD_LIBRARY_PATH
 * and the synthetic hevc10.mkv fixture as argv[1]. No Android application/JVM
 * is needed because hardware interop and audio output are disabled.
 *
 * Baseline: black final framebuffer, GL_OUT_OF_MEMORY (0x505), exit 1.
 * Fixed: colored output, no GL errors, exit 0.
 * MPV_PROBE_FLUSH=1 injects the diagnostic flush into an unpatched library.
 */
#include <EGL/egl.h>
#include <GLES3/gl32.h>
#include <mpv/client.h>
#include <mpv/render_gl.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static unsigned int draws;
static void (*original_draw)(GLenum, GLint, GLsizei);

static void trace_draw(GLenum mode, GLint first, GLsizei count)
{
    GLint framebuffer;
    glGetIntegerv(GL_FRAMEBUFFER_BINDING, &framebuffer);
    if (!framebuffer && getenv("MPV_PROBE_FLUSH"))
        glFlush();
    original_draw(mode, first, count);
    draws++;
}

static void *get_proc(void *context, const char *name)
{
    void *address = (void *)eglGetProcAddress(name);
    if (!strcmp(name, "glDrawArrays")) {
        original_draw = address;
        return trace_draw;
    }
    return address;
}

static void option(mpv_handle *mpv, const char *key, const char *value)
{
    if (mpv_set_option_string(mpv, key, value) < 0) {
        fprintf(stderr, "Rejected option: %s\n", key);
        exit(2);
    }
}

int main(int argc, char **argv)
{
    if (argc != 2) {
        fprintf(stderr, "Usage: mpv-gles-submission HEVC10_FIXTURE\n");
        return 2;
    }
    setbuf(stdout, NULL);
    EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLint major, minor, count;
    if (!eglInitialize(display, &major, &minor))
        return 2;
    EGLint attributes[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE
    };
    EGLConfig config;
    eglChooseConfig(display, attributes, &config, 1, &count);
    if (!count)
        return 2;
    EGLint context_attributes[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    EGLContext context = eglCreateContext(display, config, EGL_NO_CONTEXT, context_attributes);
    EGLint surface_attributes[] = {EGL_WIDTH, 1280, EGL_HEIGHT, 720, EGL_NONE};
    EGLSurface surface = eglCreatePbufferSurface(display, config, surface_attributes);
    if (!eglMakeCurrent(display, surface, surface, context))
        return 2;
    printf("GPU: %s / %s\n", glGetString(GL_RENDERER), glGetString(GL_VERSION));

    mpv_handle *mpv = mpv_create();
    option(mpv, "config", "no");
    option(mpv, "profile", "fast");
    option(mpv, "vo", "libmpv");
    option(mpv, "hwdec", "no");
    option(mpv, "gpu-hwdec-interop", "no");
    option(mpv, "ao", "null");
    option(mpv, "idle", "yes");
    option(mpv, "fbo-format", "rgba8");
    option(mpv, "osd-level", "0");
    if (mpv_initialize(mpv) < 0)
        return 2;
    mpv_opengl_init_params init = {.get_proc_address = get_proc};
    mpv_render_param parameters[] = {
        {MPV_RENDER_PARAM_API_TYPE, MPV_RENDER_API_TYPE_OPENGL},
        {MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &init}, {0}
    };
    mpv_render_context *renderer;
    if (mpv_render_context_create(&renderer, mpv, parameters) < 0)
        return 2;
    const char *command[] = {"loadfile", argv[1], NULL};
    mpv_command(mpv, command);
    for (int i = 0; i < 400; i++) {
        mpv_wait_event(mpv, 0.01);
        if (mpv_render_context_update(renderer) & MPV_RENDER_UPDATE_FRAME) {
            mpv_opengl_fbo framebuffer = {.fbo = 0, .w = 1280, .h = 720};
            int flip = 0;
            mpv_render_param frame[] = {
                {MPV_RENDER_PARAM_OPENGL_FBO, &framebuffer},
                {MPV_RENDER_PARAM_FLIP_Y, &flip}, {0}
            };
            mpv_render_context_render(renderer, frame);
            mpv_render_context_report_swap(renderer);
        }
    }
    unsigned char pixel[4] = {0};
    glReadPixels(425, 240, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
    GLenum error = glGetError();
    printf("draws=%u sample=%u,%u,%u,%u error=0x%x\n", draws,
           pixel[0], pixel[1], pixel[2], pixel[3], error);
    bool passed = draws > 8 && error == GL_NO_ERROR && pixel[1] > 100;
    mpv_render_context_free(renderer);
    mpv_terminate_destroy(mpv);
    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroySurface(display, surface);
    eglDestroyContext(display, context);
    eglTerminate(display);
    return passed ? 0 : 1;
}
