package com.fongmi.android.tv.player.engine;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SoftwareEngineFallbackTest {

    @Test
    public void shouldHonorManualExoAfterAutomaticMpvRecovery() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(true);
        assertTrue(fallback.isActive());

        fallback.stopAutomaticFallback();

        assertFalse("The saved MPV override must not win over explicit Exo", fallback.isActive());
        assertFalse(fallback.requiresPlatformEngine());
        assertFalse("A later timeout must not undo the manual choice", fallback.tryFallback());
    }

    @Test
    public void shouldAdoptManualMpvWithoutAnAutomaticOverride() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(true);

        fallback.stopAutomaticFallback();
        fallback.onEngineCreated(true);

        assertFalse(fallback.isActive());
        assertFalse(fallback.requiresPlatformEngine());
        assertFalse(fallback.canAttempt());
    }

    @Test
    public void shouldRespectManualSelectionBeforeAnyAutomaticAttempt() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        fallback.stopAutomaticFallback();

        assertFalse(fallback.tryFallback());
        assertFalse(fallback.isActive());
    }

    @Test
    public void shouldRetainFailedInitializationAcrossRepeatedExoPrepares() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(false);

        for (int prepare = 0; prepare < 3; prepare++) {
            assertTrue("The factory returned Exo; it must remain selected", fallback.requiresPlatformEngine());
            assertFalse(fallback.isActive());
            assertFalse("Failure must consume the attempt, including after a rebuild", fallback.tryFallback());
            fallback.onEngineCreated(false);
        }
    }

    @Test
    public void shouldAllowExplicitMpvRetryAfterAutomaticInitializationFailure() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(false);
        assertTrue(fallback.requiresPlatformEngine());

        fallback.stopAutomaticFallback();

        assertFalse("An explicit retry must be free to use the configured engine", fallback.requiresPlatformEngine());
        assertFalse("Explicit retry must not reopen automatic retries", fallback.tryFallback());
    }

    @Test
    public void shouldRecoverFromInitializationFailureOnANewPlayback() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(false);

        fallback.resetForNewPlayback();

        assertFalse(fallback.requiresPlatformEngine());
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(true);
        assertTrue(fallback.isActive());
    }

    @Test
    public void shouldRetainSuccessfulRecoveryAcrossEngineRebuilds() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(true);
        fallback.onEngineCreated(true);

        assertTrue(fallback.isActive());
        assertFalse(fallback.tryFallback());
        assertFalse(fallback.requiresPlatformEngine());
    }

    @Test
    public void shouldGivePlatformHandoffTheRestOfThePlayback() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(true);

        fallback.stopAutomaticFallback();
        fallback.onEngineCreated(false);

        assertFalse(fallback.isActive());
        assertFalse(fallback.canAttempt());
        assertFalse("Leaving the handoff must still honor the configured engine", fallback.requiresPlatformEngine());
    }

    @Test
    public void shouldAllowAutomaticRecoveryForTheNextItemAfterManualSelection() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        fallback.stopAutomaticFallback();

        fallback.resetForNewPlayback();

        assertTrue(fallback.tryFallback());
    }
}
