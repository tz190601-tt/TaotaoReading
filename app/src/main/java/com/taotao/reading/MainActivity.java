package com.taotao.reading;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;

import com.taotao.reading.glass.GlassTabBar;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.ui.BookshelfPage;
import com.taotao.reading.ui.Design;
import com.taotao.reading.ui.DiscoverPage;
import com.taotao.reading.ui.Icons;
import com.taotao.reading.ui.MinePage;
import com.taotao.reading.ui.PageView;
import com.taotao.reading.ui.SourcesPage;
import com.taotao.reading.data.ReplaceDao;
import com.taotao.reading.data.ReplaceRule;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Prefs;
import com.taotao.reading.util.BuiltinCleanupRules;
import com.taotao.reading.util.BuiltinRulePack;
import com.taotao.reading.util.ReplaceRuleMigration;

import java.util.List;

/**
 * 涛涛阅读主框架：edge-to-edge 沉浸式 + 四 Tab（书架/发现/书源/我的）+ 悬浮玻璃底栏。
 * 内容层包在 BlurTarget 中供底栏实时采样模糊；底栏与内容层为兄弟节点。
 */
public class MainActivity extends Activity {

    private static final String TAG = "TaotaoReading";
    public static final int REQ_IMPORT_TXT = 1001;
    public static final int REQ_IMPORT_SOURCE = 1002;

    /** v2.3.19 审查 H2：播种/迁移进程级守卫，防 recreate 后双份 check-then-insert。 */
    private static final java.util.concurrent.atomic.AtomicBoolean RULES_SEEDING =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private PageView[] pages;
    private FrameLayout[] pageSlots;
    private int currentPage = -1;
    private int lastTopInset;
    private int lastBottomSpace;
    private GlassTabBar tabBar;
    private BookshelfPage bookshelfPage;
    private SourcesPage sourcesPage;
    /** 本实例 onCreate 时应用的主题指纹（实例级，防被子 Activity 的 apply 污染）。 */
    private String myThemeStamp = "";

    /** v1.0.3 一次性迁移标记：存量净化规则里的标题专用规则已剔除。 */
    private static final String KEY_MIG_TITLE_RULES = "mig_replace_title_rules_v103";

    /** v1.7.0 一次性播种标记：6 条内置兜底净化规则已补齐。 */
    private static final String KEY_SEED_BUILTIN_CLEANUP = "seed_builtin_cleanup_rules_v170";

    /** v2.2.1 一次性播种标记：全套内置净化规则包（1132 条）已补齐。 */
    private static final String KEY_SEED_BUILTIN_RULEPACK = "seed_builtin_rulepack_v221";

