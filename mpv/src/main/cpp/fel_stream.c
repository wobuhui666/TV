#include "fel_stream.h"

#include <dlfcn.h>
#include <limits.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

// Use only the header-only validator and mapper. The libavutil 61 DOVI
// structures here match FongMi/FFmpeg@1527cdfef55a59559a4028c660e0843e4495a235.
// All allocations and parser calls must stay in that build of libffmpeg.so.
#include <libplacebo/utils/libav.h>

_Static_assert(LIBAVUTIL_VERSION_MAJOR == 61, "Unexpected DOVI metadata ABI");

// FongMi's public libavcodec/dovi_rpu_parser.h extension.
typedef struct AVDOVIRpuParser AVDOVIRpuParser;
static struct {
    void *library;
    unsigned (*avcodec_version)(void);
    unsigned (*avutil_version)(void);
    AVDOVIDecoderConfigurationRecord *(*av_dovi_alloc)(size_t *);
    AVDOVIRpuParser *(*av_dovi_rpu_parser_alloc)(const AVDOVIDecoderConfigurationRecord *);
    int (*av_dovi_rpu_parser_parse)(AVDOVIRpuParser *, const uint8_t *, size_t, AVDOVIMetadata **);
    void (*av_dovi_rpu_parser_flush)(AVDOVIRpuParser *);
    void (*av_dovi_rpu_parser_free)(AVDOVIRpuParser **);
    void (*av_free)(void *);
} ff;
static pthread_once_t once = PTHREAD_ONCE_INIT;

static void load_ffmpeg(void) {
    void *handle = dlopen("libffmpeg.so", RTLD_NOW | RTLD_LOCAL);
    if (!handle) return;
#define LOAD(name) if (!(ff.name = dlsym(handle, #name))) goto fail
    LOAD(avcodec_version);
    LOAD(avutil_version);
    LOAD(av_dovi_alloc);
    LOAD(av_dovi_rpu_parser_alloc);
    LOAD(av_dovi_rpu_parser_parse);
    LOAD(av_dovi_rpu_parser_flush);
    LOAD(av_dovi_rpu_parser_free);
    LOAD(av_free);
#undef LOAD
    if (ff.avcodec_version() != AV_VERSION_INT(63, 24, 101) ||
        ff.avutil_version() != AV_VERSION_INT(61, 19, 100))
        goto fail;
    ff.library = handle;
    return;
fail:
    dlclose(handle);
}

typedef struct {
    uint8_t *data;
    size_t capacity, size;
    unsigned parameter_sets;
    int vcl_type;
} Layer;

struct FelStream {
    AVDOVIRpuParser *parser;
    Layer base, el;
    bool configured, need_keyframe, combined;
};

FelStream *fel_stream_create(int width, int height, bool combined) {
    if (width <= 0 || height <= 0) return NULL;
    pthread_once(&once, load_ffmpeg);
    if (!ff.library) return NULL;
    FelStream *stream = calloc(1, sizeof(*stream));
    if (!stream) return NULL;
    AVDOVIDecoderConfigurationRecord *config = ff.av_dovi_alloc(NULL);
    if (config) {
        config->dv_version_major = 1;
        config->dv_profile = 7;
        config->rpu_present_flag = config->bl_present_flag = config->el_present_flag = 1;
        config->dv_bl_signal_compatibility_id = 6;
        stream->parser = ff.av_dovi_rpu_parser_alloc(config);
        ff.av_free(config);
    }
    if (!stream->parser) {
        free(stream);
        return NULL;
    }
    stream->need_keyframe = true;
    stream->combined = combined;
    // The BDMV reader supplied both VPS/SPS/PPS sets in the format.
    stream->configured = combined;
    return stream;
}

void fel_stream_flush(FelStream *stream) {
    if (!stream) return;
    ff.av_dovi_rpu_parser_flush(stream->parser);
    stream->need_keyframe = true;
}

void fel_stream_destroy(FelStream *stream) {
    if (!stream) return;
    ff.av_dovi_rpu_parser_free(&stream->parser);
    free(stream->base.data);
    free(stream->el.data);
    free(stream);
}

