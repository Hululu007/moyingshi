package com.github.aiyingshi.osc.tv.ui.activity;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.PendingIntent;
import android.app.SearchManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.MenuItem;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.RelativeLayout;

import androidx.annotation.NonNull;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.viewbinding.ViewBinding;

import com.github.aiyingshi.osc.tv.App;
import com.github.aiyingshi.osc.tv.R;
import com.github.aiyingshi.osc.tv.api.config.LiveConfig;
import com.github.aiyingshi.osc.tv.api.config.VodConfig;
import com.github.aiyingshi.osc.tv.api.config.WallConfig;
import com.github.aiyingshi.osc.tv.bean.Config;
import com.github.aiyingshi.osc.tv.bean.Site;
import com.github.aiyingshi.osc.tv.databinding.ActivityHomeBinding;
import com.github.aiyingshi.osc.tv.db.AppDatabase;
import com.github.aiyingshi.osc.tv.drama.DramaSites;
import com.github.aiyingshi.osc.tv.event.ConfigEvent;
import com.github.aiyingshi.osc.tv.event.RefreshEvent;
import com.github.aiyingshi.osc.tv.event.ServerEvent;
import com.github.aiyingshi.osc.tv.event.StateEvent;
import com.github.aiyingshi.osc.tv.following.FollowingPlaybackBridge;
import com.github.aiyingshi.osc.tv.following.FollowingSettings;
import com.github.aiyingshi.osc.tv.following.FollowingScheduler;
import com.github.aiyingshi.osc.tv.glass.GlassBackdropCapture;
import com.github.aiyingshi.osc.tv.glass.GlassNav;
import com.github.aiyingshi.osc.tv.glass.GlassNavItem;
import com.github.aiyingshi.osc.tv.glass.GlassNavState;
import com.github.aiyingshi.osc.tv.impl.Callback;
import com.github.aiyingshi.osc.tv.lab.LabActivity;
import com.github.aiyingshi.osc.tv.model.SiteViewModel;
import com.github.aiyingshi.osc.tv.player.Source;
import com.github.aiyingshi.osc.tv.receiver.ShortcutReceiver;
import com.github.aiyingshi.osc.tv.server.Server;
import com.github.aiyingshi.osc.tv.service.PlaybackService;
import com.github.aiyingshi.osc.tv.setting.AutoBackupPolicy;
import com.github.aiyingshi.osc.tv.setting.Setting;
import com.github.aiyingshi.osc.tv.theme.ThemeController;
import com.github.aiyingshi.osc.tv.ui.base.BaseActivity;
import com.github.aiyingshi.osc.tv.ui.custom.FragmentStateManager;
import com.github.aiyingshi.osc.tv.ui.dialog.LocalSourceDialog;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingEnhanceFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingAdFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingAiFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingDetailFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingTmdbFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingDanmakuFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingPersonalFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingPlayerFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingSearchFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SettingSubtitleFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.SubtitleServicesFragment;
import com.github.aiyingshi.osc.tv.ui.fragment.VodFragment;
import com.github.aiyingshi.osc.tv.utils.CrashRestartMode;
import com.github.aiyingshi.osc.tv.utils.FileChooser;
import com.github.aiyingshi.osc.tv.utils.MobileWindow;
import com.github.aiyingshi.osc.tv.utils.Notify;
import com.github.aiyingshi.osc.tv.utils.PermissionUtil;
import com.github.aiyingshi.osc.tv.utils.PreviousProcessCrashRecovery;
import com.github.aiyingshi.osc.tv.utils.ResUtil;
import com.github.aiyingshi.osc.tv.utils.UrlUtil;
import com.github.aiyingshi.osc.tv.utils.Util;
import com.github.aiyingshi.osc.tv.web.WebHomeChrome;
import com.github.aiyingshi.osc.tv.web.WebHomeChromeStartup;
import com.github.aiyingshi.osc.tv.web.WebHomeViewport;
import com.github.catvod.net.OkHttp;
import com.google.android.material.navigation.NavigationBarView;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

public class HomeActivity extends BaseActivity implements NavigationBarView.OnItemSelectedListener, WebHomeChromeController.Host {

    public static final String EXTRA_NAV_POSITION = "nav_position";
    private static final String STATE_RETURN_VOD_FROM_ENHANCE = "returnVodFromEnhance";
    private static final String STATE_CURRENT_POSITION = "currentPosition";

