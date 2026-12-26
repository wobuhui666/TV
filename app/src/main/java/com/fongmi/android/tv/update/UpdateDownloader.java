package com.fongmi.android.tv.update;

import com.fongmi.android.tv.cache.CacheLease;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Samples mirrors in parallel. Only the selected full response writes to disk. */
public final class UpdateDownloader {

    private static final byte[] APK_HEADER = {'P', 'K', 3, 4};
    private static final int SAMPLE_BYTES = 128 * 1024;
    private static final long MAX_SIZE = 512L * 1024 * 1024;

    private final OkHttpClient client;
    private final Object lock = new Object();
    private volatile boolean cancelled;
    private Call activeCall;
    private UpdateRace<String> probes;
    private Thread worker;

    public UpdateDownloader(OkHttpClient client) {
        this.client = client.newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                // Large APKs may take several minutes; stalled reads still fail after 12 seconds.
                .callTimeout(600, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followSslRedirects(false)
                .build();
    }

    /** Cancellation is permanent; create a new instance for another user action. */
    public void cancel() {
        synchronized (lock) {
            cancelled = true;
            if (probes != null) probes.close();
            if (activeCall != null) activeCall.cancel();
            if (worker != null && worker != Thread.currentThread()) worker.interrupt();
        }
    }

    public File download(List<String> urls, File target, long expectedSize, String sha256,
                         Validator validator, Progress progress) throws IOException {
        if (urls == null || urls.isEmpty()) throw new IOException("No update download sources");
        if (validator == null) throw new IOException("Missing update validator");
        String expectedHash = sha256 == null ? "" : sha256.trim();
        if (!expectedHash.isEmpty() && !expectedHash.matches("(?i)[0-9a-f]{64}")) {
            throw new IOException("Invalid update SHA-256");
        }
        List<String> candidates = new ArrayList<>(urls);
        File partial = new File(target.getPath() + ".part");
        UpdateRace<String> race = new UpdateRace<>();
        synchronized (lock) {
            checkCancelled();
            if (worker != null) throw new IOException("Update download already running");
            probes = race;
            worker = Thread.currentThread();
        }
        boolean completed = false;
        try (race; CacheLease lease = CacheLease.acquire(target, partial)) {
            File parent = target.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
                throw new LocalFileException("Cannot create update directory");
            }
            delete(target);
            delete(partial);
            IOException failures = new IOException("All update download sources failed");
            int total = candidates.size();
            if (total > 1 && expectedSize >= 1024 * 1024 && !expectedHash.isEmpty()) {
                probe(candidates, expectedSize);
            }
            for (int attempt = 1; attempt <= total; attempt++) {
                checkCancelled();
                boolean verified = false;
                try {
                    String url = race.next();
                    // Servers that reject Range can still serve a normal GET.
                    if (url == null) url = candidates.get(0);
                    candidates.remove(url);
                    Request request = request(url).build();
                    publishSource(progress, attempt, total, request.url().host());
                    publish(progress, 0);
                    downloadSource(request, partial, expectedSize, expectedHash, progress);
                    checkCancelled();
                    // Every source must return these exact bytes. A different mirror cannot
                    // repair a package, version, signer or device rejection after SHA verification.
                    verified = !expectedHash.isEmpty();
                    if (verified) race.close();
                    publishVerifying(progress);
                    validator.validate(partial);
                    synchronized (lock) {
                        checkCancelled();
                        if (!partial.renameTo(target)) throw new LocalFileException("Cannot finalize update file");
                        publish(progress, 100);
                        checkCancelled();
                        completed = true;
                        CacheLease.protectFor(target, TimeUnit.MINUTES.toMillis(10));
                        return target;
                    }
                } catch (IOException failure) {
                    checkCancelled();
                    if (verified || failure instanceof LocalFileException) throw failure;
                    failures.addSuppressed(failure);
                } finally {
                    synchronized (lock) {
                        activeCall = null;
                    }
                    delete(partial);
                }
            }
            checkCancelled();
            throw failures;
        } finally {
            synchronized (lock) {
                activeCall = null;
                worker = null;
                probes = null;
            }
            if (!completed) delete(target);
            delete(partial);
        }
    }

    private Request.Builder request(String url) throws IOException {
        try {
            return new Request.Builder().url(url).header("Accept-Encoding", "identity");
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid update download URL", invalid);
        }
    }

    private void probe(List<String> urls, long expectedSize) throws IOException {
        for (String url : urls) {
            checkCancelled();
            Request request;
            try {
                request = request(url).header("Range", "bytes=0-" + (SAMPLE_BYTES - 1)).build();
            } catch (IOException invalid) {
                continue;
            }
            Call call = client.newCall(request);
            call.timeout().timeout(5, TimeUnit.SECONDS);
            probes.submit(call, response -> {
                boolean partial = response.code() == 206;
                if (partial) {
                    String range = "bytes 0-" + (SAMPLE_BYTES - 1) + "/" + expectedSize;
                    if (!range.equalsIgnoreCase(response.header("Content-Range"))) {
                        throw new IOException("Unexpected update range");
                    }
                } else if (response.code() != 200) {
                    throw new IOException("Update HTTP " + response.code());
                }
                ResponseBody body = checkedBody(response, partial ? SAMPLE_BYTES : expectedSize);
                // Measure a real prefix including connection setup, even if Range was ignored.
                body.source().require(SAMPLE_BYTES);
                for (int i = 0; i < APK_HEADER.length; i++) {
                    if (body.source().getBuffer().getByte(i) != APK_HEADER[i]) {
                        throw new IOException("Update source returned an invalid APK header");
                    }
                }
                return url;
            });
        }
    }

