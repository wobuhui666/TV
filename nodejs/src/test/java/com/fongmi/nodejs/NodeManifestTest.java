package com.fongmi.nodejs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.gson.JsonObject;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;

public class NodeManifestTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void verifyValidManifestAndTrustedKey() throws Exception {
        File index = write("index.js", "module.exports = { start() {} };");
        File config = write("index.config.js", "module.exports = { video: { sites: [] } };");
        KeyPair pair = generateRsaKeyPair();
        String manifestJson = createSignedManifest(index, config, pair);
        NodeManifest manifest = NodeManifest.parse(manifestJson);

        manifest.verify(index, config, "");
        manifest.verify(index, config, manifest.fingerprint());
        assertEquals(64, manifest.fingerprint().length());
    }

    @Test
    public void verifyRejectsTamperedFileWrongKeyAndBadSignature() throws Exception {
        File index = write("index.js", "module.exports = { start() {} };");
        File config = write("index.config.js", "module.exports = { video: { sites: [] } };");
        KeyPair pair = generateRsaKeyPair();
        NodeManifest manifest = NodeManifest.parse(createSignedManifest(index, config, pair));

        assertThrows(IOException.class, () -> manifest.verify(index, config, "0".repeat(64)));

        Files.writeString(index.toPath(), "module.exports = { hacked: true };", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> manifest.verify(index, config, ""));

        JsonObject badSig = new JsonObject();
        badSig.addProperty("version", 1);
        badSig.addProperty("algorithm", "SHA256withRSA");
        badSig.addProperty("indexSha256", NodeManifest.sha256(index));
        badSig.addProperty("configSha256", NodeManifest.sha256(config));
        badSig.addProperty("publicKey", Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        badSig.addProperty("signature", Base64.getEncoder().encodeToString(new byte[256]));
        assertThrows(IOException.class, () -> NodeManifest.parse(badSig.toString()).verify(index, config, ""));
    }

    @Test
    public void parseRejectsUnsupportedVersionOrAlgorithm() {
        assertThrows(IOException.class, () -> NodeManifest.parse("{\"version\":2,\"algorithm\":\"SHA256withRSA\"}"));
        assertThrows(IOException.class, () -> NodeManifest.parse("{\"version\":1,\"algorithm\":\"MD5withRSA\"}"));
    }

    private File write(String name, String content) throws IOException {
        File file = temp.newFile(name);
        Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
        return file;
    }

    private static KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static String createSignedManifest(File index, File config, KeyPair pair) throws Exception {
        String indexSha = NodeManifest.sha256(index);
        String configSha = NodeManifest.sha256(config);
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(pair.getPrivate());
        signature.update(NodeManifest.payload(indexSha, configSha));
        byte[] sig = signature.sign();

        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.addProperty("algorithm", "SHA256withRSA");
        root.addProperty("indexSha256", indexSha);
        root.addProperty("configSha256", configSha);
        root.addProperty("publicKey", Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        root.addProperty("signature", Base64.getEncoder().encodeToString(sig));
        return root.toString();
    }
}
