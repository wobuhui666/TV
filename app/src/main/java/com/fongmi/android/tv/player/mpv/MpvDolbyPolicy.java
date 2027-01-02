package com.fongmi.android.tv.player.mpv;

final class MpvDolbyPolicy {

    static final String SOFTWARE_DRIVER = "gpu-next";
    private static final int MPV_ERROR_VO_INIT_FAILED = -15;
    private static final int MPV_ERROR_UNSUPPORTED = -18;

    enum Action { KEEP, PLATFORM, SOFTWARE }

    record Options(boolean directDolby, boolean hdr10Plus, boolean fel) {
        String profile7Mode() {
            // auto-hdr10 still tries FEL before falling back to the HDR10 base layer.
            return directDolby ? "auto" : "auto-hdr10";
        }
    }

    private MpvDolbyPolicy() {
    }

    static Options options(boolean hardware, boolean directReady, boolean dolbyDisplay,
                           boolean hdr10PlusDisplay, boolean customShaders) {
        boolean direct = hardware && directReady;
        return new Options(direct && dolbyDisplay, direct && !dolbyDisplay && hdr10PlusDisplay,
                hardware && !customShaders);
    }

    static int sourceProfile(int decoderProfile, int originalProfile) {
        // mpv publishes the original profile only after a bitstream conversion.
        return originalProfile > 0 ? originalProfile : decoderProfile;
    }

    static boolean softwareOutputReady(MpvVideoOutputRecovery recovery, String currentDriver) {
        return recovery.driver(SOFTWARE_DRIVER).equals(currentDriver);
    }

    static Action action(int profile, boolean softwareRequested, boolean dolbyHwdecEnabled,
                         boolean nativeDolby, String hwdecCurrent, boolean softwareOutputReady) {
        if (profile <= 0) return Action.KEEP;
        // FFmpeg and a software retry disable hwdec, but may still use the ordinary GPU renderer.
        if (softwareRequested) return softwareOutputReady ? Action.KEEP : Action.SOFTWARE;
        if (!dolbyHwdecEnabled) return Action.SOFTWARE;
        // hwdec-current is unavailable until a decoder produces its first frame.
        // Both mediacodec and mediacodec-copy are working hardware paths.
        return !nativeDolby || "no".equals(hwdecCurrent) ? Action.PLATFORM : Action.KEEP;
    }

    static boolean videoFailure(int error, String message) {
        // libmpv reports VO_INIT_FAILED and UNSUPPORTED as strings in END_FILE nodes.
        return error == MPV_ERROR_VO_INIT_FAILED || error == MPV_ERROR_UNSUPPORTED
                || "video output initialization failed".equals(message)
                || "not supported".equals(message)
                || (message.contains("codec") || message.contains("decode")) && !message.contains("audio");
    }
}