    private FragmentStateManager mManager;
    private ActivityHomeBinding mBinding;
    private WebHomeChromeController mChrome;
    private Config mStartupConfig;
    private boolean wideWindow;
    private int currentPosition;
    private boolean returnVodFromEnhance;
    // Activity 没有 isResumed()（那是 Fragment 的方法），用字段跟踪 resumed 状态，
    // 供 changeFragment 判断是否做标签切换过场动画。
    private boolean resumed;
    private GlassNavState glassState;
    private GlassBackdropCapture glassCapture;
    private boolean navShown = true;
    /** 底栏滚动折叠态：首页内容上滑累计超阈值时收起底栏（与 navShown 并联进 applyBottomBar）。 */
    private boolean navScrollHidden;
    /** 折叠防抖累计（px）：同一方向滚动才累加，换向清零；上滑 24dp 收起、下滑 12dp 出现。 */
    private int navScrollAccumPx;
    /** applyBottomBar 上次算出的 show 逻辑态（动画进行中也已更新，实际可见性在动画结束时才落定）。 */
    private boolean navBarShown = true;
    /** applyBottomBar 上次的玻璃形态；形态切换时立即切视图，不做滑动。 */
    private boolean navBarGlass;
    /** 底栏收纳/展开动画进行中：进行中时 applyBottomBar 的“逻辑态未变”分支不得
     * 打断它——中途 cancel + 复位变换 + 置可见性会把动画拦腰截断成瞬间显隐，
     * 看起来就是“没有动画”。 */
    private boolean navBarAnimating;
    /** 底栏横向收纳进度：0=整条展开，1=已收缩进右下角小圆钮（示例那种原地收缩，
     * 不是整条往下滑出屏幕）。中途反向时从当前进度接着走，不跳。 */
    private float navStowProgress;
    /** 正在跑的横向收纳/展开动画；cancel 时先把字段置空再 cancel，
     * 免得 cancel 触发的 onAnimationEnd 把落定逻辑误跑一遍。 */
    private ValueAnimator navStowAnimator;
    /** 收纳小圆钮当前是否显示（与底栏滚动折叠态同步）。 */
    private boolean navFoldBtnShown;
    /** 底栏滚动折叠态的最新值（供 VodFragment 的回到顶部 FAB 取用，见 isNavFolded）。 */
    private boolean navFolded;
    /** 收纳小圆钮上次用的图标资源（换页时才换图，避免重复 setImageResource）。 */
    private int lastFoldButtonIconRes;
    /** 上次刷新底栏时底栏实验室开关的值，回首页时变了就重刷底栏。 */
    private boolean lastLabNav = true;
    private int subtitleServicesReturnPosition = 2;

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityHomeBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        checkAction(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.Theme_App);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        new ViewModelProvider(this).get(SiteViewModel.class).getAction().observe(this, result -> Notify.show(result.getMsg()));
        wideWindow = MobileWindow.isWide(this);
        returnVodFromEnhance = savedInstanceState != null && savedInstanceState.getBoolean(STATE_RETURN_VOD_FROM_ENHANCE);
        currentPosition = savedInstanceState == null ? 0 : savedInstanceState.getInt(STATE_CURRENT_POSITION, 0);
        mStartupConfig = Config.vod();
        mChrome = new WebHomeChromeController(this, mBinding, this, savedInstanceState, WebHomeChromeStartup.restore(mStartupConfig));
        mBinding.getRoot().addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> checkWindowShape(right - left, bottom - top));
        mBinding.navigation.setOnItemSelectedListener(this);
        setNavigation();
        setupGlassNav();
        // 收纳小圆钮：底栏被滚动折叠收起时才出现，点它把底栏滑回来（setNavigationVisible(true)
        // 会清掉滚动折叠态并恢复显示；上滑、切标签同样会回来，小圆钮由 applyBottomBar 同步收起）。
        mBinding.navFoldBtn.setOnClickListener(v -> setNavigationVisible(true));
        PermissionUtil.requestFile(this, allGranted -> PermissionUtil.requestNotify(this));
        FollowingScheduler.ensurePeriodic(this);
        FollowingScheduler.enqueueDueNow(this);
        initFragment(savedInstanceState);
        if (savedInstanceState == null && getIntent().hasExtra(EXTRA_NAV_POSITION)) checkAction(getIntent());
        initConfig();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (mBinding.navigation.getMenu().findItem(R.id.following).isVisible() != FollowingSettings.isEnabled()
                || mBinding.navigation.getMenu().findItem(R.id.drama).isVisible() != (DramaSites.hasDramaSites() && Setting.isShortDramaCollected())
                || lastLabNav != Setting.isLabNav()) setNavigation();
        updateFollowingBadge();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(STATE_RETURN_VOD_FROM_ENHANCE, returnVodFromEnhance);
        outState.putInt(STATE_CURRENT_POSITION, currentPosition);
        if (mChrome != null) mChrome.save(outState);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void initEvent() {
        mBinding.navigation.findViewById(R.id.live).setOnLongClickListener(this::addShortcut);
    }

    private void checkAction(Intent intent) {
        PreviousProcessCrashRecovery.checkBeforeConfig(this, () -> handleAction(intent));
    }

    private void handleAction(Intent intent) {
        if (intent.hasExtra(EXTRA_NAV_POSITION)) {
            change(intent.getIntExtra(EXTRA_NAV_POSITION, 0));
            intent.removeExtra(EXTRA_NAV_POSITION);
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            VideoActivity.push(this, intent.getStringExtra(Intent.EXTRA_TEXT));
        } else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            PermissionUtil.requestFile(this, allGranted -> checkType(intent));
        } else if (Intent.ACTION_SEARCH.equals(intent.getAction())) {
            String keyword = intent.getStringExtra(SearchManager.QUERY);
            if (!TextUtils.isEmpty(keyword)) SearchActivity.start(this, keyword);
        }
    }

    private void checkType(Intent intent) {
        if ("text/plain".equals(intent.getType()) || UrlUtil.path(intent.getData()).endsWith(".m3u")) {
            loadLive("file:/" + FileChooser.getPathFromUri(intent.getData()));
        } else {
            VideoActivity.push(this, intent.getData().toString());
        }
    }

    private void initFragment(Bundle savedInstanceState) {
        mManager = new FragmentStateManager(mBinding.container, getSupportFragmentManager(), position -> switch (position) {
            case 0 -> VodFragment.newInstance();
            case 1 -> SettingFragment.newInstance();
            case 2 -> SettingPlayerFragment.newInstance();
            case 3 -> SettingEnhanceFragment.newInstance();
            case 4 -> SettingDanmakuFragment.newInstance();
            case 5 -> SettingPersonalFragment.newInstance();
            case 6 -> SettingSubtitleFragment.newInstance();
            case 7 -> SettingTmdbFragment.newInstance();
            case 8 -> SettingAiFragment.newInstance();
            case 9 -> SettingAdFragment.newInstance();
            case 10 -> SettingSearchFragment.newInstance();
            case 11 -> SettingDetailFragment.newInstance();
            case 12 -> SubtitleServicesFragment.newInstance();
            default -> null;
        });
        if (savedInstanceState == null) change(0);
        else restorePosition(currentPosition);
    }

    private void restorePosition(int position) {
        setNavigation();
        syncNavigationSelection();
        changeFragment(position <= 0 ? 0 : position);
    }

    private void initConfig() {
        PreviousProcessCrashRecovery.checkBeforeConfig(this, this::loadConfig);
    }

    private void loadConfig() {
        if (CrashRestartMode.consume()) {
            checkAction(getIntent());
            StateEvent.empty();
            return;
        }
        VodConfig.get().config(mStartupConfig == null ? Config.vod() : mStartupConfig).load(getCallback());
        LiveConfig.get().init().load();
        WallConfig.get().init();
    }

    private Callback getCallback() {
        return new Callback() {
            @Override
            public void success() {
                setNavigation();
                checkAction(getIntent());
            }

            /**
             * 还没有配置任何内容源（重置应用、重装或恢复出厂后的首次启动）。
             *
             * <p>这不是失败：没有地址可请求、没有失败原因、重试也永远不会成功。改动前
             * {@code BaseConfig} 把它当 {@code error("")} 抛出来，首页便显示「内容源加载失败 /
             * 重试」——一个不存在的故障加一个点了没用的按钮。这里改发「未配置」状态：
             * 不接管首页，由 {@code VodFragment} 收起状态浮层、保留底部导航；添加接口仍走
             * 既有的「设置 → 点播」管理面板（{@code HistoryDialog} 的「添加」）。
             */
            @Override
            public void noConfig() {
                resetVodChrome();
                checkAction(getIntent());
                StateEvent.noConfig();
            }

            @Override
            public void error(String msg) {
                resetVodChrome();
                checkAction(getIntent());
                // 失败发 ERROR（带原因），不发 EMPTY（EMPTY 现在渲染全屏空态）：消费方收到
                // ERROR 只收起浮层与转圈、回到原生首页，顶栏与切换内容源照常可用，失败由吐司提示。
                StateEvent.error(msg);
                Notify.show(msg);
            }
        };
    }

    private void loadLive(String url) {
        LiveConfig.load(Config.find(url, 1), new Callback() {
            @Override
            public void success() {
                openLive();
            }
        });
    }

    private void setNavigation() {
        mBinding.navigation.getMenu().findItem(R.id.vod).setVisible(true);
        mBinding.navigation.getMenu().findItem(R.id.setting).setVisible(true);
        // 底栏第 5 项是实验室/本地源二选一（开关在增强设置里，默认开显示实验室）：
        // 菜单 XML 保持 6 项不动，这里只换这一项的图标、标题和点击去向。
        MenuItem localSource = mBinding.navigation.getMenu().findItem(R.id.local_source);
        localSource.setVisible(true);
        boolean labNav = Setting.isLabNav();
        localSource.setIcon(labNav ? R.drawable.ic_nav_lab : R.drawable.ic_nav_local);
        localSource.setTitle(labNav ? R.string.app_lab : R.string.local_source);
        lastLabNav = labNav;
        mBinding.navigation.getMenu().findItem(R.id.drama).setVisible(DramaSites.hasDramaSites() && Setting.isShortDramaCollected());
        mBinding.navigation.getMenu().findItem(R.id.live).setVisible(LiveConfig.hasUrl());
        mBinding.navigation.getMenu().findItem(R.id.following).setVisible(FollowingSettings.isEnabled());
        updateFollowingBadge();
        syncNavigationSelection();
        syncGlassState();
    }

    /** 底栏实验室开关变化后立即刷新底栏（增强设置里切换时调用）。 */
    public void refreshNavigation() {
        setNavigation();
    }

    private boolean openLive() {
        LiveActivity.start(this);
        return false;
    }

    private boolean addShortcut(View view) {
        ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(this, getString(R.string.nav_live)).setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher)).setIntent(new Intent(Intent.ACTION_VIEW, null, this, LiveActivity.class)).setShortLabel(getString(R.string.nav_live)).build();
        PendingIntent pendingIntent = PendingIntent.getBroadcast(this, 0, new Intent(this, ShortcutReceiver.class).setAction(ShortcutReceiver.ACTION), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        ShortcutManagerCompat.requestPinShortcut(this, info, pendingIntent.getIntentSender());
        return true;
    }

    public void change(int position) {
        if (position != 3) returnVodFromEnhance = false;
        setNavigationVisible(true);
        if (position < 2) selectNavigation(position);
        else changeFragment(position);
    }

    public void openSubtitleServices(int returnPosition) {
        subtitleServicesReturnPosition = returnPosition;
        change(12);
    }

    public void setNavigationVisible(boolean visible) {
        navShown = visible;
        if (visible) {
            // 切 tab / 点 tab / 回首页：清掉滚动折叠态（悬浮按钮由 applyBottomBar 同步收起）。
            navScrollHidden = false;
            navScrollAccumPx = 0;
        }
        applyBottomBar();
    }

    /** 底栏是否逻辑上显示（供 WebHomeChromeController.applyLayout 判断：滚动收起时它不得把普通底栏强行拉回 VISIBLE）。 */
    @Override
    public boolean isBottomBarShown() {
        return navShown && !navScrollHidden;
    }

    /** 底栏是否正处于滚动折叠收起态（供 VodFragment：回到顶部 FAB 折叠时挪到小圆钮正上方，回来时回原位）。 */
    public boolean isNavFolded() {
        return navFolded;
    }

    /**
     * 首页内容竖向滚动回调（滚动源见 VodFragment/TypeFragment：当前可见页的列表与 WebView）。
     * 上滑累计超 24dp 收起底栏，下滑累计超 12dp 或回到顶部时恢复；小幅抖动不来回闪。
     */
    public void onContentScrolled(int dy, boolean atTop) {
        if (mBinding == null || !navShown) return;
        if (atTop) {
            navScrollAccumPx = 0;
            if (navScrollHidden) setNavScrollHidden(false);
            return;
        }
        if (dy > 0) {
            if (navScrollAccumPx < 0) navScrollAccumPx = 0;
            if (navScrollHidden) return;
            navScrollAccumPx += dy;
            if (navScrollAccumPx >= ResUtil.dp2px(24)) setNavScrollHidden(true);
        } else if (dy < 0) {
            if (navScrollAccumPx > 0) navScrollAccumPx = 0;
            if (!navScrollHidden) return;
            navScrollAccumPx += dy;
            if (navScrollAccumPx <= -ResUtil.dp2px(12)) setNavScrollHidden(false);
        }
    }

    private void setNavScrollHidden(boolean hidden) {
        if (navScrollHidden == hidden) return;
        navScrollHidden = hidden;
        navScrollAccumPx = 0;
        applyBottomBar();
    }

    @Override
    public boolean isGlassBottomBarActive() {
        return Setting.isLiquidGlass();
    }

    private void setupGlassNav() {
        glassState = GlassNav.createState();
        glassState.setListener(new GlassNavState.Listener() {
            @Override
            public void onSelect(int id) {
                if (id == R.id.vod || id == R.id.setting) {
                    // Mirror the page choice into the hidden BottomNavigationView so
                    // its checked item (the single source of selection truth) follows
                    // glass taps; otherwise the glass selection pill never moves.
                    if (mBinding.navigation.getSelectedItemId() != id) {
                        mBinding.navigation.setOnItemSelectedListener(null);
                        mBinding.navigation.setSelectedItemId(id);
                        mBinding.navigation.setOnItemSelectedListener(HomeActivity.this);
                    }
                    glassState.setSelectedId(id);
                }
                handleNavItem(id);
            }

            @Override
            public void onLiveLongPress() {
                addShortcut(mBinding.glassNav);
            }
        });
        GlassNav.bind(mBinding.glassNav, glassState);
        glassCapture = GlassNav.createCapture(mBinding.getRoot(), mBinding.glassNav, glassState);
        glassCapture.start();
        applyBottomBar();
    }

    private void applyBottomBar() {
        if (mBinding == null) return;
        boolean glass = Setting.isLiquidGlass();
        boolean chromeHides = glass && isWebHomeChromeActive() && !WebHomeChrome.NORMAL.equals(getWebHomeChromeMode());
        boolean show = navShown && !navScrollHidden && !chromeHides;
        // 收纳小圆钮只在“被滚动折叠收起”时出现：沉浸式网页（chromeHides）或底栏被导航逻辑
        // 隐藏时不出现，否则点它也滑不回底栏，会误导。
        boolean folded = navShown && navScrollHidden && !chromeHides;
        navFolded = folded;
        View active = glass ? mBinding.glassNav : mBinding.navigation;
        View inactive = glass ? mBinding.navigation : mBinding.glassNav;
        RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams) mBinding.container.getLayoutParams();
        if (glass != navBarGlass) {
            // 玻璃开/关切换：立即切视图，不做动画（形态变了，动画的参照也没了）。
            cancelNavBarAnimations();
            navBarGlass = glass;
            navBarShown = show;
            navStowProgress = folded ? 1f : 0f;
            inactive.setVisibility(View.GONE);
            resetNavBarTransform(inactive);
            resetNavBarTransform(active);
            active.setVisibility(show ? View.VISIBLE : View.GONE);
            applyContainerAbove(params, show, glass);
            syncFoldButton(folded, true);
            finishApplyBottomBar(params);
            return;
        }
        if (show == navBarShown) {
            // 逻辑态未变：保证实际可见性与逻辑一致（如动画中途被打断、或初次布局）。
            // 但收纳/展开动画进行中时不碰它——中途 cancel + 复位变换 + 置可见性
            // 会把动画拦腰截断成瞬间显隐，这就是之前“没有动画”的样子。
            inactive.setVisibility(View.GONE);
            if (navBarAnimating && folded == navFoldBtnShown) {
                // 动画进行中重入：不碰容器 ABOVE、不触发 insets pass，否则容器伸缩 +
                // WebHomeChromeController.applyLayout() 会把动画拦腰截断；落定时会补。
                return;
            }
            if (navBarAnimating) {
                // 动画中途折叠态被沉浸式网页进出改掉：取消动画、直接落定到逻辑态。
                cancelNavBarAnimations();
                navStowProgress = folded ? 1f : 0f;
                resetNavBarTransform(active);
                active.setVisibility(show ? View.VISIBLE : View.GONE);
            } else if (active.getVisibility() != (show ? View.VISIBLE : View.GONE)
                    || active.getTranslationY() != 0 || active.getScaleX() != 1f || active.getAlpha() != 1f) {
                cancelNavBarAnimations();
                resetNavBarTransform(active);
                active.setVisibility(show ? View.VISIBLE : View.GONE);
            }
            applyContainerAbove(params, show, glass);
            syncFoldButton(folded, true);
            finishApplyBottomBar(params);
            return;
        }
        navBarShown = show;
        inactive.setVisibility(View.GONE);
        resetNavBarTransform(inactive);
        if (show && navStowProgress > 0f) {
            // 从收纳态展开：小圆钮横向展开回整条底栏（示例的逆过程），不是从屏下滑上来。
            // 先恢复 VISIBLE + ABOVE 规则，再把收纳进度从当前值走回 0。
            cancelNavBarAnimations();
            applyContainerAbove(params, true, glass);
            mBinding.container.setLayoutParams(params);
            active.setVisibility(View.VISIBLE);
            startNavStowAnimation(active, glass, 0f);
            finishApplyBottomBar(params);
        } else if (show) {
            // 出现（沉浸式网页/导航逻辑隐藏后回来）：先恢复 VISIBLE + ABOVE 规则，再从位移滑回 0。
            cancelNavBarAnimations();
            resetNavBarTransform(active);
            applyContainerAbove(params, true, glass);
            mBinding.container.setLayoutParams(params);
            active.setVisibility(View.VISIBLE);
            active.setTranslationY(getNavBarHeight(active, glass));
            navBarAnimating = true;
            active.animate().translationY(0).setDuration(220).setInterpolator(new DecelerateInterpolator())
                    .withEndAction(() -> {
                        navBarAnimating = false;
                        active.setTranslationY(0);
                    }).start();
            finishApplyBottomBar(params);
        } else if (folded) {
            // 滚动折叠收起：整条底栏横向往右下角收缩、非当前图标随压缩淡出，
            // 落成右下角小圆钮（示例那种原地收纳），不往下滑出屏幕。
            // 注意：动画落定前不触发 insets pass——WebHomeChromeController.applyLayout()
            // 会按逻辑态把普通底栏直接置 GONE，动画会被拦腰截断；落定后再补一次。
            cancelNavBarAnimations();
            active.setVisibility(View.VISIBLE);
            startNavStowAnimation(active, glass, 1f);
            syncGlassState();
        } else {
            // 收起（沉浸式网页/导航逻辑隐藏）：220ms 滑到底后再置 GONE 并去掉 ABOVE 规则（内容随即占满）。
            cancelNavBarAnimations();
            resetNavBarTransform(active);
            navStowProgress = 0f;
            navBarAnimating = true;
            active.animate().translationY(getNavBarHeight(active, glass)).setDuration(220).setInterpolator(new AccelerateInterpolator())
                    .withEndAction(() -> {
                        navBarAnimating = false;
                        if (navBarShown || mBinding == null) return;
                        active.setVisibility(View.GONE);
                        active.setTranslationY(0);
                        RelativeLayout.LayoutParams p = (RelativeLayout.LayoutParams) mBinding.container.getLayoutParams();
                        applyContainerAbove(p, false, glass);
                        mBinding.container.setLayoutParams(p);
                        mBinding.getRoot().requestApplyInsets();
                    }).start();
            syncGlassState();
        }
        syncFoldButton(folded, false);
    }

    /**
     * 收纳小圆钮图标跟当前页面走：首页是房子、设置页是齿轮（底栏该标签本身的 drawable）。
     * HomeActivity 只承载点播与设置两个 fragment 页（直播/短剧/追更/实验室是独立 Activity），
     * 选中项只会是 vod/setting；切标签时 changeFragment() 与 syncNavigationSelection() 里再调一次，图标跟着换。
     */
    private void updateFoldButtonIcon() {
        if (mBinding == null) return;
        int iconRes = mBinding.navigation.getSelectedItemId() == R.id.setting ? R.drawable.ic_nav_setting : R.drawable.ic_setting_home;
        if (iconRes == lastFoldButtonIconRes) return;
        lastFoldButtonIconRes = iconRes;
        mBinding.navFoldBtn.setImageResource(iconRes);
    }

    /**
     * 收纳小圆钮与底栏滚动折叠态同步。instant=true 时直接落定（玻璃形态切换、沉浸式
     * 网页进出这类没有收纳动画的路径）；instant=false 时小圆钮的显隐由收纳/展开动画
     * 驱动交叉淡入淡出，这里只同步回到顶部 FAB 与图标。
     */
    private void syncFoldButton(boolean folded, boolean instant) {
        if (mBinding == null) return;
        if (folded == navFoldBtnShown) return;
        navFoldBtnShown = folded;
        if (folded) updateFoldButtonIcon();
        // 回到顶部 FAB（VodFragment 的 #top）跟折叠态走：折叠时挪到小圆钮正上方同一列，底栏回来时回原位。
        if (mManager != null) {
            VodFragment fragment = (VodFragment) mManager.getFragment(0);
            if (fragment != null) fragment.setTopFabFolded(folded);
        }
        View btn = mBinding.navFoldBtn;
        btn.animate().cancel();
        if (instant) {
            btn.setAlpha(1f);
            btn.setScaleX(1f);
            btn.setScaleY(1f);
            btn.setVisibility(folded ? View.VISIBLE : View.GONE);
        } else if (folded) {
            // 收纳动画后半程交叉淡入，先挂 VISIBLE 并按当前进度给透明度。
            btn.setVisibility(View.VISIBLE);
            applyFoldButtonCrossfade(navStowProgress);
        }
        // 展开时小圆钮保持 VISIBLE，由动画前半程淡出、落定时置 GONE。
    }

    /**
     * 横向收纳/展开动画（示例那种）：整条底栏以右端为轴横向收缩进右下角小圆钮，
     * 展开是逆过程。260ms、减速收尾；中途反向从当前进度接着走，时长按剩余距离缩。
     * 只动 scale/translation/alpha，不改布局宽度、不新增逐帧捕获：玻璃栏的 backdrop
     * 捕获本来就每帧在跑（GlassBackdropCapture 只截底部一条），这里不给它加负担。
     * 代价是图标随整条一起被横向压缩（示例里图标本身不变形、只是间距收拢），
     * 靠后半程整条淡出 + 小圆钮交叉淡入遮住最变形的阶段。
     */
    private void startNavStowAnimation(View active, boolean glass, float target) {
        float from = navStowProgress;
        applyNavStowProgress(active, glass, from);
        applyFoldButtonCrossfade(from);
        if (mBinding.navFoldBtn.getVisibility() != View.VISIBLE) mBinding.navFoldBtn.setVisibility(View.VISIBLE);
        navBarAnimating = true;
        ValueAnimator animator = ValueAnimator.ofFloat(from, target);
        animator.setDuration(Math.max(80, Math.round(260 * Math.abs(target - from))));
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            if (mBinding == null) return;
            navStowProgress = (Float) animation.getAnimatedValue();
            applyNavStowProgress(active, glass, navStowProgress);
            applyFoldButtonCrossfade(navStowProgress);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animation != navStowAnimator) return;
                navStowAnimator = null;
                navBarAnimating = false;
                navStowProgress = target;
                if (mBinding == null) return;
                if (target >= 1f) {
                    // 收纳落定：底栏置 GONE 并去掉 ABOVE 规则（内容随即占满），再补 insets pass。
                    if (!navBarShown) {
                        active.setVisibility(View.GONE);
                        resetNavBarTransform(active);
                        RelativeLayout.LayoutParams p = (RelativeLayout.LayoutParams) mBinding.container.getLayoutParams();
                        applyContainerAbove(p, false, glass);
                        mBinding.container.setLayoutParams(p);
                        mBinding.getRoot().requestApplyInsets();
                    }
                    applyFoldButtonCrossfade(1f);
                } else {
                    resetNavBarTransform(active);
                    mBinding.navFoldBtn.setVisibility(View.GONE);
                    mBinding.navFoldBtn.setAlpha(1f);
                    mBinding.navFoldBtn.setScaleX(1f);
                    mBinding.navFoldBtn.setScaleY(1f);
                }
            }
        });
        navStowAnimator = animator;
        animator.start();
    }

    /**
     * 把收纳进度落到正在显示的那条底栏上：以右端为轴横向收缩到小圆钮宽度，
     * 后半程整条淡出。玻璃胶囊在 88dp 槽内（左右各 24dp 内边距、高 64dp、
     * 底边距 16dp）；普通底栏满宽 56dp 贴屏底。两种形态的收缩终点都对齐到
     * 小圆钮（56dp、右边距 16dp、底边距 16dp），交叉淡入时不跳位。
     */
    private void applyNavStowProgress(View active, boolean glass, float progress) {
        int width = active.getWidth() > 0 ? active.getWidth() : mBinding.getRoot().getWidth();
        int height = active.getHeight() > 0 ? active.getHeight() : ResUtil.dp2px(glass ? 88 : 56);
        if (width <= 0) return;
        float btn = ResUtil.dp2px(56);
        // 小圆钮挂在 alignParentEnd，RTL 时在左下角，收缩轴跟着镜像。
        boolean rtl = getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float scaleX;
        float scaleY;
        if (glass) {
            float capsuleWidth = Math.max(btn, width - ResUtil.dp2px(48));
            scaleX = 1f + (btn / capsuleWidth - 1f) * progress;
            scaleY = 1f + (56f / 64f - 1f) * progress;
            active.setPivotX(rtl ? ResUtil.dp2px(24) : width - ResUtil.dp2px(24));
            active.setPivotY(height - ResUtil.dp2px(16));
            // 胶囊端部在边距 24dp 处，小圆钮端部在 16dp 处，收缩中补上这 8dp 对齐。
            active.setTranslationX((rtl ? -1 : 1) * ResUtil.dp2px(8) * progress);
            active.setTranslationY(0f);
        } else {
            scaleX = 1f + (btn / width - 1f) * progress;
            scaleY = 1f;
            active.setPivotX(rtl ? 0 : width);
            active.setPivotY(height);
            active.setTranslationX((rtl ? 1 : -1) * ResUtil.dp2px(16) * progress);
            active.setTranslationY(-ResUtil.dp2px(16) * progress);
        }
        active.setScaleX(scaleX);
        active.setScaleY(scaleY);
        active.setAlpha(progress < 0.55f ? 1f : Math.max(0f, 1f - (progress - 0.55f) / 0.45f));
    }

    /** 小圆钮与底栏交叉淡入淡出：收纳进度过半后小圆钮淡入+放大，展开时反向。 */
    private void applyFoldButtonCrossfade(float progress) {
        if (mBinding == null) return;
        float t = Math.max(0f, Math.min(1f, (progress - 0.55f) / 0.45f));
        View btn = mBinding.navFoldBtn;
        btn.setAlpha(t);
        float scale = 0.8f + 0.2f * t;
        btn.setScaleX(scale);
        btn.setScaleY(scale);
    }

    /** 底栏变换复位（缩放/位移/透明度回初始），形态切换与动画落定时用。 */
    private void resetNavBarTransform(View bar) {
        bar.setScaleX(1f);
        bar.setScaleY(1f);
        bar.setTranslationX(0f);
        bar.setTranslationY(0f);
        bar.setAlpha(1f);
    }

    /** 玻璃形态下 container 永远不挂 ABOVE（玻璃栏浮在内容上）；普通形态只在底栏显示时挂。 */
    private void applyContainerAbove(RelativeLayout.LayoutParams params, boolean show, boolean glass) {
        if (glass || !show) params.removeRule(RelativeLayout.ABOVE);
        else params.addRule(RelativeLayout.ABOVE, R.id.navigation);
    }

    private void finishApplyBottomBar(RelativeLayout.LayoutParams params) {
        mBinding.container.setLayoutParams(params);
        // Container bottom padding for the floating glass bar is owned by
        // WebHomeChromeController.applyLayout(); just trigger an insets pass.
        mBinding.getRoot().requestApplyInsets();
        syncGlassState();
    }

    private void cancelNavBarAnimations() {
        navBarAnimating = false;
        // 先把字段置空再 cancel：cancel 会同步触发 onAnimationEnd，
        // 监听里靠字段比对认出这不是自然落定，不跑落定逻辑。
        ValueAnimator animator = navStowAnimator;
        navStowAnimator = null;
        if (animator != null) animator.cancel();
        mBinding.navigation.animate().cancel();
        mBinding.glassNav.animate().cancel();
        mBinding.navFoldBtn.animate().cancel();
    }

    private int getNavBarHeight(View bar, boolean glass) {
        int height = bar.getHeight();
        return height > 0 ? height : ResUtil.dp2px(glass ? 88 : 56);
    }

    private void syncGlassState() {
        if (glassState == null || mBinding == null) return;
        List<GlassNavItem> items = new ArrayList<>();
        addGlassItem(items, R.id.vod, R.drawable.ic_nav_vod, R.string.nav_vod, false);
        addGlassItem(items, R.id.live, R.drawable.ic_nav_live, R.string.nav_live, true);
        addGlassItem(items, R.id.drama, R.drawable.ic_nav_drama, R.string.nav_drama, false);
        addGlassItem(items, R.id.following, R.drawable.ic_nav_following, R.string.nav_following, false);
        addGlassItem(items, R.id.local_source, Setting.isLabNav() ? R.drawable.ic_nav_lab : R.drawable.ic_nav_local, Setting.isLabNav() ? R.string.app_lab : R.string.local_source, false);
        addGlassItem(items, R.id.setting, R.drawable.ic_nav_setting, R.string.nav_setting, false);
        glassState.setItems(items);
        glassState.setSelectedId(mBinding.navigation.getSelectedItemId());
        glassState.setFollowingId(R.id.following);
        com.google.android.material.badge.BadgeDrawable badge = mBinding.navigation.getBadge(R.id.following);
        glassState.setFollowingBadge(badge == null ? 0 : badge.getNumber());
        boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        glassState.setGlassBlurDp(Setting.getGlassBlur());
        glassState.setGlassDistortionDp(Setting.getGlassDistortion());
        glassState.setGlassTranslucency(Setting.getGlassTranslucency() / 100f);
        glassState.setGlassDispersion(Setting.isGlassDispersion());
        glassState.setDarkMode(night);
        android.util.TypedValue value = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.colorPrimary, value, true)) glassState.setAccentColor(value.data);
    }

    private void addGlassItem(List<GlassNavItem> items, int id, int icon, int label, boolean live) {
        MenuItem item = mBinding.navigation.getMenu().findItem(id);
        if (item != null && item.isVisible()) items.add(new GlassNavItem(id, icon, getString(label), live));
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        switch (event.type()) {
            case VOD:
                RefreshEvent.home();
                setNavigation();
                break;
            case COMMON:
                setNavigation();
                applyBottomBar();
                break;
            case BOOT:
                LiveActivity.start(this);
                break;
        }
    }


    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (event.type() == ServerEvent.Type.PUSH) VideoActivity.push(this, event.text());
        if (event.type() == ServerEvent.Type.SEARCH) SearchActivity.start(this, event.text());
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        return handleNavItem(item.getItemId());
    }

    public boolean handleNavItem(int itemId) {
        returnVodFromEnhance = false;
        setNavigationVisible(true);
        if (itemId == R.id.setting) return changeFragment(1);
        if (itemId == R.id.lab) {
            LabActivity.start(this);
            return false;
        }
        if (itemId == R.id.local_source) {
            if (Setting.isLabNav()) LabActivity.start(this);
            else LocalSourceDialog.create().show(this);
            return false;
        }
        if (itemId == R.id.vod) return changeFragment(0);
        if (itemId == R.id.drama) {
            ShortDramaActivity.start(this);
            return false;
        }
        if (itemId == R.id.live) return openLive();
        if (itemId == R.id.following) {
            ProfileActivity.start(this);
            return false;
        }
        return false;
    }

    private void updateFollowingBadge() {
        if (mBinding == null || mBinding.navigation.getMenu().findItem(R.id.following) == null) return;
        if (!FollowingSettings.isEnabled()) {
            mBinding.navigation.removeBadge(R.id.following);
            return;
        }
        applyFollowingBadge(FollowingPlaybackBridge.cachedUnreadCount());
        FollowingPlaybackBridge.refreshUnreadCountAsync(unread -> {
            if (!isFinishing() && !isDestroyed()) applyFollowingBadge(unread);
        });
    }

    private void applyFollowingBadge(int unread) {
        if (mBinding == null || mBinding.navigation.getMenu().findItem(R.id.following) == null) return;
        if (!FollowingSettings.isEnabled()) {
            mBinding.navigation.removeBadge(R.id.following);
            return;
        }
        if (unread > 0) mBinding.navigation.getOrCreateBadge(R.id.following).setNumber(unread);
        else mBinding.navigation.removeBadge(R.id.following);
        syncGlassState();
    }

    private void selectNavigation(int position) {
        int itemId = position == 0 ? R.id.vod : R.id.setting;
        if (mBinding.navigation.getSelectedItemId() == itemId) changeFragment(position);
        else mBinding.navigation.setSelectedItemId(itemId);
    }

    private void syncNavigationSelection() {
        int itemId = currentPosition == 0 ? R.id.vod : R.id.setting;
        if (mBinding.navigation.getSelectedItemId() == itemId) return;
        mBinding.navigation.setOnItemSelectedListener(null);
        mBinding.navigation.setSelectedItemId(itemId);
        mBinding.navigation.setOnItemSelectedListener(this);
        updateFoldButtonIcon();
        syncGlassState();
    }

    private boolean changeFragment(int position) {
        int oldPosition = currentPosition;
        boolean changed = mManager.change(position);
        if (changed) {
            currentPosition = position;
            updateFoldButtonIcon();
            // 设置页（1 主设置 + 2-10 子页/搜索）开壁纸模糊（设置半径，默认 10dp），
            // 首页（0）改轻微 3dp 柔化壁纸背景；只在一切换处挂一次，全部设置屏都覆盖。
            if (position >= 1) ThemeController.applyWallpaperBlur(this);
            else ThemeController.applyWallpaperBlur(this, 3);
            // 底部标签切换横向滑动过场：新页从滑动方向滑入（只动位移+透明度）。
            if (resumed) animateTabSwitch(oldPosition, position);
        }
        refreshWebHomeChromeLayout();
        return changed;
    }

    /**
     * 底部标签切换横向滑动过场：新页从滑动方向滑入（32dp 位移 + 淡入，200ms）。
     * 只动位移和透明度，不做逐帧位图捕获。快速连点时取消上一次动画再起新的，
     * 不攒状态。初始加载与旋转恢复时不走这里（resumed 为假）。
     */
    private void animateTabSwitch(int oldPosition, int newPosition) {
        if (mBinding == null || oldPosition == newPosition) return;
        View container = mBinding.container;
        container.animate().cancel();
        int dir = newPosition > oldPosition ? 1 : -1;
        float offset = ResUtil.dp2px(32);
        container.setTranslationX(dir * offset);
        container.setAlpha(0.4f);
        container.animate().translationX(0).alpha(1f).setDuration(200)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    private boolean isSettingSubPageVisible() {
        return mManager.isVisible(2) || mManager.isVisible(3) || mManager.isVisible(4) || mManager.isVisible(5) || mManager.isVisible(6) || mManager.isVisible(7) || mManager.isVisible(8) || mManager.isVisible(9) || mManager.isVisible(10) || mManager.isVisible(11);
    }

    private void refreshWebHomeChromeLayout() {
        if (mChrome != null) mChrome.refreshLayout();
        applyBottomBar();
    }

    private void resetVodChrome() {
        if (mChrome != null) mChrome.setLegacyToolbar(true);
    }

    public void applyWebHomeDefaultChrome(Site site) {
        if (!Setting.isWebHomeFullscreen()) {
            if (mChrome != null) mChrome.setChrome(normalWebHomeChrome());
            return;
        }
        if (mChrome != null) mChrome.applyDefault(WebHomeChromeStartup.resolve(VodConfig.get().getConfig(), site));
    }

    public void enterWebHomeFullscreen() {
        if (mChrome != null) mChrome.enterFullscreen();
    }

    public void setWebHomeChrome(JsonObject payload) {
        if (!Setting.isWebHomeFullscreen()) {
            if (mChrome != null) mChrome.setChrome(normalWebHomeChrome());
            return;
        }
        if (isStartupChrome(payload)) WebHomeChromeStartup.remember(VodConfig.get().getConfig(), VodConfig.get().getHome(), payload);
        if (mChrome != null) mChrome.setChrome(payload);
    }

    private boolean isStartupChrome(JsonObject payload) {
        try {
            return payload != null && payload.has("startup") && payload.get("startup").getAsBoolean();
        } catch (Throwable e) {
            return false;
        }
    }

    public void restoreWebHomeChrome() {
        if (!Setting.isWebHomeFullscreen()) {
            if (mChrome != null) mChrome.setChrome(normalWebHomeChrome());
            return;
        }
        if (mChrome != null) mChrome.restore();
    }

    public void setWebHomeLegacyToolbar(boolean visible) {
        if (!Setting.isWebHomeFullscreen()) {
            if (mChrome != null) mChrome.setChrome(normalWebHomeChrome());
            return;
        }
        if (mChrome != null) mChrome.setLegacyToolbar(visible);
    }

    public void refreshWebHomeChromeState() {
        onWebHomeChromeChanged(getWebHomeChromeMode());
    }

    private JsonObject normalWebHomeChrome() {
        JsonObject object = new JsonObject();
        object.addProperty("mode", "normal");
        return object;
    }

    public void openVod() {
        resetVodChrome();
        setNavigationVisible(true);
        mBinding.navigation.setSelectedItemId(R.id.vod);
        VodFragment fragment = (VodFragment) mManager.getFragment(0);
        if (fragment != null) fragment.openVodHome();
    }

    public void openEnhanceFromVod() {
        returnVodFromEnhance = true;
        setNavigationVisible(true);
        changeFragment(3);
    }

    public String getWebHomeChromeMode() {
        return mChrome == null ? "normal" : mChrome.getMode();
    }

    public WebHomeViewport getWebHomeViewport() {
        return mChrome == null ? WebHomeViewport.EMPTY : mChrome.getViewport();
    }

    @Override
    public boolean isWebHomeChromeActive() {
        return mManager != null && mManager.isVisible(0);
    }

    @Override
    public void onWebHomeChromeChanged(String mode) {
        applyBottomBar();
        if (mManager == null) return;
        VodFragment fragment = (VodFragment) mManager.getFragment(0);
        if (fragment != null) fragment.applyWebHomeChrome(mode);
    }

    @Override
    public void onWebHomeViewportChanged(WebHomeViewport viewport) {
        if (mManager == null) return;
        VodFragment fragment = (VodFragment) mManager.getFragment(0);
        if (fragment != null) fragment.applyWebHomeViewport(viewport);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mChrome != null) mChrome.onConfigurationChanged();
        App.post(this::checkWindowShape, 100);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (mChrome != null) mChrome.onWindowFocusChanged(hasFocus);
    }

    private void checkWindowShape() {
        checkWindowShape(MobileWindow.getWidth(this), MobileWindow.getHeight(this));
    }

    private void checkWindowShape(int width, int height) {
        if (width <= 0 || height <= 0) return;
        boolean wide = width > height;
        if (wideWindow != wide) {
            wideWindow = wide;
            RefreshEvent.home();
        }
    }

    @Override
    protected void onBackInvoked() {
        if (mChrome != null && mChrome.consumeBack()) {
            return;
        } else if (!mBinding.navigation.getMenu().findItem(R.id.vod).isVisible()) {
            setNavigation();
        } else if (returnVodFromEnhance && mManager.isVisible(3)) {
            returnVodFromEnhance = false;
            change(0);
        } else if (mManager.isVisible(12)) {
            change(subtitleServicesReturnPosition);
        } else if (isSettingSubPageVisible()) {
            change(1);
        } else if (mManager.isVisible(1)) {
            change(0);
        } else if (mManager.canBack(0)) {
            if (PlaybackService.isRunning()) Util.moveToBackground(this);
            else super.onBackInvoked();
        }
    }

    @Override
    protected void onDestroy() {
        if (glassCapture != null) glassCapture.stop();
        PreviousProcessCrashRecovery.release(this);
        if (mChrome != null) mChrome.destroy();
        LiveConfig.get().clear();
        VodConfig.get().clear("mobile-home-destroy");
        if (AutoBackupPolicy.shouldRun(
                Setting.isAutoBackup(),
                Setting.hasFileAccess(),
                isFinishing(),
                isChangingConfigurations())) {
            AppDatabase.autoBackup();
        }
        OkHttp.get().clear();
        Source.get().exit();
        Server.get().stop();
        super.onDestroy();
    }
}
