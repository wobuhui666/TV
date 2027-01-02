package com.fongmi.android.tv.ui.custom;

import android.animation.ValueAnimator;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.FrameMetrics;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.fongmi.android.tv.test.CorePlaybackActivity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Callable;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FocusCostProbe {
    private final Instrumentation ins = InstrumentationRegistry.getInstrumentation();
    private final View[] cards = new View[18];
    private CorePlaybackActivity activity;
    private int relayouts;
    private final HandlerThread frames = new HandlerThread("FrameObserver");

    private <T> T main(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        ins.runOnMainSync(task);
        return task.get();
    }

    private void setup(boolean current) throws Exception {
        main(() -> {
            assertTrue(ValueAnimator.areAnimatorsEnabled());
            LinearLayout grid = new LinearLayout(activity);
            grid.setOrientation(LinearLayout.VERTICAL);
            grid.setBackgroundColor(Color.BLACK);
            for (int i=0; i<3; i++) {
                LinearLayout row = new LinearLayout(activity);
                grid.addView(row, new LinearLayout.LayoutParams(-1,0,1));
                for (int j=0; j<6; j++) {
                    int index = i*6+j;
                    LinearLayout card = new LinearLayout(activity);
                    card.setFocusableInTouchMode(true);
                    card.setBackgroundColor(Color.rgb(30+index*9,70,120));
                    card.setGravity(17);
                    TextView text = new TextView(activity) {
                        @Override public void requestLayout() { relayouts++; super.requestLayout(); }
                    };
                    text.setSingleLine(true);
                    text.setEllipsize(TextUtils.TruncateAt.END);
                    text.setText("Film "+index);
                    if (current) PosterTitleMarquee.bind(text);
                    else PreviousPosterTitleMarquee.bind(text);
                    card.addView(text, new LinearLayout.LayoutParams(-1,56));
                    card.setOnFocusChangeListener((v,focus)-> {
                        if (current) JetStreamAnimator.animateFocus(v,focus,1.04f,0);
                        else PreviousJetStreamAnimator.animateFocus(v,focus,1.04f,0);
                    });
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,-1,1);
                    p.setMargins(12,12,12,12);
                    row.addView(card,p);
                    cards[index] = card;
                }
            }
            activity.setContentView(grid);
            assertTrue(cards[0].requestFocus());
            return null;
        });
        SystemClock.sleep(400);
        ins.waitForIdleSync();
    }

    private void run(boolean current, int round) throws Exception {
        setup(current);
        ArrayList<Long> durations = new ArrayList<>();
        Window.OnFrameMetricsAvailableListener listener = (w,m,drops)-> {
            synchronized (durations) { durations.add(m.getMetric(FrameMetrics.TOTAL_DURATION)); }
        };
        long start = main(() -> {
            assertTrue(activity.hasWindowFocus());
            relayouts=0;
            activity.getWindow().addOnFrameMetricsAvailableListener(listener,new Handler(frames.getLooper()));
            return Debug.threadCpuTimeNanos();
        });
        long focusCost=0;
        for (int i=1; i<=36; i++) {
            View card = cards[i%18];
            focusCost += main(() -> {
                long t=Debug.threadCpuTimeNanos();
                assertTrue(card.requestFocus());
                return Debug.threadCpuTimeNanos()-t;
            });
            SystemClock.sleep(83);
        }
        SystemClock.sleep(220);
        long cpu = main(() -> {
            long end=Debug.threadCpuTimeNanos();
            activity.getWindow().removeOnFrameMetricsAvailableListener(listener);
            return end;
        }) - start;
        synchronized (durations) {
            Collections.sort(durations);
            int n=durations.size();
            assertTrue(n>10);
            Bundle b = new Bundle();
            b.putString("focus_probe","round="+round+" current="+current+" moves=36 relayouts="+relayouts+
                    " cpu_us="+cpu/1000+" requestFocus_us="+focusCost/1000+" frames="+n+
                    " p50_us="+durations.get(n/2)/1000+" p95_us="+durations.get(n*95/100)/1000);
            ins.sendStatus(2,b);
        }
    }

    @Test public void compare() throws Exception {
        assertEquals("com.fongmi.android.tv.preview",ins.getTargetContext().getPackageName());
        activity=(CorePlaybackActivity)ins.startActivitySync(new Intent(ins.getTargetContext(),
                CorePlaybackActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        frames.start();
        try {
            for (int i=0;i<=6;i++) {
                run(i%2==1,i);
                run(i%2==0,i);
            }
        } finally {
            main(()->{ activity.finish(); return null; });
            frames.quitSafely();
        }
    }
}