// The public parser checks RPU syntax but disables CRC checking. Verify the
// unescaped payload including its CRC-32/MPEG-2, excluding 7c 01 19 and 80.
static bool valid_rpu_crc(const uint8_t *nal, size_t size) {
    // FFmpeg unescapes the RBSP before trimming padding after the stop bit.
    // Walk back over both raw trailing zeros and escaped 00 00 03 00 runs.
    while (size && !nal[size - 1]) {
        --size;
        if (size >= 3 && nal[size - 1] == 3 && !nal[size - 2] && !nal[size - 3]) --size;
    }
    if (size < 9 || nal[2] != 0x19 || nal[size - 1] != 0x80) return false;
    uint32_t crc = UINT32_MAX;
    for (size_t i = 3; i < size - 1; ++i) {
        if (nal[i] == 3 && !nal[i - 1] && !nal[i - 2] && nal[i + 1] <= 3) continue;
        crc ^= (uint32_t)nal[i] << 24;
        for (int bit = 0; bit < 8; ++bit)
            crc = (crc << 1) ^ ((crc >> 31) ? 0x04c11db7u : 0);
    }
    return crc == 0;
}

// Match pl_map_avdovi_metadata without linking the separate libavutil.so.
// The validator checks all offsets and lengths before this function runs.
static void map_luminance(struct pl_hdr_metadata *hdr, const AVDOVIMetadata *metadata) {
    const AVDOVIColorMetadata *color = av_dovi_get_color(metadata);
    if (color->source_max_pq > color->source_min_pq) {
        hdr->min_luma = pl_hdr_rescale(PL_HDR_PQ, PL_HDR_NITS, color->source_min_pq / 4095.0f);
        hdr->max_luma = pl_hdr_rescale(PL_HDR_PQ, PL_HDR_NITS, color->source_max_pq / 4095.0f);
    }
    for (int i = 0; i < metadata->num_ext_blocks; ++i) {
        const AVDOVIDmData *block = av_dovi_get_ext(metadata, i);
        if (block->level != 1) continue;
        hdr->max_pq_y = block->l1.max_pq / 4095.0f;
        hdr->avg_pq_y = block->l1.avg_pq / 4095.0f;
        break;
    }
}

static bool map_rpu(FelStream *stream, const uint8_t *nal, size_t size,
                    FelMetadata *output) {
    if (!nal || !valid_rpu_crc(nal, size)) return false;
    AVDOVIMetadata *metadata = NULL;
    int bytes = ff.av_dovi_rpu_parser_parse(stream->parser, nal, size, &metadata);
    if (bytes > 0 && pl_avdovi_metadata_valid(metadata, (size_t)bytes, 10)) {
        const AVDOVIRpuDataHeader *header = av_dovi_get_header(metadata);
        if (header->vdr_rpu_profile == 1 && header->vdr_bit_depth == 12 &&
            header->el_bit_depth == 10 && !header->bl_video_full_range_flag) {
            pl_map_dovi_metadata(&output->dovi, metadata);
            map_luminance(&output->hdr, metadata);
        }
    }
    ff.av_free(metadata);
    // The mapper also rejects disabled residuals and trivial LINEAR_DZ (MEL).
    return output->dovi.nlq_active;
}

// Both three- and four-byte start codes contain the same 00 00 01 suffix.
static const uint8_t *next_nal(const uint8_t *start, const uint8_t *end) {
    if (end - start < 3) return NULL;
    const uint8_t *p = start + 2;
    while ((p = memchr(p, 1, end - p))) {
        if (!p[-1] && !p[-2]) return p + 1;
        ++p;
    }
    return NULL;
}

static bool valid_header(const uint8_t *nal, size_t size) {
    // Both decoders receive independent, single-layer HEVC streams.
    return size >= 2 && !(nal[0] & 0x81) && nal[1] > 0 && nal[1] < 8;
}

// DolbyVisionCombiningTrackOutput appends a second independent HEVC picture
// after the BL instead of wrapping EL NALs in type 63. Only use these boundaries
// when csd-0 also contained both parameter-set groups in that order.
static bool starts_picture(const uint8_t *nal, size_t size) {
    int type = nal[0] >> 1;
    return (type >= 32 && type <= 35) || type == 39 ||
           (type < 32 && size >= 3 && (nal[2] & 0x80));
}

int fel_retain_base(uint8_t *input, int size, bool keep_rpu) {
    if (!input || size <= 0) return 0;
    const uint8_t *end = input + size;
    const uint8_t *second = NULL, *rpu = NULL;
    size_t rpu_size = 0;
    bool picture = false;
    for (const uint8_t *nal = next_nal(input, end); nal;) {
        const uint8_t *next = next_nal(nal, end);
        const uint8_t *tail = next ? next - 3 : end;
        const size_t length = tail - nal;
        if (!valid_header(nal, length)) return 0;
        int type = nal[0] >> 1;
        if (!second && picture && (starts_picture(nal, length) || type == 62)) {
            second = nal - 3;
            if (second > input && !second[-1]) --second;
        }
        if (type < 32) picture = true;
        if (type == 62 && second && keep_rpu) {
            rpu = nal - 3;
            rpu_size = tail - rpu;
        }
        nal = next;
    }
    if (!second) return size;
    int base_size = (int)(second - input);
    if (rpu) memmove(input + base_size, rpu, rpu_size);
    return base_size + (int)rpu_size;
}

