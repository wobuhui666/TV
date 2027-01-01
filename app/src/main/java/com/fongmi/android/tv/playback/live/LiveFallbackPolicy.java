package com.fongmi.android.tv.playback.live;

import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.setting.LiveSetting;

class LiveFallbackPolicy {

    private final LivePlaybackController controller;
    private final LivePlaybackState state;
    private final LivePlaybackHost host;

    LiveFallbackPolicy(LivePlaybackController controller, LivePlaybackState state, LivePlaybackHost host) {
        this.controller = controller;
        this.state = state;
        this.host = host;
    }

    void playbackError() {
        Channel channel = state.getChannel();
        if (!LiveSetting.isChange() || channel == null || channel.isLast()) return;
        controller.fallbackLine();
    }

    void playbackEnded() {
        LivePlayRequest active = state.getActiveRequest();
        if (host.isPlayerLive() || (active != null && active.isCatchup())) checkNext();
        else controller.nextChannel();
    }

    private void checkNext() {
        Channel channel = state.getChannel();
        if (channel == null) return;
        EpgData data = LiveEpgPolicy.next(channel, host.getZoneId(), state.getActiveRequest());
        if (data != null && controller.selectEpg(data)) return;
        data = LiveEpgPolicy.current(channel, host.getZoneId());
        if (data != null) host.renderEpgSelection(channel, data);
        controller.refresh();
    }
}
