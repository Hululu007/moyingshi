package com.github.aiyingshi.osc.tv.subtitle.source;

public final class SubtitleScriptRuntimeFactory {

    private volatile SubtitleScriptRuntime pythonRuntime;

    public SubtitleScriptRuntimeFactory() {
    }

    SubtitleScriptRuntimeFactory(SubtitleScriptRuntime pythonRuntime) {
        this.pythonRuntime = pythonRuntime;
    }

    public SubtitleScriptRuntime create(String api) {
        String value = api == null ? "" : api.trim().toLowerCase();
        if ("py".equals(value) || "python".equals(value)) return pythonRuntime();
        throw new IllegalArgumentException("Unsupported subtitle runtime: " + api);
    }

    /**
     * Python 运行时懒构造：它是可选模块，没装时构造即抛 ModuleNotInstalledException。
     * 工厂本身被创建不该因此失败，只有真用到 Python 字幕脚本时才把关并提示下载。
     */
    private SubtitleScriptRuntime pythonRuntime() {
        SubtitleScriptRuntime current = pythonRuntime;
        if (current != null) return current;
        synchronized (this) {
            if (pythonRuntime == null) pythonRuntime = new PythonSubtitleScriptRuntime();
            return pythonRuntime;
        }
    }
}
