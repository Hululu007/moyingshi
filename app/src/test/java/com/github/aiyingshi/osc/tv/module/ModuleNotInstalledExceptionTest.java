package com.github.aiyingshi.osc.tv.module;

import org.junit.Test;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * 第 148 版 Python 拆模块后，没装模块开 .py 源只看到空白：requireInstalled 抛的
 * 裸 IllegalStateException 被各链路错误处理吞掉。专用异常 + find() 识别是修复的
 * 关键一环，这里锁住文案路径与 cause 链识别。
 */
public class ModuleNotInstalledExceptionTest {

    @Test
    public void messageNamesModuleAndDownloadPath() {
        ModuleNotInstalledException missing = new ModuleNotInstalledException(ModuleDefinition.PYTHON);
        assertTrue(missing.getMessage().contains("Python"));
        assertTrue(missing.getMessage().contains("设置 → 模块"));
        assertSame(ModuleDefinition.PYTHON, missing.getDefinition());
    }

    @Test
    public void findUnwrapsCauseChain() {
        ModuleNotInstalledException missing = new ModuleNotInstalledException(ModuleDefinition.PYTHON);
        assertSame(missing, ModuleNotInstalledException.find(missing));
        assertSame(missing, ModuleNotInstalledException.find(
                new IllegalStateException("wrap", new RuntimeException(missing))));
    }

    @Test
    public void findReturnsNullForOtherErrors() {
        assertNull(ModuleNotInstalledException.find(new IllegalStateException("boom")));
        assertNull(ModuleNotInstalledException.find(null));
    }
}
