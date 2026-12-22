package com.fongmi.android.tv.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import com.fongmi.android.tv.BuildConfig;

import java.io.File;
import java.io.IOException;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Mirrors may return an unrelated APK; only our package, version, ABI and signer are accepted. */
public final class UpdateApkValidator implements UpdateDownloader.Validator {
    private final Context context;
    private final int expectedCode;

    public UpdateApkValidator(Context context, int expectedCode) {
        this.context = context;
        this.expectedCode = expectedCode;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void validate(File file) throws IOException {
        try {
            // Bypass the application's source-compatibility PackageManager hook.
            PackageManager manager = context.getApplicationContext() instanceof android.app.Application
                    ? ((android.app.Application) context.getApplicationContext()).getBaseContext().getPackageManager()
                    : context.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo archive = manager.getPackageArchiveInfo(file.getAbsolutePath(), archiveSigningFlags(flags));
            if (archive == null) throw new ValidationException(Reason.PARSE, "Cannot parse update APK");
            if (!BuildConfig.APPLICATION_ID.equals(archive.packageName)) throw new ValidationException(Reason.PACKAGE, "Wrong update package");
            long code = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
            if (code != expectedCode || code <= BuildConfig.VERSION_CODE) throw new ValidationException(Reason.VERSION, "Wrong update version");
            PackageInfo installed;
            try {
                installed = manager.getPackageInfo(BuildConfig.APPLICATION_ID, flags);
            } catch (PackageManager.NameNotFoundException | RuntimeException error) {
                throw new ValidationException(Reason.INSTALLED_SIGNATURE_UNAVAILABLE, "Cannot read installed signature", error);
            }
            validateSigners(signers(installed), signers(archive));
            validateContents(file, BuildConfig.FLAVOR_abi.replace('_', '-'));
        } catch (ValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new ValidationException(Reason.PARSE, "Cannot verify update APK", e);
        }
    }

    @SuppressWarnings("deprecation")
    static int archiveSigningFlags(int installedFlags) {
        // Some Android 9, 10 and 13 builds only collect archive certificates with GET_SIGNATURES.
        return installedFlags | PackageManager.GET_SIGNATURES;
    }

    public enum Reason {
        PACKAGE, VERSION, INSTALLED_SIGNATURE_UNAVAILABLE, APK_SIGNATURE_UNAVAILABLE, SIGNATURE, ABI, PARSE
    }

    public static final class ValidationException extends IOException {
        private final Reason reason;

        private ValidationException(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        private ValidationException(Reason reason, String message, Exception cause) {
            super(message, cause);
            this.reason = reason;
        }

        public Reason getReason() {
            return reason;
        }
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signers(PackageInfo info) {
        if (info == null) return null;
        try {
            if (Build.VERSION.SDK_INT < 28) return info.signatures;
            // The legacy field can contain the oldest signer after a key rotation.
            return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    static <T> void validateSigners(T[] installed, T[] archive) throws ValidationException {
        Set<T> expected = signerSet(installed, Reason.INSTALLED_SIGNATURE_UNAVAILABLE);
        Set<T> actual = signerSet(archive, Reason.APK_SIGNATURE_UNAVAILABLE);
        if (!expected.equals(actual)) throw new ValidationException(Reason.SIGNATURE, "Wrong update signature");
    }

    private static <T> Set<T> signerSet(T[] signatures, Reason missing) throws ValidationException {
        if (signatures == null || signatures.length == 0) throw new ValidationException(missing, "No signing certificates");
        Set<T> signers = new HashSet<>();
        for (T signature : signatures) {
            if (signature == null) throw new ValidationException(missing, "Invalid signing certificates");
            signers.add(signature);
        }
        return signers;
    }

    static void validateContents(File file, String abi) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            if (zip.getEntry("AndroidManifest.xml") == null || zip.getEntry("classes.dex") == null) {
                throw new ValidationException(Reason.PARSE, "Invalid update APK structure");
            }
            String prefix = "lib/" + abi + "/";
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(prefix) && entry.getName().endsWith(".so")) return;
            }
            throw new ValidationException(Reason.ABI, "Wrong update ABI");
        }
    }
}
