package com.taotao.wanxiang.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.wanxiang.ui.CoverLoader;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;

import java.util.concurrent.ConcurrentHashMap;

public final class MusicUi {

    private static final ConcurrentHashMap<String, Bitmap> LOCAL_COVERS =
            new ConcurrentHashMap<>();
    private static final java.util.Set<String> LOCAL_IN_FLIGHT =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private MusicUi() {}

    public static class CoverView extends View {
        private Bitmap bitmap;
        private String key = "";
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public CoverView(Context ctx) {
            super(ctx);
        }

        public void setTrack(MusicTrack track) {
            String newKey = track == null ? "" : track.sourceKey;
            if (newKey.equals(key)) return;
            key = newKey;
            bitmap = null;
            invalidate();
            if (track == null) return;
            if (track.isOnline()) {
                if (track.coverUrl != null && !track.coverUrl.isEmpty()) {
                    final String expect = key;
                    CoverLoader.loadHttpsGuarded(track.coverUrl, (url, bmp) -> {
                        if (expect.equals(key)) {
                            bitmap = bmp;
                            invalidate();
                        }
                    });
                }
            } else {
                Bitmap hit = LOCAL_COVERS.get(key);
                if (hit != null) {
                    bitmap = hit;
                    invalidate();
                    return;
                }
                if (!LOCAL_IN_FLIGHT.add(key)) return;
                final String expect = key;
                final String uri = track.uri;
                App.io().execute(() -> {
                    Bitmap bmp = null;
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(getContext(), Uri.parse(uri));
                        byte[] art = retriever.getEmbeddedPicture();
                        if (art != null) {
                            bmp = decodeBounded(art, 512);
                        }
                    } catch (Exception ignored) {
                    } finally {
                        try {
                            retriever.release();
                        } catch (Exception ignored) {
                        }
                        LOCAL_IN_FLIGHT.remove(expect);
                    }
                    if (bmp != null) {
                        if (LOCAL_COVERS.size() > 64) LOCAL_COVERS.clear();
                        LOCAL_COVERS.put(expect, bmp);
                        final Bitmap result = bmp;
                        App.onMain(() -> {
                            if (expect.equals(key)) {
                                bitmap = result;
                                invalidate();
                            }
                        });
                    }
                });
            }
        }

        public Bitmap bitmap() {
            return bitmap;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float radius = Dimen.dp(getContext(), Design.RADIUS_COVER);
            Path clip = new Path();
            clip.addRoundRect(new RectF(0, 0, w, h), radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Design.coverFallback);
            canvas.drawRect(0, 0, w, h, paint);
            if (bitmap != null) {
                float scale = Math.max(w / bitmap.getWidth(), h / bitmap.getHeight());
                float dw = bitmap.getWidth() * scale;
                float dh = bitmap.getHeight() * scale;
                canvas.drawBitmap(bitmap, null,
                        new RectF((w - dw) / 2, (h - dh) / 2,
                                (w + dw) / 2, (h + dh) / 2), paint);
            } else {
                android.graphics.drawable.Drawable icon = Icons.of(getContext(),
                        Icons.TAB_MUSIC, Design.textTertiary, 24);
                int size = Dimen.dp(getContext(), 24);
                int left = (int) ((w - size) / 2);
                int top = (int) ((h - size) / 2);
                icon.setBounds(left, top, left + size, top + size);
                icon.draw(canvas);
            }
            canvas.restore();
        }
    }

    public static Bitmap decodeBounded(byte[] data, int maxSize) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= maxSize
                || bounds.outHeight / (sample * 2) >= maxSize) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    public static LinearLayout trackRow(Context ctx, MusicTrack track, boolean current,
                                        boolean playing, View.OnClickListener moreListener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Dimen.dp(ctx, Design.SPACE_PAGE), Dimen.dp(ctx, 8),
                Dimen.dp(ctx, Design.SPACE_SM), Dimen.dp(ctx, 8));
        row.setBackground(Widgets.pressBg(ctx, android.graphics.Color.TRANSPARENT, 0));
        row.setContentDescription(track.displayTitle() + " " + track.displayArtist());

        CoverView cover = new CoverView(ctx);
        int coverSize = Dimen.dp(ctx, 48);
        row.addView(cover, new LinearLayout.LayoutParams(coverSize, coverSize));
        cover.setTrack(track);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        row.addView(texts, textLp);

        TextView title = Widgets.text(ctx, track.displayTitle(), Design.TEXT_BODY,
                current ? Design.accent : Design.textPrimary, current);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);
        String sub = track.displayArtist();
        if (track.album != null && !track.album.trim().isEmpty()) {
            sub = sub + " · " + track.album.trim();
        }
        if (!track.available) sub = sub + " · 不可用";
        TextView artist = Widgets.text(ctx, sub, Design.TEXT_SUB,
                Design.textSecondary, false);
        artist.setSingleLine(true);
        artist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(artist);

        if (current) {
            ImageView state = new ImageView(ctx);
            state.setImageDrawable(Icons.of(ctx,
                    playing ? Icons.PAUSE : Icons.PLAY, Design.accent, 20));
            int size = Dimen.dp(ctx, 36);
            row.addView(state, new LinearLayout.LayoutParams(size, size));
        }
        if (track.durationMs > 0) {
            TextView duration = Widgets.text(ctx, MusicLogic.formatTime(track.durationMs),
                    Design.TEXT_META, Design.textTertiary, false);
            LinearLayout.LayoutParams durLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            durLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
            row.addView(duration, durLp);
        }
        if (moreListener != null) {
            ImageView more = iconButton(ctx, Icons.MORE, "更多", 40);
            more.setOnClickListener(moreListener);
            row.addView(more);
        }
        return row;
    }

    public static ImageView iconButton(Context ctx, int icon, String description, int sizeDp) {
        ImageView view = new ImageView(ctx);
        view.setImageDrawable(Icons.of(ctx, icon, Design.textPrimary, 22));
        view.setContentDescription(description);
        view.setClickable(true);
        view.setFocusable(true);
        int size = Dimen.dp(ctx, Math.max(48, sizeDp));
        view.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        int pad = Dimen.dp(ctx, (Math.max(48, sizeDp) - 22) / 2);
        view.setPadding(pad, pad, pad, pad);
        view.setBackground(Widgets.pressBg(ctx, android.graphics.Color.TRANSPARENT,
                Design.RADIUS_BUTTON));
        return view;
    }

    public static int averageColor(Bitmap bitmap, int fallback) {
        if (bitmap == null) return fallback;
        try {
            Bitmap small = Bitmap.createScaledBitmap(bitmap, 16, 16, true);
            long r = 0;
            long g = 0;
            long b = 0;
            int count = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int pixel = small.getPixel(x, y);
                    r += android.graphics.Color.red(pixel);
                    g += android.graphics.Color.green(pixel);
                    b += android.graphics.Color.blue(pixel);
                    count++;
                }
            }
            if (count == 0) return fallback;
            float[] hsv = new float[3];
            android.graphics.Color.RGBToHSV((int) (r / count), (int) (g / count),
                    (int) (b / count), hsv);
            hsv[1] = Math.min(hsv[1], 0.45f);
            hsv[2] = Design.dark ? Math.min(hsv[2], 0.35f)
                    : Math.max(hsv[2], 0.75f);
            return android.graphics.Color.HSVToColor(hsv);
        } catch (Exception e) {
            return fallback;
        }
    }
}
