package com.taotao.reading.reader;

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
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.glass.GlassHelper;
import com.taotao.reading.ui.Design;
import com.taotao.reading.ui.Widgets;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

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
    private CardAdapter adapter;
    private ProgressBar loadingBar;
    private TextView emptyText;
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
        setTheme(Design.dark ? com.taotao.reading.R.style.AppTheme_Dark
                : com.taotao.reading.R.style.AppTheme);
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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Design.bg);
        int pad = Dimen.dp(this, Design.SPACE_PAGE);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(pad, Dimen.dp(this, Design.HEADER_TOP), pad,
                Dimen.dp(this, Design.HEADER_BOTTOM));
        TextView back = Widgets.text(this, "返回", Design.TEXT_BODY,
                Design.textPrimary, false);
        back.setClickable(true);
        back.setPadding(0, Dimen.dp(this, 6), Dimen.dp(this, 12), Dimen.dp(this, 6));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView bookName = Widgets.text(this,
                book.name == null ? "" : book.name, Design.TEXT_TITLE,
                Design.textPrimary, true);
        bookName.setSingleLine(true);
        bookName.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(bookName);
        titles.addView(Widgets.text(this, "章节速览", Design.TEXT_CAPTION,
                Design.textTertiary, false));
        bar.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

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
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setPadding(pad, 0, pad, pad);
        list.setClipToPadding(false);
        adapter = new CardAdapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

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
                            if (built.isEmpty()) {
                                emptyText.setVisibility(View.VISIBLE);
                            }
                        }
                    });
                } catch (final Exception e) {
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (!alive) return;
                            loadingBar.setVisibility(View.GONE);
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
                adapter.notifyDataSetChanged();
            }
        });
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

    private LayerDrawable glassCardBg(boolean current) {
        GradientDrawable shadow = new GradientDrawable();
        shadow.setColor(Design.cardShadowColor());
        shadow.setCornerRadius(Dimen.dp(this, 24f));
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
                new android.graphics.drawable.Drawable[]{shadow, top});
        ld.setLayerInset(1, 0, 0, 0, Dimen.dp(this, 2));
        return ld;
    }

    private GradientDrawable chipBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Design.dark ? 0x26FFFFFF : 0x14000000);
        d.setCornerRadius(Dimen.dp(this, Design.RADIUS_PILL));
        return d;
    }

    private final class CardAdapter extends BaseAdapter {

        @Override public int getCount() {
            return cards.size();
        }

        @Override public Object getItem(int position) {
            return cards.get(position);
        }

        @Override public long getItemId(int position) {
            return cards.get(position).index;
        }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Card card = cards.get(position);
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
                h.chapterLabel = Widgets.text(ChapterOverviewActivity.this, "",
                        Design.TEXT_CAPTION, Design.accent, true);
                h.chapterLabel.setBackground(chipBg());
                h.chapterLabel.setPadding(Dimen.dp(ChapterOverviewActivity.this, 8),
                        Dimen.dp(ChapterOverviewActivity.this, 3),
                        Dimen.dp(ChapterOverviewActivity.this, 8),
                        Dimen.dp(ChapterOverviewActivity.this, 3));
                topRow.addView(h.chapterLabel);
                h.minutes = Widgets.text(ChapterOverviewActivity.this, "",
                        Design.TEXT_CAPTION, Design.textTertiary, false);
                h.minutes.setGravity(Gravity.END);
                topRow.addView(h.minutes, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                root.addView(topRow);

                h.title = Widgets.text(ChapterOverviewActivity.this, "",
                        Design.TEXT_BODY + 1f, Design.textPrimary, true);
                root.addView(h.title, topMargin(6));

                h.summary = Widgets.text(ChapterOverviewActivity.this, "",
                        Design.TEXT_BODY - 1f, Design.textSecondary, false);
                h.summary.setMaxLines(3);
                h.summary.setEllipsize(TextUtils.TruncateAt.END);
                h.summary.setLineSpacing(Dimen.dp(ChapterOverviewActivity.this, 3), 1.2f);
                root.addView(h.summary, topMargin(4));

                LinearLayout bottomRow = new LinearLayout(ChapterOverviewActivity.this);
                bottomRow.setOrientation(LinearLayout.HORIZONTAL);
                bottomRow.setGravity(Gravity.CENTER_VERTICAL);
                h.tagsRow = new LinearLayout(ChapterOverviewActivity.this);
                h.tagsRow.setOrientation(LinearLayout.HORIZONTAL);
                bottomRow.addView(h.tagsRow, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                h.start = Widgets.text(ChapterOverviewActivity.this, "开始阅读",
                        Design.TEXT_BODY - 1f, Design.accent, true);
                h.start.setClickable(true);
                h.start.setPadding(Dimen.dp(ChapterOverviewActivity.this, 10),
                        Dimen.dp(ChapterOverviewActivity.this, 6),
                        Dimen.dp(ChapterOverviewActivity.this, 10),
                        Dimen.dp(ChapterOverviewActivity.this, 6));
                bottomRow.addView(h.start);
                root.addView(bottomRow, topMargin(8));

                root.setPadding(Dimen.dp(ChapterOverviewActivity.this, 16),
                        Dimen.dp(ChapterOverviewActivity.this, 14),
                        Dimen.dp(ChapterOverviewActivity.this, 16),
                        Dimen.dp(ChapterOverviewActivity.this, 14));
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
            for (String tag : card.tags) {
                TextView chip = Widgets.text(ChapterOverviewActivity.this, tag,
                        Design.TEXT_CAPTION, Design.textSecondary, false);
                chip.setBackground(chipBg());
                chip.setPadding(Dimen.dp(ChapterOverviewActivity.this, 8),
                        Dimen.dp(ChapterOverviewActivity.this, 3),
                        Dimen.dp(ChapterOverviewActivity.this, 8),
                        Dimen.dp(ChapterOverviewActivity.this, 3));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Dimen.dp(ChapterOverviewActivity.this, 6);
                h.tagsRow.addView(chip, lp);
            }
            final int target = card.index;
            View.OnClickListener open = new View.OnClickListener() {
                @Override public void onClick(View v) {
                    openChapter(target);
                }
            };
            root.setOnClickListener(open);
            h.start.setOnClickListener(open);

            LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rootLp.bottomMargin = Dimen.dp(ChapterOverviewActivity.this, 12);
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
            TextView start;
        }
    }
}
