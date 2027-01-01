#ifndef TV_FEL_GPU_H
#define TV_FEL_GPU_H

#include <android/native_window.h>
#include <stdbool.h>
#include <stdint.h>

struct pl_dovi_metadata;
typedef struct FelGpu FelGpu;

// P010 planes start at the visible crop. Strides are in bytes.
typedef struct {
    const uint8_t *y, *uv;
    int y_stride, uv_stride, width, height;
} FelPlaneSet;

// Serialize calls for a given renderer. The renderer retains its own window reference.
FelGpu *fel_gpu_create(ANativeWindow *window, bool hdr);

// The codec buffers can be released on return. release_ns is a monotonic timestamp,
// or non-positive to present immediately.
bool fel_gpu_draw(FelGpu *gpu, const FelPlaneSet *base, const FelPlaneSet *el,
                  const struct pl_dovi_metadata *metadata, int64_t release_ns);
void fel_gpu_destroy(FelGpu *gpu);

#endif
