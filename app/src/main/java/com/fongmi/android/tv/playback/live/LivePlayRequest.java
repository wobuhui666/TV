package com.fongmi.android.tv.playback.live;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.EpgData;

import java.util.Objects;

public final class LivePlayRequest {

    private final Channel channel;
    private final EpgData data;
    private final long position;
    private final int line;
    private final String lineUrl;

    private LivePlayRequest(@NonNull Channel channel, @Nullable EpgData data, long position) {
        this.channel = channel;
        this.data = data;
        this.position = position;
        this.line = channel.getIndex();
        this.lineUrl = currentUrl();
    }

    public static LivePlayRequest live(@NonNull Channel channel, long position) {
        return new LivePlayRequest(channel, null, position);
    }

    public static LivePlayRequest catchup(@NonNull Channel channel, @NonNull EpgData data, long position) {
        return new LivePlayRequest(channel, data, position);
    }

    public Channel getChannel() {
        return channel;
    }

    public boolean isCatchup() {
        return data != null;
    }

    @NonNull
    public EpgData getCatchupData() {
        if (data == null) throw new IllegalStateException("Not a catchup request");
        return data;
    }

    public long getPosition() {
        return position;
    }

    public boolean matches(@Nullable Channel current) {
        // Channel.equals groups stations by name, even across different sources.
        return channel == current && line == channel.getIndex() && Objects.equals(lineUrl, currentUrl());
    }

    @Nullable
    private String currentUrl() {
        return line < channel.getUrls().size() ? channel.getUrls().get(line) : null;
    }
}
