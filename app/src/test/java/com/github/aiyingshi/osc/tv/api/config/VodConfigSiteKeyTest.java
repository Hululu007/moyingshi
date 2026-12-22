package com.github.aiyingshi.osc.tv.api.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.List;

/** Keeps saved following/history source routes compatible with configuration key-case changes. */
public class VodConfigSiteKeyTest {

    @Test
    public void getSiteFallsBackToCaseInsensitiveKey() throws Exception {
        Method method = VodConfig.class.getDeclaredMethod("getSite", String.class);
        method.setAccessible(true);
        VodConfig config = new VodConfig();
        setSites(config, List.of(site("Wogg"), site("Libvio")));

        assertEquals("Wogg", siteKey(method, config, "wogg"));
        assertEquals("Libvio", siteKey(method, config, "LIBVIO"));
        assertEquals("Wogg", siteKey(method, config, "Wogg"));
        assertTrue(((com.github.aiyingshi.osc.tv.bean.Site) method.invoke(config, "missing")).isEmpty());
    }

    @Test
    public void initLocalOnlyReturnsFalseWithoutLocalSites() throws Exception {
        // 无配置 + 无本地源：不建站表，调用方按无配置空态处理（添加接口入口），
        // 不能把空站表当加载成功。测试环境读不到本地源 sites.json，等同无本地源。
        Method method = VodConfig.class.getDeclaredMethod("initLocalOnly", com.github.aiyingshi.osc.tv.bean.Config.class);
        method.setAccessible(true);
        VodConfig config = new VodConfig();
        Object result = method.invoke(config, new com.github.aiyingshi.osc.tv.bean.Config());
        assertEquals(Boolean.FALSE, result);
        assertTrue(config.getSites().isEmpty());
    }

    private static String siteKey(Method method, VodConfig config, String key) throws Exception {
        return ((com.github.aiyingshi.osc.tv.bean.Site) method.invoke(config, key)).getKey();
    }

    private static void setSites(VodConfig config, List<com.github.aiyingshi.osc.tv.bean.Site> sites) throws Exception {
        Method setter = VodConfig.class.getDeclaredMethod("setSites", List.class);
        setter.setAccessible(true);
        setter.invoke(config, sites);
    }

    private static com.github.aiyingshi.osc.tv.bean.Site site(String key) {
        com.github.aiyingshi.osc.tv.bean.Site site = new com.github.aiyingshi.osc.tv.bean.Site();
        site.setKey(key);
        return site;
    }
}
