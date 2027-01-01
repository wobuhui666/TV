package com.fongmi.android.tv.player.mpv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.util.Log;

import androidx.test.platform.app.InstrumentationRegistry;

import is.xyz.mpv.MPVLib;

/** Exercise the original JNI bridge against both runtimes without a display or a media file. */
public final class DolbyRuntimeProbe {
    private DolbyRuntimeProbe() {}

    public static void verify() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        for (boolean modern : new boolean[]{false, true, false}) {
            assertEquals(modern ? 1 : 0, MpvNativeFeatures.selectRuntime(context, modern));
            MPVLib.INSTANCE.create(context);
            try {
                MPVLib.INSTANCE.setOptionString("config", "no");
                MPVLib.INSTANCE.setOptionString("vo", "null");
                MPVLib.INSTANCE.setOptionString("ao", "null");
                if (modern) {
                    assertTrue(MpvNativeFeatures.setOptionalOption("demuxer-dovi-profile7", "auto-hdr10"));
                    assertTrue(MpvNativeFeatures.setOptionalOption("demuxer-dovi-hdr10plus", "yes"));
                    assertTrue(MpvNativeFeatures.setOptionalOption("android-dovi-fel", "auto"));
                }
                MPVLib.INSTANCE.init();
                if (modern) {
                    MpvOptions.applyDolbyVisionFeatures(MpvDolbyPolicy.options(true, true, false, true, false));
                    assertEquals("auto-hdr10", MPVLib.INSTANCE.getPropertyString("options/demuxer-dovi-profile7"));
                    assertEquals("yes", MPVLib.INSTANCE.getPropertyString("options/demuxer-dovi-hdr10plus"));
                    assertEquals("auto", MPVLib.INSTANCE.getPropertyString("options/android-dovi-fel"));
                }
                String version = MPVLib.INSTANCE.getPropertyString("mpv-version");
                assertTrue("Missing mpv-version", version != null && !version.isEmpty());
                Log.i("DolbyVisionNative", version + " FFmpeg " + MPVLib.INSTANCE.getPropertyString("ffmpeg-version"));
            } finally {
                MPVLib.INSTANCE.destroy();
            }
        }
    }
}
