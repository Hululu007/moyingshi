package com.github.aiyingshi.osc.tv.module;

/**
 * 可选模块未安装（或开关关闭）时功能入口抛出的明确提示。
 *
 * <p>单独成型而不是裸 {@link IllegalStateException}，是因为首页/分类/详情/搜索/播放
 * 等链路的错误处理只把「能给用户看的异常」浮到界面、其余一律吞成空白页
 * （见 SiteViewModel / LiveViewModel 对 ExtractException 的放行）。第 148 版
 * Python 拆模块时 requireInstalled 抛的是 IllegalStateException，结果没装模块
 * 开 .py 源只看到一片空白、没有任何提示（2026-12-21 用户真机确认）。错误处理
 * 处用 {@link #find(Throwable)} 识别本异常并原样展示 {@link #getMessage()}，
 * 文案里写清去 设置 → 模块 下载的路径。
 */
public final class ModuleNotInstalledException extends RuntimeException {

    private final ModuleDefinition definition;

    public ModuleNotInstalledException(ModuleDefinition definition) {
        super(definition.displayName + " 模块未安装，请到 设置 → 模块 下载 " + definition.displayName);
        this.definition = definition;
    }

    public ModuleDefinition getDefinition() {
        return definition;
    }

    /** 沿 cause 链找模块未安装异常（中途被包装过也能识别），找不到返回 null。 */
    public static ModuleNotInstalledException find(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof ModuleNotInstalledException missing) return missing;
            if (current.getCause() == current) return null;
        }
        return null;
    }
}
