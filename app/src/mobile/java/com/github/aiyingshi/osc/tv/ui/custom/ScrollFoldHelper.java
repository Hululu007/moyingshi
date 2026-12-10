package com.github.aiyingshi.osc.tv.ui.custom;

import android.view.View;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;

import com.github.aiyingshi.osc.tv.ui.activity.HomeActivity;
import com.github.aiyingshi.osc.tv.utils.ResUtil;

/**
 * 主页面滑动/折叠效果的轻量共用件（玻璃全套撤回后的做法，只动位移/透明度/可见性）。
 *
 * <p>玻璃全套（v119–v124）因逐帧位图捕获太卡，已于 2026-12-09 撤回（80c5b22a0）。
 * 这里的全部效果都只改 translation/alpha/visibility：滚动监听里只算几个整数，
 * 不做位图捕获、不新增玻璃捕获、不触发布局以外的重绘。大标题折叠靠标题行本身
 * 随内容滚走 + 顶部小标题淡入；底栏折叠复用 HomeActivity 已有的 onContentScrolled
 *（上滑累计 24dp 收起、下滑累计 12dp 或回顶恢复）。
 *
 * <p>注意：一个滚动视图只能挂一个 OnScrollChangeListener（后挂的会顶掉先挂的），
 * 所以折叠、回顶、底栏转发必须走同一个 bind() 调用，不要在外面再挂监听。
 */
public final class ScrollFoldHelper {

    /** 回到顶部小按钮的默认出现阈值。 */
    public static final int BACK_TOP_THRESHOLD_DP = 300;

    /** 大标题折叠进度回调：progress 0=未折叠，1=完全折叠。 */
    public interface FoldCallback {
        void onFold(int scrollY, float progress);
    }

    public static final class Config {
        /** 是否把滚动转发给 HomeActivity 折叠底栏（仅 HomeActivity 容器内的页）。 */
        public boolean forwardToHome;
        /** 回到顶部小按钮；为空则不处理回顶。 */
        @Nullable
        public View backTopBtn;
        /** 回顶按钮出现阈值（px）；<=0 时用默认 300dp。 */
        public int backTopThresholdPx;
        /** 大标题折叠回调；为空则不处理折叠。 */
        @Nullable
        public FoldCallback fold;
        /** 折叠完成的滚动距离（px）；fold 非空时用，<=0 时用 72dp 兜底。 */
        public int foldRangePx;
    }

    private ScrollFoldHelper() {
    }

    /** 给滚动视图挂唯一的滚动监听：底栏转发 + 回顶按钮 + 大标题折叠进度。
     * 注意：滚动视图是 NestedScrollView 时用它自己的 typed 监听
     *（NestedScrollView.OnScrollChangeListener）——它的 onScrollChanged 直接通知
     * 自己的监听，不依赖 View 监听字段的中转；RecyclerView / WebView 等非
     * NestedScrollView 仍走 View 的监听。两种监听语义相同（同一组 scrollY 值），
     * 所以折叠进度、回顶、底栏转发的行为不变，只是分发路径更直接。 */
    public static void bind(@NonNull Fragment fragment, @NonNull View scrollable, @NonNull Config config) {
        if (scrollable instanceof NestedScrollView) {
            ((NestedScrollView) scrollable).setOnScrollChangeListener(
                    (NestedScrollView.OnScrollChangeListener) (v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                            handleScroll(fragment, config, scrollY, oldScrollY));
        } else {
            scrollable.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) ->
                    handleScroll(fragment, config, scrollY, oldScrollY));
        }
        if (config.backTopBtn != null) {
            config.backTopBtn.setOnClickListener(v -> smoothScrollToTop(scrollable));
            config.backTopBtn.setVisibility(View.GONE);
        }
    }

    private static void handleScroll(@NonNull Fragment fragment, @NonNull Config config, int scrollY, int oldScrollY) {
        if (!fragment.isVisible()) return;
        applyState(fragment, config, scrollY, scrollY - oldScrollY);
    }

    private static void applyState(@NonNull Fragment fragment, @NonNull Config config, int scrollY, int dy) {
        if (config.forwardToHome && dy != 0 && fragment.getActivity() instanceof HomeActivity) {
            ((HomeActivity) fragment.getActivity()).onContentScrolled(dy, scrollY == 0);
        }
        if (config.backTopBtn != null) {
            int threshold = config.backTopThresholdPx > 0 ? config.backTopThresholdPx : ResUtil.dp2px(BACK_TOP_THRESHOLD_DP);
            boolean show = scrollY > threshold;
            if (show != (config.backTopBtn.getVisibility() == View.VISIBLE)) {
                config.backTopBtn.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        }
        if (config.fold != null) {
            int range = config.foldRangePx > 0 ? config.foldRangePx : ResUtil.dp2px(72);
            float progress = Math.min(1f, Math.max(0f, (float) scrollY / range));
            config.fold.onFold(scrollY, progress);
        }
    }

    /** 平滑回顶。 */
    public static void smoothScrollToTop(@NonNull View scrollable) {
        if (scrollable instanceof NestedScrollView) {
            ((NestedScrollView) scrollable).smoothScrollTo(0, 0);
        } else if (scrollable instanceof ScrollView) {
            ((ScrollView) scrollable).smoothScrollTo(0, 0);
        }
    }
}
