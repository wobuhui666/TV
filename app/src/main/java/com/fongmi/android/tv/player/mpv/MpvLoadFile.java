package com.fongmi.android.tv.player.mpv;

import java.util.Locale;

/** Command layout for the bundled mpv (0.38+): URL, flags, index, then per-file options. */
final class MpvLoadFile {
    private MpvLoadFile() { }

    static boolean deferInitialSeek(String url) {
        if (url == null || url.isEmpty()) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.contains(".m3u8") || lower.startsWith("http://") || lower.startsWith("https://");
    }

    static String[] command(String url, long startPositionMs) {
        return command(url, startPositionMs, null);
    }

    static String[] command(String url, long startPositionMs, String mimeType) {
        String format = manifestFormat(mimeType);
        // The bundled lavf probe recognizes HLS from its content. A source MIME
        // chooses the demuxer family, never overrides MP4/DASH/etc. signatures.
        String options = format.isEmpty() ? "" : "demuxer=lavf";
        if (startPositionMs > 0 && !deferInitialSeek(url)) {
            if (!options.isEmpty()) options += ",";
            options += "start=" + String.format(Locale.US, "%.3f", startPositionMs / 1000.0);
        }
        if (options.isEmpty()) return new String[]{"loadfile", url, "replace"};
        // File-local options expire when this item closes; an HLS hint must not
        // leak into the next MP4. Never interpolate arbitrary source MIME text.
        return new String[]{"loadfile", url, "replace", "-1", options};
    }

    static String manifestFormat(String mimeType) {
        if (mimeType == null) return "";
        return switch (mimeType.split(";", 2)[0].trim().toLowerCase(Locale.US)) {
            case "application/x-mpegurl", "application/vnd.apple.mpegurl",
                    "audio/mpegurl", "audio/x-mpegurl" -> "hls";
            case "application/dash+xml" -> "dash";
            default -> "";
        };
    }
}
