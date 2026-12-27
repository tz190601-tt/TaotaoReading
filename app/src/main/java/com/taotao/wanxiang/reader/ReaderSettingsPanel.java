package com.taotao.wanxiang.reader;

import com.taotao.wanxiang.R;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.taotao.wanxiang.glass.GlassBar;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;

import java.util.Locale;

final class ReaderSettingsPanel {

    private final ReaderActivity host;
    private SeekBar brightSeek;
    private CheckBox followBrightCheck;
    private TextView fontValueTv, fontEntryTv, eyeCareBtn, autoReadBtn, autoSpeedBtn;
    private LinearLayout paperRow;
    private final Handler settingsChangeHandler = new Handler(Looper.getMainLooper());
    private static final long SETTINGS_APPLY_DELAY_MS = 100L;
    private final Runnable settingsApplyRunnable = new Runnable() {
        @Override public void run() {
            applySettingsChanged();
        }
    };

    ReaderSettingsPanel(ReaderActivity host) {
        this.host = host;
    }

    void dispose() {
        settingsChangeHandler.removeCallbacks(settingsApplyRunnable);
    }

    private LinearLayout settingHeader(String name, TextView value) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(host.label(name, 14), new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null) row.addView(value);
        return row;
    }

    private TextView settingValue(String text) {
        TextView t = host.label(text, 13);
        t.setTextColor(host.secondaryColor());
        t.setGravity(Gravity.END);
        return t;
    }

    private LinearLayout.LayoutParams headerParams(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (!first) lp.topMargin = host.dp(Design.SPACE_PAGE);
        return lp;
    }

    void refreshAutoReadBtn() {
        if (autoReadBtn != null) {
            autoReadBtn.setText(!host.autoReadOn ? "关" : (host.autoReadPaused ? "暂停" : "开"));
        }
        if (autoSpeedBtn != null) {
            autoSpeedBtn.setText(AutoReadPolicy.label(host.settings.autoReadSpeedIdx));
        }
    }

    void showSettings() {
        final LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(host.dp(Design.SPACE_PAGE), host.dp(Design.SPACE_PAGE), host.dp(Design.SPACE_PAGE), host.dp(Design.SPACE_PAGE));

        LinearLayout brightRow = new LinearLayout(host);
        brightRow.setOrientation(LinearLayout.HORIZONTAL);
        brightRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView brightLabel = host.label("亮度", 14);
        brightRow.addView(brightLabel, new LinearLayout.LayoutParams(host.dp(44), -2));
        brightSeek = new SeekBar(host);
        brightSeek.setMax(100);
        boolean follow = host.settings.brightness < 0f;
        brightSeek.setProgress(follow ? 70 : Math.round(host.settings.brightness * 100f));
        brightSeek.setEnabled(!follow);
        brightRow.addView(brightSeek, new LinearLayout.LayoutParams(0, -2, 1f));
        followBrightCheck = new CheckBox(host);
        followBrightCheck.setText("跟随系统");
        followBrightCheck.setTextSize(13);
        followBrightCheck.setTextColor(host.primaryColor());
        followBrightCheck.setChecked(follow);
        brightRow.addView(followBrightCheck, new LinearLayout.LayoutParams(-2, -2));
        box.addView(brightRow);

        brightSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                host.settings.brightness = 0.05f + 0.95f * (p / 100f);
                if (followBrightCheck != null && followBrightCheck.isChecked()) {
                    followBrightCheck.setChecked(false);
                }
                host.applyBrightness();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                host.settings.save(host);
            }
        });
        followBrightCheck.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean checked = followBrightCheck.isChecked();
                if (checked) {
                    host.settings.brightness = -1f;
                    brightSeek.setEnabled(false);
                } else {
                    host.settings.brightness = 0.7f;
                    brightSeek.setEnabled(true);
                    brightSeek.setProgress(Math.round(host.settings.brightness * 100f));
                }
                host.applyBrightness();
                host.settings.save(host);
            }
        });

        LinearLayout fontRow = new LinearLayout(host);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        fontRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fontRowLp = new LinearLayout.LayoutParams(-1, -2);
        fontRowLp.topMargin = host.dp(Design.SPACE_PAGE);
        fontRow.addView(host.label("字号", 14), new LinearLayout.LayoutParams(host.dp(44), -2));
        TextView minusBtn = host.btn("A−");
        minusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepFontSize(-1f); }
        });
        fontRow.addView(minusBtn, new LinearLayout.LayoutParams(host.dp(52), -2));
        fontValueTv = host.label(String.valueOf((int) host.settings.fontSizeSp), 15);
        fontValueTv.setGravity(Gravity.CENTER);
        fontRow.addView(fontValueTv, new LinearLayout.LayoutParams(host.dp(40), -2));
        TextView plusBtn = host.btn("A+");
        plusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepFontSize(1f); }
        });
        fontRow.addView(plusBtn, new LinearLayout.LayoutParams(host.dp(52), -2));
        fontEntryTv = host.btn(ReaderSettings.FONT_NAMES[host.settings.fontFamily] + " ›");
        fontEntryTv.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        fontEntryTv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showFontPicker(); }
        });
        fontRow.addView(fontEntryTv, new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(fontRow, fontRowLp);

        box.addView(settingHeader("纸色", null), headerParams(false));
        paperRow = new LinearLayout(host);
        paperRow.setOrientation(LinearLayout.HORIZONTAL);
        paperRow.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(paperRow);
        buildPaperRow();

        LinearLayout funcRow = new LinearLayout(host);
        funcRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams funcLp = new LinearLayout.LayoutParams(-1, -2);
        funcLp.topMargin = host.dp(Design.SPACE_PAGE);
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1f);
        eyeCareBtn = funcValueText();
        funcRow.addView(funcCell("护眼", eyeCareBtn, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleEyeCare(); }
        }), cell);
        autoReadBtn = funcValueText();
        funcRow.addView(funcCell("自动阅读", autoReadBtn, new View.OnClickListener() {
            @Override public void onClick(View v) { host.setAutoRead(!host.autoReadOn); }
        }), cell);
        autoSpeedBtn = funcValueText();
        funcRow.addView(funcCell("速度", autoSpeedBtn, new View.OnClickListener() {
            @Override public void onClick(View v) {
                host.settings.autoReadSpeedIdx =
                        AutoReadPolicy.nextSpeed(host.settings.autoReadSpeedIdx);
                host.settings.save(host);
                refreshAutoReadBtn();
                host.scheduleAutoRead();
            }
        }), cell);
        TextView moreValue = funcValueText();
        moreValue.setText("›");
        funcRow.addView(funcCell("更多设置", moreValue, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (host.settingsDialog != null) host.settingsDialog.dismiss();
                showMoreSettings();
            }
        }), cell);
        box.addView(funcRow, funcLp);
        refreshAutoReadBtn();
        if (eyeCareBtn != null) eyeCareBtn.setText(eyeCareValue());

        host.settingsDialog = host.trackDialog(new GlassDialog.Builder(host)
                .bottomSheet(true)
                .colors(host.settings.bgColor(), host.primaryColor(), host.secondaryColor(), Design.accent)
                .content(boundedSettingsScroll(box))
                .build());
        host.settingsDialog.show();
    }

    private String eyeCareValue() { return host.settings.eyeCare ? "开" : "关"; }

    private ScrollView boundedSettingsScroll(View content) {
        int maxHeight = Math.round(host.getResources().getDisplayMetrics().heightPixels * 0.82f);
        BoundedScrollView scroll = new BoundedScrollView(host, maxHeight);
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private TextView funcValueText() {
        TextView t = host.label("", 12);
        t.setTextColor(host.secondaryColor());
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private LinearLayout funcCell(String name, TextView value, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(host);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(host.dp(2), host.dp(6), host.dp(2), host.dp(6));
        c.setClickable(true);
        c.setBackground(host.pressFeedback());
        TextView n = host.label(name, 13);
        n.setSingleLine(true);
        n.setGravity(Gravity.CENTER);
        c.addView(n, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
        vlp.topMargin = host.dp(2);
        c.addView(value, vlp);
        if (click != null) c.setOnClickListener(click);
        return c;
    }

    private void stepFontSize(float delta) {
        float v = host.settings.fontSizeSp + delta;
        if (v < 14f) v = 14f;
        if (v > 26f) v = 26f;
        if (v == host.settings.fontSizeSp) return;
        host.settings.fontSizeSp = v;
        applySettingsChanged();
        if (fontValueTv != null) fontValueTv.setText(String.valueOf((int) host.settings.fontSizeSp));
    }

    private void showFontPicker() {
        host.trackDialog(new GlassDialog.Builder(host)
                .title("字体")
                .singleChoice(ReaderSettings.FONT_NAMES, host.settings.fontFamily,
                        new GlassDialog.ItemListener() {
                            @Override public void onItem(int index) {
                                host.settings.fontFamily = index;
                                applySettingsChanged();
                                if (fontEntryTv != null) {
                                    fontEntryTv.setText(fontEntryTv.getContext().getString(R.string.font_entry,
                                            ReaderSettings.FONT_NAMES[index]));
                                }
                            }
                        })
                .colors(host.settings.bgColor(), host.primaryColor(), host.secondaryColor(), Design.accent)
                .show());
    }

    private void buildPaperRow() {
        if (paperRow == null) return;
        paperRow.removeAllViews();
        for (int i = 0; i < ReaderSettings.THEME_COLORS.length; i++) {
            final int ti = i;
            View circle = new View(host);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(ReaderSettings.THEME_COLORS[i][0]);
            if (i == host.settings.theme) g.setStroke(host.dp(2), Design.accent);
            else g.setStroke(host.dp(1), 0x33000000);
            circle.setBackground(g);
            circle.setContentDescription(ReaderSettings.THEME_NAMES[i]);
            circle.setClickable(true);
            circle.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    selectPaperTheme(ti);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(host.dp(38), host.dp(38));
            lp.setMargins(host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS));
            paperRow.addView(circle, lp);
        }
    }

    private void toggleEyeCare() {
        if (host.settings.eyeCare) {
            host.settings.theme = host.settings.themeBeforeEyeCare;
            host.settings.eyeCare = false;
        } else {
            host.settings.themeBeforeEyeCare = host.settings.theme;
            host.settings.theme = ReaderSettings.EYE_CARE_THEME;
            host.settings.eyeCare = true;
        }
        applySettingsChanged();
        buildPaperRow();
        if (eyeCareBtn != null) eyeCareBtn.setText(eyeCareValue());
    }

    private void selectPaperTheme(int index) {
        if (index < 0 || index >= ReaderSettings.THEME_COLORS.length) return;
        host.settings.theme = index;
        host.settings.eyeCare = false;
        applySettingsChanged();
        buildPaperRow();
        if (eyeCareBtn != null) eyeCareBtn.setText(eyeCareValue());
    }

    private void showMoreSettings() {
        final LinearLayout box = new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(host.dp(Design.SPACE_PAGE), host.dp(Design.SPACE_PAGE), host.dp(Design.SPACE_PAGE), host.dp(Design.SPACE_PAGE));

        final TextView lineValue = settingValue(
                String.format(Locale.getDefault(), "%.1f", host.settings.lineSpacing));
        box.addView(settingHeader("行距", lineValue), headerParams(true));
        SeekBar lineSeek = new SeekBar(host);
        lineSeek.setMax(10); lineSeek.setProgress(Math.round((host.settings.lineSpacing - 1.2f) / 0.1f));
        box.addView(lineSeek);
        final TextView marginValue = settingValue(host.settings.marginDp + "dp");
        box.addView(settingHeader("边距", marginValue), headerParams(false));
        SeekBar marginSeek = new SeekBar(host);
        marginSeek.setMax(40 - 8); marginSeek.setProgress(host.settings.marginDp - 8);
        box.addView(marginSeek);

        final TextView paraBtn = host.btn(paragraphLabel());
        LinearLayout paraRow = new LinearLayout(host);
        paraRow.setOrientation(LinearLayout.HORIZONTAL);
        paraRow.setGravity(Gravity.CENTER_VERTICAL);
        paraRow.addView(host.label("段落间距", 14), new LinearLayout.LayoutParams(0, -2, 1f));
        paraRow.addView(paraBtn, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams paraLp = new LinearLayout.LayoutParams(-1, -2);
        paraLp.topMargin = host.dp(Design.SPACE_PAGE);
        box.addView(paraRow, paraLp);
        paraBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                host.settings.paragraphSpacing = !host.settings.paragraphSpacing;
                applySettingsChanged();
                paraBtn.setText(paragraphLabel());
            }
        });

        box.addView(settingHeader("翻页", null), headerParams(false));
        final LinearLayout animRow = new LinearLayout(host);
        animRow.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(animRow);
        buildAnimRow(animRow);
        box.addView(settingHeader("主题", null), headerParams(false));
        final LinearLayout themeRow = new LinearLayout(host);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(themeRow);
        buildThemeRow(themeRow);

        lineSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                host.settings.lineSpacing = 1.2f + p * 0.1f;
                lineValue.setText(String.format(Locale.getDefault(), "%.1f", host.settings.lineSpacing));
                scheduleSettingsApply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { flushSettingsApply(); }
        });
        marginSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                host.settings.marginDp = 8 + p;
                marginValue.setText(marginValue.getContext().getString(R.string.margin_value,
                        host.settings.marginDp));
                scheduleSettingsApply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { flushSettingsApply(); }
        });

        host.trackDialog(new GlassDialog.Builder(host)
                .bottomSheet(true)
                .colors(host.settings.bgColor(), host.primaryColor(), host.secondaryColor(), Design.accent)
                .content(boundedSettingsScroll(box))
                .show());
    }

    private String paragraphLabel() { return host.settings.paragraphSpacing ? "开" : "关"; }

    private void scheduleSettingsApply() {
        settingsChangeHandler.removeCallbacks(settingsApplyRunnable);
        settingsChangeHandler.postDelayed(settingsApplyRunnable, SETTINGS_APPLY_DELAY_MS);
    }

    private void flushSettingsApply() {
        settingsChangeHandler.removeCallbacks(settingsApplyRunnable);
        applySettingsChanged();
    }

    private void buildAnimRow(final LinearLayout animRow) {
        animRow.removeAllViews();
        final String[] names = {"滑动", "仿真"};
        int fg = host.primaryColor();
        for (int i = 0; i < names.length; i++) {
            final int ai = i;
            TextView sw = new TextView(host);
            sw.setText(names[i]);
            sw.setTextSize(13); sw.setGravity(Gravity.CENTER);
            sw.setTextColor(fg);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.argb(0x1A, Color.red(fg), Color.green(fg), Color.blue(fg)));
            g.setCornerRadius(host.dp(10));
            if (i == host.settings.pageAnim) g.setStroke(host.dp(2), Design.accent);
            sw.setBackground(g);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    host.settings.pageAnim = ai; applySettingsChanged(); buildAnimRow(animRow);
                }
            });
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, host.dp(44), 1f);
            lp2.setMargins(host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS));
            animRow.addView(sw, lp2);
        }
    }

    private void buildThemeRow(final LinearLayout themeRow) {
        themeRow.removeAllViews();
        for (int i = 0; i < ReaderSettings.THEME_COLORS.length; i++) {
            final int ti = i;
            TextView sw = new TextView(host);
            sw.setText(ReaderSettings.THEME_NAMES[i]);
            sw.setTextSize(11); sw.setGravity(Gravity.CENTER);
            sw.setTextColor(ReaderSettings.THEME_COLORS[i][1]);
            GradientDrawable g = new GradientDrawable();
            g.setColor(ReaderSettings.THEME_COLORS[i][0]);
            g.setCornerRadius(host.dp(10));
            if (i == host.settings.theme) g.setStroke(host.dp(2), Design.accent);
            sw.setBackground(g);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    selectPaperTheme(ti);
                    buildThemeRow(themeRow);
                }
            });
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, host.dp(44), 1f);
            lp2.setMargins(host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS), host.dp(Design.SPACE_XS));
            themeRow.addView(sw, lp2);
        }
    }

    void applySettingsChanged() {
        host.settings.save(host);
        host.readerView.applySettings(host.settings);

        if (host.chapterTv != null) host.chapterTv.setTextColor(host.secondaryColor());
        if (host.progressChapterTv != null) host.progressChapterTv.setTextColor(host.secondaryColor());
        if (host.progressPercentTv != null) host.progressPercentTv.setTextColor(host.secondaryColor());
        if (host.ttsTitleTv != null) host.ttsTitleTv.setTextColor(host.secondaryColor());
        try {
            host.topBar.setup(host.blurTarget, host.settings.isDark(), true);
            host.bottomBar.setup(host.blurTarget, host.settings.isDark(), true);
            if (host.ttsBar != null) host.ttsBar.setup(host.blurTarget, host.settings.isDark(), true);
        } catch (Exception ignored) {}
        host.updateProgressUi();
        host.refreshGlContent();
    }
}
