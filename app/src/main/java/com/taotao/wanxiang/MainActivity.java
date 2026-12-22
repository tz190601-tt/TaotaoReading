package com.taotao.wanxiang;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import com.taotao.wanxiang.glass.GlassTabBar;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.music.MiniPlayerBar;
import com.taotao.wanxiang.music.MusicPage;
import com.taotao.wanxiang.music.MusicPlayer;
import com.taotao.wanxiang.ui.BookshelfPage;
import com.taotao.wanxiang.ui.HomePage;
import com.taotao.wanxiang.ui.PageKeys;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.MinePage;
import com.taotao.wanxiang.ui.PageView;
import com.taotao.wanxiang.video.VideoHomePage;
import com.taotao.wanxiang.data.ReplaceDao;
import com.taotao.wanxiang.data.ReplaceRule;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;
import com.taotao.wanxiang.util.BuiltinCleanupRules;
import com.taotao.wanxiang.util.BuiltinRulePack;
import com.taotao.wanxiang.util.ReplaceRuleMigration;

import java.util.List;

public class MainActivity extends Activity {

    private static final String TAG = "TaotaoReading";
    public static final int REQ_IMPORT_TXT = 1001;
    public static final int REQ_IMPORT_SOURCE = 1002;
    public static final int REQ_IMPORT_VIDEO = 1003;
    public static final int REQ_MUSIC_FILES = 1004;
    public static final int REQ_MUSIC_TREE = 1005;

    private static final java.util.concurrent.atomic.AtomicBoolean RULES_SEEDING =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private PageView[] pages;
    private FrameLayout[] pageSlots;
    private android.view.View fogView;
    private final String[] fogSeeds = new String[]{"万象", "书架", "影视", "音乐", "我的"};
    private int currentPage = -1;
    private int lastTopInset;
    private int lastBottomSpace;
    private GlassTabBar tabBar;
    private final com.taotao.wanxiang.music.MusicPlayer.Listener bottomSpaceListener =
            () -> updateBottomSpace(Dimen.dp(this,
                    GlassTabBar.HEIGHT_DP + Design.SPACE_ITEM + Design.SPACE_PAGE));
    private BookshelfPage bookshelfPage;
    private VideoHomePage videoHomePage;
    private HomePage homePage;
    private MusicPage musicPage;
    private MiniPlayerBar miniPlayerBar;
    private int navBottomInset;

    private String myThemeStamp = "";

    private static final String KEY_MIG_TITLE_RULES = "mig_replace_title_rules_v103";

    private static final String KEY_SEED_BUILTIN_CLEANUP = "seed_builtin_cleanup_rules_v170";

