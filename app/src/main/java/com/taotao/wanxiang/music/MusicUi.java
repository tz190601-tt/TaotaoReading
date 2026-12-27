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
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.wanxiang.ui.CoverLoader;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;


public final class MusicUi {

    private static final android.util.LruCache<String, Bitmap> LOCAL_COVERS =
            new android.util.LruCache<String, Bitmap>(16 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0
                            : Math.max(1, value.getByteCount() / 1024);
                }
            };
    private static final java.util.Map<String,
            java.util.List<java.lang.ref.WeakReference<CoverView>>> LOCAL_IN_FLIGHT =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> LOCAL_NO_COVER =
            java.util.Collections.synchronizedSet(
                    java.util.Collections.newSetFromMap(
                            new java.util.LinkedHashMap<String, Boolean>() {
                                @Override
                                protected boolean removeEldestEntry(
                                        java.util.Map.Entry<String, Boolean>
                                                eldest) {
                                    return size() > 512;
                                }
                            }));

    private MusicUi() {}

    public static class CoverView extends View {
        private Bitmap bitmap;
        private String key = "";
        private final Path clip = new Path();
        private final RectF coverBounds = new RectF();
        private android.graphics.drawable.Drawable placeholder;
        private int placeholderColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private java.util.function.Consumer<Bitmap> bitmapListener;
        private boolean squareCorners;

        public void setBitmapListener(java.util.function.Consumer<Bitmap> listener) {
            bitmapListener = listener;
            if (listener != null && bitmap != null) listener.accept(bitmap);
        }

        private void setBitmap(Bitmap bmp) {
            bitmap = bmp;
            if (isShown()) invalidate();
            if (bitmapListener != null) bitmapListener.accept(bmp);
        }

        public CoverView(Context ctx) {
            super(ctx);
        }

        public void setSquareCorners(boolean square) {
            squareCorners = square;
            invalidate();
        }

        public void setTrack(MusicTrack track) {
            String newKey = track == null ? "" : track.sourceKey;
            if (newKey == null || newKey.isEmpty()) {
                newKey = track == null ? ""
                        : (track.uri == null ? "" : track.uri) + "|"
                        + (track.coverUrl == null ? "" : track.coverUrl);
            }
            if (newKey.equals(key)) return;
            key = newKey;
            bitmap = null;
            invalidate();
            if (track == null) return;
            if (track.isOnline()) {
                if (track.coverUrl != null && !track.coverUrl.isEmpty()) {
                    final String expect = key;
                    Bitmap hit = CoverLoader.peek(track.coverUrl);
                    if (hit != null) {
                        setBitmap(hit);
                        return;
                    }
                    CoverLoader.loadHttpsGuarded(track.coverUrl, (url, bmp) -> {
                        if (expect.equals(key)) setBitmap(bmp);
                    });
                }
            } else {
                Bitmap hit = LOCAL_COVERS.get(key);
                if (hit != null) {
                    setBitmap(hit);
                    return;
                }
                if (LOCAL_NO_COVER.contains(key)) return;
                java.util.List<java.lang.ref.WeakReference<CoverView>> waiting =
                        new java.util.ArrayList<>();
                waiting.add(new java.lang.ref.WeakReference<>(this));
                java.util.List<java.lang.ref.WeakReference<CoverView>> existing =
                        LOCAL_IN_FLIGHT.putIfAbsent(key, waiting);
                if (existing != null) {
                    synchronized (existing) {
                        if (LOCAL_IN_FLIGHT.get(key) == existing) {
                            existing.add(new java.lang.ref.WeakReference<>(this));
                            return;
                        }
                    }
                    Bitmap lateHit = LOCAL_COVERS.get(key);
                    if (lateHit != null) setBitmap(lateHit);
                    return;
                }
                final String expect = key;
                final String uri = track.uri;
                App.io().execute(() -> {
                    Bitmap bmp = null;
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(getContext(), Uri.parse(uri));
                        byte[] art = retriever.getEmbeddedPicture();
                        if (art != null && art.length <= 16 * 1024 * 1024) {
                            bmp = decodeBounded(art, 512);
                        }
                    } catch (Exception ignored) {
                    } finally {
                        try {
                            retriever.release();
                        } catch (Exception ignored) {
                        }
                    }
                    java.util.List<java.lang.ref.WeakReference<CoverView>> callbacks;
                    synchronized (waiting) {
                        callbacks = LOCAL_IN_FLIGHT.remove(expect);
                    }
                    if (bmp == null) LOCAL_NO_COVER.add(expect);
                    if (bmp != null) {
                        LOCAL_COVERS.put(expect, bmp);
                        final Bitmap result = bmp;
                        java.util.List<java.lang.ref.WeakReference<CoverView>> copy =
                                callbacks == null ? new java.util.ArrayList<>()
                                        : new java.util.ArrayList<>(callbacks);
                        App.onMain(() -> {
                            for (java.lang.ref.WeakReference<CoverView> ref : copy) {
                                CoverView view = ref.get();
                                if (view != null && expect.equals(view.key)) {
                                    view.setBitmap(result);
                                }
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
            float radius = squareCorners ? 0f
                    : Dimen.dp(getContext(), Design.RADIUS_COVER);
            clip.rewind();
            clip.addRoundRect(0, 0, w, h, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Design.coverFallback);
            canvas.drawRect(0, 0, w, h, paint);
            if (bitmap != null) {
                float scale = Math.max(w / bitmap.getWidth(), h / bitmap.getHeight());
                float dw = bitmap.getWidth() * scale;
                float dh = bitmap.getHeight() * scale;
                coverBounds.set((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
                canvas.drawBitmap(bitmap, null, coverBounds, paint);
            } else {
                if (placeholder == null || placeholderColor != Design.textTertiary) {
                    placeholderColor = Design.textTertiary;
                    placeholder = Icons.of(getContext(), Icons.TAB_MUSIC, placeholderColor, 24);
                }
                int size = Dimen.dp(getContext(), 24);
                int left = (int) ((w - size) / 2);
                int top = (int) ((h - size) / 2);
                placeholder.setBounds(left, top, left + size, top + size);
                placeholder.draw(canvas);
            }
            canvas.restore();
        }
    }

    public static class MosaicCoverView extends FrameLayout {
        private String key;

        public MosaicCoverView(Context ctx) {
            super(ctx);
        }

        public void setTracks(java.util.List<MusicTrack> tracks) {
            java.util.List<MusicTrack> picks = MusicLogic.mosaicPicks(tracks);
            StringBuilder sb = new StringBuilder();
            for (MusicTrack track : picks) {
                sb.append(track.sourceKey).append('|')
                        .append(track.coverUrl).append(';');
            }
            String newKey = sb.toString();
            if (newKey.equals(key)) return;
            key = newKey;
            removeAllViews();
            setClipToOutline(true);
            setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(android.view.View view,
                                       android.graphics.Outline outline) {
                    int radius = Dimen.dp(getContext(), Design.RADIUS_COVER);
                    outline.setRoundRect(0, 0, view.getWidth(),
                            view.getHeight(), radius);
                }
            });
            if (picks.isEmpty()) {
                CoverView cover = new CoverView(getContext());
                addView(cover, new LayoutParams(
                        LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                return;
            }
            for (int i = 0; i < picks.size(); i++) {
                CoverView cover = new CoverView(getContext());
                cover.setSquareCorners(picks.size() > 1);
                cover.setTrack(picks.get(i));
                LayoutParams lp = new LayoutParams(0, 0);
                if (picks.size() == 1) {
                    lp.width = LayoutParams.MATCH_PARENT;
                    lp.height = LayoutParams.MATCH_PARENT;
                }
                addView(cover, lp);
            }
            requestLayout();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = MeasureSpec.getSize(heightMeasureSpec);
            if (width <= 0) width = height;
            if (height <= 0) height = width;
            setMeasuredDimension(width, height);
            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                int[] rect = cellRect(count, i, width, height);
                getChildAt(i).measure(
                        MeasureSpec.makeMeasureSpec(rect[2] - rect[0],
                                MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(rect[3] - rect[1],
                                MeasureSpec.EXACTLY));
            }
        }

        @Override
        protected void onLayout(boolean changed, int left, int top,
                                int right, int bottom) {
            int width = right - left;
            int height = bottom - top;
            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                int[] rect = cellRect(count, i, width, height);
                getChildAt(i).layout(rect[0], rect[1], rect[2], rect[3]);
            }
        }

        private static int[] cellRect(int count, int index, int w, int h) {
            int halfW = w / 2;
            int halfH = h / 2;
            if (count <= 1) return new int[]{0, 0, w, h};
            if (count == 2) {
                return index == 0
                        ? new int[]{0, 0, halfW, h}
                        : new int[]{halfW, 0, w, h};
            }
            if (count == 3) {
                if (index == 0) return new int[]{0, 0, halfW, h};
                return index == 1
                        ? new int[]{halfW, 0, w, halfH}
                        : new int[]{halfW, halfH, w, h};
            }
            int col = index % 2;
            int row = index / 2;
            return new int[]{col == 0 ? 0 : halfW, row == 0 ? 0 : halfH,
                    col == 0 ? halfW : w, row == 0 ? halfH : h};
        }
    }

    public static Bitmap decodeBounded(byte[] data, int maxSize) {
        if (data == null || data.length == 0
                || data.length > 16 * 1024 * 1024) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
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
        row.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 9),
                Dimen.dp(ctx, Design.SPACE_SM), Dimen.dp(ctx, 9));
        row.setBackground(Widgets.pressBg(ctx, android.graphics.Color.TRANSPARENT, 0));
        row.setContentDescription(track.displayTitle() + " " + track.displayArtist());

        CoverView cover = new CoverView(ctx);
        int coverSize = Dimen.dp(ctx, 52);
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
        LinearLayout.LayoutParams artistLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        artistLp.topMargin = Dimen.dp(ctx, 3);
        texts.addView(artist, artistLp);

        if (current) {
            ImageView state = new ImageView(ctx);
            state.setImageDrawable(Icons.of(ctx,
                    playing ? Icons.PAUSE : Icons.PLAY, Design.accent, 20));
            int size = Dimen.dp(ctx, 36);
            row.addView(state, new LinearLayout.LayoutParams(size, size));
        }
        if (track.isOnline() || track.durationMs > 0) {
            String status = track.isOnline() ? track.availability() : MusicLogic.formatTime(track.durationMs);
            TextView duration = Widgets.text(ctx, status, Design.TEXT_META,
                    MusicV3.isPreview(track.playKind) ? Design.accent : Design.textSecondary, false);
            if (track.isOnline()) {
                duration.setBackground(Widgets.chipBg(ctx, MusicV3.isPreview(track.playKind)));
                duration.setPadding(Dimen.dp(ctx, 8), Dimen.dp(ctx, 4),
                        Dimen.dp(ctx, 8), Dimen.dp(ctx, 4));
            }
            LinearLayout.LayoutParams durLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            durLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
            durLp.rightMargin = Dimen.dp(ctx, 6);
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
        view.setImageDrawable(Icons.of(ctx, icon, Design.textPrimary, sizeDp > 48 ? 28 : 22));
        view.setContentDescription(description);
        view.setClickable(true);
        view.setFocusable(true);
        int size = Dimen.dp(ctx, Math.max(48, sizeDp));
        view.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setBackground(controlBackground(false));
        return view;
    }

    static android.graphics.drawable.RippleDrawable controlBackground(boolean primary) {
        android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circle.setColor(primary ? Design.accent : android.graphics.Color.WHITE);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(Design.dark ? 0x33FFFFFF : 0x20102040),
                primary ? circle : null, primary ? null : circle);
    }

    public static void findOnSpotify(Context ctx, MusicTrack track) {
        String query = (track.displayTitle() + " " + track.artist).trim();
        android.net.Uri uri = android.net.Uri.parse("https://open.spotify.com/search/")
                .buildUpon().appendPath(query).build();
        try {
            ctx.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, uri));
        } catch (android.content.ActivityNotFoundException e) {
            Widgets.toast(ctx, "未找到可打开 Spotify 的应用");
        }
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
