package com.fongmi.nodejs;

import android.content.Context;
import android.content.ContextWrapper;

import com.github.catvod.runtime.NodeRuntimeApi;
import com.github.catvod.utils.Crypto;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class NodeBundleRollbackTest {

    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private static final String GOOD = "module.exports = { start() {} };";
    private static final String BAD = "throw new Error('broken update');";
    private static final String CONFIG = "module.exports = {};";

    @Test
    public void shouldRestoreAcceptedBundleAfterRejectingAnUpdate() throws Exception {
        Fixture fixture = fixture();
        writeBundle(new File(fixture.root, "previous"), GOOD, false);
        NodeClient client = new NodeClient(fixture.context, null);
        Field bundle = NodeClient.class.getDeclaredField("bundle");
        bundle.setAccessible(true);
        bundle.set(client, NodeBundle.readStored(new File(fixture.root, "active")));
        assertTrue(client.fail(new NodeRuntimeApi.LoadedConfig("{}", 0)));
        NodeBundle retry = NodeBundle.prepare(fixture.context, fixture.url);
        assertEquals(GOOD, Files.readString(retry.getIndex().toPath()));
        assertFalse(retry.isPending());
    }

    @Test
    public void shouldRefuseRejectedVersionWithoutAnAcceptedFallback() throws Exception {
        Fixture fixture = fixture();
        NodeBundle current = NodeBundle.readStored(new File(fixture.root, "active"));
        assertNull(current.reject());
        assertThrows(IOException.class, () -> NodeBundle.prepare(fixture.context, fixture.url));
        assertFalse(new File(fixture.root, "active").exists());
    }

    @Test
    public void shouldAllowANewerVersionAfterRejectingAnUpdate() throws Exception {
        Fixture fixture = fixture();
        writeBundle(new File(fixture.root, "previous"), GOOD, false);
        NodeBundle.readStored(new File(fixture.root, "active")).reject();
        String newer = "module.exports = { start() { return 42; } };";
        writeBundle(fixture.source, newer, false);
        NodeBundle next = NodeBundle.prepare(fixture.context, fixture.url);
        assertEquals(newer, Files.readString(next.getIndex().toPath()));
        assertTrue(next.isPending());
        next.accept();
        assertFalse(new File(fixture.root, "rejected.version").exists());
    }

    @Test
    public void shouldPreserveAcceptedBundleWhenAnOldFailureArrives() throws Exception {
        Fixture fixture = fixture();
        NodeBundle pending = NodeBundle.readStored(new File(fixture.root, "active"));
        pending.accept();
        assertNull(pending.reject());
        assertTrue(new File(fixture.root, "active/index.js").isFile());
    }

    @Test
    public void shouldNotUseAnUnacceptedPreviousVersionAsFallback() throws Exception {
        Fixture fixture = fixture();
        writeBundle(new File(fixture.root, "previous"), GOOD, true);
        assertNull(NodeBundle.readStored(new File(fixture.root, "active")).reject());
        assertThrows(IOException.class, () -> NodeBundle.prepare(fixture.context, fixture.url));
    }

    private Fixture fixture() throws Exception {
        File files = temporary.newFolder("files");
        File source = temporary.newFolder("source");
        String url = new File(source, "index.js.md5").getAbsolutePath();
        File root = new File(files, "nodejs/bundles/" + Crypto.sha256(url));
        writeBundle(new File(root, "active"), BAD, true);
        writeBundle(source, BAD, false);
        Context context = new ContextWrapper(null) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return files; }
        };
        return new Fixture(context, root, source, url);
    }

    private static void writeBundle(File root, String index, boolean pending) throws Exception {
        Files.createDirectories(root.toPath());
        Files.writeString(new File(root, "index.js").toPath(), index);
        Files.writeString(new File(root, "index.config.js").toPath(), CONFIG);
        Files.writeString(new File(root, "index.js.md5").toPath(), Crypto.md5(index));
        Files.writeString(new File(root, "index.config.js.md5").toPath(), Crypto.md5(CONFIG));
        if (pending) Files.writeString(new File(root, ".pending").toPath(), "pending");
    }

    private record Fixture(Context context, File root, File source, String url) {}
}
