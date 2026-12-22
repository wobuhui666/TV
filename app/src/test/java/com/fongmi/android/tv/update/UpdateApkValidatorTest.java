package com.fongmi.android.tv.update;

import android.content.pm.PackageManager;

import com.fongmi.android.tv.update.UpdateApkValidator.Reason;
import com.fongmi.android.tv.update.UpdateApkValidator.ValidationException;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class UpdateApkValidatorTest {

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    @SuppressWarnings("deprecation")
    public void preservesLegacyArchiveQueryBeforeApi28() {
        assertEquals(PackageManager.GET_SIGNATURES,
                UpdateApkValidator.archiveSigningFlags(PackageManager.GET_SIGNATURES));
    }

    @Test
    @SuppressWarnings("deprecation")
    public void triggersArchiveCertificateCollectionWhileRequestingCurrentSigners() {
        assertEquals(PackageManager.GET_SIGNATURES | PackageManager.GET_SIGNING_CERTIFICATES,
                UpdateApkValidator.archiveSigningFlags(PackageManager.GET_SIGNING_CERTIFICATES));
    }

    @Test
    public void acceptsTheCompleteSignerSetRegardlessOfOrder() throws Exception {
        UpdateApkValidator.validateSigners(new String[]{"a"}, new String[]{"a"});
        UpdateApkValidator.validateSigners(new String[]{"a", "b"}, new String[]{"b", "a"});
        UpdateApkValidator.validateSigners(new String[]{"a", "a"}, new String[]{"a"});
        UpdateApkValidator.validateSigners(new String[]{"a"}, new String[]{"a", "a"});
    }

    @Test
    public void rejectsDifferentOrPartialSignerSets() {
        assertFailure(Reason.SIGNATURE, new String[]{"test"}, new String[]{"release"});
        assertFailure(Reason.SIGNATURE, new String[]{"a", "b"}, new String[]{"a"});
        assertFailure(Reason.SIGNATURE, new String[]{"a"}, new String[]{"a", "b"});
        assertFailure(Reason.SIGNATURE, new String[]{"a", "b"}, new String[]{"a", "c"});
    }

    @Test
    public void reportsWhichSignerSetIsUnavailableInsteadOfAMismatch() {
        String[] valid = {"a"};
        for (String[] unreadable : new String[][]{null, {}, {null}, {"a", null}}) {
            assertFailure(Reason.INSTALLED_SIGNATURE_UNAVAILABLE, unreadable, valid);
            assertFailure(Reason.APK_SIGNATURE_UNAVAILABLE, valid, unreadable);
            assertFailure(Reason.INSTALLED_SIGNATURE_UNAVAILABLE, unreadable, unreadable);
        }
    }

    @Test
    public void checksTheExactArmVariantAmongZipEntries() throws Exception {
        File apk = apk("AndroidManifest.xml", "classes.dex", "assets/notice", "lib/armeabi-v7a/libtv.so");
        UpdateApkValidator.validateContents(apk, "armeabi-v7a");
        assertEquals(Reason.ABI, assertThrows(ValidationException.class,
                () -> UpdateApkValidator.validateContents(apk, "arm64-v8a")).getReason());
        UpdateApkValidator.validateContents(apk("AndroidManifest.xml", "classes.dex", "lib/arm64-v8a/libtv.so"), "arm64-v8a");
    }

    @Test
    public void rejectsMissingLibrariesAndSimilarAbiDirectoryNames() throws Exception {
        File apk = apk("AndroidManifest.xml", "classes.dex", "lib/armeabi-v7a-other/libtv.so", "lib/armeabi-v7a/notice");
        assertEquals(Reason.ABI, assertThrows(ValidationException.class,
                () -> UpdateApkValidator.validateContents(apk, "armeabi-v7a")).getReason());
    }

    @Test
    public void requiresBothApkMetadataEntries() throws Exception {
        for (String entry : new String[]{"AndroidManifest.xml", "classes.dex"}) {
            File apk = apk(entry, "lib/armeabi-v7a/libtv.so");
            assertEquals(Reason.PARSE, assertThrows(ValidationException.class,
                    () -> UpdateApkValidator.validateContents(apk, "armeabi-v7a")).getReason());
        }
    }

    @Test
    public void rejectsInvalidZipFiles() throws Exception {
        File apk = temporary.newFile();
        Files.write(apk.toPath(), new byte[]{'P', 'K', 3, 4});
        assertThrows(IOException.class, () -> UpdateApkValidator.validateContents(apk, "armeabi-v7a"));
    }

    private static void assertFailure(Reason reason, String[] installed, String[] archive) {
        ValidationException error = assertThrows(ValidationException.class,
                () -> UpdateApkValidator.validateSigners(installed, archive));
        assertEquals(reason, error.getReason());
    }

    private File apk(String... entries) throws IOException {
        File file = temporary.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (String entry : entries) {
                zip.putNextEntry(new ZipEntry(entry));
                zip.closeEntry();
            }
        }
        return file;
    }
}
