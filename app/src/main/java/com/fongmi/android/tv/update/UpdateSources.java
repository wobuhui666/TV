package com.fongmi.android.tv.update;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Only the original metadata routes supply manifests and policy. Extra mirrors serve APKs only. */
public final class UpdateSources {

    private static final String RELEASES = "https://github.com/wobuhui666/TV/releases/";
    private static final String POLICY = "https://raw.githubusercontent.com/wobuhui666/TV/ui/apple-tv-redesign/ota/policy.json";
    /** Package of the edition that installs side by side with FongMi/TV; it has its own OTA manifest and APKs. */
    public static final String COEXIST_PACKAGE = "com.wobuhui666.android.tv";

    private UpdateSources() {
    }

    public static List<String> manifests(String mode) {
        return manifests(mode, null);
    }

    public static List<String> manifests(String mode, String packageName) {
        if (!("leanback".equals(mode) || "mobile".equals(mode))) throw new IllegalArgumentException("Unsupported mode");
        return mirrors(RELEASES + "latest/download/" + mode + suffix(packageName) + ".json");
    }

    /** File-name suffix shared by the coexist edition's OTA manifest and APK assets. */
    public static String suffix(String packageName) {
        return COEXIST_PACKAGE.equals(packageName) ? "-coexist" : "";
    }

    public static List<String> policies() {
        return mirrors(POLICY);
    }

    public static List<String> mirrors(String githubUrl) {
        validateSource(githubUrl);
        Set<String> sources = new LinkedHashSet<>();
        sources.add("https://gh-proxy.com/" + githubUrl);
        sources.add("https://ghfast.top/" + githubUrl);
        sources.add(githubUrl);
        return new ArrayList<>(sources);
    }

    public static List<String> downloads(UpdateManifest.Asset asset) {
        List<String> sources = mirrors(asset.url);
        sources.remove(asset.url);
        for (String host : new String[]{"gh-proxy.org", "v4.gh-proxy.org", "v6.gh-proxy.org",
                "cdn.gh-proxy.org", "ghproxy.net", "ghfile.geekertao.top", "gh.jsdelivr.fyi"}) {
            sources.add("https://" + host + "/" + asset.url);
        }
        // Immutable Hub commit, never a mirror-supplied host, branch or filename.
        if (asset.hfRepo != null && asset.hfRevision != null &&
                asset.hfRepo.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,95}/[A-Za-z0-9][A-Za-z0-9_-]{0,95}") &&
                asset.hfRevision.matches("[a-f0-9]{40}")) {
            String path = "/datasets/" + asset.hfRepo + "/resolve/" + asset.hfRevision
                    + asset.url.substring(asset.url.lastIndexOf('/'));
            for (String host : new String[]{"hf-mirror.com", "hf-cdn.sufy.com", "huggingface.co"}) {
                sources.add("https://" + host + path);
            }
        }
        sources.add(asset.url);
        return sources;
    }

    private static void validateSource(String value) {
        if (value == null) throw new IllegalArgumentException("Missing GitHub URL");
        try {
            URI uri = new URI(value);
            if ((!value.startsWith(RELEASES) && !value.equals(POLICY)) ||
                    uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawUserInfo() != null ||
                    uri.getPort() != -1 || !uri.normalize().equals(uri) || uri.getRawPath().contains("%")) {
                throw new IllegalArgumentException("Unsupported GitHub update URL");
            }
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid GitHub update URL", e);
        }
    }
}
