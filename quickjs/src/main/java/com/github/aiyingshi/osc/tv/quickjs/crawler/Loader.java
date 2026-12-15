package com.github.aiyingshi.osc.tv.quickjs.crawler;

import com.github.aiyingshi.osc.tv.quickjs.utils.Module;
import com.whl.quickjs.android.QuickJSLoader;

import dalvik.system.DexClassLoader;

public class Loader {

    private final Module modules = new Module();

    public Loader() {
        QuickJSLoader.init();
    }

    public Spider spider(String api, DexClassLoader dex) {
        return new Spider(api, dex, modules);
    }

    public void clearModules() {
        modules.clear();
    }

    public Spider spider(String api, DexClassLoader dex, com.github.aiyingshi.osc.tv.quickjs.utils.Module module) {
        return new Spider(api, dex, module);
    }
}