    /**
     * v1.0.3 一次性迁移：旧版导入误入的 28 条标题/目录专用净化规则会搅乱正文，
     * 升级后首次启动按 {@link ReplaceRuleMigration} 名单从存量中剔除。
     * Prefs 标记保证只跑一次；名单匹配本身幂等，标记丢失重跑也无副作用。
     * 迁移放到交互池执行，删除使用单事务；失败只记录日志，下次启动重试。
     */
    private void migrateReplaceRulesOnce() {
        if (Prefs.getBool(this, KEY_MIG_TITLE_RULES, false)) {
            return;
        }
        if (!RULES_SEEDING.compareAndSet(false, true)) return;
        final Context appContext = getApplicationContext();
        App.io().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ReplaceDao dao = new ReplaceDao(appContext);
                    List<ReplaceRule> doomed =
                            ReplaceRuleMigration.filterTitleOnly(dao.listAll());
                    if (dao.deleteAll(doomed)) {
                        Prefs.putBool(appContext, KEY_MIG_TITLE_RULES, true);
                    } else {
                        Log.w(TAG, "净化规则迁移未提交，将在下次启动重试");
                    }
                } catch (Exception e) {
                    Log.w(TAG, "净化规则迁移失败，将在下次启动重试", e);
                } finally {
                    RULES_SEEDING.set(false);
                    // 迁移与播种串行：迁移结束后补触发播种（标记齐了会直接返回）
                    seedBuiltinRulesOnce();
                }
            }
        });
    }

    /**
     * 内置净化规则播种（v1.7.0 的 6 条兜底 + v2.2.1 的全套规则包）：
     * 顺序固定为先主包后清理包——清理 6 条与主包 id 2001–2006 逐条
     * (name, pattern) 相同，恒在主包之后核对、通常补 0 条；万一用户
     * 删过其中某条，清理播种会把它追加到最末位补回，兜底语义不变。
     * 两套都按 (name, pattern) 组合判重：存量（含用户手动导入的同包
     * 规则、改过启停态的）一律跳过不重复插，存量设备零增长。
     * 追加插入使新行 id 最大，引擎按 id 升序应用，播种顺序即执行顺序。
     * 各自的 Prefs 标记只在该套实际补齐后置位；播种本身幂等，标记
     * 丢失重跑也不会重复插入。失败只记日志，下次启动重试。
     */
    private void seedBuiltinRulesOnce() {
        final boolean packDone = Prefs.getBool(this, KEY_SEED_BUILTIN_RULEPACK, false);
        final boolean cleanupDone = Prefs.getBool(this, KEY_SEED_BUILTIN_CLEANUP, false);
        if (packDone && cleanupDone) {
            return;
        }
        if (!RULES_SEEDING.compareAndSet(false, true)) return;
        final Context appContext = getApplicationContext();
        App.io().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ReplaceDao dao = new ReplaceDao(appContext);
                    List<ReplaceRule> existing = dao.listAll();
                    if (!packDone) {
                        List<ReplaceRule> missing = BuiltinRulePack.missingFrom(existing);
                        if (missing.isEmpty() || dao.insertAll(missing) == missing.size()) {
                            Prefs.putBool(appContext, KEY_SEED_BUILTIN_RULEPACK, true);
                            existing.addAll(missing);
                        } else {
                            Log.w(TAG, "全套内置净化规则播种未全部写入，将在下次启动重试");
                            return; // 主包未齐先不播清理包，保证清理规则排在主包之后
                        }
                    }
                    if (!cleanupDone) {
                        List<ReplaceRule> missing =
                                BuiltinCleanupRules.missingFrom(existing);
                        if (missing.isEmpty() || dao.insertAll(missing) == missing.size()) {
                            Prefs.putBool(appContext, KEY_SEED_BUILTIN_CLEANUP, true);
                        } else {
                            Log.w(TAG, "内置净化规则播种未全部写入，将在下次启动重试");
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "内置净化规则播种失败，将在下次启动重试", e);
                } finally {
                    RULES_SEEDING.set(false);
                }
            }
        });
    }

    /**
     * v2.3.19 审查 H4：导入中途进程被杀会留下 localPath 为空的本地占位
     * 书行（点开即坏）。启动时清理 10 分钟前的此类孤儿行——时间门槛
     * 避免误删正在导入中的占位行（recreate 时导入任务可能还在跑）。
     */
    private void cleanupOrphanLocalBooks() {
        final Context appContext = getApplicationContext();
        App.io().execute(() -> {
            try {
                com.taotao.reading.data.BookDao dao =
                        new com.taotao.reading.data.BookDao(appContext);
                long cutoff = System.currentTimeMillis() - 10L * 60 * 1000;
                for (com.taotao.reading.data.Book b : dao.listAll()) {
                    if (b.type == 0 && (b.localPath == null || b.localPath.isEmpty())
                            && b.addTime > 0 && b.addTime < cutoff) {
                        dao.delete(b.id);
                    }
                }
            } catch (Exception ignored) {
                // 清理失败不影响启动
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        myThemeStamp = Design.currentStamp(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        // v1.1.2：注入 per-source Cookie 持久化（书源登录态，重启不丢）
        com.taotao.reading.ui.SourceLoginActivity.initCookieStore(this);
        migrateReplaceRulesOnce();
        seedBuiltinRulesOnce();
        cleanupOrphanLocalBooks();
        setupEdgeToEdge();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Design.bg);

        BlurTarget contentTarget = new BlurTarget(this);
        SwipePageContainer pageContainer = new SwipePageContainer(this);
        // 横滑切页：direction=+1 下一页（左滑）、-1 上一页（右滑）；首/尾页不越界、不循环、无回弹反馈
        pageContainer.setOnSwipeListener(direction -> {
            int target = currentPage + direction;
            if (target >= 0 && target < pages.length) showPage(target);
        });
        contentTarget.addView(pageContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(contentTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 四个 Tab 按首次访问创建：冷启动只承担当前页的构建与数据查询。
        pages = new PageView[4];
        pageSlots = new FrameLayout[4];
        for (int i = 0; i < pageSlots.length; i++) {
            pageSlots[i] = new FrameLayout(this);
            pageContainer.addView(pageSlots[i], new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }

        tabBar = new GlassTabBar(this);
        FrameLayout.LayoutParams tabLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Dimen.dp(this, GlassTabBar.HEIGHT_DP));
        tabLp.leftMargin = Dimen.dp(this, Design.SPACE_PAGE);
        tabLp.rightMargin = Dimen.dp(this, Design.SPACE_PAGE);
        tabLp.bottomMargin = Dimen.dp(this, Design.SPACE_ITEM);
        tabLp.gravity = android.view.Gravity.BOTTOM;
        root.addView(tabBar, tabLp);
        // 底栏液态玻璃常开（v1.2.0 定版）：不再提供半透明档开关，
        // setup 的 materialBlur 参数恒传 true；组件内的半透明兜底
        // 代码保留，仅作模糊配置失败时的代码级回落，不向用户暴露。
        tabBar.setup(contentTarget, Design.dark, true);
        Drawable[] icons = new Drawable[]{
                Icons.of(this, Icons.TAB_SHELF, Design.textPrimary, 24),
                Icons.of(this, Icons.TAB_DISCOVER, Design.textPrimary, 24),
                Icons.of(this, Icons.TAB_SOURCE, Design.textPrimary, 24),
                Icons.of(this, Icons.TAB_MINE, Design.textPrimary, 24),
        };
        tabBar.setTabs(new String[]{"书架", "发现", "书源", "我的"}, icons);
        tabBar.setOnTabSelectedListener(this::showPage);

        setContentView(root);

        // 分发窗口 insets：页面顶部避让状态栏，底栏与页面底部避让导航栏+底栏高度
        final int tabReserve = Dimen.dp(this, GlassTabBar.HEIGHT_DP + Design.SPACE_ITEM + Design.SPACE_PAGE);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                // API 26-29 回退（getter 在新 API 已废弃但可用）
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tabBar.getLayoutParams();
            int wantBottom = Dimen.dp(this, Design.SPACE_ITEM) + bottom;
            if (lp.bottomMargin != wantBottom) {
                lp.bottomMargin = wantBottom;
                tabBar.setLayoutParams(lp);
            }
            lastTopInset = top;
            lastBottomSpace = tabReserve + bottom;
            for (PageView p : pages) {
                if (p != null) p.onInsetsChanged(lastTopInset, lastBottomSpace);
            }
            return insets;
        });
        root.requestApplyInsets();

        // v2.3.19 审查 M2：旋转/进程重建恢复上次 Tab，不回书架
        int restorePage = savedInstanceState == null ? 0
                : savedInstanceState.getInt("currentPage", 0);
        int initialPage = restorePage >= 0 && restorePage < 4 ? restorePage : 0;
        showPage(initialPage);
        tabBar.setSelected(initialPage, false);
    }

    /** 沉浸式：内容延伸到状态栏/导航栏之下，系统栏透明，图标明暗随主题。 */
    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            // 必须先强制安装 DecorView：setupEdgeToEdge 在 setContentView 之前调用时
            // PhoneWindow.mDecor 尚为 null，getInsetsController() 内部会直接抛 NPE（启动闪退根因）
            w.getDecorView();
            if (w.getInsetsController() != null) {
                int lightBars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                w.getInsetsController().setSystemBarsAppearance(
                        Design.dark ? 0 : lightBars, lightBars);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!Design.dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        }
        w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
        w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    }

    public void showPage(int index) {
        if (index < 0 || index >= pages.length) return;
        PageView next = ensurePage(index);
        if (index == currentPage) {
            next.onShown();
            return;
        }
        if (currentPage >= 0) {
            PageView old = pages[currentPage];
            old.animate().alpha(0f).setDuration(120).withEndAction(() -> {
                // 快速连切（A→B→A）时 old 可能已重新成为当前页，
                // 无条件 GONE 会把正在显示的页面藏掉造成白屏，故先校验
                if (pages[currentPage] != old) {
                    old.setVisibility(View.GONE);
                }
                old.setAlpha(1f);
            }).start();
        }
        next.setVisibility(View.VISIBLE);
        next.setAlpha(0f);
        next.animate().alpha(1f).setDuration(180).start();
        currentPage = index;
        if (tabBar != null && tabBar.getSelected() != index) tabBar.setSelected(index, true);
        next.onShown();
    }

    private PageView ensurePage(int index) {
        PageView existing = pages[index];
        if (existing != null) return existing;
        PageView page;
        switch (index) {
            case 0:
                bookshelfPage = new BookshelfPage(this);
                page = bookshelfPage;
                break;
            case 1:
                page = new DiscoverPage(this);
                break;
            case 2:
                sourcesPage = new SourcesPage(this);
                page = sourcesPage;
                break;
            case 3:
                page = new MinePage(this);
                break;
            default:
                throw new IllegalArgumentException("Invalid page index: " + index);
        }
        page.setVisibility(View.GONE);
        page.onInsetsChanged(lastTopInset, lastBottomSpace);
        pageSlots[index].addView(page, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        pages[index] = page;
        return page;
    }

    /** 供书架页搜索入口跳转到发现页。 */
    public void gotoDiscover() {
        showPage(1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 主题/明暗在主题页等处被改动后，回到主界面自动重建让四页与底栏立即生效。
        // 比对用本实例保存的指纹：全局静态会被子 Activity 的 apply() 刷新而误判。
        if (!myThemeStamp.isEmpty()
                && !myThemeStamp.equals(Design.currentStamp(this))) {
            recreate();
            return;
        }
        if (pages != null && currentPage >= 0) ensurePage(currentPage).onShown();
    }

    @Override
    protected void onSaveInstanceState(android.os.Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("currentPage", Math.max(0, currentPage));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        // v2.3.19 审查 M2：文件选择器期间进程被杀重建后页面懒创建未建，
        // 导入结果不能因 sourcesPage==null 被吞——先建页再分发
        if (requestCode == REQ_IMPORT_TXT) {
            ensurePage(0);
            if (bookshelfPage != null) bookshelfPage.handleImportResult(data.getData());
        } else if (requestCode == REQ_IMPORT_SOURCE) {
            ensurePage(2);
            if (sourcesPage != null) sourcesPage.handleImportResult(data.getData());
        }
    }

    /**
     * 四页容器：只「旁路观察」触摸做横滑切页判定，绝不拦截子 View 的事件流。
     *
     * <p>实现要点：仅重写 {@link #dispatchTouchEvent}——每个事件先记录坐标/速度，
     * 然后原样 {@code super.dispatchTouchEvent(ev)} 分发给子 View（点击、长按、
     * ListView/ScrollView/GridView 纵向滚动全部照常走原路径）；本类不重写
     * onInterceptTouchEvent、不调用 requestDisallowInterceptTouchEvent、
     * onTouchEvent 也不消费事件。判定放在 ACTION_UP 已完成 super 分发之后：
     * 即使判定成立，也只是回调切页，本次手势的 DOWN/MOVE/UP 早已完整送达子 View，
     * 不会抢事件、不会给子 View 补发 CANCEL。因此页内纵向滚动与点击零影响。
     *
     * <p>防误触阈值（全部满足才切页）：水平位移 ≥ 48dp 且 ≥ touchSlop；
     * |dx| &gt; 1.8×|dy|（方向主导）；VelocityTracker 速度 |vx| ≥ 系统最小 fling 速度、
     * |vx| &gt; |vy| 且与位移同向。起点落在 EditText 上时整段手势豁免
     * （保护发现页搜索框横拖移光标/选字）；四页均无横向滚动控件，书源页 Switch
     * 的横拖行程远小于 48dp，不会误触。
     */
    private static final class SwipePageContainer extends FrameLayout {

        /** 切页回调：+1 = 左滑去下一页，-1 = 右滑回上一页。 */
        interface OnSwipeListener {
            void onSwipe(int direction);
        }

        private static final float MIN_DISTANCE_DP = 48f;
        private static final float DOMINANCE_RATIO = 1.8f;

        private final int touchSlop;
        private final int minFlingVelocity;
        private final int maxFlingVelocity;
        private final float minDistancePx;

        private OnSwipeListener swipeListener;
        private VelocityTracker velocityTracker;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;
        private float downX;
        private float downY;
        private boolean tracking;
        private boolean downOnEditText;

        SwipePageContainer(Context context) {
            super(context);
            ViewConfiguration vc = ViewConfiguration.get(context);
            touchSlop = vc.getScaledTouchSlop();
            minFlingVelocity = vc.getScaledMinimumFlingVelocity();
            maxFlingVelocity = vc.getScaledMaximumFlingVelocity();
            minDistancePx = Dimen.dp(context, MIN_DISTANCE_DP);
        }

        void setOnSwipeListener(OnSwipeListener listener) {
            this.swipeListener = listener;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                beginGesture(ev);
            } else if (tracking && velocityTracker != null) {
                velocityTracker.addMovement(ev);
            }
            // 原样分发：子 View 的点击/滚动/长按完全不受影响
            boolean handled = super.dispatchTouchEvent(ev);
            if (action == MotionEvent.ACTION_UP) {
                finishGesture(ev);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                resetGesture();
            }
            return handled;
        }

        private void beginGesture(MotionEvent ev) {
            resetGesture();
            activePointerId = ev.getPointerId(0);
            downX = ev.getX(0);
            downY = ev.getY(0);
            downOnEditText = hitEditText(this, ev.getRawX(), ev.getRawY());
            velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(ev);
            tracking = true;
        }

        private void finishGesture(MotionEvent ev) {
            if (!tracking) return;
            int pointerIndex = ev.findPointerIndex(activePointerId);
            OnSwipeListener listener = swipeListener;
            boolean exempt = downOnEditText;
            float vx = 0f, vy = 0f;
            if (velocityTracker != null) {
                velocityTracker.computeCurrentVelocity(1000, maxFlingVelocity);
                vx = velocityTracker.getXVelocity(activePointerId);
                vy = velocityTracker.getYVelocity(activePointerId);
            }
            float dx = pointerIndex >= 0 ? ev.getX(pointerIndex) - downX : 0f;
            float dy = pointerIndex >= 0 ? ev.getY(pointerIndex) - downY : 0f;
            resetGesture();
            if (listener == null || exempt || pointerIndex < 0) return;
            float adx = Math.abs(dx), ady = Math.abs(dy);
            if (adx < Math.max(minDistancePx, touchSlop)) return;
            if (adx <= DOMINANCE_RATIO * ady) return;
            if (Math.abs(vx) < minFlingVelocity) return;
            if (Math.abs(vx) <= Math.abs(vy)) return;
            if ((dx < 0) != (vx < 0)) return;
            listener.onSwipe(dx < 0 ? 1 : -1);
        }

        private void resetGesture() {
            tracking = false;
            downOnEditText = false;
            activePointerId = MotionEvent.INVALID_POINTER_ID;
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }

        /** 起点是否落在某个可见 EditText 内（按屏幕坐标递归命中测试，仅 DOWN 时跑一次）。 */
        private static boolean hitEditText(View view, float rawX, float rawY) {
            if (view.getVisibility() != VISIBLE) return false;
            if (view instanceof EditText) {
                Rect rect = new Rect();
                return view.getGlobalVisibleRect(rect)
                        && rect.contains((int) rawX, (int) rawY);
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    if (hitEditText(group.getChildAt(i), rawX, rawY)) return true;
                }
            }
            return false;
        }
    }
}
