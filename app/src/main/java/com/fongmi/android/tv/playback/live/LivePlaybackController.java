package com.fongmi.android.tv.playback.live;

import androidx.annotation.Nullable;
import androidx.media3.common.C;

import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.EpgData;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.bean.Result;

public class LivePlaybackController {

    private final LiveNavigationPolicy navigationPolicy;
    private final LiveFallbackPolicy fallbackPolicy;
    private final LivePlaybackState state;
    private final LivePlaybackHost host;
    private long channelGeneration;

    public LivePlaybackController(LivePlaybackHost host, LivePlaybackState state) {
        this.state = state;
        this.host = host;
        this.navigationPolicy = new LiveNavigationPolicy(this, state, host);
        this.fallbackPolicy = new LiveFallbackPolicy(this, state, host);
    }

    public void reset() {
        channelGeneration++;
        state.reset();
    }

    public boolean restorePlayback() {
        if (state.getChannel() == null || state.getGroup() == null || state.getResult() == null
                || state.getPendingRequest() != null) return false;
        host.renderGroupSelection(state.getGroup());
        host.renderGroupChannels(state.getGroup());
        host.renderChannelSelection(state.getChannel());
        return true;
    }

    public void selectGroup(Group group) {
        state.setGroup(group);
        host.renderGroupSelection(group);
        host.renderGroupChannels(group);
    }

    public void selectChannel(Channel channel) {
        if (channel == null) return;
        channelGeneration++;
        state.setChannel(channel);
        host.renderChannelSelection(channel);
        refresh();
    }

    public boolean selectEpg(EpgData data) {
        return selectEpg(data, C.TIME_UNSET);
    }

    public boolean selectEpg(EpgData data, long startPositionMs) {
        Channel channel = state.getChannel();
        if (channel == null || data == null || !data.isValidRange() || data.isFuture()) return false;
        LivePlayRequest active = state.getActiveRequest();
        if (data.isInRange() && active != null && active.matches(channel)
                && (active.isCatchup() || active == state.getPendingRequest())) {
            if (active.isCatchup()) refresh();
            host.renderEpgSelection(channel, data);
            return true;
        }
        if (!data.isSelected()) {
            if (!channel.hasCatchup() && !channel.isRtsp()) return false;
            host.showCatchupReady(channel, data);
            host.renderEpgSelection(channel, data);
            startPositionMs = C.TIME_UNSET;
        }
        requestPlayback(LivePlayRequest.catchup(channel, data, startPositionMs), false);
        return true;
    }

    @Nullable
    public EpgData getGuideSelection(@Nullable EpgData current) {
        LivePlayRequest active = state.getActiveRequest();
        return active != null && active.isCatchup() ? active.getCatchupData() : current;
    }

    public void playbackReady() {
        state.playbackReady();
    }

    public boolean refreshAfterError(long position) {
        if (state.getPendingRequest() != null) return true;
        if (!state.canRetry()) return false;
        LivePlayRequest active = state.getActiveRequest();
        retryOrResume(active.isCatchup() ? position : C.TIME_UNSET, true);
        return true;
    }

    public void refresh() {
        Channel channel = state.getChannel();
        if (channel == null) return;
        LiveConfig.get().setKeep(channel);
        requestPlayback(LivePlayRequest.live(channel, C.TIME_UNSET), false);
    }

    public void refresh(long startPositionMs) {
        retryOrResume(startPositionMs, false);
    }

    private void retryOrResume(long position, boolean retry) {
        Channel channel = state.getChannel();
        if (channel == null) return;
        LivePlayRequest active = state.getActiveRequest();
        if (active != null && active.isCatchup() && active.getCatchupData().isValidRange()) {
            long resume = position != C.TIME_UNSET ? position : active.getPosition();
            requestPlayback(LivePlayRequest.catchup(channel, active.getCatchupData(), resume), retry);
        } else {
            requestPlayback(LivePlayRequest.live(channel, position), retry);
        }
    }

    private void requestPlayback(LivePlayRequest request, boolean retry) {
        state.setPendingRequest(request, retry);
        if (request.isCatchup()) host.requestCatchupUrl(request);
        else host.requestUrl(request);
        if (!request.isCatchup() || retry) host.showProgress();
        host.stopPlaybackForRefresh();
    }

    public void onUrlResult(Result result) {
        LivePlayRequest request = state.getPendingRequest();
        if (request == null) {
            if (result.hasMsg()) host.resetPlaybackForError(result.getMsg());
            return;
        }
        if (!request.matches(state.getChannel())) {
            state.clearPendingRequest();
            return;
        }
        String realUrl = result.getRealUrl();
        if (realUrl == null || realUrl.isEmpty()) {
            state.clearPendingRequest();
            playbackError(result.getMsg());
            return;
        }
        long position = result.hasPosition() ? result.getPosition() : request.getPosition();
        state.setResult(result);
        host.startPlayback(result, position, request.getChannel());
    }

    public void reclaim(long position) {
        Result result = state.getResult();
        Channel channel = state.getChannel();
        if (result == null || channel == null) return;
        host.startPlayback(result, position, channel);
    }

    public void playbackError(String msg) {
        if (state.getPendingRequest() != null) return;
        host.resetPlaybackForError(msg);
        fallbackPolicy.playbackError();
    }

    public void playbackEnded() {
        if (state.getPendingRequest() == null) fallbackPolicy.playbackEnded();
    }

    public void prevChannel() {
        navigationPolicy.moveChannel(-1);
    }

    public void nextChannel() {
        navigationPolicy.moveChannel(1);
    }

    public void prevLine() {
        switchLine(-1, true, true);
    }

    public void nextLine(boolean show) {
        switchLine(1, show, true);
    }

    void fallbackLine() {
        switchLine(1, true, false);
    }

    @Nullable
    public LiveLineSelection getLineSelection() {
        Channel channel = state.getChannel();
        return channel == null || channel.getUrls().size() <= 1 ? null : new LiveLineSelection(channel, channelGeneration);
    }

    public boolean isCurrentLineSelection(LiveLineSelection selection) {
        return selection != null && selection.matches(state.getChannel(), channelGeneration);
    }

    public boolean selectLine(LiveLineSelection selection, int index) {
        if (!isCurrentLineSelection(selection) || !selection.contains(index)) return false;
        Channel channel = state.getChannel();
        if (channel.getIndex() == index) return false;
        channel.setIndex(index);
        host.renderLineSelection(channel, false);
        refresh();
        return true;
    }

    private void switchLine(int step, boolean show, boolean wrap) {
        Channel channel = state.getChannel();
        LiveLineSelection selection = getLineSelection();
        if (selection == null) return;
        int size = channel.getUrls().size();
        int index = selection.getSelectedIndex();
        for (int offset = 1; offset < size; offset++) {
            index += step;
            if (!wrap && index >= size) return;
            index = Math.floorMod(index, size);
            if (!selection.contains(index)) continue;
            channel.setIndex(index);
            host.renderLineSelection(channel, show);
            refresh();
            return;
        }
    }
}
