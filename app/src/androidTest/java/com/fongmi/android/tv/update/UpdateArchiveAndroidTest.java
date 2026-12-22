package com.fongmi.android.tv.update;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

@RunWith(AndroidJUnit4.class)
public class UpdateArchiveAndroidTest {

    @Test
    @SuppressWarnings("deprecation")
    public void archiveQueryReturnsTheCurrentInstalledCertificates() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Application app = (Application) target.getApplicationContext();
        PackageManager manager = app.getBaseContext().getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo installed = manager.getPackageInfo(target.getPackageName(), flags);
        PackageInfo archive = manager.getPackageArchiveInfo(target.getApplicationInfo().sourceDir,
                UpdateApkValidator.archiveSigningFlags(flags));
        assertNotNull(archive);
        assertEquals(installed.packageName, archive.packageName);
        UpdateApkValidator.validateSigners(current(installed), current(archive));
    }

    @SuppressWarnings("deprecation")
    private Signature[] current(PackageInfo info) {
        if (Build.VERSION.SDK_INT < 28) return info.signatures;
        assertNotNull(info.signingInfo);
        return info.signingInfo.getApkContentsSigners();
    }
}