    private static final String KEY_SEED_BUILTIN_RULEPACK = "seed_builtin_rulepack_v221";
    private static final String KEY_BACKFILL_RULE_GROUPS = "backfill_rule_groups_v2326";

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
                        Prefs.putBoolSync(appContext, KEY_MIG_TITLE_RULES, true);
                    } else {
                        Log.w(TAG, "净化规则迁移未提交，将在下次启动重试");
                    }
                } catch (Exception e) {
                    Log.w(TAG, "净化规则迁移失败，将在下次启动重试", e);
                } finally {
                    RULES_SEEDING.set(false);

                    seedBuiltinRulesOnce();
                }
            }
        });
    }

    private void seedBuiltinRulesOnce() {
        final boolean packDone = Prefs.getBool(this, KEY_SEED_BUILTIN_RULEPACK, false);
        final boolean cleanupDone = Prefs.getBool(this, KEY_SEED_BUILTIN_CLEANUP, false);
        final boolean groupsDone = Prefs.getBool(this, KEY_BACKFILL_RULE_GROUPS, false);
        if (packDone && cleanupDone && groupsDone) {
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
                            Prefs.putBoolSync(appContext, KEY_SEED_BUILTIN_RULEPACK, true);
                            existing.addAll(missing);
                        } else {
                            Log.w(TAG, "全套内置净化规则播种未全部写入，将在下次启动重试");
                            return;
                        }
                    }
                    if (!groupsDone) {
                        java.util.Map<String, String> groupByKey =
                                new java.util.HashMap<String, String>();
                        for (ReplaceRule b : BuiltinRulePack.builtinRules()) {
                            groupByKey.put(b.name + '\u0001' + b.pattern, b.group);
                        }
                        for (ReplaceRule b : BuiltinCleanupRules.builtinRules()) {
                            groupByKey.put(b.name + '\u0001' + b.pattern, b.group);
                        }
                        List<ReplaceRule> toFix = new java.util.ArrayList<ReplaceRule>();
                        for (ReplaceRule r : existing) {
                            if (r.group == null || r.group.trim().isEmpty()) {
                                String g = groupByKey.get(r.name + '\u0001' + r.pattern);
                                if (g != null && !g.isEmpty()) {
                                    r.group = g;
                                    toFix.add(r);
                                }
                            }
                        }
                        if (toFix.isEmpty() || dao.updateAll(toFix) == toFix.size()) {
                            Prefs.putBoolSync(appContext, KEY_BACKFILL_RULE_GROUPS, true);
                        } else {
                            Log.w(TAG, "净化规则分组回填未全部写入，将在下次启动重试");
                        }
                    }
                    if (!cleanupDone) {
                        List<ReplaceRule> missing =
                                BuiltinCleanupRules.missingFrom(existing);
                        if (missing.isEmpty() || dao.insertAll(missing) == missing.size()) {
                            Prefs.putBoolSync(appContext, KEY_SEED_BUILTIN_CLEANUP, true);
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

    private void cleanupOrphanLocalBooks() {
        final Context appContext = getApplicationContext();
        App.io().execute(() -> {
            try {
                com.taotao.wanxiang.data.BookDao dao =
                        new com.taotao.wanxiang.data.BookDao(appContext);
                long cutoff = System.currentTimeMillis() - 10L * 60 * 1000;
                for (com.taotao.wanxiang.data.Book b : dao.listAll()) {
                    if (b.type == 0 && (b.localPath == null || b.localPath.isEmpty())
                            && b.addTime > 0 && b.addTime < cutoff) {
                        dao.delete(b.id);
                    }
                }

                dao.cleanupOrphans();
            } catch (Exception ignored) {

            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        myThemeStamp = Design.currentStamp(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);

        com.taotao.wanxiang.ui.SourceLoginActivity.initCookieStore(this);
        migrateReplaceRulesOnce();
        seedBuiltinRulesOnce();
        cleanupOrphanLocalBooks();
        setupEdgeToEdge();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Design.bg);

        BlurTarget contentTarget = new BlurTarget(this);
        FrameLayout pageContainer = new FrameLayout(this);
        contentTarget.addView(pageContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(contentTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        fogView = new android.view.View(this);
        pageContainer.addView(fogView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        pages = new PageView[PageKeys.ORDER.length];
        pageSlots = new FrameLayout[PageKeys.ORDER.length];
        for (int i = 0; i < pageSlots.length; i++) {
            pageSlots[i] = new FrameLayout(this);
            pageSlots[i].setVisibility(android.view.View.GONE);
            pageContainer.addView(pageSlots[i], new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }

        miniPlayerBar = new MiniPlayerBar(this);
        miniPlayerBar.setBackdropSource(contentTarget);
        FrameLayout.LayoutParams miniLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                Dimen.dp(this, MiniPlayerBar.HEIGHT_DP));
        miniLp.leftMargin = Dimen.dp(this, Design.SPACE_PAGE);
        miniLp.rightMargin = Dimen.dp(this, Design.SPACE_PAGE);
        miniLp.bottomMargin = Dimen.dp(this,
                GlassTabBar.HEIGHT_DP + Design.SPACE_ITEM + Design.SPACE_SM);
        miniLp.gravity = android.view.Gravity.BOTTOM;
        root.addView(miniPlayerBar, miniLp);

        tabBar = new GlassTabBar(this);
        FrameLayout.LayoutParams tabLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Dimen.dp(this, GlassTabBar.HEIGHT_DP));
        tabLp.leftMargin = Dimen.dp(this, Design.SPACE_PAGE);
        tabLp.rightMargin = Dimen.dp(this, Design.SPACE_PAGE);
        tabLp.bottomMargin = Dimen.dp(this, Design.SPACE_ITEM);
        tabLp.gravity = android.view.Gravity.BOTTOM;
        root.addView(tabBar, tabLp);

        tabBar.setup(contentTarget, Design.dark, true);
        int[] tabIcons = new int[]{Icons.TAB_HOME, Icons.TAB_SHELF, Icons.TAB_VIDEO,
                Icons.TAB_MUSIC, Icons.TAB_MINE};
        Drawable[] icons = new Drawable[tabIcons.length];
        Drawable[] selectedIcons = new Drawable[tabIcons.length];
        for (int i = 0; i < tabIcons.length; i++) {
            icons[i] = Icons.of(this, tabIcons[i], Design.textPrimary, 24);
            selectedIcons[i] = Icons.ofFilled(this, tabIcons[i], Design.textPrimary, 24);
        }
        tabBar.setTabs(PageKeys.TITLES, icons, selectedIcons);
        tabBar.setOnTabSelectedListener(this::showPage);
        applyFog(PageKeys.indexOf(PageKeys.BOOKS));

        setContentView(root);

        final int tabReserve = Dimen.dp(this, GlassTabBar.HEIGHT_DP + Design.SPACE_ITEM + Design.SPACE_PAGE);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {

                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tabBar.getLayoutParams();
            int wantBottom = Dimen.dp(this, Design.SPACE_ITEM) + bottom;
            if (lp.bottomMargin != wantBottom) {
                lp.bottomMargin = wantBottom;
                tabBar.setLayoutParams(lp);
            }
            FrameLayout.LayoutParams miniParams =
                    (FrameLayout.LayoutParams) miniPlayerBar.getLayoutParams();
            int miniBottom = Dimen.dp(this, GlassTabBar.HEIGHT_DP
                    + Design.SPACE_ITEM + Design.SPACE_SM) + bottom;
            if (miniParams.bottomMargin != miniBottom) {
                miniParams.bottomMargin = miniBottom;
                miniPlayerBar.setLayoutParams(miniParams);
            }
            lastTopInset = top;
            navBottomInset = bottom;
            updateBottomSpace(tabReserve);
            return insets;
        });
        root.requestApplyInsets();

        String restoredKey = null;
        if (savedInstanceState != null) {
            restoredKey = savedInstanceState.getString("currentPageKey");
            if (!PageKeys.isValid(restoredKey)
                    && savedInstanceState.containsKey("currentPage")) {
                restoredKey = PageKeys.fromLegacyIndex(
                        savedInstanceState.getInt("currentPage", -1));
            }
        }
        String explicitKey = getIntent() == null ? null
                : getIntent().getStringExtra("pageKey");
        if (!PageKeys.isValid(explicitKey) && getIntent() != null
                && getIntent().hasExtra("showPage")) {
            explicitKey = PageKeys.fromLegacyIndex(
                    getIntent().getIntExtra("showPage", -1));
        }
        String initialKey = PageKeys.resolveInitial(explicitKey, restoredKey,
                Prefs.getString(this, PageKeys.PREF_START_PAGE, ""));
        int initialPage = PageKeys.indexOf(initialKey);
        showPage(initialPage);
        tabBar.setSelected(initialPage, false);
        MusicPlayer.addListener(bottomSpaceListener);
        MusicPlayer.ensureRestored(this);
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);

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
            pageSlots[index].setVisibility(View.VISIBLE);
            next.setVisibility(View.VISIBLE);
            next.setAlpha(1f);
            next.onShown();
            return;
        }
        if (currentPage >= 0) {
            PageView old = pages[currentPage];
            final FrameLayout oldSlot = pageSlots[currentPage];
            old.animate().cancel();
            old.setEnabled(false);
            old.animate().alpha(0f).setDuration(120).withEndAction(() -> {

                if (pages[currentPage] != old) {
                    old.setVisibility(View.GONE);
                    oldSlot.setVisibility(View.GONE);
                }
                old.setAlpha(1f);
            }).start();
        }
        pageSlots[index].setVisibility(View.VISIBLE);
        applyFog(index);
        next.animate().cancel();
        next.setEnabled(true);
        next.setVisibility(View.VISIBLE);
        next.setAlpha(0f);
        next.animate().alpha(1f).setDuration(180).start();
        currentPage = index;
        if (tabBar != null && tabBar.getSelected() != index) tabBar.setSelected(index, true);
        next.onShown();
    }

    public void showPageKey(String key) {
        int index = PageKeys.indexOf(key);
        if (index >= 0) showPage(index);
    }

    private void updateBottomSpace(int tabReserve) {
        int extra = miniPlayerBar != null
                && miniPlayerBar.getVisibility() == View.VISIBLE
                ? Dimen.dp(this, MiniPlayerBar.HEIGHT_DP + Design.SPACE_SM) : 0;
        lastBottomSpace = tabReserve + navBottomInset + extra;
        for (PageView p : pages) {
            if (p != null) p.onInsetsChanged(lastTopInset, lastBottomSpace);
        }
    }

    private PageView ensurePage(int index) {
        PageView existing = pages[index];
        if (existing != null) return existing;
        PageView page;
        switch (index) {
            case 0:
                homePage = new HomePage(this);
                page = homePage;
                break;
            case 1:
                bookshelfPage = new BookshelfPage(this);
                page = bookshelfPage;
                break;
            case 2:
                videoHomePage = new VideoHomePage(this);
                page = videoHomePage;
                break;
            case 3:
                musicPage = new MusicPage(this);
                page = musicPage;
                break;
            case 4:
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

    public void gotoDiscover() {
        showPageKey(PageKeys.BOOKS);
        if (bookshelfPage != null) bookshelfPage.openSearch();
    }

    public void setPageFog(int index, String seed) {
        if (index < 0 || index >= fogSeeds.length) return;
        if (seed == null || seed.isEmpty()) return;
        fogSeeds[index] = seed;
        if (index == currentPage) {
            applyFog(index);
        }
    }

    private void applyFog(int index) {
        if (fogView == null || index < 0 || index >= fogSeeds.length) return;
        fogView.setBackground(
                com.taotao.wanxiang.ui.Widgets.fogBackground(this, fogSeeds[index]));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            String key = intent.getStringExtra("pageKey");
            if (PageKeys.isValid(key)) {
                showPageKey(key);
            } else if (intent.hasExtra("showPage")) {
                String legacy = PageKeys.fromLegacyIndex(
                        intent.getIntExtra("showPage", -1));
                if (legacy != null) showPageKey(legacy);
            }
        }
    }

    private void showDbCorruptNoticeIfPending() {
        if (!Prefs.getBool(this,
                com.taotao.wanxiang.data.DbHelper.PREF_KEY_CORRUPT_NOTICE, false)) {
            return;
        }
        Prefs.putBoolSync(this,
                com.taotao.wanxiang.data.DbHelper.PREF_KEY_CORRUPT_NOTICE, false);
        String backup = Prefs.getString(this,
                com.taotao.wanxiang.data.DbHelper.PREF_KEY_CORRUPT_BACKUP, "");
        String state = Prefs.getString(this,
                com.taotao.wanxiang.data.DbHelper.PREF_KEY_CORRUPT_STATE, "");
        String detail = "";
        if (backup != null && !backup.isEmpty()) {
            detail = "\n损坏文件已备份保留：" + backup;
        } else if (com.taotao.wanxiang.data.DbHelper.CORRUPT_STATE_IN_PLACE
                .equals(state)) {
            detail = "\n损坏文件未能备份，已保留在原位置，需人工恢复。";
        }
        String msg = "数据库文件损坏，已重建。书架、书源等数据需要重新导入。" + detail;
        com.taotao.wanxiang.ui.GlassDialog.info(this, "数据库已重建", msg);
    }

    @Override
    protected void onPause() {

        com.taotao.wanxiang.data.SourceStatsStore.flushPending(this);
        Prefs.flush(this);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showDbCorruptNoticeIfPending();

        if (!myThemeStamp.isEmpty()
                && !myThemeStamp.equals(Design.currentStamp(this))) {
            recreate();
            return;
        }
        if (pages != null && currentPage >= 0) {
            PageView current = ensurePage(currentPage);
            pageSlots[currentPage].setVisibility(View.VISIBLE);
            current.setVisibility(View.VISIBLE);
            current.setAlpha(1f);
            current.onShown();
        }
    }

    @Override
    public void onBackPressed() {
        if (currentPage == PageKeys.indexOf(PageKeys.BOOKS)
                && bookshelfPage != null && bookshelfPage.isSearchOpen()) {
            bookshelfPage.closeSearch();
            return;
        }
        if (currentPage == PageKeys.indexOf(PageKeys.HOME)
                && homePage != null && homePage.isSearchOpen()) {
            homePage.closeSearch();
            return;
        }
        if (currentPage == PageKeys.indexOf(PageKeys.MUSIC)
                && musicPage != null && musicPage.isSearchOpen()) {
            musicPage.closeSearch();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        com.taotao.wanxiang.music.MusicPlayer.removeListener(bottomSpaceListener);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(android.os.Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("currentPage", Math.max(0, currentPage));
        outState.putString("currentPageKey", PageKeys.keyAt(currentPage));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (data.getData() == null && data.getClipData() == null) return;

        if (requestCode == REQ_IMPORT_TXT) {
            ensurePage(PageKeys.indexOf(PageKeys.BOOKS));
            if (bookshelfPage != null) bookshelfPage.handleImportResult(data.getData());
        } else if (requestCode == REQ_MUSIC_FILES) {
            ensurePage(PageKeys.indexOf(PageKeys.MUSIC));
            if (musicPage != null) musicPage.handleFilesResult(data);
        } else if (requestCode == REQ_MUSIC_TREE) {
            ensurePage(PageKeys.indexOf(PageKeys.MUSIC));
            if (musicPage != null) musicPage.handleTreeResult(data);
        }
    }

}
