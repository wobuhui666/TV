#ifndef FONGMI_FEL_STREAM_H
#define FONGMI_FEL_STREAM_H

#include <stdbool.h>
#include <stdint.h>
#include <libplacebo/colorspace.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct FelStream FelStream;

typedef struct {
    struct pl_dovi_metadata dovi;
    struct pl_hdr_metadata hdr;
} FelMetadata;

typedef struct {
    const uint8_t *base, *el;
    int base_size, el_size;
    FelMetadata metadata;
} FelSample;

FelStream *fel_stream_create(int width, int height, bool combined);

// For Media3 BDMV pairs, remove the second HEVC picture before HEVC fallback.
int fel_retain_base(uint8_t *input, int size, bool keep_rpu);

// Submit one Annex B access unit at a time in decoding order. Both byte ranges
// belong to the stream until the next split. Metadata can be copied by value.
// False means the caller must fall back, including for a minimal enhancement layer.
bool fel_stream_split(FelStream *stream, const uint8_t *input, int size, int64_t pts_us,
                      FelSample *output);

// A seek discards inherited RPU mappings. The codecs retain their parameter sets.
void fel_stream_flush(FelStream *stream);
void fel_stream_destroy(FelStream *stream);

#ifdef __cplusplus
}
#endif

#endif
