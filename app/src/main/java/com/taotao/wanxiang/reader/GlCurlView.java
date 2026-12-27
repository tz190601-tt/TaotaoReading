package com.taotao.wanxiang.reader;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;

import fi.harism.curl.CurlView;

public class GlCurlView extends CurlView {

    public interface Host {

        void onTapZone(int zone);
        int pageCount();

        void onInteraction();
        default void onLongPress() {
        }
    }

    private Host host;
    private float downX, downY;
    private long downTime;
    private boolean forwarding = false;
    private boolean longPressed = false;
    private VelocityTracker velocityTracker;
    private final android.os.Handler longPressHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable longPressTask = new Runnable() {
        @Override public void run() {
            if (!forwarding) {
                longPressed = true;
                performHapticFeedback(
                        android.view.HapticFeedbackConstants.LONG_PRESS);
                if (host != null) host.onLongPress();
            }
        }
    };

    public GlCurlView(Context ctx) {
        super(ctx);

        setContentDescription(ctx.getString(com.taotao.wanxiang.R.string.reader_menu));
        setOnClickListener(v -> {
            if (host != null) host.onTapZone(1);
        });
    }

    public void setHost(Host h) { host = h; }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override
    public boolean onTouch(View v, MotionEvent e) {
        if (host != null) host.onInteraction();
        int action = e.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            recycleVelocityTracker();
            velocityTracker = VelocityTracker.obtain();
        }
        if (velocityTracker != null) velocityTracker.addMovement(e);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                downTime = e.getEventTime();
                forwarding = false;
                longPressed = false;
                longPressHandler.removeCallbacks(longPressTask);
                longPressHandler.postDelayed(longPressTask,
                        ReaderView.LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (forwarding) return super.onTouch(v, e);
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (ReaderView.isLongPressMove(dx, dy, dp(10))) {
                    longPressHandler.removeCallbacks(longPressTask);
                }
                if (CurlGesture.isHorizontalDrag(dx, dy, dp(10))) {

                    MotionEvent synth = MotionEvent.obtain(downTime, e.getEventTime(),
                            MotionEvent.ACTION_DOWN, downX, downY, 0);
                    super.onTouch(v, synth);
                    synth.recycle();
                    forwarding = true;
                    return super.onTouch(v, e);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                longPressHandler.removeCallbacks(longPressTask);
                if (longPressed) {
                    longPressed = false;
                    recycleVelocityTracker();
                    return true;
                }
                    if (!forwarding && CurlGesture.isTap(e.getX() - downX, e.getY() - downY, dp(10))) {
                    recycleVelocityTracker();
                    float w = getWidth();
                    if (w <= 0) return true;
                    if (e.getX() < w / 3f) sideTurn(false, e.getY());
                    else if (e.getX() > w * 2f / 3f) sideTurn(true, e.getY());
                    else v.performClick();
                    return true;
                }
                float vx = currentVelocityX();
                boolean handled = handleUp(v, e, vx);
                recycleVelocityTracker();
                return handled;
            }
            case MotionEvent.ACTION_CANCEL: {
                longPressHandler.removeCallbacks(longPressTask);
                longPressed = false;
                boolean handled = true;
                if (forwarding) {
                    forwarding = false;
                    handled = super.onTouch(v, e);
                }
                recycleVelocityTracker();
                return handled;
            }
            default:

                return forwarding ? super.onTouch(v, e) : true;
        }
    }

    private float currentVelocityX() {
        if (velocityTracker == null) return 0f;
        velocityTracker.computeCurrentVelocity(1000);
        return velocityTracker.getXVelocity();
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    private boolean handleUp(View v, MotionEvent e, float vx) {
        float dx = e.getX() - downX;
        float dy = e.getY() - downY;
        if (forwarding) {
            forwarding = false;

            float rx = CurlGesture.commitRewriteX(dx, vx, getWidth(),
                    CurlGesture.FLING_COMMIT_PX_PER_SEC, dp(24));
            if (!Float.isNaN(rx)) {
                MotionEvent copy = MotionEvent.obtain(e);
                copy.setLocation(rx, e.getY());
                boolean handled = super.onTouch(v, copy);
                copy.recycle();
                return handled;
            }
            return super.onTouch(v, e);
        }
        if (CurlGesture.isFlingTurn(dx, dy, vx, dp(24))) {

            sideTurn(dx < 0, e.getY());
        }
        return true;
    }

    private void sideTurn(boolean next, float y) {
        if (host == null) return;
        int count = host.pageCount();
        if (next) {
            if (count > 0 && getCurrentIndex() < count - 1) simulateTapTurn(true, y);
            else host.onTapZone(2);
        } else {
            if (count > 0 && getCurrentIndex() > 0) simulateTapTurn(false, y);
            else host.onTapZone(0);
        }
    }

    private void simulateTapTurn(boolean next, float y) {
        float w = getWidth();
        if (w <= 0) return;
        long t = android.os.SystemClock.uptimeMillis();
        float startX = next ? w * 0.98f : w * 0.02f;
        float endX = next ? w * 0.30f : w * 0.70f;
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, startX, y, 0);
        super.onTouch(this, down);
        down.recycle();
        MotionEvent move = MotionEvent.obtain(t, t + 16, MotionEvent.ACTION_MOVE, endX, y, 0);
        super.onTouch(this, move);
        move.recycle();
        MotionEvent up = MotionEvent.obtain(t, t + 32, MotionEvent.ACTION_UP, endX, y, 0);
        super.onTouch(this, up);
        up.recycle();
    }
}
