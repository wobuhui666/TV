package com.fongmi.android.tv.playback.live;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Epg;
import com.fongmi.android.tv.bean.EpgData;

import java.time.ZoneId;

public final class LiveEpgPolicy {

    @Nullable
    public static EpgData next(Channel channel, ZoneId zoneId, @Nullable LivePlayRequest active) {
        if (channel == null || active == null || !active.isCatchup() || !active.matches(channel)) return null;
        Epg epg = channel.getGuide(zoneId);
        int current = epg.getInRange();
        int position = epg.getList().indexOf(active.getCatchupData()) + 1;
        return position <= current && position > 0 && position < epg.getList().size() ? epg.getList().get(position) : null;
    }

    @Nullable
    public static EpgData current(Channel channel, ZoneId zoneId) {
        return channel == null ? null : channel.getData(zoneId).getCurrent();
    }
}