static bool append_nal(Layer *layer, const uint8_t *nal, size_t size) {
    int type = nal[0] >> 1;
    if (type < 32) {
        if (size < 3 || (type > 9 && type < 16) || type > 21) return false;
        // One picture per PTS, possibly split into several slices.
        bool first_slice = (nal[2] & 0x80) != 0;
        if (first_slice != (layer->vcl_type < 0) ||
            (!first_slice && layer->vcl_type != type)) return false;
        layer->vcl_type = type;
    } else if (type <= 34) {
        if (size < 3 || layer->vcl_type >= 0) return false;
        layer->parameter_sets |= 1u << (type - 32);
    }
    if (size > INT_MAX - 4 || layer->size > INT_MAX - 4 - size) return false;
    size_t needed = layer->size + 4 + size;
    if (needed > layer->capacity) {
        size_t capacity = needed + needed / 4;
        uint8_t *data = realloc(layer->data, capacity);
        if (!data) return false;
        layer->data = data;
        layer->capacity = capacity;
    }
    uint8_t *dst = layer->data + layer->size;
    memcpy(dst, "\x00\x00\x00\x01", 4);
    memcpy(dst + 4, nal, size);
    layer->size = needed;
    return true;
}

static bool split_access_unit(FelStream *stream, const uint8_t *input, int size,
                              FelMetadata *metadata) {
    Layer *base = &stream->base, *el = &stream->el;
    base->size = el->size = 0;
    base->parameter_sets = el->parameter_sets = 0;
    base->vcl_type = el->vcl_type = -1;
    const uint8_t *end = input + size;
    const uint8_t *nal = next_nal(input, end);
    if (!nal) return false;
    for (const uint8_t *p = input; p < nal - 3; ++p)
        if (*p) return false;

    // Apply FongMi's dovi_split rules in one pass over the Media3 Annex B AU.
    // UNSPEC63 wraps an HEVC NAL. UNSPEC62 goes to the parser with its original
    // two-byte header and emulation-prevention bytes, never to either codec.
    const uint8_t *rpu = NULL;
    size_t rpu_size = 0;
    Layer *current = base;
    while (nal) {
        const uint8_t *next = next_nal(nal, end);
        const uint8_t *boundary = next ? next - 3 : end;
        const uint8_t *tail = boundary;
        while (tail > nal && !tail[-1]) --tail;
        size_t length = tail - nal;
        if (!valid_header(nal, length)) return false;
        int type = nal[0] >> 1;
        if (type == 62) {
            if (rpu) return false;
            rpu = nal;
            rpu_size = boundary - nal;
        } else if (type == 63) {
            if (stream->combined || !valid_header(nal + 2, length - 2) || (nal[2] >> 1) >= 62 ||
                !append_nal(el, nal + 2, length - 2)) return false;
        } else {
            if (stream->combined && base->vcl_type >= 0 && starts_picture(nal, length)) current = el;
            if (!append_nal(current, nal, length)) return false;
        }
        nal = next;
    }
    if (base->vcl_type < 0 || el->vcl_type < 0) return false;
    if (!stream->configured && el->parameter_sets != 7) return false; // VPS, SPS, PPS
    if (stream->need_keyframe && (base->vcl_type < 16 || el->vcl_type < 16)) return false;
    return map_rpu(stream, rpu, rpu_size, metadata);
}

bool fel_stream_split(FelStream *stream, const uint8_t *input, int size, int64_t pts_us,
                      FelSample *output) {
    (void)pts_us; // RPU references follow decode order, the caller pairs outputs by PTS.
    if (!output) return false;
    *output = (FelSample){0};
    if (!stream || !input || size <= 0 ||
        !split_access_unit(stream, input, size, &output->metadata)) {
        fel_stream_flush(stream);
        *output = (FelSample){0};
        return false;
    }
    stream->configured = true;
    stream->need_keyframe = false;
    output->base = stream->base.data;
    output->el = stream->el.data;
    output->base_size = (int)stream->base.size;
    output->el_size = (int)stream->el.size;
    return true;
}
