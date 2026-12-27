package com.taotao.wanxiang;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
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
import com.taotao.wanxiang.util.AdaptiveLayout;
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
    public static final int REQ_MUSIC_EXPORT = 1006;
    public static final int REQ_MUSIC_PLAYLIST_IMPORT = 1007;
    public static final int REQ_BACKUP_EXPORT = 1008;
    public static final int REQ_BACKUP_IMPORT = 1009;
    public static final int REQ_AGGREGATE_IMPORT = 1010;

    private static final java.util.concurrent.atomic.AtomicBoolean RULES_SEEDING =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private PageView[] pages;
    private FrameLayout[] pageSlots;
    private android.view.View fogView;
    private final String[] fogSeeds = new String[]{"万象", "书架", "影视", "音乐", "我的"};
    private int currentPage = -1;
    private int lastTopInset;
    private int appliedTopInset = Integer.MIN_VALUE;
    private int lastBottomSpace;
    private GlassTabBar tabBar;
    private String lastBottomSignature = "";
    private final com.taotao.wanxiang.music.MusicPlayer.Listener bottomSpaceListener =
            () -> {
                String signature = MusicPlayer.state().hasQueue()
                        + "|" + MusicPlayer.state().playing;
                if (signature.equals(lastBottomSignature)) return;
                lastBottomSignature = signature;
                updateBottomSpace(Dimen.dp(this,
                        GlassTabBar.HEIGHT_DP + Design.SPACE_ITEM
                                + Design.SPACE_PAGE));
                refreshBadges();
            };
    private BookshelfPage bookshelfPage;
    private VideoHomePage videoHomePage;
    private HomePage homePage;
    private MusicPage musicPage;
    private MinePage minePage;
    private MiniPlayerBar miniPlayerBar;
    private int navBottomInset;
    private int imeBottomInset;

    private String myThemeStamp = "";
    private final View[] badgeViews = new View[PageKeys.ORDER.length];
    private final android.os.Handler badgeHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable badgeRecheck;
    private Runnable tabLongPress;
    private float tabDownX;
    private float tabDownY;
    private int tabDownIndex = -1;
    private boolean tabLongPressFired;
    private boolean resumed;
    private boolean shownBeforeResume;
    private String lastBadgeSignature = "";
    private String lastBadgeLayoutKey = "";
    private final android.graphics.drawable.Drawable[] fogCache =
            new android.graphics.drawable.Drawable[PageKeys.ORDER.length];
    private final String[] fogCacheSeeds = new String[PageKeys.ORDER.length];
    private boolean fogCacheDark;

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
        tabBar.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (t != oldT || b != oldB) {
                updateBottomSpace(Dimen.dp(this, GlassTabBar.HEIGHT_DP + Design.SPACE_ITEM + Design.SPACE_PAGE));
            }
        });
        for (int i = 0; i < badgeViews.length; i++) {
            View badge = new View(this);
            android.graphics.drawable.GradientDrawable dot =
                    new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dot.setColor(Design.accent);
            badge.setBackground(dot);
            badge.setVisibility(View.GONE);
            badge.setImportantForAccessibility(
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            badgeViews[i] = badge;
            int dotSize = Dimen.dp(this, 8);
            FrameLayout.LayoutParams badgeLp =
                    new FrameLayout.LayoutParams(dotSize, dotSize);
            badgeLp.gravity = android.view.Gravity.TOP
                    | android.view.Gravity.START;
            root.addView(badge, badgeLp);
        }
        tabBar.addOnLayoutChangeListener((v, left, top, right, bottom,
                                          oldLeft, oldTop, oldRight,
                                          oldBottom) -> layoutBadges());
        root.addOnLayoutChangeListener((v, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight,
                                        oldBottom) ->
                applyChromeWidth(right - left));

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
            int top, bottom, ime = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
            } else {

                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            imeBottomInset = ime;
            boolean keyboardOpen = ime > bottom;
            tabBar.setVisibility(keyboardOpen ? View.GONE : View.VISIBLE);
            refreshBadges();
            if (miniPlayerBar != null) miniPlayerBar.setKeyboardOpen(keyboardOpen);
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
        boolean voice = savedInstanceState == null && isMusicSearch(getIntent());
        if (voice) explicitKey = PageKeys.MUSIC;
        String initialKey = PageKeys.resolveInitial(explicitKey, restoredKey,
                Prefs.getString(this, PageKeys.PREF_START_PAGE, ""));
        int initialPage = PageKeys.indexOf(initialKey);
        showPage(initialPage);
        tabBar.setSelected(initialPage, false);
        MusicPlayer.addListener(bottomSpaceListener);
        if (voice) playVoiceSearch(getIntent());
        else MusicPlayer.ensureRestored(this);
    }

    private static boolean isMusicSearch(Intent intent) {
        return intent != null && android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH
                .equals(intent.getAction());
    }

    private void playVoiceSearch(Intent intent) {
        String query = intent.getStringExtra(android.app.SearchManager.QUERY);
        if (query == null || query.trim().isEmpty()) {
            query = intent.getStringExtra(android.provider.MediaStore.EXTRA_MEDIA_TITLE);
        }
        if (query == null || query.trim().isEmpty()) {
            query = intent.getStringExtra(android.provider.MediaStore.EXTRA_MEDIA_ARTIST);
        }
        MusicPlayer.playFromSearch(this, query == null ? "" : query.trim());
    }

    private void applyChromeWidth(int windowWidthPx) {
        if (windowWidthPx <= 0 || tabBar == null) return;
        int side = AdaptiveLayout.chromeSideMarginPx(windowWidthPx,
                Dimen.dp(this, AdaptiveLayout.CHROME_MAX_WIDTH_DP),
                Dimen.dp(this, Design.SPACE_PAGE));
        FrameLayout.LayoutParams tabLp =
                (FrameLayout.LayoutParams) tabBar.getLayoutParams();
        if (tabLp.leftMargin != side || tabLp.rightMargin != side) {
            tabLp.leftMargin = side;
            tabLp.rightMargin = side;
            tabBar.setLayoutParams(tabLp);
        }
        if (miniPlayerBar != null) {
            FrameLayout.LayoutParams miniLp =
                    (FrameLayout.LayoutParams) miniPlayerBar.getLayoutParams();
            if (miniLp.leftMargin != side || miniLp.rightMargin != side) {
                miniLp.leftMargin = side;
                miniLp.rightMargin = side;
                miniPlayerBar.setLayoutParams(miniLp);
            }
        }
    }

    @Override
    public void onConfigurationChanged(
            android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        android.view.View root = getWindow() == null ? null
                : getWindow().getDecorView();
        if (root != null) {
            root.post(() -> {
                applyChromeWidth(root.getWidth());
                layoutBadges();
                refreshBadges();
            });
        }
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
            if (!resumed) shownBeforeResume = true;
            next.onShown();
            return;
        }
        if (currentPage >= 0) {
            PageView old = pages[currentPage];
            final FrameLayout oldSlot = pageSlots[currentPage];
            if (old instanceof HomePage) ((HomePage) old).stopOnlineSearch();
            if (old instanceof MusicPage) ((MusicPage) old).stopOnlineSearch();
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
        int enterDirection = Integer.compare(index, currentPage);
        currentPage = index;
        next.animate().cancel();
        next.setEnabled(true);
        next.setVisibility(View.VISIBLE);
        com.taotao.wanxiang.ui.GlassMotion.enter(next, enterDirection);
        refreshBadges();
        if (tabBar != null && tabBar.getSelected() != index) tabBar.setSelected(index, true);
        if (!resumed) shownBeforeResume = true;
        next.onShown();
    }

    public void showPageKey(String key) {
        int index = PageKeys.indexOf(key);
        if (index >= 0) showPage(index);
    }

    private void updateBottomSpace(int tabReserve) {
        if (miniPlayerBar != null) miniPlayerBar.setKeyboardOpen(imeBottomInset > navBottomInset);
        int extra = miniPlayerBar != null
                && miniPlayerBar.getVisibility() == View.VISIBLE
                ? Dimen.dp(this, MiniPlayerBar.HEIGHT_DP + Design.SPACE_SM) : 0;
        if (tabBar != null && tabBar.getHeight() > 0) {
            tabReserve = Math.max(tabReserve, tabBar.getHeight() + Dimen.dp(this,
                    Design.SPACE_ITEM + Design.SPACE_PAGE));
        }
        int newBottomSpace = imeBottomInset > navBottomInset
                ? imeBottomInset + Dimen.dp(this, Design.SPACE_ITEM)
                : tabReserve + navBottomInset + extra;
        boolean unchanged = newBottomSpace == lastBottomSpace
                && pages != null && currentPage >= 0
                && pages[currentPage] != null;
        lastBottomSpace = newBottomSpace;
        if (unchanged && lastTopInset == appliedTopInset) return;
        appliedTopInset = lastTopInset;
        if (pages == null) return;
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
                minePage = new MinePage(this);
                page = minePage;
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

    public void showMusicPlaylist(long playlistId) {
        showPageKey(PageKeys.MUSIC);
        if (musicPage != null) musicPage.openPlaylist(playlistId);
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
        if (fogCacheDark != Design.dark) {
            fogCacheDark = Design.dark;
            java.util.Arrays.fill(fogCache, null);
            java.util.Arrays.fill(fogCacheSeeds, null);
        }
        if (fogCache[index] == null
                || !fogSeeds[index].equals(fogCacheSeeds[index])) {
            fogCacheSeeds[index] = fogSeeds[index];
            fogCache[index] = com.taotao.wanxiang.ui.Widgets.fogBackground(
                    this, fogSeeds[index]);
        }
        if (fogView.getBackground() != fogCache[index]) {
            fogView.setBackground(fogCache[index]);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isMusicSearch(intent)) {
            showPageKey(PageKeys.MUSIC);
            playVoiceSearch(intent);
            return;
        }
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
        resumed = false;
        com.taotao.wanxiang.data.SourceStatsStore.flushPending(this);
        Prefs.flush(this);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        showDbCorruptNoticeIfPending();

        if (!myThemeStamp.isEmpty()
                && !myThemeStamp.equals(Design.currentStamp(this))) {
            recreate();
            return;
        }
        refreshBadges();
        if (pages != null && currentPage >= 0) {
            PageView current = ensurePage(currentPage);
            pageSlots[currentPage].setVisibility(View.VISIBLE);
            current.setVisibility(View.VISIBLE);
            current.setAlpha(1f);
            if (shownBeforeResume) {
                shownBeforeResume = false;
            } else {
                current.onShown();
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (imeBottomInset > navBottomInset) {
            View focus = getCurrentFocus();
            if (focus != null) focus.clearFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(
                        getWindow().getDecorView().getWindowToken(), 0);
            }
            return;
        }
        if (pages != null && currentPage >= 0 && currentPage < pages.length
                && pages[currentPage] != null
                && pages[currentPage].handleBack()) {
            return;
        }
        super.onBackPressed();
    }

    private void layoutBadges() {
        if (tabBar == null) return;
        int width = tabBar.getWidth();
        if (width <= 0) return;
        String layoutKey = tabBar.getLeft() + "|" + tabBar.getTop()
                + "|" + width + "|" + tabBar.getHeight();
        if (layoutKey.equals(lastBadgeLayoutKey)) return;
        lastBadgeLayoutKey = layoutKey;
        float pad = Dimen.dp(this, 6);
        float itemWidth = (width - pad * 2) / badgeViews.length;
        int dotSize = Dimen.dp(this, 8);
        for (int i = 0; i < badgeViews.length; i++) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) badgeViews[i].getLayoutParams();
            int badgeX = Math.round(tabBar.getLeft() + pad
                    + itemWidth * (i + 0.5f) + Dimen.dp(this, 7));
            lp.setMarginStart(tabBar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                    ? ((View) tabBar.getParent()).getWidth() - dotSize - badgeX : badgeX);
            lp.topMargin = tabBar.getTop() + Dimen.dp(this, 7);
            lp.width = dotSize;
            lp.height = dotSize;
            badgeViews[i].setLayoutParams(lp);
        }
    }

    private void refreshBadges() {
        if (badgeViews[0] == null) return;
        boolean downloading = false;
        try {
            downloading = com.taotao.wanxiang.data.BookDownloader.get().isBusy()
                    || com.taotao.wanxiang.data.BookDownloader.get()
                            .queuedCount() > 0;
        } catch (Exception ignored) {
        }
        boolean playing = MusicPlayer.state().playing;
        String badgeSignature = downloading + "|" + playing + "|"
                + (tabBar != null && tabBar.getVisibility() == View.VISIBLE);
        if (!badgeSignature.equals(lastBadgeSignature)) {
            lastBadgeSignature = badgeSignature;
            for (int i = 0; i < badgeViews.length; i++) {
                boolean show = (i == PageKeys.indexOf(PageKeys.BOOKS)
                        && downloading)
                        || (i == PageKeys.indexOf(PageKeys.MUSIC) && playing);
                badgeViews[i].setVisibility(show && tabBar != null
                        && tabBar.getVisibility() == View.VISIBLE
                        ? View.VISIBLE : View.GONE);
            }
        }
        layoutBadges();
        if (badgeRecheck != null) badgeHandler.removeCallbacks(badgeRecheck);
        if (downloading) {
            badgeRecheck = this::refreshBadges;
            badgeHandler.postDelayed(badgeRecheck, 2000);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (tabBar != null && tabBar.getVisibility() == View.VISIBLE) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                int[] location = new int[2];
                tabBar.getLocationOnScreen(location);
                float x = event.getRawX() - location[0];
                float y = event.getRawY() - location[1];
                tabDownIndex = y >= 0 && y < tabBar.getHeight()
                        ? com.taotao.wanxiang.ui.HomeLogic.tabIndexAt(x,
                                tabBar.getWidth(), Dimen.dp(this, 6),
                                PageKeys.ORDER.length)
                        : -1;
                tabDownX = event.getRawX();
                tabDownY = event.getRawY();
                tabLongPressFired = false;
                if (tabLongPress != null) {
                    badgeHandler.removeCallbacks(tabLongPress);
                }
                if (tabDownIndex >= 0) {
                    final int index = tabDownIndex;
                    tabLongPress = () -> {
                        tabLongPressFired = true;
                        tabBar.performHapticFeedback(
                                android.view.HapticFeedbackConstants.LONG_PRESS);
                        showTabMenu(index);
                    };
                    badgeHandler.postDelayed(tabLongPress, 450);
                }
            } else if (action == MotionEvent.ACTION_MOVE) {
                float slop = android.view.ViewConfiguration.get(this)
                        .getScaledTouchSlop();
                if (Math.abs(event.getRawX() - tabDownX) > slop
                        || Math.abs(event.getRawY() - tabDownY) > slop) {
                    if (tabLongPress != null) {
                        badgeHandler.removeCallbacks(tabLongPress);
                    }
                }
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                if (tabLongPress != null) {
                    badgeHandler.removeCallbacks(tabLongPress);
                }
                if (tabLongPressFired) {
                    tabLongPressFired = false;
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void showTabMenu(int index) {
        String title = PageKeys.TITLES[index];
        if (index == PageKeys.indexOf(PageKeys.HOME)) {
            com.taotao.wanxiang.ui.GlassDialog.menu(this, title,
                    new String[]{"统一搜索", "编辑首页"}, which -> {
                        showPage(index);
                        ensurePage(index);
                        if (homePage != null) {
                            if (which == 0) homePage.focusSearch();
                            else homePage.openEditMenu();
                        }
                    });
        } else if (index == PageKeys.indexOf(PageKeys.BOOKS)) {
            com.taotao.wanxiang.ui.GlassDialog.menu(this, title,
                    new String[]{"书漫搜索", "阅读统计"}, which -> {
                        if (which == 0) gotoDiscover();
                        else startActivity(new Intent(this,
                                com.taotao.wanxiang.ui.ReadingStatsActivity.class));
                    });
        } else if (index == PageKeys.indexOf(PageKeys.VIDEO)) {
            com.taotao.wanxiang.ui.GlassDialog.menu(this, title,
                    new String[]{"播放记录", "影视源管理"}, which -> {
                        if (which == 0) {
                            Intent intent = new Intent(this,
                                    com.taotao.wanxiang.ui.RecordsActivity.class);
                            intent.putExtra(
                                    com.taotao.wanxiang.ui.RecordsActivity.EXTRA_KIND,
                                    com.taotao.wanxiang.ui.RecordsActivity.KIND_WATCH);
                            startActivity(intent);
                        } else {
                            startActivity(new Intent(this,
                                    com.taotao.wanxiang.video.VideoSourcesActivity.class));
                        }
                    });
        } else if (index == PageKeys.indexOf(PageKeys.MUSIC)) {
            boolean hasQueue = MusicPlayer.state().hasQueue();
            String[] items = hasQueue
                    ? new String[]{"最近播放",
                            MusicPlayer.state().playing ? "暂停" : "播放",
                            "下一首"}
                    : new String[]{"最近播放"};
            com.taotao.wanxiang.ui.GlassDialog.menu(this, title, items,
                    which -> {
                        if (which == 0) {
                            showPage(index);
                            ensurePage(index);
                            if (musicPage != null) musicPage.openRecent();
                        } else if (which == 1) {
                            MusicPlayer.toggle(this);
                        } else {
                            MusicPlayer.next(this);
                        }
                    });
        } else {
            com.taotao.wanxiang.ui.GlassDialog.menu(this, title,
                    new String[]{"阅读统计", "主题"}, which ->
                            startActivity(new Intent(this, which == 0
                                    ? com.taotao.wanxiang.ui.ReadingStatsActivity.class
                                    : com.taotao.wanxiang.ui.ThemeActivity.class)));
        }
    }

    @Override
    protected void onDestroy() {
        badgeHandler.removeCallbacksAndMessages(null);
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
        } else if (requestCode == REQ_MUSIC_EXPORT) {
            ensurePage(PageKeys.indexOf(PageKeys.MUSIC));
            if (musicPage != null) musicPage.handleExportResult(data);
        } else if (requestCode == REQ_MUSIC_PLAYLIST_IMPORT) {
            ensurePage(PageKeys.indexOf(PageKeys.MUSIC));
            if (musicPage != null) musicPage.handlePlaylistImportResult(data);
        } else if (requestCode == REQ_BACKUP_EXPORT) {
            ensurePage(PageKeys.indexOf(PageKeys.MINE));
            if (minePage != null) minePage.handleBackupExportResult(data.getData());
        } else if (requestCode == REQ_BACKUP_IMPORT) {
            ensurePage(PageKeys.indexOf(PageKeys.MINE));
            if (minePage != null) minePage.handleBackupImportResult(data.getData());
        } else if (requestCode == REQ_AGGREGATE_IMPORT) {
            ensurePage(PageKeys.indexOf(PageKeys.MINE));
            if (minePage != null) minePage.handleAggregateImportResult(data.getData());
        }
    }

}
