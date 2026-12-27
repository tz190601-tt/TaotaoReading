package com.taotao.wanxiang.reader;

import com.taotao.wanxiang.R;
import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.Chapter;
import com.taotao.wanxiang.data.DownloadedStore;
import com.taotao.wanxiang.glass.GlassHelper;
import com.taotao.wanxiang.glass.GlassTabBar;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.ui.CoverView;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class ChapterOverviewActivity extends Activity {

    public static final String EXTRA_BOOK_ID = "bookId";
    public static final String EXTRA_CHAPTER_INDEX = "chapterIndex";
    public static final String EXTRA_CURRENT_CHAPTER = "currentChapter";

    private static final int CACHE_VERSION = 1;
    private static final int BATCH = 40;

    private long bookId;
    private int currentChapter;
    private Book book;
    private final List<Card> cards = new ArrayList<Card>();
    private final List<Card> displayCards = new ArrayList<Card>();
    private int overviewFilter = ChapterOverview.FILTER_ALL;
    private TextView[] overviewChips;
    private java.util.Set<Integer> downloadedIndexes =
            new java.util.HashSet<Integer>();
    private boolean loadFinished;
    private CardAdapter adapter;
    private ProgressBar loadingBar;
    private TextView emptyText;
    private TextView metaText;
    private LinearLayout metaCol;
    private ListView listView;
    private GlassTabBar tabBar;
    private volatile int totalChapters;
    private volatile List<String> chapterTitles;
    private volatile boolean alive = true;

    private static final class Card {
        int index;
        String title;
        int minutes;
        String summary;
        List<String> tags = new ArrayList<String>();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Design.apply(this);
        setTheme(Design.dark ? com.taotao.wanxiang.R.style.AppTheme_Dark
                : com.taotao.wanxiang.R.style.AppTheme);
        bookId = getIntent() != null ? getIntent().getLongExtra(EXTRA_BOOK_ID, -1) : -1;
        currentChapter = getIntent() != null
                ? getIntent().getIntExtra(EXTRA_CURRENT_CHAPTER, -1) : -1;
        if (bookId < 0) {
            finish();
            return;
        }
        book = new BookDao(this).get(bookId);
        if (book == null) {
            finish();
            return;
        }

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Design.bg);
        BlurTarget contentTarget = new BlurTarget(this);
        frame.addView(contentTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Widgets.fogBackground(this, book.name));
        contentTarget.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        int pad = Dimen.dp(this, Design.SPACE_PAGE);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(pad, Dimen.dp(this, Design.HEADER_TOP), pad,
                Dimen.dp(this, Design.HEADER_BOTTOM));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 22));
        back.setBackground(Widgets.pressBg(this, Design.surfaceAlt, Design.RADIUS_PILL));
        int bp = Dimen.dp(this, 9);
        back.setPadding(bp, bp, bp, bp);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(
                Dimen.dp(this, 40), Dimen.dp(this, 40)));
        CoverView cover = new CoverView(this);
        cover.setBook(book);
        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(
                Dimen.dp(this, 36), Dimen.dp(this, 48));
        coverLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        bar.addView(cover, coverLp);
        String displayName = book.name == null ? "" : book.name;
        if (!displayName.startsWith("《")) {
            displayName = "《" + displayName + "》";
        }
        TextView bookName = Widgets.text(this, displayName,
                Design.TEXT_HEADING, Design.textPrimary, true);
        bookName.setSingleLine(true);
        bookName.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = Dimen.dp(this, Design.SPACE_SM);
        bar.addView(bookName, nameLp);
        root.addView(bar);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.BOTTOM);
        titleRow.setPadding(pad, Dimen.dp(this, Design.SPACE_SM), pad, 0);
        TextView pageTitle = Widgets.text(this, "章节速览",
                Design.TEXT_TITLE, Design.textPrimary, true);
        pageTitle.setLetterSpacing(0.02f);
        titleRow.addView(pageTitle);
        metaCol = new LinearLayout(this);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        metaText = Widgets.text(this,
                ChapterOverview.metaLine(currentChapter, 0),
                Design.TEXT_META, Design.textTertiary, false);
        metaText.setGravity(Gravity.END);
        metaCol.addView(metaText);
        View hairline = new View(this);
        hairline.setBackgroundColor(Design.divider);
        LinearLayout.LayoutParams hairLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Dimen.dp(this, 0.6f)));
        hairLp.topMargin = Dimen.dp(this, 6);
        metaCol.addView(hairline, hairLp);
        metaCol.setVisibility(currentChapter >= 0 ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        metaLp.leftMargin = Dimen.dp(this, Design.SPACE_PAGE);
        metaLp.bottomMargin = Dimen.dp(this, 6);
        titleRow.addView(metaCol, metaLp);
        root.addView(titleRow);

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setPadding(pad, Dimen.dp(this, Design.SPACE_SM), pad, 0);
        String[] filterLabels = {"全部", "未读", "已下载"};
        overviewChips = new TextView[filterLabels.length];
        for (int i = 0; i < filterLabels.length; i++) {
            final int filter = i;
            TextView chip = Widgets.text(this, filterLabels[i], Design.TEXT_SUB,
                    Design.textSecondary, false);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(Dimen.dp(this, 14), Dimen.dp(this, 6),
                    Dimen.dp(this, 14), Dimen.dp(this, 6));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    setOverviewFilter(filter);
                }
            });
            overviewChips[i] = chip;
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) chipLp.leftMargin = Dimen.dp(this, Design.SPACE_SM);
            filterRow.addView(chip, chipLp);
        }
        root.addView(filterRow);
        refreshOverviewChips();

        loadingBar = new ProgressBar(this);
        root.addView(loadingBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        ((LinearLayout.LayoutParams) loadingBar.getLayoutParams()).gravity =
                Gravity.CENTER_HORIZONTAL;

        emptyText = Widgets.text(this, "没有可速览的章节", Design.TEXT_BODY,
                Design.textTertiary, false);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setVisibility(View.GONE);
        root.addView(emptyText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ListView list = new ListView(this);
        listView = list;
        list.setDivider(null);
        list.setDividerHeight(0);
        int listBottom = Dimen.dp(this, GlassTabBar.HEIGHT_DP + Design.SPACE_ITEM
                + Design.SPACE_PAGE + 16);
        list.setPadding(pad, Dimen.dp(this, 14), pad, listBottom);
        list.setClipToPadding(false);
        adapter = new CardAdapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        tabBar = new GlassTabBar(this);
        FrameLayout.LayoutParams tabLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                Dimen.dp(this, GlassTabBar.HEIGHT_DP));
        tabLp.leftMargin = Dimen.dp(this, Design.SPACE_PAGE);
        tabLp.rightMargin = Dimen.dp(this, Design.SPACE_PAGE);
        tabLp.bottomMargin = Dimen.dp(this, Design.SPACE_ITEM);
        tabLp.gravity = Gravity.BOTTOM;
        frame.addView(tabBar, tabLp);
        tabBar.setup(contentTarget, Design.dark, true);
        android.graphics.drawable.Drawable[] tabIcons =
                new android.graphics.drawable.Drawable[]{
                        Icons.of(this, Icons.TAB_SHELF, Design.textPrimary, 24),
                        Icons.of(this, Icons.OVERVIEW, Design.textPrimary, 24),
                        Icons.of(this, Icons.LIST, Design.textPrimary, 24),
                };
        android.graphics.drawable.Drawable[] tabSelectedIcons =
                new android.graphics.drawable.Drawable[]{
                        Icons.ofFilled(this, Icons.TAB_SHELF, Design.textPrimary, 24),
                        Icons.ofFilled(this, Icons.OVERVIEW, Design.textPrimary, 24),
                        Icons.ofFilled(this, Icons.LIST, Design.textPrimary, 24),
                };
        tabBar.setTabs(new String[]{"书架", "速览", "目录"}, tabIcons, tabSelectedIcons);
        tabBar.setSelected(1, false);
        tabBar.setOnTabSelectedListener(new GlassTabBar.OnTabSelectedListener() {
            @Override public void onTabSelected(int index) {
                if (index == 0) {
                    goShelf();
                } else if (index == 2) {
                    tabBar.setSelected(1, true);
                    showToc();
                }
            }
        });
        com.taotao.wanxiang.ui.WideContent.setContentView(this, frame, 840);

        loadCards();
    }

    @Override
    protected void onDestroy() {
        alive = false;
        super.onDestroy();
    }

    private void loadCards() {
        App.io().execute(new Runnable() {
            @Override public void run() {
                try {
                    List<Card> built = buildCards();
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (!alive) return;
                            loadingBar.setVisibility(View.GONE);
                            loadFinished = true;
                            if (built.isEmpty()) {
                                emptyText.setText("没有可速览的章节");
                                emptyText.setVisibility(View.VISIBLE);
                            } else {
                                refreshDisplay();
                            }
                        }
                    });
                } catch (final Exception e) {
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (!alive) return;
                            loadingBar.setVisibility(View.GONE);
                            loadFinished = true;
                            emptyText.setText("速览生成失败");
                            emptyText.setVisibility(View.VISIBLE);
                        }
                    });
                }
            }
        });
    }

    private List<Card> buildCards() throws Exception {
        BookDao dao = new BookDao(this);
        List<Chapter> chapters = dao.chapters(bookId);
        List<Card> out = new ArrayList<Card>();
        if (chapters == null || chapters.isEmpty() || book.localPath == null) {
            return out;
        }
        totalChapters = chapters.size();
        if (book.type == 0) {
            java.util.Set<Integer> all = new java.util.HashSet<Integer>();
            for (int i = 0; i < chapters.size(); i++) all.add(i);
            downloadedIndexes = all;
        } else {
            downloadedIndexes = new DownloadedStore(this)
                    .downloadedIndexes(bookId);
        }
        List<String> titles = new ArrayList<String>();
        for (Chapter ch : chapters) {
            titles.add(ch.title == null ? "" : ch.title);
        }
        chapterTitles = titles;
        App.onMain(new Runnable() {
            @Override public void run() {
                if (!alive) return;
                updateMeta();
            }
        });
        File bookFile = new File(book.localPath);
        String fingerprint = fingerprint(bookFile, chapters.size());
        List<Card> cached = readCache(fingerprint, chapters.size());
        if (cached != null) {
            publish(cached);
            return cached;
        }

        int[] boundaries = new int[chapters.size() * 2];
        for (int i = 0; i < chapters.size(); i++) {
            boundaries[i * 2] = chapters.get(i).startOffset;
            boundaries[i * 2 + 1] = chapters.get(i).endOffset;
        }
        LocalTextStore store = LocalTextStore.index(bookFile, boundaries);
        List<Card> batch = new ArrayList<Card>();
        for (int i = 0; i < chapters.size(); i++) {
            Chapter ch = chapters.get(i);
            String text = store.readSlice(ch.startOffset, ch.endOffset);
            Card card = new Card();
            card.index = i;
            card.title = ch.title == null ? "" : ch.title;
            card.minutes = ChapterOverview.estimateMinutes(text == null ? 0 : text.length());
            card.summary = ChapterOverview.summarize(text, card.title);
            card.tags = ChapterOverview.keywords(text, card.title);
            out.add(card);
            batch.add(card);
            if (batch.size() >= BATCH) {
                publish(new ArrayList<Card>(batch));
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            publish(batch);
        }
        writeCache(fingerprint, out);
        return out;
    }

    private void publish(final List<Card> batch) {
        App.onMain(new Runnable() {
            @Override public void run() {
                if (!alive) return;
                cards.addAll(batch);
                refreshDisplay();
            }
        });
    }

    private void setOverviewFilter(int filter) {
        if (overviewFilter == filter) return;
        overviewFilter = filter;
        refreshOverviewChips();
        refreshDisplay();
    }

    private void refreshOverviewChips() {
        if (overviewChips == null) return;
        for (int i = 0; i < overviewChips.length; i++) {
            Widgets.styleFilterChip(overviewChips[i], overviewFilter == i);
        }
    }

    private void refreshDisplay() {
        int current = currentChapter >= 0 ? currentChapter
                : (book == null ? -1 : book.lastChapterIndex);
        displayCards.clear();
        for (Card card : cards) {
            if (ChapterOverview.matchesFilter(card.index, current,
                    downloadedIndexes, overviewFilter)) {
                displayCards.add(card);
            }
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        if (emptyText != null && loadFinished && !cards.isEmpty()) {
            boolean empty = displayCards.isEmpty();
            emptyText.setText("该分类暂无章节");
            emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (listView != null) {
                listView.setVisibility(empty ? View.GONE : View.VISIBLE);
            }
        }
    }

    private String fingerprint(File bookFile, int chapterCount) {
        long len = bookFile.isFile() ? bookFile.length() : -1;
        long mod = bookFile.isFile() ? bookFile.lastModified() : -1;
        return CACHE_VERSION + "|" + len + "|" + mod + "|" + chapterCount;
    }

    private File cacheFile() {
        File dir = new File(getFilesDir(), "overview");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, "book_" + bookId + ".txt");
    }

    private List<Card> readCache(String fingerprint, int chapterCount) {
        try {
            File f = cacheFile();
            if (!f.isFile()) {
                return null;
            }
            List<String> lines = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            if (lines.isEmpty() || !fingerprint.equals(lines.get(0).trim())) {
                return null;
            }
            List<Card> out = new ArrayList<Card>();
            for (int i = 1; i < lines.size(); i++) {
                String[] parts = lines.get(i).split("\t", -1);
                if (parts.length < 5) {
                    return null;
                }
                Card card = new Card();
                card.index = Integer.parseInt(parts[0]);
                card.minutes = Integer.parseInt(parts[1]);
                card.title = unescape(parts[2]);
                String tagsRaw = unescape(parts[3]);
                if (!tagsRaw.isEmpty()) {
                    for (String t : tagsRaw.split(",")) {
                        if (!t.isEmpty()) {
                            card.tags.add(t);
                        }
                    }
                }
                card.summary = unescape(parts[4]);
                out.add(card);
            }
            return out.size() == chapterCount ? out : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void writeCache(String fingerprint, List<Card> list) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(fingerprint).append('\n');
            for (Card c : list) {
                sb.append(c.index).append('\t')
                        .append(c.minutes).append('\t')
                        .append(escape(c.title)).append('\t')
                        .append(escape(joinTags(c.tags))).append('\t')
                        .append(escape(c.summary)).append('\n');
            }
            Files.write(cacheFile().toPath(),
                    sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {

        }
    }

    private static String joinTags(List<String> tags) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tags.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(tags.get(i));
        }
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\t", " ").replace("\n", " ")
                .replace("\r", " ");
    }

    private static String unescape(String s) {
        return s == null ? "" : s.replace("\\\\", "\\");
    }

    private void openChapter(int index) {
        Intent data = new Intent();
        data.putExtra(EXTRA_CHAPTER_INDEX, index);
        setResult(RESULT_OK, data);
        finish();
    }

    private void updateMeta() {
        if (metaText == null || metaCol == null) return;
        String line = ChapterOverview.metaLine(currentChapter, totalChapters);
        metaText.setText(line);
        metaCol.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void goShelf() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("showPage", 0);
        startActivity(intent);
        finish();
    }

    private void showToc() {
        List<String> titles = chapterTitles;
        if (titles == null || titles.isEmpty()) {
            App.io().execute(new Runnable() {
                @Override public void run() {
                    List<Chapter> chapters = new BookDao(ChapterOverviewActivity.this)
                            .chapters(bookId);
                    final List<String> loaded = new ArrayList<String>();
                    if (chapters != null) {
                        for (Chapter ch : chapters) {
                            loaded.add(ch.title == null ? "" : ch.title);
                        }
                    }
                    chapterTitles = loaded;
                    totalChapters = loaded.size();
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (!alive) return;
                            updateMeta();
                            showTocDialog(loaded);
                        }
                    });
                }
            });
            return;
        }
        showTocDialog(titles);
    }

    private void showTocDialog(final List<String> titles) {
        if (titles == null || titles.isEmpty()) {
            TextView empty = Widgets.text(this, "暂无目录",
                    Design.TEXT_BODY, Design.textSecondary, false);
            empty.setGravity(Gravity.CENTER);
            int pv = Dimen.dp(this, Design.SPACE_ITEM);
            empty.setPadding(0, pv, 0, pv);
            new GlassDialog.Builder(this)
                    .title("目录")
                    .content(empty)
                    .colors(Design.surface, Design.textPrimary, Design.textSecondary,
                            Design.accent)
                    .build().show();
            return;
        }
        ListView lv = new ListView(this);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(
                this, android.R.layout.simple_list_item_1, titles) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                boolean cur = pos == currentChapter;
                t.setTextSize(15);
                t.setMinHeight(Dimen.dp(ChapterOverviewActivity.this, 48));
                t.setGravity(Gravity.CENTER_VERTICAL);
                int ph = Dimen.dp(ChapterOverviewActivity.this, Design.SPACE_PAGE);
                int pv = Dimen.dp(ChapterOverviewActivity.this, Design.SPACE_SM);
                t.setPadding(ph, pv, ph, pv);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setTextColor(cur ? Design.accent : Design.textPrimary);
                if (cur) t.setText(t.getContext().getString(R.string.chapter_current,
                        titles.get(pos)));
                return t;
            }
        };
        lv.setAdapter(ad);
        if (currentChapter >= 0 && currentChapter < titles.size()) {
            lv.setSelection(currentChapter);
        }
        final GlassDialog.Handle[] dlg = new GlassDialog.Handle[1];
        lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> p, View v,
                                              int pos, long id) {
                if (dlg[0] != null) dlg[0].dismiss();
                openChapter(pos);
            }
        });
        dlg[0] = new GlassDialog.Builder(this)
                .title("目录")
                .content(lv)
                .colors(Design.surface, Design.textPrimary, Design.textSecondary,
                        Design.accent)
                .build();
        dlg[0].show();
    }

    private LayerDrawable glassCardBg(boolean current) {
        GradientDrawable shadow = new GradientDrawable();
        shadow.setColor(Design.cardShadowColor());
        shadow.setCornerRadius(Dimen.dp(this, 24f));
        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x12FFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(Dimen.dp(this, 24f));
        GradientDrawable backing = new GradientDrawable();
        backing.setColor(GlassHelper.dialogBackingColor(Design.dark));
        backing.setCornerRadius(Dimen.dp(this, 24f));
        int stroke = current ? Design.accent : Design.cardStroke;
        if (stroke != 0) {
            backing.setStroke(Math.max(1, Dimen.dp(this, current ? 1.5f : 1f)), stroke);
        }
        int ripple = Design.dark ? 0x33FFFFFF : 0x1A000000;
        RippleDrawable top = new RippleDrawable(
                ColorStateList.valueOf(ripple), backing, backing);
        LayerDrawable ld = new LayerDrawable(
                new android.graphics.drawable.Drawable[]{shadow, sheen, top});
        ld.setLayerInset(1, Dimen.dp(this, 1), 0, Dimen.dp(this, 1), Dimen.dp(this, 3));
        ld.setLayerInset(2, Dimen.dp(this, 1), 0, Dimen.dp(this, 1), Dimen.dp(this, 3));
        return ld;
    }

    private final class CardAdapter extends BaseAdapter {

        @Override public int getCount() {
            return displayCards.size();
        }

        @Override public Object getItem(int position) {
            return displayCards.get(position);
        }

        @Override public long getItemId(int position) {
            return displayCards.get(position).index;
        }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Card card = displayCards.get(position);
            LinearLayout root;
            Holder h;
            if (convertView instanceof LinearLayout
                    && convertView.getTag() instanceof Holder) {
                root = (LinearLayout) convertView;
                h = (Holder) convertView.getTag();
            } else {
                root = new LinearLayout(ChapterOverviewActivity.this);
                root.setOrientation(LinearLayout.VERTICAL);
                h = new Holder();
                LinearLayout topRow = new LinearLayout(ChapterOverviewActivity.this);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);
                h.chapterLabel = Widgets.chip(ChapterOverviewActivity.this, "", true);
                topRow.addView(h.chapterLabel);
                h.title = Widgets.text(ChapterOverviewActivity.this, "",
                        19f, Design.textPrimary, true);
                h.title.setSingleLine(true);
                h.title.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                titleLp.leftMargin = Dimen.dp(ChapterOverviewActivity.this, 10);
                topRow.addView(h.title, titleLp);
                h.minutes = Widgets.text(ChapterOverviewActivity.this, "",
                        Design.TEXT_META, Design.textTertiary, false);
                LinearLayout.LayoutParams minLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                minLp.leftMargin = Dimen.dp(ChapterOverviewActivity.this, 8);
                topRow.addView(h.minutes, minLp);
                root.addView(topRow);

                h.summary = Widgets.text(ChapterOverviewActivity.this, "",
                        Design.TEXT_BODY, Design.textPrimary, false);
                h.summary.setMaxLines(3);
                h.summary.setEllipsize(TextUtils.TruncateAt.END);
                h.summary.setLineSpacing(0, 1.45f);
                root.addView(h.summary, topMargin(10));

                h.tagsRow = new LinearLayout(ChapterOverviewActivity.this);
                h.tagsRow.setOrientation(LinearLayout.HORIZONTAL);
                root.addView(h.tagsRow, topMargin(12));

                LinearLayout startRow = new LinearLayout(ChapterOverviewActivity.this);
                startRow.setOrientation(LinearLayout.HORIZONTAL);
                startRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                h.startRow = startRow;
                h.start = Widgets.text(ChapterOverviewActivity.this, "开始阅读",
                        Design.TEXT_BODY, Design.accent, true);
                startRow.addView(h.start);
                TextView arrow = Widgets.circleArrow(ChapterOverviewActivity.this);
                arrow.setClickable(false);
                LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(
                        Dimen.dp(ChapterOverviewActivity.this, 30),
                        Dimen.dp(ChapterOverviewActivity.this, 30));
                arrowLp.leftMargin = Dimen.dp(ChapterOverviewActivity.this, 8);
                startRow.addView(arrow, arrowLp);
                root.addView(startRow, topMargin(12));

                root.setPadding(Dimen.dp(ChapterOverviewActivity.this, 20),
                        Dimen.dp(ChapterOverviewActivity.this, 18),
                        Dimen.dp(ChapterOverviewActivity.this, 20),
                        Dimen.dp(ChapterOverviewActivity.this, 16));
                root.setTag(h);
            }

            boolean current = card.index == currentChapter;
            root.setBackground(glassCardBg(current));
            h.chapterLabel.setText(current ? "当前 · 第 " + (card.index + 1) + " 章"
                    : "第 " + (card.index + 1) + " 章");
            h.minutes.setText(card.minutes <= 0 ? "" : "约 " + card.minutes + " 分钟");
            h.title.setText(card.title);
            h.summary.setText(card.summary);
            h.summary.setVisibility(card.summary == null || card.summary.isEmpty()
                    ? View.GONE : View.VISIBLE);
            h.tagsRow.removeAllViews();
            h.tagsRow.setVisibility(card.tags.isEmpty() ? View.GONE : View.VISIBLE);
            if (!card.tags.isEmpty()) {
                TextView lead = Widgets.chip(ChapterOverviewActivity.this, "✦ 要点", true);
                LinearLayout.LayoutParams leadLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                leadLp.rightMargin = Dimen.dp(ChapterOverviewActivity.this, 6);
                h.tagsRow.addView(lead, leadLp);
                for (String tag : card.tags) {
                    TextView chip = Widgets.chip(ChapterOverviewActivity.this, tag, false);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = Dimen.dp(ChapterOverviewActivity.this, 6);
                    h.tagsRow.addView(chip, lp);
                }
            }
            final int target = card.index;
            View.OnClickListener open = new View.OnClickListener() {
                @Override public void onClick(View v) {
                    openChapter(target);
                }
            };
            root.setOnClickListener(open);
            h.startRow.setOnClickListener(open);

            LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rootLp.bottomMargin = Dimen.dp(ChapterOverviewActivity.this, 16);
            root.setLayoutParams(rootLp);
            return root;
        }

        private LinearLayout.LayoutParams topMargin(int dpValue) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Dimen.dp(ChapterOverviewActivity.this, dpValue);
            return lp;
        }

        private final class Holder {
            TextView chapterLabel;
            TextView minutes;
            TextView title;
            TextView summary;
            LinearLayout tagsRow;
            LinearLayout startRow;
            TextView start;
        }
    }
}
