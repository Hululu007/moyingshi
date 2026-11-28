package com.github.aiyingshi.osc.tv.playback.vod;

import com.github.aiyingshi.osc.tv.bean.Result;
import com.github.aiyingshi.osc.tv.playback.PlaybackResult;

import java.util.function.Consumer;

/** Orders foreground VOD requests and delivery on the main thread. */
public final class VodPlaybackController {
    private VodPlayRequest pending;

    public void requestPlayer(VodPlayRequest request) {
        pending = request;
    }

    public boolean applyPlayback(PlaybackResult<VodPlayRequest> playback, Consumer<Result> apply) {
        if (pending == null || playback.request() != pending) return false;
        pending = null;
        apply.accept(playback.result());
        return true;
    }

    public void invalidate() {
        pending = null;
    }
}
