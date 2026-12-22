package com.github.aiyingshi.osc.tv.api.loader;

import android.text.TextUtils;

import com.github.aiyingshi.osc.tv.App;
import com.github.aiyingshi.osc.tv.chaquo.Loader;
import com.github.aiyingshi.osc.tv.exception.ExtractException;
import com.github.aiyingshi.osc.tv.module.ModuleDefinition;
import com.github.aiyingshi.osc.tv.module.ModuleManager;
import com.github.aiyingshi.osc.tv.setting.PreloadSetting;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.crawler.SpiderNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class PyLoader {

    private static final String PY_TAG = "python-spider";

    private final SpiderRegistry spiders;
    private final Loader loader;
    private volatile String recent;
    private record Revision(Spider spider, String api, String digest) {}
    private final ConcurrentHashMap<String, Revision> revisions = new ConcurrentHashMap<>();
    /** 最近一次 init 失败（按槽位键）：降级 SpiderNull 会让首页一片空白无提示，
     *  改为返回抛 ExtractException 的 FailingSpider 把错误浮到界面。 */
    private final ConcurrentHashMap<String, Throwable> initErrors = new ConcurrentHashMap<>();

    public PyLoader() {
        this(createLoader());
    }

    /** Python 是可选模块：未装时明确提示去模块页下载，不静默失败（docs/python-module.md）。 */
    private static Loader createLoader() {
        ModuleManager.requireInstalled(App.get(), ModuleDefinition.PYTHON);
        return new Loader();
    }

    PyLoader(PyLoader previous) {
        this(previous.loader);
    }

    private PyLoader(Loader loader) {
        spiders = new SpiderRegistry();
        this.loader = loader;
    }

    Runnable retire() {
        Runnable cleanup = spiders.retire();
        revisions.clear();
        initErrors.clear();
        recent = null;
        return cleanup;
    }

    public void clear() { retire().run(); }

    public void setRecent(String recent) {
        setRecent("", recent);
    }

    /**
     * 与 {@link JsLoader#setRecent(String, String)} 同构：spiders 按
     * {@link BaseLoader#slot(String, String)} 建键，proxy() 又用 recent 查同一张表，
     * 所以 recent 也必须是槽位键，否则桥接配置的 ?do=py 查不到自己或命中激活配置的同名站源。
     */
    public void setRecent(String namespace, String key) {
        synchronized (spiders) {
            if (!spiders.isClosed()) this.recent = BaseLoader.slot(namespace, key);
        }
    }

    /** 缓存键可能带命名空间前缀；对外的"活动插件"仍按脚本自己的 key 报告。 */
    public java.util.Set<String> activeKeys() {
        return BaseLoader.baseKeys(spiders.activeKeys());
    }

    public Spider getSpider(String key, String api, String ext) {
        return getSpider("", key, api, ext);
    }

    /**
     * 按 (命名空间, siteKey) 取 spider：桥接解析非激活配置时不能写进激活配置的槽位，
     * 否则 A、B 两个配置的同名站点会互相串源。空命名空间等于原来的行为。
     *
     * <p>初始化失败不缓存：SpiderInit.create 失败时返回 null，不发布进缓存，下次访问会重试。
     */
    public Spider getSpider(String namespace, String key, String api, String ext) {
        String slot = BaseLoader.slot(namespace, key);
        // 已 destroy 的实例若还留在缓存里（配置刷新/切源竞态），复用只会命中死对象
        // （2026-12-22 真机 PyObject is closed）：取用前淘汰，让下面重建活实例。
        Spider cached = spiders.getIfPresent(slot);
        if (cached instanceof com.github.aiyingshi.osc.tv.chaquo.Spider python && python.isDestroyed()) {
            if (spiders.evict(slot, cached)) {
                SpiderDebug.log(PY_TAG, "evict destroyed spider key=%s", key);
                revisions.remove(slot);
            }
        }
        Spider spider = spiders.get(slot, () -> loader.spider(api, PreloadSetting.isNextEpisodePreload()), created -> {
            created.siteKey = key;
            created.init(App.get(), normalizeExt(ext));
        }, e -> {
            initErrors.put(slot, e);
            // A failed bridge init is otherwise hard to attribute: SpiderNull then
            // returns "" for every method, so home/category/search just render empty.
            // Record it under the python-spider tag (already routed to the NETWORK
            // category) and name the callable that failed, because the stack alone
            // does not tell whether it was init(), getDependence() or the import.
            SpiderDebug.log(PY_TAG, "init failed key=%s api=%s error=%s:%s", key, api, e.getClass().getName(), e.getMessage());
            SpiderDebug.log(PY_TAG, e);
            // SpiderDebug.log() is gated on DebugLogStore.acceptsTag(), which is false
            // whenever 调试日志 is off (the default). Relying on it alone would make a
            // failed init invisible in Logcat even though this catch is the only place
            // that explains an all-empty site. Keep the unconditional channel too, as
            // the sibling JsLoader does for its own init failure.
            e.printStackTrace();
        });
        if (spider instanceof SpiderNull) {
            Throwable error = initErrors.get(slot);
            // init 失败降级成 SpiderNull 时每个方法都返回 ""，首页只剩一片空白、
            // 用户无从知道原因（2026-12-21 真机：装好 Python 模块开 .py 源空白）。
            // 改返回 FailingSpider：内容方法抛 ExtractException，SiteViewModel
            // 已放行该类型，错误文案能原样浮到界面。失败不缓存，下次访问仍重试。
            if (error != null) return new FailingSpider(key, error);
            return spider;
        }
        initErrors.remove(slot);
        return spider;
    }

    /** init 失败的占位 spider：内容方法统一抛带原因的 ExtractException，不静默空白。 */
    static final class FailingSpider extends Spider {

        private final String message;

        FailingSpider(String key, Throwable error) {
            this.siteKey = key;
            this.message = "Python 源加载失败：" + brief(error);
        }

        FailingSpider(String key, String message) {
            this.siteKey = key;
            this.message = message;
        }

        private ExtractException fail() {
            return new ExtractException(message);
        }

        @Override public String homeContent(boolean filter) throws Exception { throw fail(); }
        @Override public String homeVideoContent() throws Exception { throw fail(); }
        @Override public String categoryContent(String tid, String pg, boolean filter, HashMap<String, String> extend) throws Exception { throw fail(); }
        @Override public String detailContent(List<String> ids) throws Exception { throw fail(); }
        @Override public String searchContent(String key, boolean quick) throws Exception { throw fail(); }
        @Override public String searchContent(String key, boolean quick, String pg) throws Exception { throw fail(); }
        @Override public String playerContent(String flag, String id, List<String> vipFlags) throws Exception { throw fail(); }
        @Override public String liveContent(String url) throws Exception { throw fail(); }
        @Override public String action(String action) throws Exception { throw fail(); }
        @Override public Object[] proxy(Map<String, String> params) throws Exception { throw fail(); }
        @Override public boolean manualVideoCheck() { return false; }
        @Override public boolean isVideoFormat(String url) { return false; }
    }

    /** 错误摘要：Python traceback 取最后一行（异常类型+消息），其余取类名+消息，截断防刷屏。 */
    public static String brief(Throwable error) {
        String text = error.getMessage();
        if (text == null || text.isBlank()) text = error.getClass().getSimpleName();
        String[] lines = text.strip().split("\\R");
        String last = lines[lines.length - 1].strip();
        if (!last.contains(":")) last = error.getClass().getSimpleName() + ": " + last;
        return last.length() > 300 ? last.substring(0, 300) + "…" : last;
    }

    byte[] verifiedPreloadScript(String key, String api) {
        Spider active = spiders.getIfPresent(key);
        if (!(active instanceof com.github.aiyingshi.osc.tv.chaquo.Spider python)) return null;
        byte[] script = loader.verifiedPreloadScript(python, api);
        Revision revision = script == null ? null : new Revision(active, api, digest(script));
        if (!spiders.ifActive(key, active, () -> {
            if (revision == null) revisions.remove(key);
            else revisions.put(key, revision);
        })) return null;
        return script;
    }

    String currentPreloadRevision(String key, String api) {
        Revision revision = revisions.get(key);
        return revision != null && revision.spider() == spiders.getIfPresent(key) && revision.api().equals(api)
                ? revision.digest() : null;
    }

    static String digest(byte[] bytes) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte value : hash) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException unavailable) { return null; }
    }

    private String normalizeExt(String ext) {
        String value = TextUtils.isEmpty(ext) ? "" : ext.trim();
        // Many live Python spiders treat ext as an option object and call .get().
        // TV-style configs commonly express an empty extension as [], which would
        // otherwise deserialize to a list and crash those spiders during init.
        return "[]".equals(value) ? "{}" : ext;
    }

    public Object[] proxy(Map<String, String> params) throws Exception {
        String key = recent;
        if (key == null) return null;
        Spider spider = spiders.getIfPresent(key);
        return spider != null ? spider.proxy(params) : null;
    }
}
