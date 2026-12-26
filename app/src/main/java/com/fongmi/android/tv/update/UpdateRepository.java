package com.fongmi.android.tv.update;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Bounded metadata requests with fallback on transport AND parsing failures. */
public final class UpdateRepository {
    private static final int MAX_JSON_BYTES = 256 * 1024;
    private final OkHttpClient client;
    private volatile Call call;
    private volatile UpdateRace<UpdateManifest> manifests;
    private volatile boolean cancelled;

    public UpdateRepository(OkHttpClient client) {
        this.client = client.newBuilder().connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS)
                .followSslRedirects(false).build();
    }

    public UpdateManifest manifest(String packageName, String mode, String abi, int installedCode) throws IOException {
        return manifest(UpdateSources.manifests(mode, packageName), packageName, mode, abi, installedCode);
    }

    UpdateManifest manifest(List<String> urls, String packageName, String mode, String abi, int installedCode) throws IOException {
        checkCancelled();
        try (UpdateRace<UpdateManifest> race = new UpdateRace<>()) {
            manifests = race;
            for (String url : urls) {
                checkCancelled();
                race.submit(request(url), response -> UpdateManifest.parse(read(response), packageName, mode, abi));
            }
            UpdateManifest newest = null;
            UpdateManifest result;
            while ((result = race.next()) != null) {
                checkCancelled();
                if (result.code > installedCode) return result;
                // A fast stale cache cannot establish that the app is up to date.
                if (newest == null || newest.code < result.code) newest = result;
            }
            checkCancelled();
            if (newest != null) return newest;
            throw new IOException("No update manifest available");
        } finally {
            manifests = null;
        }
    }

    public UpdatePolicy policy() throws IOException {
        return policy(UpdateSources.policies());
    }

    UpdatePolicy policy(List<String> urls) throws IOException {
        IOException failure = new IOException("No update policy available");
        for (String url : urls) {
            checkCancelled();
            try {
                return UpdatePolicy.parse(read(url));
            } catch (IOException e) {
                failure = e;
            }
        }
        checkCancelled();
        throw failure;
    }

    private Call request(String url) {
        return client.newCall(new Request.Builder().url(url)
                .header("Accept", "application/json").header("Cache-Control", "no-cache").build());
    }

    private String read(String url) throws IOException {
        checkCancelled();
        Call request = request(url);
        call = request;
        if (cancelled) request.cancel();
        try (Response response = request.execute()) {
            return read(response);
        } finally {
            call = null;
        }
    }

    private String read(Response response) throws IOException {
        if (!response.isSuccessful() || response.body() == null) throw new IOException("Update metadata HTTP " + response.code());
        if (response.body().contentLength() > MAX_JSON_BYTES) throw new IOException("Update metadata too large");
        try (InputStream input = response.body().byteStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                checkCancelled();
                if (output.size() + count > MAX_JSON_BYTES) throw new IOException("Update metadata too large");
                output.write(buffer, 0, count);
            }
            checkCancelled();
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    public void cancel() {
        cancelled = true;
        UpdateRace<UpdateManifest> active = manifests;
        if (active != null) active.close();
        Call pending = call;
        if (pending != null) pending.cancel();
    }

    private void checkCancelled() throws InterruptedIOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Update check cancelled");
    }
}
