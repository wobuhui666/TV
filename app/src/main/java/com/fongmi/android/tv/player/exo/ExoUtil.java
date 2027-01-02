package com.fongmi.android.tv.player.exo;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;

import androidx.annotation.NonNull;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.decoder.av3a.Av3aAudioRenderer;
import androidx.media3.decoder.av3a.Av3aLibrary;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.RenderersFactory;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioCapabilities;
import androidx.media3.exoplayer.audio.AudioOutputProvider;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.exoplayer.trackselection.DecodeTrackSelector;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.trackselection.ExoTrackSelection;
import androidx.media3.exoplayer.trackselection.MappingTrackSelector.MappedTrackInfo;
import androidx.media3.exoplayer.trackselection.TrackSelector;
import androidx.media3.exoplayer.util.EventLogger;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.ai.subtitle.AiAudioOutputProvider;
import com.fongmi.android.tv.ai.subtitle.AiAudioTrackBufferSizeProvider;
import com.fongmi.android.tv.ai.subtitle.AiSubtitleRuntime;
import com.fongmi.android.tv.ai.subtitle.AiSubtitleSettings;
import com.fongmi.android.tv.ai.subtitle.PcmTapAudioProcessor;
import com.fongmi.android.tv.player.engine.DecoderChoice;
import com.fongmi.android.tv.player.engine.DecoderMode;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.setting.PlayerSetting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class ExoUtil {

    public static ExoPlayer buildPlayer(int decode, Player.Listener listener) {
        return buildPlayer(decode, decode, listener, null);
    }

    static ExoPlayer buildPlayer(int audioDecode, int videoDecode, Player.Listener listener, androidx.media3.exoplayer.source.preload.DefaultPreloadManager.Builder preloader) {
        ExoPlayer.Builder builder = new ExoPlayer.Builder(App.get())
                // Sony's Dolby Vision OMX stack regularly needs >500 ms to flush/release. The
                // Media3 default reports a false fatal timeout during AI AudioSink rebuilds.
                .setReleaseTimeoutMs(3_000L);
        if (preloader == null) {
            builder.setTrackSelector(buildTrackSelector(audioDecode, videoDecode))
                    .setRenderersFactory(buildPlaybackRenderersFactory(audioDecode, videoDecode))
                    .setMediaSourceFactory(buildMediaSourceFactory());
        }
        ExoPlayer player = preloader == null ? builder.build() : preloader.buildExoPlayer(builder);
        player.addAnalyticsListener(new ExoPlaybackDiagnostics());
        if (BuildConfig.DEBUG) player.addAnalyticsListener(new EventLogger());
        player.setAudioAttributes(AudioAttributes.DEFAULT, true);
        player.setHandleAudioBecomingNoisy(true);
        player.setPlayWhenReady(true);
        player.addListener(listener);
        return player;
    }

    public static String getMimeType(int errorCode) {
        if (errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED || errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED) return MimeTypes.APPLICATION_M3U8;
        if (errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED || errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED) return MimeTypes.APPLICATION_OCTET_STREAM;
        return null;
    }

    public static Map<String, String> extractHeaders(MediaItem item) {
        Bundle extras = item.requestMetadata.extras;
        if (extras == null) return new HashMap<>();
        return extras.keySet().stream().filter(key -> extras.getString(key) != null).collect(Collectors.toMap(key -> key, extras::getString));
    }

    private static DecoderChoice decoderChoice(int decode, @C.TrackType int type) {
        // A temporary software retry keeps the existing FFmpeg-first policy for this track.
        return decode == PlayerEngine.SOFT ? new DecoderChoice(DecoderMode.FFMPEG)
                : DecoderChoice.get(PlayerSetting.ENGINE_EXO, type);
    }

    private static boolean softwareOnly(DecoderChoice choice) {
        return choice.getMode() == DecoderMode.SOFTWARE || choice.getMode() == DecoderMode.FFMPEG;
    }

    static int effectiveAudioDecode(int audioDecode) {
        return softwareOnly(decoderChoice(audioDecode, C.TRACK_TYPE_AUDIO)) ? PlayerEngine.SOFT : PlayerEngine.HARD;
    }

    static int effectiveVideoDecode(int videoDecode) {
        return softwareOnly(decoderChoice(videoDecode, C.TRACK_TYPE_VIDEO)) ? PlayerEngine.SOFT : PlayerEngine.HARD;
    }

    static boolean isTunnelingActive(int audioDecode, int videoDecode) {
        return isTunnelingActive(decoderChoice(audioDecode, C.TRACK_TYPE_AUDIO),
                decoderChoice(videoDecode, C.TRACK_TYPE_VIDEO));
    }

    private static boolean isTunnelingActive(DecoderChoice audio, DecoderChoice video) {
        return audio.getAutomatic() && video.getAutomatic() && PlayerSetting.isTunnelingEnabled()
                && !com.fongmi.android.tv.setting.AudioEffectSetting.enabled();
    }

    private static int getRenderMode(DecoderChoice choice) {
        return choice.getMode() == DecoderMode.FFMPEG ? DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                : DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON;
    }

    static TrackSelector buildTrackSelector(int decode) {
        return buildTrackSelector(decode, decode);
    }

    static TrackSelector buildTrackSelector(int audioDecode, int videoDecode) {
        DecoderChoice audio = decoderChoice(audioDecode, C.TRACK_TYPE_AUDIO);
        DecoderChoice video = decoderChoice(videoDecode, C.TRACK_TYPE_VIDEO);
        boolean softwareAudio = softwareOnly(audio);
        boolean softwareVideo = softwareOnly(video);
        DecodeTrackSelector trackSelector = softwareAudio || softwareVideo
                ? new SoftwareTrackSelector(App.get(), softwareAudio, softwareVideo) : new DecodeTrackSelector(App.get());
        trackSelector.setRendererDecodePreferences(getDecodeMode(audio), getDecodeMode(video));
        DefaultTrackSelector.Parameters.Builder builder = trackSelector.buildUponParameters();
        if (PlayerSetting.isPreferAAC()) builder.setPreferredAudioMimeType(MimeTypes.AUDIO_AAC);
        else if (PlayerSetting.isAv3a()) builder.setPreferredAudioMimeType(MimeTypes.AUDIO_AV3A);
        builder.setPreferredTextLanguages(LangUtil.getPreferredTextLanguages(LangUtil.getLocale()));
        builder.setTunnelingEnabled(isTunnelingActive(audio, video));
        if (softwareAudio) builder.setAudioOffloadPreferences(AudioOffloadPreferences.DEFAULT);
        trackSelector.setParameters(builder.build());
        return trackSelector;
    }

    static RenderersFactory buildPlaybackRenderersFactory(int decode) {
        return buildPlaybackRenderersFactory(decode, decode);
    }

    static RenderersFactory buildPlaybackRenderersFactory(int audioDecode, int videoDecode) {
        return buildPlaybackRenderersFactory(audioDecode, videoDecode, null, null, false);
    }

    static RenderersFactory buildPlaybackRenderersFactory(int audioDecode, int videoDecode, ExoAudioSpectrum spectrum,
            @androidx.annotation.Nullable Hdr10DecodeCompatibility hdr10) {
        return buildPlaybackRenderersFactory(audioDecode, videoDecode, spectrum, hdr10, false);
    }

    static RenderersFactory buildPlaybackRenderersFactory(int audioDecode, int videoDecode, ExoAudioSpectrum spectrum,
            @androidx.annotation.Nullable Hdr10DecodeCompatibility hdr10, boolean capabilitiesOnly) {
        return buildPlaybackRenderersFactory(audioDecode, videoDecode, spectrum, hdr10, capabilitiesOnly, new DolbyVisionRecovery());
    }

    static RenderersFactory buildPlaybackRenderersFactory(int audioDecode, int videoDecode, ExoAudioSpectrum spectrum,
            @androidx.annotation.Nullable Hdr10DecodeCompatibility hdr10, boolean capabilitiesOnly, DolbyVisionRecovery dolby) {
        return buildRenderersFactory(decoderChoice(audioDecode, C.TRACK_TYPE_AUDIO),
                decoderChoice(videoDecode, C.TRACK_TYPE_VIDEO), capabilitiesOnly ? null : spectrum, hdr10, capabilitiesOnly, dolby);
    }

    private static @C.DecodeMode int getDecodeMode(DecoderChoice choice) {
        // In this Media3 fork DECODE_HARDWARE prefers the MediaCodec renderer. For SOFTWARE
        // its codec list is already limited to platform software decoders by softwareCodecSelector.
        return choice.getMode() == DecoderMode.FFMPEG ? C.DECODE_SOFTWARE : C.DECODE_HARDWARE;
    }

    /** Side-effect-free renderers factory for capability queries (PreCache / Preload). */
    static RenderersFactory buildRenderersFactory() {
        return buildPlaybackRenderersFactory(PlayerEngine.HARD, PlayerEngine.HARD, null, null, true);
    }

    private static RenderersFactory buildRenderersFactory(DecoderChoice audio, DecoderChoice video,
            ExoAudioSpectrum spectrum, @androidx.annotation.Nullable Hdr10DecodeCompatibility hdr10,
            boolean capabilitiesOnly, DolbyVisionRecovery dolby) {
        boolean softwareAudio = softwareOnly(audio);
        boolean softwareVideo = softwareOnly(video);
        boolean tunnelingActive = isTunnelingActive(audio, video);
        // A named audio decoder requires PCM, otherwise Media3 may bypass the selected codec.
        boolean requirePcm = softwareAudio || !audio.getAutomatic();
        boolean forceHevc = PlayerSetting.isDv7HevcFallback();
        DefaultRenderersFactory factory = new DefaultRenderersFactory(App.get()) {
            @Override
            protected MediaCodecVideoRenderer buildMediaCodecVideoRenderer(MediaCodecVideoRenderer.Builder builder) {
                if (softwareVideo) return super.buildMediaCodecVideoRenderer(builder);
                FelAdapterFactory fel = null;
                if (!capabilitiesOnly && !tunnelingActive && !forceHevc && video.getAutomatic()
                        && android.os.Build.VERSION.SDK_INT >= 33) {
                    fel = new FelAdapterFactory(getCodecAdapterFactory(), App.get(), dolby);
                    builder.setCodecAdapterFactory(fel);
                }
                return new DolbyVisionVideoRenderer(builder, App.get(), forceHevc, dolby, video, fel);
            }

            @Override
            protected void buildVideoRenderers(Context context, int extensionRendererMode, MediaCodecSelector mediaCodecSelector, boolean enableDecoderFallback, Handler eventHandler, VideoRendererEventListener eventListener, long allowedVideoJoiningTimeMs, ArrayList<Renderer> out) {
                int first = out.size();
                super.buildVideoRenderers(context, getRenderMode(video), mediaCodecSelector, enableDecoderFallback,
                        eventHandler, eventListener, allowedVideoJoiningTimeMs, out);
                if (softwareVideo || tunnelingActive) return;
                boolean rockchip = RockchipVideoCompatibility.isAffectedDevice();
                for (int index = first; index < out.size(); index++) {
                    if (out.get(index) instanceof MediaCodecVideoRenderer renderer) {
                        // A measured device exception takes precedence, then generic profile/size hardware promotion, then speculative HDR10 trial.
                        Renderer compatible = rockchip ? RockchipVideoCompatibility.wrap(renderer, mediaCodecSelector) : renderer;
                        compatible = HardwareVideoCompatibility.wrap(compatible, context, mediaCodecSelector);
                        if (hdr10 != null) compatible = hdr10.wrap(compatible, mediaCodecSelector);
                        out.set(index, compatible);
                        return;
                    }
                }
            }

            @Override
            protected AudioSink buildAudioSink(@NonNull Context context, boolean enableFloatOutput, boolean enableAudioOutputPlaybackParams) {
                return ExoUtil.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams, requirePcm, spectrum, capabilitiesOnly);
            }

            @Override
            protected void buildAudioRenderers(Context context, int extensionRendererMode, MediaCodecSelector mediaCodecSelector, boolean enableDecoderFallback, AudioSink audioSink, Handler eventHandler, AudioRendererEventListener eventListener, ArrayList<Renderer> out) {
                super.buildAudioRenderers(context, getRenderMode(audio), mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out);
                // AV3A is opt-in (default off) and its native library loads lazily. When the setting
                // is off, or libav3aJNI is unavailable on this device, the renderer chain is identical
                // to stock, so machines without AV3A support are unaffected. This renderer only claims
                // audio/av3a; every normal audio track stays on the standard chain built by super.
                if (PlayerSetting.isAv3a() && Av3aLibrary.isAvailable()) {
                    out.add(0, new Av3aAudioRenderer(eventHandler, eventListener, audioSink));
                }
            }
        };
        return factory.setEnableDecoderFallback(true)
                .setMediaCodecSelector(new PreferredCodecSelector(
                        softwareCodecSelector(MediaCodecSelector.DEFAULT, softwareAudio, softwareVideo), audio, video))
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON);
    }

    static MediaCodecSelector softwareCodecSelector(MediaCodecSelector delegate, boolean softwareAudio, boolean softwareVideo) {
        if (!softwareAudio && !softwareVideo) return delegate;
        return (mimeType, secure, tunneling) -> {
            List<MediaCodecInfo> decoders = delegate.getDecoderInfos(mimeType, secure, tunneling);
            // A software preference from a clear track must keep the platform's secure decoders available.
            if (secure) return decoders;
            boolean softwareOnly = MimeTypes.isAudio(mimeType) ? softwareAudio
                    : MimeTypes.isVideo(mimeType) && softwareVideo;
            return softwareOnly ? softwareDecoders(decoders) : decoders;
        };
    }

    static List<MediaCodecInfo> softwareDecoders(List<MediaCodecInfo> decoders) {
        // Media3 uses the platform softwareOnly flag on API 29+, with its device-aware
        // classification on older releases. Do not infer software from "not accelerated".
        return decoders.stream().filter(info -> info.softwareOnly).collect(Collectors.toUnmodifiableList());
    }

    private static final class SoftwareTrackSelector extends DecodeTrackSelector {
        private final boolean softwareAudio;
        private final boolean softwareVideo;

        SoftwareTrackSelector(Context context, boolean softwareAudio, boolean softwareVideo) {
            super(context);
            this.softwareAudio = softwareAudio;
            this.softwareVideo = softwareVideo;
        }

        @Override protected boolean isRendererAllowed(RendererCapabilities renderer, TrackGroup group) {
            // The fork's SOFTWARE preference otherwise excludes every MediaCodec renderer.
            // Keep its FFmpeg preference, but permit our software-filtered platform codecs.
            return group.type == C.TRACK_TYPE_AUDIO && softwareAudio
                    || group.type == C.TRACK_TYPE_VIDEO && softwareVideo
                    || super.isRendererAllowed(renderer, group);
        }

        @Override protected void selectAllTracks(ExoTrackSelection.Definition[] definitions,
                MappedTrackInfo info, int[][][] supports, int[] mixedSupports, Parameters parameters)
                throws ExoPlaybackException {
            super.selectAllTracks(definitions, info, supports, mixedSupports, parameters);
            if (softwareAudio) requireSoftwareTrack(info, supports, definitions, parameters, C.TRACK_TYPE_AUDIO);
            if (softwareVideo) requireSoftwareTrack(info, supports, definitions, parameters, C.TRACK_TYPE_VIDEO);
        }
    }

    private static void requireSoftwareTrack(MappedTrackInfo info, int[][][] supports,
            ExoTrackSelection.Definition[] selections, DefaultTrackSelector.Parameters parameters, int type)
            throws ExoPlaybackException {
        if (parameters.disabledTrackTypes.contains(type)) return;
        int rendererIndex = C.INDEX_UNSET;
        Format unsupported = null;
        for (int r = 0; r < info.getRendererCount(); r++) {
            if (info.getRendererType(r) != type || parameters.getRendererDisabled(r)) continue;
            rendererIndex = r;
            if (selections[r] != null) return;
            TrackGroupArray groups = info.getTrackGroups(r);
            for (int g = 0; g < groups.length; g++) {
                TrackGroup group = groups.get(g);
                TrackSelectionOverride override = parameters.overrides.get(group);
                if (override != null && override.trackIndices.isEmpty()) return;
                for (int t = 0; t < group.length; t++) {
                    Format format = group.getFormat(t);
                    if ((format.roleFlags & C.ROLE_FLAG_TRICK_PLAY) != 0) continue;
                    // A playable alternative or a user constraint is not a missing decoder.
                    if (RendererCapabilities.getFormatSupport(supports[r][g][t]) >= C.FORMAT_EXCEEDS_CAPABILITIES) return;
                    unsupported = format;
                }
            }
        }
        // Respect explicit renderer disables, including an audio-only or video-only player.
        if (rendererIndex == C.INDEX_UNSET) return;
        TrackGroupArray unmapped = info.getUnmappedTrackGroups();
        for (int g = 0; g < unmapped.length; g++) {
            TrackGroup group = unmapped.get(g);
            if (group.type != type) continue;
            TrackSelectionOverride override = parameters.overrides.get(group);
            if (override != null && override.trackIndices.isEmpty()) return;
            for (int t = 0; t < group.length; t++) {
                Format format = group.getFormat(t);
                if ((format.roleFlags & C.ROLE_FLAG_TRICK_PLAY) == 0) unsupported = format;
            }
        }
        if (unsupported != null) {
            // No codec is a format error, not a successful READY state with zero A/V renderers.
            throw ExoPlaybackException.createForRenderer(new IllegalStateException("No software decoder for "
                            + unsupported.sampleMimeType), info.getRendererName(rendererIndex), rendererIndex,
                    unsupported, C.FORMAT_UNSUPPORTED_SUBTYPE, null, false,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED);
        }
    }

    static AudioSink buildAudioSink(Context context, boolean enableFloatOutput, boolean enableAudioOutputPlaybackParams, boolean softwareOnly, ExoAudioSpectrum spectrum) {
        return buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams, softwareOnly, spectrum, false);
    }

    static AudioSink buildAudioSink(Context context, boolean enableFloatOutput, boolean enableAudioOutputPlaybackParams, boolean softwareOnly, ExoAudioSpectrum spectrum, boolean capabilitiesOnly) {
        boolean aiSubtitle = AiSubtitleSettings.isEnabled();
        boolean effects = com.fongmi.android.tv.setting.AudioEffectSetting.enabled();
        DefaultAudioSink.Builder builder = new DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(aiSubtitle || effects ? false : enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams);
        ArrayList<AudioProcessor> processors = new ArrayList<>();
        // Capability probes (PreCache / DefaultPreloadManager) must never bump AiSubtitleRuntime's
        // global pipelineGeneration or steal the active player's audio clock.
        if (!capabilitiesOnly) {
            // ASR receives the original PCM, before EQ/normalization changes its spectral content.
            if (aiSubtitle) processors.add(new PcmTapAudioProcessor(AiSubtitleRuntime.get().createPcmSink()));
            if (effects) processors.add(new com.fongmi.android.tv.player.audio.AudioEffectProcessor());
            if (!processors.isEmpty()) builder.setAudioProcessors(processors.toArray(new AudioProcessor[0]));
        }
        AudioOutputProvider output = null;
        if (aiSubtitle && !capabilitiesOnly) {
            // Match the reference application's audio-lookahead design: playback starts normally,
            // while the renderer is allowed to fill several seconds of decoded PCM ahead of the
            // AudioTrack play head. ASR works on that future audio and late results are discarded.
            // A null-capabilities provider deliberately disables encoded passthrough for this
            // AI-enabled sink only. Otherwise E-AC3/JOC can bypass AudioProcessors completely.
            output = new AiAudioOutputProvider(
                    new AudioTrackAudioOutputProvider.Builder(null)
                            .setAudioTrackBufferSizeProvider(new AiAudioTrackBufferSizeProvider())
                            .build(),
                    AiSubtitleRuntime.get().createAudioClockSink());
        } else if (aiSubtitle || softwareOnly || effects || !PlayerSetting.isAudioPassThrough()) {
            output = new AudioTrackAudioOutputProvider.Builder(null).build();
        }
        // Observe accepted PCM after processing. Keep the provider's passthrough/offload capabilities.
        if (capabilitiesOnly || spectrum == null) {
            if (output != null) builder.setAudioOutputProvider(output);
            return builder.build();
        }
        AudioOutputProvider delegate = output != null ? output : new AudioTrackAudioOutputProvider.Builder(context).build();
        AudioSink sink = builder.setAudioOutputProvider(new SpectrumAudioOutputProvider(delegate, spectrum)).build();
        // DefaultAudioSink discovers this legacy capability only by instanceof. Keep the original
        // provider's channel limits available to the platform and IAMF decoders after wrapping it.
        if (!(delegate instanceof AudioTrackAudioOutputProvider trackOutput)) return sink;
        return new ForwardingAudioSink(sink) {
            @Override public AudioCapabilities getAudioCapabilities() {
                return trackOutput.getAudioCapabilities();
            }
        };
    }

    private static MediaSource.Factory buildMediaSourceFactory() {
        return new MediaSourceFactory();
    }
}
