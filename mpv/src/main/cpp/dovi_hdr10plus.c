#include <dlfcn.h>
#include <errno.h>
#include <jni.h>
#include <limits.h>
#include <pthread.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

/*
 * Public ABI prefixes from FongMi/FFmpeg@1527cdfef55a59559a4028c660e0843e4495a235
 * (libavcodec/{bsf,codec_par,codec_id,defs,packet}.h and libavutil/{dovi_meta,pixfmt}.h).
 * The APK pins that build in third_party/mpv/mpv-android-fongmi-52555150091.json.
 * FFmpeg allocates all its objects. Never pass these to Media3's split libraries.
 */
enum {
    AVMEDIA_TYPE_VIDEO = 0,
    AV_CODEC_ID_HEVC = 172,
    AV_CODEC_ID_AV1 = 222,
    AVCOL_TRC_SMPTE2084 = 16,
    AV_INPUT_BUFFER_PADDING_SIZE = 64
};
enum AVPacketSideDataType { AV_PKT_DATA_DOVI_CONF = 29 };
typedef struct AVPacketSideData AVPacketSideData;
typedef struct AVRational { int num, den; } AVRational;
typedef struct AVCodecParameters {
    int codec_type, codec_id;
    uint32_t codec_tag;
    uint8_t *extradata;
    int extradata_size;
    AVPacketSideData *coded_side_data;
    int nb_coded_side_data, format;
    int64_t bit_rate;
    int bits_per_coded_sample, bits_per_raw_sample, profile, level, width, height;
    AVRational sample_aspect_ratio, framerate;
    int field_order, color_range, color_primaries, color_trc;
} AVCodecParameters;
typedef struct AVBSFContext {
    const struct AVClass *av_class;
    const struct AVBitStreamFilter *filter;
    void *priv_data;
    AVCodecParameters *par_in, *par_out;
    AVRational time_base_in, time_base_out;
} AVBSFContext;
typedef struct AVPacket {
    struct AVBufferRef *buf;
    int64_t pts, dts;
    uint8_t *data;
    int size;
} AVPacket;
typedef struct AVDOVIDecoderConfigurationRecord {
    uint8_t dv_version_major, dv_version_minor, dv_profile, dv_level;
    uint8_t rpu_present_flag, el_present_flag, bl_present_flag;
    uint8_t dv_bl_signal_compatibility_id, dv_md_compression;
} AVDOVIDecoderConfigurationRecord;

_Static_assert(offsetof(AVCodecParameters, color_trc) == (sizeof(void *) == 8 ? 108 : 92),
               "Unexpected AVCodecParameters layout");
_Static_assert(offsetof(AVPacket, data) == 24, "Unexpected AVPacket layout");

#define FFMPEG_API(X) \
    X(unsigned, avcodec_version, (void)) \
    X(unsigned, avutil_version, (void)) \
    X(int, av_bsf_list_parse_str, (const char *, AVBSFContext **)) \
    X(int, av_bsf_init, (AVBSFContext *)) \
    X(int, av_bsf_send_packet, (AVBSFContext *, AVPacket *)) \
    X(int, av_bsf_receive_packet, (AVBSFContext *, AVPacket *)) \
    X(void, av_bsf_flush, (AVBSFContext *)) \
    X(void, av_bsf_free, (AVBSFContext **)) \
    X(AVPacket *, av_packet_alloc, (void)) \
    X(int, av_new_packet, (AVPacket *, int)) \
    X(void, av_packet_unref, (AVPacket *)) \
    X(void, av_packet_free, (AVPacket **)) \
    X(AVDOVIDecoderConfigurationRecord *, av_dovi_alloc, (size_t *)) \
    X(AVPacketSideData *, av_packet_side_data_add, \
      (AVPacketSideData **, int *, enum AVPacketSideDataType, void *, size_t, int)) \
    X(void *, av_mallocz, (size_t)) \
    X(void, av_free, (void *))

#define DECLARE(result, name, args) static result (*name) args;
FFMPEG_API(DECLARE)
#undef DECLARE

static pthread_once_t once = PTHREAD_ONCE_INIT;
static void *library;

