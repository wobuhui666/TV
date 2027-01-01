package com.fongmi.android.tv.bean;

import android.net.Uri;
import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Auth;
import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public class Url {

    @SerializedName("values")
    private List<Value> values;
    @SerializedName("position")
    private int position;
    private transient Map<Value, Auth.Context> smbAuth;

    public static Url objectFrom(JsonElement element) {
        try {
            return App.gson().fromJson(element, Url.class);
        } catch (Exception e) {
            return create();
        }
    }

    public static Url create() {
        return new Url();
    }

    public List<Value> getValues() {
        return values = values == null ? new ArrayList<>() : values;
    }

    public int getPosition() {
        return position;
    }

    public Uri uri() {
        return UrlUtil.uri(v());
    }

    /** Removes SMB user information from every source while retaining it by source identity. */
    public boolean captureSmbAuth() {
        for (Value value : getValues()) {
            if (value == null) continue;
            String url = value.getV();
            if (!url.regionMatches(true, 0, "smb:", 0, 4)) continue;
            Uri source = Uri.parse(url);
            Uri clean = Auth.stripSmbUserInfo(source);
            if (clean == source) continue;
            Auth.Context auth = Auth.captureSmb(url);
            if (auth == null) throw new IllegalArgumentException("Invalid SMB playback URL");
            if (smbAuth == null) smbAuth = new IdentityHashMap<>();
            smbAuth.put(value, auth);
            value.setV(clean.toString());
        }
        return smbAuth != null;
    }

    public Auth.Context getSmbAuth() {
        if (smbAuth == null || position < 0) return null;
        List<Value> sources = getValues();
        return position < sources.size() ? smbAuth.get(sources.get(position)) : null;
    }

    public String v() {
        return v(getPosition());
    }

    public String v(int position) {
        return position >= getValues().size() ? "" : getValues().get(position).getV();
    }

    public String n(int position) {
        return position >= getValues().size() ? "" : getValues().get(position).getN();
    }

    public Url add(String v) {
        getValues().add(Value.create(v));
        return this;
    }

    public Url add(String n, String v) {
        getValues().add(Value.create(n, v));
        return this;
    }

    public Url replace(String url) {
        if (getValues().isEmpty()) return add(url);
        Value value = getValues().get(getPosition());
        if (smbAuth != null && !value.getV().equals(url)) smbAuth.remove(value);
        value.setV(url);
        return this;
    }

    public Url set(int position) {
        this.position = Math.min(position, getValues().size() - 1);
        return this;
    }

    public boolean isEmpty() {
        return getValues().isEmpty() || TextUtils.isEmpty(v());
    }

    public boolean isMulti() {
        return getValues().size() > 1;
    }
}
