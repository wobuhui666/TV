package com.fongmi.android.tv.source;

import com.fongmi.android.tv.bean.DiscoverMediaKey;
import com.fongmi.android.tv.bean.Vod;
import com.github.catvod.utils.Util;

public final class LibraryIdentity {
    private LibraryIdentity() { }

    public static String reference(Vod item, int cid) {
        DiscoverMediaKey key = DiscoverMediaKey.parse(item.getId());
        if (key != null) return key.toString();
        String site = item.getSiteKey();
        return "source:" + cid + ":" + site.length() + ":" + site + ":" + item.getId();
    }

    public static String sourceKey(Vod item) {
        String site = item.getSiteKey().length() + ":" + item.getSiteKey() + ":";
        if (item.getId().isEmpty() && item.isAction()) return "action:" + site + item.getAction();
        return site + item.getId();
    }

    public static String folderItemKey(Vod item) {
        String source = sourceKey(item);
        if (item.isFolder() || item.isAction() || item.getPlayId().isEmpty()) return "folderItem:" + source;
        return "folderItem:play:" + Util.sha256(item.getPlayId()) + ":" + source;
    }
}