static void load_ffmpeg(void) {
    void *handle = dlopen("libffmpeg.so", RTLD_NOW | RTLD_LOCAL);
    if (!handle) return;
#define LOAD(result, name, args) \
    name = dlsym(handle, #name); \
    if (!name) goto fail;
    FFMPEG_API(LOAD)
#undef LOAD
    if (avcodec_version() != ((63 << 16) | (24 << 8) | 101) ||
        avutil_version() != ((61 << 16) | (19 << 8) | 100))
        goto fail;
    library = handle;
    return;
fail:
    dlclose(handle);
}

typedef struct {
    AVBSFContext *bsf;
    AVPacket *input, *output;
} Converter;

static void release(Converter *converter) {
    if (!converter) return;
    av_packet_free(&converter->input);
    av_packet_free(&converter->output);
    av_bsf_free(&converter->bsf);
    free(converter);
}

static int configure(JNIEnv *env, AVBSFContext *bsf, int profile, jbyteArray csd,
                     int width, int height) {
    AVCodecParameters *par = bsf->par_in;
    bsf->time_base_in = (AVRational){1, 1000000};
    par->codec_type = AVMEDIA_TYPE_VIDEO;
    par->codec_id = profile == 10 ? AV_CODEC_ID_AV1 : AV_CODEC_ID_HEVC;
    par->width = width > 0 ? width : 0;
    par->height = height > 0 ? height : 0;
    par->color_trc = AVCOL_TRC_SMPTE2084;

    // Media3 already submits Annex B HEVC. Passing hvcC would select length-prefixed
    // NALs. AV1 needs the sequence header from av1C or raw OBUs when absent in-band.
    jsize size = profile == 10 && csd ? (*env)->GetArrayLength(env, csd) : 0;
    if (size > 0) {
        if (size > INT_MAX - AV_INPUT_BUFFER_PADDING_SIZE) return -1;
        par->extradata = av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!par->extradata) return -1;
        par->extradata_size = size;
        (*env)->GetByteArrayRegion(env, csd, 0, size, (jbyte *)par->extradata);
        if ((*env)->ExceptionCheck(env)) return -1;
    }

    // Java has already restricted selection to HDR10-compatible PQ base layers.
    size_t config_size;
    AVDOVIDecoderConfigurationRecord *config = av_dovi_alloc(&config_size);
    if (!config) return -1;
    config->dv_version_major = 1;
    config->dv_profile = profile;
    config->rpu_present_flag = 1;
    config->el_present_flag = profile == 7;
    config->bl_present_flag = 1;
    config->dv_bl_signal_compatibility_id = profile == 7 ? 6 : 1;
    if (!av_packet_side_data_add(&par->coded_side_data, &par->nb_coded_side_data,
                                 AV_PKT_DATA_DOVI_CONF, config, config_size, 0)) {
        av_free(config);
        return -1;
    }
    return av_bsf_init(bsf);
}

JNIEXPORT jlong JNICALL
Java_com_fongmi_android_tv_player_exo_DolbyVisionBitstream_create(
        JNIEnv *env, jclass type, jint profile, jbyteArray csd, jint width, jint height) {
    (void)type;
    if (profile != 7 && profile != 8 && profile != 10) return 0;
    pthread_once(&once, load_ffmpeg);
    if (!library) return 0;
    Converter *converter = calloc(1, sizeof(*converter));
    if (!converter) return 0;
    converter->input = av_packet_alloc();
    converter->output = av_packet_alloc();
    if (!converter->input || !converter->output ||
        av_bsf_list_parse_str("dovi_rpu=convert=hdr10plus", &converter->bsf) < 0 ||
        configure(env, converter->bsf, profile, csd, width, height) < 0) {
        release(converter);
        return 0;
    }
    return (jlong)(intptr_t)converter;
}

JNIEXPORT jint JNICALL
Java_com_fongmi_android_tv_player_exo_DolbyVisionBitstream_convert(
        JNIEnv *env, jclass type, jlong context, jobject buffer, jint size, jlong pts_us) {
    (void)type;
    Converter *converter = (Converter *)(intptr_t)context;
    if (!converter || !buffer || size <= 0) return -1;
    jlong capacity = (*env)->GetDirectBufferCapacity(env, buffer);
    if (capacity < size) return -1;
    uint8_t *data = (*env)->GetDirectBufferAddress(env, buffer);
    if (!data) return -1;

    AVPacket *input = converter->input, *output = converter->output;
    AVBSFContext *bsf = converter->bsf;
    int result = -1;
    // FFmpeg consumes a padded, refcounted packet. Commit only a complete,
    // single output that fits in the original MediaCodec input buffer.
    if (av_new_packet(input, size) < 0) goto done;
    memcpy(input->data, data, size);
    input->pts = pts_us;
    if (av_bsf_send_packet(bsf, input) < 0 ||
        av_bsf_receive_packet(bsf, output) < 0 ||
        av_bsf_receive_packet(bsf, input) != -EAGAIN ||
        !output->data || output->size <= 0 || output->size > capacity)
        goto done;
    memcpy(data, output->data, output->size);
    result = output->size;
done:
    av_packet_unref(input);
    av_packet_unref(output);
    if (result < 0) av_bsf_flush(bsf);
    return result;
}

JNIEXPORT void JNICALL
Java_com_fongmi_android_tv_player_exo_DolbyVisionBitstream_flush(
        JNIEnv *env, jclass type, jlong context) {
    (void)env;
    (void)type;
    Converter *converter = (Converter *)(intptr_t)context;
    if (converter) av_bsf_flush(converter->bsf);
}

JNIEXPORT void JNICALL
Java_com_fongmi_android_tv_player_exo_DolbyVisionBitstream_release(
        JNIEnv *env, jclass type, jlong context) {
    (void)env;
    (void)type;
    release((Converter *)(intptr_t)context);
}
