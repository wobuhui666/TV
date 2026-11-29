package com.fongmi.android.tv.player.mpv;

import android.os.SystemClock;

import androidx.media3.common.Player;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.fongmi.android.tv.cache.CacheLease;
import com.fongmi.android.tv.player.engine.PlayerEngine;
import com.fongmi.android.tv.utils.MpvLogCollector;
import com.github.catvod.utils.Path;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import is.xyz.mpv.MPVLib;

import static org.junit.Assert.*;

/** Native ownership must outlive Java release, without relying on PlayerManager's outer lease. */
@RunWith(AndroidJUnit4.class)
public class MpvCacheLeaseTest {
    private MpvPlayerEngine engine;

    @Test public void teardownDiagnosticsOutlivePlayerAndSurviveRecreation() {
        boolean logging = MpvLogCollector.isEnabled();
        MpvLogCollector.putEnabled(true);
        try {
            for (int generation = 0; generation < 2; generation++) {
                int firstLog = MpvLogCollector.getLogCount();
                main(() -> {
                    engine = new MpvPlayerEngine(PlayerEngine.HARD, new Player.Listener() {});
                    engine.release();
                });
                long deadline = SystemClock.elapsedRealtime() + 15_000;
                while (CacheLease.isInUse(Path.mpvCache()) && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
                assertFalse("Native teardown must finish", CacheLease.isInUse(Path.mpvCache()));
                assertTrue("A released handle must permit MPV to be selected again", MpvPlayerEngine.isAvailable());
                List<String> snapshot = MpvLogCollector.getLogs();
                String logs = String.join("\n", snapshot.subList(firstLog, snapshot.size()));
                int previous = -1;
                for (String phase : new String[]{"wake-event-thread", "join-event-thread", "terminate-core", "complete"}) {
                    String marker = "MpvNative: destroy-stage=" + phase;
                    int at = logs.indexOf(marker);
                    assertTrue("Missing or out-of-order teardown phase: " + phase, at > previous);
                    assertEquals("Lifecycle observer must register once", at, logs.lastIndexOf(marker));
                    previous = at;
                }
            }
        } finally {
            main(() -> { if (engine != null) engine.release(); });
            MpvLogCollector.putEnabled(logging);
        }
    }

    @Test public void stalledTeardownKeepsOwnershipAndReportsPhaseUntilItFinishes() throws Exception {
        boolean logging = MpvLogCollector.isEnabled();
        MpvLogCollector.putEnabled(true);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        // Deliberately hold the JNI diagnostic callback; this does not simulate
        // a particular driver defect, only a native call exceeding the watchdog.
        MPVLib.LogObserver stall = (prefix, level, text) -> {
            if (!"bridge-lifecycle".equals(prefix) || !"join-event-thread".equals(text)) return;
            entered.countDown();
            try {
                resume.await(15, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            int firstLog = MpvLogCollector.getLogCount();
            main(() -> {
                engine = new MpvPlayerEngine(PlayerEngine.HARD, new Player.Listener() {});
                MPVLib.addLogObserver(stall);
                engine.release();
            });
            assertTrue("Native teardown did not reach the injected stall", entered.await(3, TimeUnit.SECONDS));
            SystemClock.sleep(5_500);
            assertFalse("Timeout must not permit a second native handle", MpvPlayerEngine.isAvailable());
            assertTrue("Timeout must retain cache ownership", CacheLease.isInUse(Path.mpvCache()));
            main(MpvPlayerEngine::notifyNativeUnavailable);
            List<String> snapshot = MpvLogCollector.getLogs();
            String logs = String.join("\n", snapshot.subList(firstLog, snapshot.size()));
            assertTrue(logs.contains("destroy 超时"));
            assertTrue(logs.contains("MPV 切换不可用: state=DESTROYING"));
            assertTrue(logs.contains("destroy-stage=join-event-thread"));
        } finally {
            resume.countDown();
            MPVLib.removeLogObserver(stall);
            main(() -> { if (engine != null) engine.release(); });
            MpvLogCollector.putEnabled(logging);
        }
        long deadline = SystemClock.elapsedRealtime() + 15_000;
        while (CacheLease.isInUse(Path.mpvCache()) && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
        assertFalse("Completed teardown must release cache ownership", CacheLease.isInUse(Path.mpvCache()));
        assertTrue(MpvPlayerEngine.isAvailable());
    }

    @Test public void failedSecondCreateAndRepeatedReleaseRetainTheCorrectNativeLease() {
        try {
            main(() -> {
                assertFalse("Test requires no existing player cache owner", CacheLease.isInUse(Path.mpvCache()));
                engine = new MpvPlayerEngine(PlayerEngine.HARD, new Player.Listener() {});
                assertTrue(CacheLease.isInUse(Path.mpvCache()));
                try {
                    new MpvPlayerEngine(PlayerEngine.HARD, new Player.Listener() {});
                    fail("A second live native instance must be rejected");
                } catch (IllegalStateException expected) {
                    assertTrue("Rejected creation must not close the first native owner's lease", CacheLease.isInUse(Path.mpvCache()));
                }
                engine.release();
                engine.release();
            });
            long deadline = SystemClock.elapsedRealtime() + 15_000;
            while (CacheLease.isInUse(Path.mpvCache()) && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
            assertFalse("Successful native destruction must release shader/ICC cache ownership", CacheLease.isInUse(Path.mpvCache()));
        } finally {
            main(() -> { if (engine != null) engine.release(); });
        }
    }

    private void main(Runnable action) { InstrumentationRegistry.getInstrumentation().runOnMainSync(action); }
}
