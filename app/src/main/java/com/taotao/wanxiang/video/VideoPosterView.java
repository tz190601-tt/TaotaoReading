package com.taotao.wanxiang.video;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.taotao.wanxiang.ui.CoverLoader;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.Dimen;

public class VideoPosterView extends FrameLayout {

    private final ImageView image;
    private final TextView fallback;
    private String currentUrl = "";

    public VideoPosterView(Context context) {
        super(context);
        setBackground(Widgets.roundedBg(Design.coverFallback, Design.RADIUS_COVER, context));
        setClipToOutline(true);
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        Dimen.dp(context, Design.RADIUS_COVER));
            }
        });
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(image, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        fallback = Widgets.text(context, "", 20, Design.textTertiary, true);
        fallback.setGravity(Gravity.CENTER);
        addView(fallback, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        if (widthMode != MeasureSpec.UNSPECIFIED && heightMode != MeasureSpec.EXACTLY) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            int height = width * 3 / 2;
            super.onMeasure(widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            return;
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private java.util.function.Consumer<Bitmap> listener;

    public void setBitmapListener(java.util.function.Consumer<Bitmap> listener) {
        this.listener = listener;
    }

    public void setPoster(String url, String title) {
        currentUrl = url == null ? "" : url;
        image.setImageBitmap(null);
        String initial = title == null || title.trim().isEmpty()
                ? "影" : title.trim().substring(0, 1);
        fallback.setText(initial);
        fallback.setVisibility(VISIBLE);
        if (currentUrl.isEmpty()) {
            return;
        }
        Bitmap hit = CoverLoader.peek(currentUrl);
        if (hit != null) {
            image.setImageBitmap(hit);
            if (listener != null && hit != null) listener.accept(hit);
            fallback.setVisibility(GONE);
            return;
        }
        final String requestUrl = currentUrl;
        CoverLoader.loadHttpsGuarded(requestUrl, new CoverLoader.Callback() {
            @Override
            public void onLoaded(String loadedUrl, Bitmap bitmap) {
                if (!requestUrl.equals(currentUrl)) {
                    return;
                }
                image.setImageBitmap(bitmap);
                if (listener != null && bitmap != null) listener.accept(bitmap);
                fallback.setVisibility(GONE);
            }
        });
    }
}
