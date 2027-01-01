package com.fongmi.android.tv.playback.live;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.bean.Channel;
import com.fongmi.android.tv.bean.Group;
import com.fongmi.android.tv.bean.Result;

public class LivePlaybackState {

    private LivePlayRequest pendingRequest;
    private LivePlayRequest resolvedRequest;
    private Result result;
    private Channel channel;
    private Group group;
    private boolean refreshAttempted;

    public void reset() {
        pendingRequest = null;
        resolvedRequest = null;
        refreshAttempted = false;
        channel = null;
        result = null;
        group = null;
    }

    public Group getGroup() {
        return group;
    }

    public void setGroup(Group group) {
        this.group = group;
    }

    public Channel getChannel() {
        return channel;
    }

    public void setChannel(Channel channel) {
        this.channel = channel;
        this.group = channel != null ? channel.getGroup() : group;
    }

    @Nullable
    public LivePlayRequest getActiveRequest() {
        LivePlayRequest active = pendingRequest != null ? pendingRequest : resolvedRequest;
        return active != null && active.matches(channel) ? active : null;
    }

    public void playbackReady() {
        if (pendingRequest == null) refreshAttempted = false;
    }

    @Nullable
    public Result getResult() {
        return resolvedRequest != null && !resolvedRequest.matches(channel) ? null : result;
    }

    public void setResult(Result result) {
        resolvedRequest = pendingRequest;
        pendingRequest = null;
        this.result = result;
    }

    @Nullable
    public LivePlayRequest getPendingRequest() {
        return pendingRequest;
    }

    public void setPendingRequest(LivePlayRequest pendingRequest) {
        setPendingRequest(pendingRequest, false);
    }

    boolean canRetry() {
        return !refreshAttempted && getActiveRequest() != null && pendingRequest == null;
    }

    void setPendingRequest(LivePlayRequest pendingRequest, boolean retry) {
        // Keep the HTTP retry limit through resolution, player recreation and re-prepare.
        refreshAttempted = retry;
        resolvedRequest = null;
        result = null;
        this.pendingRequest = pendingRequest;
    }

    public void clearPendingRequest() {
        this.pendingRequest = null;
    }
}
