package com.taotao.wanxiang.music;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.wanxiang.glass.GlassHelper;
import com.taotao.wanxiang.glass.GlassPanelView;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.Dimen;

public class MiniPlayerBar extends GlassPanelView implements MusicPlayer.Listener {

    public static final int HEIGHT_DP = 56;

    private final MusicUi.CoverView cover;
    private final TextView title;
    private final TextView artist;
    private final ImageView playButton;
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String lastSignature;
    private boolean keyboardOpen;
    private float originX;
    private float originY;
    private boolean swipe;

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        float dx = event.getX() - originX;
        float dy = event.getY() - originY;
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                originX = event.getX();
                originY = event.getY();
                swipe = false;
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                if (!swipe && Math.abs(dx) > Dimen.dp(getContext(), 16)
                        && Math.abs(dx) > 1.6f * Math.abs(dy)) {
                    swipe = true;
                    android.view.MotionEvent cancel = android.view.MotionEvent.obtain(event);
                    cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                if (swipe) {
                    if (com.taotao.wanxiang.ui.GlassMotion.enabled()) {
                        float limit = Dimen.dp(getContext(), 20);
                        setTranslationX(Math.max(-limit, Math.min(limit, dx * 0.22f)));
                    }
                    return true;
                }
                break;
            case android.view.MotionEvent.ACTION_CANCEL:
            case android.view.MotionEvent.ACTION_UP:
                if (swipe) {
                    swipe = false;
                    animate().translationX(0f).setDuration(160).start();
                    if (event.getActionMasked() == android.view.MotionEvent.ACTION_UP
                            && Math.abs(dx) > Dimen.dp(getContext(), 56)
                            && Math.abs(dx) > 1.4f * Math.abs(dy)) {
                        if (dx < 0) MusicPlayer.next(getContext());
                        else MusicPlayer.previous(getContext());
                    }
                    return true;
                }
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    public MiniPlayerBar(Context ctx) {
        super(ctx);
        setDarkMode(Design.dark);
        setCornerRadiusPx(Dimen.dp(ctx, 24));
        int surface = Design.surface;
        int tintAlpha = Design.dark
                ? GlassHelper.DIALOG_DARK_BACKING_ALPHA
                : GlassHelper.DIALOG_MIN_BACKING_ALPHA;
        setTint(Color.argb(tintAlpha, Color.red(surface), Color.green(surface),
                        Color.blue(surface)),
                Design.dark ? 0x2EFFFFFF : 0x12000000, 1f);
        setFallbackBacking(Color.argb(Design.dark ? 0xE8 : 0xF0,
                Color.red(surface), Color.green(surface), Color.blue(surface)));
        setVisibility(GONE);
        setContentDescription("正在播放");

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(ctx, 8), Dimen.dp(ctx, 6),
                Dimen.dp(ctx, 4), Dimen.dp(ctx, 6));
        addView(row, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        cover = new MusicUi.CoverView(ctx);
        int coverSize = Dimen.dp(ctx, 44);
        row.addView(cover, new LinearLayout.LayoutParams(coverSize, coverSize));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        row.addView(texts, textLp);
        title = Widgets.text(ctx, "", Design.TEXT_BODY, Design.textPrimary, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);
        artist = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textSecondary, false);
        artist.setSingleLine(true);
        artist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(artist);

        playButton = MusicUi.iconButton(ctx, Icons.PLAY, "播放", 48);
        playButton.setOnClickListener(v -> MusicPlayer.toggle(getContext()));
        row.addView(playButton);
        ImageView nextButton = MusicUi.iconButton(ctx, Icons.NEXT, "下一首", 48);
        nextButton.setOnClickListener(v -> MusicPlayer.next(getContext()));
        row.addView(nextButton);

        setOnClickListener(v -> getContext().startActivity(
                new Intent(getContext(), MusicPlayerActivity.class)));
        setClickable(true);
        setFocusable(true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        MusicPlayer.addListener(this);
        onStateChanged();
    }

    @Override
    protected void onDetachedFromWindow() {
        MusicPlayer.removeListener(this);
        super.onDetachedFromWindow();
    }

    public void setKeyboardOpen(boolean open) {
        keyboardOpen = open;
        setVisibility(!open && MusicPlayer.state().hasQueue() ? VISIBLE : GONE);
    }

    @Override
    public void onStateChanged() {
        MusicPlayer.State state = MusicPlayer.state();
        String signature = MusicLogic.miniPlayerSignature(
                state.current == null ? ""
                        : state.current.sourceKey + "|"
                        + state.current.displayTitle() + "|"
                        + state.current.playbackArtist(),
                state.playing, state.hasQueue());
        if (signature.equals(lastSignature)) {
            if (state.playing && getVisibility() == VISIBLE) invalidate();
            return;
        }
        lastSignature = signature;
        if (!state.hasQueue()) {
            setVisibility(GONE);
            return;
        }
        setVisibility(keyboardOpen ? GONE : VISIBLE);
        cover.setTrack(state.current);
        title.setText(state.current.displayTitle());
        artist.setText(state.current.playbackArtist());
        playButton.setImageDrawable(Icons.of(getContext(),
                state.playing ? Icons.PAUSE : Icons.PLAY, Design.textPrimary, 22));
        playButton.setContentDescription(state.playing ? "暂停" : "播放");
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        MusicPlayer.State state = MusicPlayer.state();
        if (state.durationMs <= 0 || getWidth() <= 0) return;
        float fraction = Math.max(0f, Math.min(1f,
                state.positionMs / (float) state.durationMs));
        progressPaint.setColor(Design.accent);
        progressPaint.setStrokeWidth(Dimen.dp(getContext(), 2));
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        float y = getHeight() - Dimen.dp(getContext(), 2);
        canvas.drawLine(Dimen.dp(getContext(), 24), y,
                Dimen.dp(getContext(), 24)
                        + (getWidth() - Dimen.dp(getContext(), 48)) * fraction,
                y, progressPaint);
    }
}
