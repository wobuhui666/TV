package com.fongmi.android.tv.player.mpv;

import org.junit.Test;

import static com.fongmi.android.tv.player.mpv.MpvDolbyPolicy.Action.KEEP;
import static com.fongmi.android.tv.player.mpv.MpvDolbyPolicy.Action.PLATFORM;
import static com.fongmi.android.tv.player.mpv.MpvDolbyPolicy.Action.SOFTWARE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MpvDolbyPolicyTest {

    @Test
    public void prefersNativeDolbyWhenDisplayReportsBothFormats() {
        MpvDolbyPolicy.Options options = MpvDolbyPolicy.options(true, true, true, true, false);
        assertTrue(options.directDolby());
        assertFalse(options.hdr10Plus());
        assertTrue(options.fel());
        assertEquals("auto", options.profile7Mode());
    }

    @Test
    public void attemptsFelBeforeHdr10AndOnlyEnablesConversionOnDirectHdr10PlusDisplays() {
        MpvDolbyPolicy.Options plus = MpvDolbyPolicy.options(true, true, false, true, false);
        assertFalse(plus.directDolby());
        assertTrue(plus.hdr10Plus());
        assertTrue(plus.fel());
        assertEquals("auto-hdr10", plus.profile7Mode());

        MpvDolbyPolicy.Options unknown = MpvDolbyPolicy.options(true, true, false, false, false);
        assertFalse(unknown.hdr10Plus());
        assertEquals("auto-hdr10", unknown.profile7Mode());
        assertTrue(unknown.fel());
        assertFalse(MpvDolbyPolicy.options(true, false, false, true, false).hdr10Plus());
        assertFalse(MpvDolbyPolicy.options(true, false, true, true, false).directDolby());
        assertFalse(MpvDolbyPolicy.options(true, true, false, true, true).fel());
    }

    @Test
    public void keepsModernHardwareAndUninitializedDecodersOnMpv() {
        for (int profile : new int[]{5, 7, 8, 10}) {
            for (String hwdec : new String[]{null, "", "mediacodec", "mediacodec-copy"}) {
                assertEquals(KEEP, MpvDolbyPolicy.action(profile, false, true, true, hwdec, false));
            }
        }
    }

    @Test
    public void keepsConvertedTracksWhenDecoderInputNoLongerHasDolbyMetadata() {
        assertEquals(7, MpvDolbyPolicy.sourceProfile(8, 7));
        assertEquals(5, MpvDolbyPolicy.sourceProfile(5, -1));
        int source = MpvDolbyPolicy.sourceProfile(-1, 7);
        assertEquals(7, source);
        assertEquals(KEEP, MpvDolbyPolicy.action(source, false, true, true, "mediacodec", false));
        assertEquals(PLATFORM, MpvDolbyPolicy.action(source, false, true, true, "no", false));
    }

    @Test
    public void usesPlatformOnlyForLegacyOrFailedHardware() {
        assertEquals(PLATFORM, MpvDolbyPolicy.action(5, false, true, false, "", false));
        assertEquals(PLATFORM, MpvDolbyPolicy.action(7, false, true, true, "no", false));
        assertEquals(SOFTWARE, MpvDolbyPolicy.action(7, false, false, true, "mediacodec", false));
        assertEquals(KEEP, MpvDolbyPolicy.action(7, true, false, true, "no", true));
        assertEquals(KEEP, MpvDolbyPolicy.action(8, true, true, false, "no", true));
        MpvDolbyPolicy.Options software = MpvDolbyPolicy.options(false, true, false, true, false);
        assertFalse(software.hdr10Plus());
        assertFalse(software.fel());
        assertFalse(MpvDolbyPolicy.options(false, true, true, false, false).directDolby());
    }

    @Test
    public void switchesSoftwareDolbyToGpuNextOnlyOnceAcrossTrackEvents() {
        assertEquals("gpu-next", MpvDolbyPolicy.SOFTWARE_DRIVER);
        for (boolean nativeDolby : new boolean[]{false, true}) {
            for (boolean hwdecEnabled : new boolean[]{false, true}) {
                assertEquals(SOFTWARE, MpvDolbyPolicy.action(5, true, hwdecEnabled, nativeDolby, "", false));
                assertEquals(KEEP, MpvDolbyPolicy.action(5, true, hwdecEnabled, nativeDolby, "no", true));
            }
        }
        assertEquals(KEEP, MpvDolbyPolicy.action(-1, true, true, false, "no", false));
    }

    @Test
    public void keepsRecoveredGpuForSoftwareDolbyAcrossEpisodes() {
        MpvVideoOutputRecovery recovery = new MpvVideoOutputRecovery();
        assertFalse(MpvDolbyPolicy.softwareOutputReady(recovery, "gpu"));
        assertTrue(MpvDolbyPolicy.softwareOutputReady(recovery, "gpu-next"));
        assertEquals("gpu", recovery.next(false, "gpu-next"));
        recovery.beginPlayback();
        assertEquals(KEEP, MpvDolbyPolicy.action(5, true, true, true, "no",
                MpvDolbyPolicy.softwareOutputReady(recovery, recovery.driver("gpu-next"))));
    }

    @Test
    public void leavesOrdinaryVideoAndUnrelatedErrorsAlone() {
        assertEquals(KEEP, MpvDolbyPolicy.action(-1, false, true, false, "no", false));
        assertEquals(KEEP, MpvDolbyPolicy.action(0, false, false, true, "mediacodec", false));
        assertFalse(MpvDolbyPolicy.videoFailure(-13, "loading failed"));
        assertFalse(MpvDolbyPolicy.videoFailure(-14, "audio output initialization failed"));
        assertFalse(MpvDolbyPolicy.videoFailure(0, "audio decoder failed"));
        assertTrue(MpvDolbyPolicy.videoFailure(0, "video output initialization failed"));
        assertTrue(MpvDolbyPolicy.videoFailure(0, "not supported"));
        assertTrue(MpvDolbyPolicy.videoFailure(-15, ""));
        assertTrue(MpvDolbyPolicy.videoFailure(-18, ""));
        assertTrue(MpvDolbyPolicy.videoFailure(0, "video decoder failed"));
    }
}
