package com.taotao.reading;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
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
import com.taotao.reading.util.Dimen;

/**
 * 涛涛阅读主框架：edge-to-edge 沉浸式 + 四 Tab（书架/发现/书源/我的）+ 悬浮玻璃底栏。
 * 内容层包在 BlurTarget 中供底栏实时采样模糊；底栏与内容层为兄弟节点。
 */
public class MainActivity extends Activity {

    public static final int REQ_IMPORT_TXT = 1001;
    public static final int REQ_IMPORT_SOURCE = 1002;

    private PageView[] pages;
    private int currentPage = -1;
    private GlassTabBar tabBar;
    private BookshelfPage bookshelfPage;
    private SourcesPage sourcesPage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        setupEdgeToEdge();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Design.bg);

        BlurTarget contentTarget = new BlurTarget(this);
        FrameLayout pageContainer = new FrameLayout(this);
        contentTarget.addView(pageContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(contentTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        bookshelfPage = new BookshelfPage(this);
        DiscoverPage discoverPage = new DiscoverPage(this);
        sourcesPage = new SourcesPage(this);
        MinePage minePage = new MinePage(this);
        pages = new PageView[]{bookshelfPage, discoverPage, sourcesPage, minePage};
        for (PageView p : pages) {
            p.setVisibility(View.GONE);
            pageContainer.addView(p, new FrameLayout.LayoutParams(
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
        tabBar.setup(contentTarget, Design.dark, Design.materialBlur(this));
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
            for (PageView p : pages) p.onInsetsChanged(top, tabReserve + bottom);
            return insets;
        });
        root.requestApplyInsets();

        showPage(0);
        tabBar.setSelected(0, false);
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
        if (index == currentPage) {
            pages[index].onShown();
            return;
        }
        if (currentPage >= 0) {
            PageView old = pages[currentPage];
            old.animate().alpha(0f).setDuration(120).withEndAction(() -> {
                old.setVisibility(View.GONE);
                old.setAlpha(1f);
            }).start();
        }
        PageView next = pages[index];
        next.setVisibility(View.VISIBLE);
        next.setAlpha(0f);
        next.animate().alpha(1f).setDuration(180).start();
        currentPage = index;
        if (tabBar != null && tabBar.getSelected() != index) tabBar.setSelected(index, true);
        next.onShown();
    }

    /** 供书架页搜索入口跳转到发现页。 */
    public void gotoDiscover() {
        showPage(1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pages != null && currentPage >= 0) pages[currentPage].onShown();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_IMPORT_TXT && bookshelfPage != null) {
            bookshelfPage.handleImportResult(data.getData());
        } else if (requestCode == REQ_IMPORT_SOURCE && sourcesPage != null) {
            sourcesPage.handleImportResult(data.getData());
        }
    }
}
