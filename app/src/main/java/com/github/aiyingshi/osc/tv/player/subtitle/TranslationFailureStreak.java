package com.github.aiyingshi.osc.tv.player.subtitle;

import com.github.aiyingshi.osc.tv.setting.SubtitleTranslationSetting.Service;

import java.util.EnumMap;

final class TranslationFailureStreak {
    private static final int LIMIT = 3;
    private final EnumMap<Service, Integer> failures = new EnumMap<>(Service.class);

    boolean recordFailure(Service service) {
        int count = Math.min(LIMIT, failures.getOrDefault(service, 0) + 1);
        failures.put(service, count);
        return count == LIMIT;
    }

    void recordSuccess(Service service) {
        failures.remove(service);
    }
}
