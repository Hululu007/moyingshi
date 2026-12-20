package com.github.aiyingshi.osc.tv.subtitle.source;

import com.github.aiyingshi.osc.tv.App;
import com.github.aiyingshi.osc.tv.chaquo.Loader;
import com.github.aiyingshi.osc.tv.chaquo.Spider;
import com.github.aiyingshi.osc.tv.module.ModuleDefinition;
import com.github.aiyingshi.osc.tv.module.ModuleManager;

import java.util.concurrent.ConcurrentHashMap;

public final class PythonSubtitleScriptRuntime implements SubtitleScriptRuntime {

    private final Loader loader;
    private final ConcurrentHashMap<String, Spider> spiders;

    public PythonSubtitleScriptRuntime() {
        this(createLoader());
    }

    /** Python 是可选模块：未装时明确提示去模块页下载（docs/python-module.md）。 */
    private static Loader createLoader() {
        ModuleManager.requireInstalled(App.get(), ModuleDefinition.PYTHON);
        return new Loader();
    }

    PythonSubtitleScriptRuntime(Loader loader) {
        this.loader = loader;
        this.spiders = new ConcurrentHashMap<>();
    }

    @Override
    public String init(String sourceKey, String scriptPath, String config) {
        if (sourceKey == null || sourceKey.isBlank()) {
            throw new IllegalArgumentException("sourceKey is empty");
        }
        if (scriptPath == null || scriptPath.isBlank()) {
            throw new IllegalArgumentException("scriptPath is empty");
        }
        Spider previous = spiders.remove(sourceKey);
        destroy(previous);
        Spider spider = loader.spider(scriptPath);
        spiders.put(sourceKey, spider);
        try {
            return spider.subtitleInit(config);
        } catch (Throwable error) {
            spiders.remove(sourceKey, spider);
            destroy(spider);
            throw error;
        }
    }

    @Override
    public String search(String sourceKey, String request) {
        return require(sourceKey).subtitleSearch(request);
    }

    @Override
    public String resolve(String sourceKey, String request) {
        return require(sourceKey).subtitleResolve(request);
    }

    @Override
    public void destroy(String sourceKey) {
        destroy(spiders.remove(sourceKey));
    }

    public void destroyAll() {
        for (String sourceKey : spiders.keySet()) destroy(sourceKey);
    }

    private Spider require(String sourceKey) {
        Spider spider = spiders.get(sourceKey);
        if (spider == null) throw new IllegalStateException("Subtitle source is not initialized: " + sourceKey);
        return spider;
    }

    private static void destroy(Spider spider) {
        if (spider == null) return;
        try {
            spider.destroy();
        } catch (Throwable ignored) {
        }
    }
}