    private static ResponseBody checkedBody(Response response, long expectedSize) throws IOException {
        if (!response.isSuccessful()) throw new IOException("Update HTTP " + response.code());
        ResponseBody body = response.body();
        if (body == null) throw new IOException("Empty update response");
        String type = response.header("Content-Type", "").toLowerCase(Locale.ROOT);
        if (type.startsWith("text/") || type.contains("json") || type.contains("xml")) {
            throw new IOException("Update source returned a document instead of an APK");
        }
        long size = body.contentLength();
        if (size == 0 || (expectedSize > 0 ? size > 0 && size != expectedSize : size > MAX_SIZE)) {
            throw new IOException("Unexpected update response size");
        }
        return body;
    }

    private void downloadSource(Request request, File partial, long expectedSize, String expectedHash,
                                Progress progress) throws IOException {
        Call call = client.newCall(request);
        synchronized (lock) {
            checkCancelled();
            activeCall = call;
        }
        try (Response response = call.execute()) {
            checkCancelled();
            ResponseBody body = checkedBody(response, expectedSize);
            long declaredSize = body.contentLength();
            long limit = expectedSize > 0 ? expectedSize : MAX_SIZE;
            MessageDigest digest = sha256();
            long total = 0;
            long progressSize = expectedSize > 0 ? expectedSize : declaredSize;
            int lastPercent = 0;
            long lastTime = System.nanoTime();
            long lastBytes = 0;
            int headerSize = 0;
            try (InputStream input = body.byteStream(); FileOutputStream output = openOutput(partial)) {
                byte[] buffer = new byte[32768];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    checkCancelled();
                    if (read == 0) continue;
                    if (read > limit - total) throw new IOException("Update exceeds expected size");
                    total += read;
                    for (int i = 0; headerSize < APK_HEADER.length && i < read; i++) {
                        if (buffer[i] != APK_HEADER[headerSize++]) {
                            throw new IOException("Update source returned an invalid APK header");
                        }
                    }
                    try {
                        output.write(buffer, 0, read);
                    } catch (IOException failure) {
                        throw new LocalFileException("Cannot write update file", failure);
                    }
                    digest.update(buffer, 0, read);
                    long now = System.nanoTime();
                    if (progress != null && now - lastTime >= TimeUnit.MILLISECONDS.toNanos(750)) {
                        synchronized (lock) {
                            checkCancelled();
                            progress.onSpeed((total - lastBytes) * 1_000_000_000L / (now - lastTime));
                        }
                        lastTime = now;
                        lastBytes = total;
                    }
                    if (progressSize > 0) {
                        int percent = (int) Math.min(99, total * 100.0 / progressSize);
                        if (percent != lastPercent) {
                            publish(progress, percent);
                            lastPercent = percent;
                        }
                    }
                }
                checkCancelled();
                if (total < 4 || (expectedSize > 0 && total != expectedSize) ||
                        (declaredSize >= 0 && total != declaredSize)) {
                    throw new IOException("Incomplete update download");
                }
                if (!expectedHash.isEmpty() && !expectedHash.equalsIgnoreCase(hex(digest.digest()))) {
                    throw new IOException("Update SHA-256 mismatch");
                }
                try {
                    output.getFD().sync();
                } catch (IOException failure) {
                    throw new LocalFileException("Cannot save update file", failure);
                }
            }
        }
    }

    private void publish(Progress progress, int percent) throws IOException {
        synchronized (lock) {
            checkCancelled();
            if (progress != null) progress.update(percent);
            checkCancelled();
        }
    }

    private void publishSource(Progress progress, int attempt, int total, String host) throws IOException {
        synchronized (lock) {
            checkCancelled();
            if (progress != null) progress.onSource(attempt, total, host);
            checkCancelled();
        }
    }

    private void publishVerifying(Progress progress) throws IOException {
        synchronized (lock) {
            checkCancelled();
            if (progress != null) progress.onVerifying();
            checkCancelled();
        }
    }

    private void checkCancelled() throws InterruptedIOException {
        if (cancelled || Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Update download cancelled");
        }
    }

    private static void delete(File file) throws IOException {
        if (file.exists() && !file.delete()) throw new LocalFileException("Cannot remove update file: " + file.getName());
    }

    private static FileOutputStream openOutput(File file) throws IOException {
        try {
            return new FileOutputStream(file) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } catch (IOException failure) {
                        throw new LocalFileException("Cannot close update file", failure);
                    }
                }
            };
        } catch (IOException failure) {
            throw new LocalFileException("Cannot create update file", failure);
        }
    }

    private static MessageDigest sha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-256 unavailable", impossible);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(Character.forDigit((value >>> 4) & 15, 16));
            result.append(Character.forDigit(value & 15, 16));
        }
        return result.toString();
    }

    public interface Validator {
        void validate(File file) throws IOException;
    }

    public interface Progress {
        void update(int percent);

        default void onSource(int attempt, int total) {}

        default void onSource(int attempt, int total, String host) { onSource(attempt, total); }

        default void onSpeed(long bytesPerSecond) {}

        default void onVerifying() {}
    }

    public static final class LocalFileException extends IOException {
        private LocalFileException(String message) {
            super(message);
        }

        private LocalFileException(String message, IOException cause) {
            super(message, cause);
        }
    }
}
