package com.fongmi.android.tv.update;

import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.fongmi.android.tv.databinding.DialogUpdateBinding;
import com.fongmi.android.tv.impl.UpdateListener;
import com.fongmi.android.tv.test.RemoteKeyPreviewActivity;
import com.fongmi.android.tv.ui.dialog.UpdateDialog;
import com.fongmi.android.tv.utils.Util;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class UpdateDialogAndroidTest {

    @Test public void downloadKeepsCancelReachableThroughRetryAndVerification() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        RemoteKeyPreviewActivity activity = (RemoteKeyPreviewActivity) instrumentation.startActivitySync(
                new Intent(instrumentation.getTargetContext(), RemoteKeyPreviewActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicBoolean cancelled = new AtomicBoolean();
        UpdateDialog dialog = UpdateDialog.create().release("5.8.7+20261226.003917", 107221056,
                "优化快进和暂停提示，新增三档播放时钟，修复经典模式选集与筛选、Exo/MPV 换核续播和夸克登录失效提示");
        try {
            instrumentation.runOnMainSync(() -> dialog.listener(new UpdateListener() {
                @Override public void onConfirm(View view) { dialog.setSelecting(); }
                @Override public void onCancel(View view) { cancelled.set(true); }
            }).showNow(activity.getSupportFragmentManager(), "ota-update"));
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                DialogUpdateBinding binding = DialogUpdateBinding.bind(
                        dialog.requireDialog().findViewById(com.fongmi.android.tv.R.id.updatePanel));
                assertTrue(binding.confirm.isShown());
                if (Util.isLeanback()) assertTrue(binding.confirm.hasFocus());
                assertTrue(binding.confirm.performClick());
                assertFalse(binding.confirm.isShown());
                assertTrue(binding.progress.isIndeterminate());
                if (Util.isLeanback()) assertTrue(binding.cancel.hasFocus());
                dialog.setSource("hf-mirror.com");
                dialog.setProgress(52);
                dialog.setSpeed(8600000);
                assertFalse(binding.progress.isIndeterminate());
                assertEquals(52, binding.progress.getProgress());
                assertTrue(binding.speed.length() > 0);
                dialog.setSource("cdn.gh-proxy.org");
                assertEquals(0, binding.progress.getProgress());
                assertEquals(0, binding.speed.length());
                dialog.setVerifying();
                assertTrue(binding.progress.isIndeterminate());
                assertTrue(binding.cancel.performClick());
                assertTrue(cancelled.get());
            });
        } finally {
            instrumentation.runOnMainSync(activity::finish);
        }
    }
}
