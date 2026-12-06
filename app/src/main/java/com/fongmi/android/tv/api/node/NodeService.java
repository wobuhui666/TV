package com.fongmi.android.tv.api.node;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;

import com.fongmi.nodejs.RuntimeEntry;

/**
 * Hosts the isolated :nodejs runtime process and dispatches start intents to the bridge.
 */
public final class NodeService extends Service {

    private final IBinder binder = new Binder();
    private final RuntimeEntry entry = new RuntimeEntry();
    private boolean started;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startRuntime(intent);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        startRuntime(intent);
        return binder;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (started) Process.killProcess(Process.myPid());
    }

    private void startRuntime(Intent intent) {
        if (intent == null) return;
        started = true;
        entry.startProcess(this, intent);
    }
}
