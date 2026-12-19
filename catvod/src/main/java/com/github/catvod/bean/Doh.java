package com.github.catvod.bean;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.catvod.crawler.R;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Doh {

    @SerializedName("name")
    private String name;
    @SerializedName("url")
    private String url;
    @SerializedName("ips")
    private List<String> ips;

    public static List<Doh> get(Context context) {
        List<Doh> items = new ArrayList<>();
        String[] urls = context.getResources().getStringArray(R.array.doh_url);
        String[] names = context.getResources().getStringArray(R.array.doh_name);
        for (int i = 0; i < names.length; i++) items.add(new Doh().name(names[i]).url(urls[i]));
        return items;
    }

    /** DoH provider used until the user selects one in settings. */
    public static final String DEFAULT_URL = "https://doh.pub/dns-query";

    /** The default provider (Tencent) taken from the shipped list. */
    public static Doh defaultItem(Context context) {
        return pickDefault(context == null ? Collections.emptyList() : get(context));
    }

    static Doh pickDefault(List<Doh> items) {
        for (Doh item : items) if (DEFAULT_URL.equals(item.getUrl())) return item;
        return new Doh().name("Tencent").url(DEFAULT_URL);
    }

    public static Doh objectFrom(String str) {
        Doh item = new Gson().fromJson(str, Doh.class);
        return item == null ? new Doh() : item;
    }

    public static List<Doh> arrayFrom(JsonElement element) {
        try {
            Type listType = new TypeToken<List<Doh>>() {}.getType();
            List<Doh> items = new Gson().fromJson(element, listType);
            return items == null ? new ArrayList<>() : items;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public Doh name(String name) {
        this.name = name;
        return this;
    }

    public Doh url(String url) {
        this.url = url;
        return this;
    }

    public String getName() {
        return name == null ? "" : name;
    }

    public String getUrl() {
        return url == null ? "" : url;
    }

    public List<String> getIps() {
        return ips == null ? Collections.emptyList() : ips;
    }

    public List<InetAddress> getHosts() {
        try {
            List<InetAddress> list = new ArrayList<>();
            for (String ip : getIps()) list.add(InetAddress.getByName(ip));
            return list.isEmpty() ? null : list;
        } catch (Exception ignored) {
            return null;
        }
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof Doh it)) return false;
        return getUrl().equals(it.getUrl());
    }

    @Override
    public int hashCode() {
        return getUrl().hashCode();
    }

    @NonNull
    @Override
    public String toString() {
        return new Gson().toJson(this);
    }
}
