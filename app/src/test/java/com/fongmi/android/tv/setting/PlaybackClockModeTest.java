package com.fongmi.android.tv.setting;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlaybackClockModeTest {

    @Test
    public void shouldPreserveLegacyClockSettingsWhenNoValidModeWasSaved() {
        for (String value : new String[]{"", "unknown"}) {
            assertEquals(PlaybackClockMode.OFF, PlaybackClockMode.fromPreference(value, false));
            assertEquals(PlaybackClockMode.ALWAYS, PlaybackClockMode.fromPreference(value, true));
        }
    }

    @Test
    public void shouldUseSavedModeRegardlessOfLegacySetting() {
        for (PlaybackClockMode mode : PlaybackClockMode.values()) {
            assertEquals(mode, PlaybackClockMode.fromPreference(mode.getPreferenceValue(), false));
            assertEquals(mode, PlaybackClockMode.fromPreference(mode.getPreferenceValue(), true));
        }
    }

    @Test
    public void shouldShowClockAccordingToModeAndControlsVisibility() {
        assertFalse(PlaybackClockMode.OFF.shouldShow(false));
        assertFalse(PlaybackClockMode.OFF.shouldShow(true));
        assertTrue(PlaybackClockMode.ALWAYS.shouldShow(false));
        assertTrue(PlaybackClockMode.ALWAYS.shouldShow(true));
        assertFalse(PlaybackClockMode.WITH_CONTROLS.shouldShow(false));
        assertTrue(PlaybackClockMode.WITH_CONTROLS.shouldShow(true));
    }
}
