package com.fongmi.android.tv.player.mpv;

import android.view.Surface;

import com.fongmi.android.tv.utils.MpvLogCollector;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import is.xyz.mpv.MPVLib;

/**
 * Small compatibility layer for optional MPV options and the OSD surface API.
 *
 * <p>The app has shipped more than one MPV runtime. Newer FongMi runtimes expose
 * direct MediaCodec output, FEL reconstruction and Dolby Vision to HDR10+ conversion.
 * Older runtimes must keep their configured renderer. Unknown options are therefore
 * ignored and are never represented as a user-facing capability.
 */
final class MpvNativeFeatures {

    private static final int MPV_ERROR_OPTION_NOT_FOUND = -5;
    private static final Map<String, Boolean> OPTIONS = new ConcurrentHashMap<>();

    private MpvNativeFeatures() {
    }

    private static native int selectRuntimeNative(android.content.Context context, boolean modern);

    private static native boolean setOsdSurfaceNative(Surface surface);

    static int selectRuntime(android.content.Context context, boolean modern) {
        // Trigger MPVLib's native library loader before resolving this module's
        // JNI entry point. The wrapper is a dependency of libplayer.so.
        MPVLib.INSTANCE.getClass();
        System.loadLibrary("mpv");
        int runtime = selectRuntimeNative(context, modern);
        if (runtime < 0) throw new IllegalStateException("No usable MPV runtime");
        OPTIONS.clear();
        return runtime;
    }

    static boolean setOptionalOption(String name, String value) {
        Boolean known = OPTIONS.get(name);
        if (Boolean.FALSE.equals(known)) return false;
        try {
            int result = MPVLib.INSTANCE.setOptionString(name, value);
            if (result == MPV_ERROR_OPTION_NOT_FOUND) {
                OPTIONS.put(name, false);
                return false;
            }
            boolean supported = result >= 0;
            OPTIONS.put(name, supported);
            if (!supported) {
                MpvLogCollector.log("MpvNativeFeatures", "Optional MPV option rejected: " + name + " (" + result + ")");
            }
            return supported;
        } catch (Throwable error) {
            // MPV options can be probed during native rollback. A missing optional
            // feature must not make the player fail to initialize.
            OPTIONS.put(name, false);
            MpvLogCollector.log("MpvNativeFeatures", "Optional MPV option unavailable: " + name);
            return false;
        }
    }

    static boolean hasOptionalOption(String name) {
        return Boolean.TRUE.equals(OPTIONS.get(name));
    }

    static boolean attachOsdSurface(Surface surface) {
        try {
            return setOsdSurfaceNative(surface);
        } catch (UnsatisfiedLinkError ignored) {
            return invokeSurfaceMethod("attachOsdSurface", surface);
        }
    }

    static boolean replaceOsdSurface(Surface surface) {
        try {
            return setOsdSurfaceNative(surface);
        } catch (UnsatisfiedLinkError ignored) {
            return invokeSurfaceMethod("replaceOsdSurface", surface);
        }
    }

    static boolean detachOsdSurface() {
        try {
            return setOsdSurfaceNative(null);
        } catch (UnsatisfiedLinkError ignored) {
            // Fall through for an unmodified bridge that exposes the methods
            // directly on MPVLib.
        }
        try {
            Method method = MPVLib.INSTANCE.getClass().getMethod("detachOsdSurface");
            method.invoke(MPVLib.INSTANCE);
            return true;
        } catch (NoSuchMethodException ignored) {
            // The pre-5.9.9 bridge has no OSD surface entry points.
            return false;
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            MpvLogCollector.log("MpvNativeFeatures", "Unable to detach MPV OSD surface");
            return false;
        }
    }

    private static boolean invokeSurfaceMethod(String name, Surface surface) {
        if (surface == null || !surface.isValid()) return false;
        try {
            Method method = MPVLib.INSTANCE.getClass().getMethod(name, Surface.class);
            method.invoke(MPVLib.INSTANCE, surface);
            return true;
        } catch (NoSuchMethodException ignored) {
            // Keep the old bridge usable. Its configured GPU path has no OSD plane.
            return false;
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
            MpvLogCollector.log("MpvNativeFeatures", "Unable to update MPV OSD surface: " + name);
            return false;
        }
    }
}
