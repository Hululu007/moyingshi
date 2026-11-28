package com.github.aiyingshi.osc.tv.playback;

import com.github.aiyingshi.osc.tv.bean.Result;

public record PlaybackResult<T>(T request, Result result) {
}
