package com.taotao.reading.reader;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;

import fi.harism.curl.CurlView;

/**
 * 宿主侧 CurlView 子类：harism 四个核心类（fi.harism.curl）保持上游原样
 * 零改动，阅读器需要的手势适配全部收在本类（替换原版在构造时自装的
 * OnTouchListener，事件转发给原版 {@link CurlView#onTouch} 实现）。
 *
 * <p>要解决的冲突：原版 CurlView 没有「点击分区」概念——单页模式下
 * 屏幕左半/右半按下即开始卷页，点按也只是小幅卷起后回弹，不存在
 * 中央呼出菜单区，与阅读器既有的三分区点击语义（左=上一页、
 * 中=菜单、右=下一页，见 ReaderView.handleTap）不兼容。本网关的方案：</p>
 * <ul>
 *   <li>按下时先扣住事件不转发；横向位移过阈值（与 ReaderView 同口径：
 *       {@link CurlGesture#isHorizontalDrag}，10dp）判定为拖动后，
 *       补发一记原始坐标的合成 DOWN，再全程转发——拖动卷页与原版
 *       直接接收事件的行为完全一致。</li>
 *   <li>未过阈值即抬起判定为点按：按落点三分区——中区回调宿主呼出
 *       菜单（不转发，原版不卷页）；左/右区且存在相邻页时，合成一串
 *       「边缘 DOWN → 越过中线 MOVE → UP」的快速划页事件喂给原版，
 *       由原版自己的完成动画翻页（原版无点击翻页 API，这是零改动
 *       前提下唯一能复用其动画的办法）；已在首页/末页时不转发，
 *       改回调 zone 0/2 交宿主切章，与 ReaderView「翻不动交上层」
 *       的语义一致。</li>
 *   <li>所有事件一律消费（返回 true），保证手势目标锁定在本层，
 *       不会穿透到下层 ReaderView 触发 Canvas 路径。</li>
 *   <li>v1.5.3 速度提交：网关以 VelocityTracker 采样真实事件（DOWN
 *       被扣住未转发也喂入；合成事件不喂，防污染速度）。转发态抬手
 *       的提交判定为「距离（v1.5.2 的 1/4 屏宽）或速度」：快速轻划
 *       位移短但速度达 {@link CurlGesture#FLING_COMMIT_PX_PER_SEC}
 *       且与位移同向时同样改写 UP 完成翻页；未进入转发态就抬手的
 *       极快划动（横移没攒够拖动判定）若速度达标且横向主导，按方向
 *       走与点按侧区相同的合成划页，不再被静默吞掉。</li>
 * </ul>
 */
public class GlCurlView extends CurlView {

    /** 宿主回调：点击分区与页数查询（页数以阅读器分页为准）。 */
    public interface Host {
        /** zone 与 ReaderView.Listener.onTapZone 同义：0 左（上一页/上一章）、1 中（菜单）、2 右（下一页/下一章）。 */
        void onTapZone(int zone);
        int pageCount();
    }

    private Host host;
    private float downX, downY;
    private long downTime;
    private boolean forwarding = false;
    private VelocityTracker velocityTracker;

    public GlCurlView(Context ctx) {
        super(ctx);
        // 原版构造里 setOnTouchListener(this) 自装监听；这里换成网关，
        // 网关内部仍调用原版 onTouch 实现，核心类文件不做任何改动。
        setOnTouchListener(new OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                return onTouchGateway(v, e);
            }
        });
    }

    public void setHost(Host h) { host = h; }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    private boolean onTouchGateway(View v, MotionEvent e) {
        int action = e.getActionMasked();
        // 速度采样只喂真实事件：DOWN 时新建 tracker（DOWN 本身被网关
        // 扣住未转发，也要喂入）；UP/CANCEL 处理完回收。转发给上游的
        // 合成事件不经过这里，不会污染速度。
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
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (forwarding) return super.onTouch(v, e);
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (CurlGesture.isHorizontalDrag(dx, dy, dp(10))) {
                    // 补发原始按下点，之后原版按真实拖动处理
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
                float vx = currentVelocityX();
                boolean handled = handleUp(v, e, vx);
                recycleVelocityTracker();
                return handled;
            }
            case MotionEvent.ACTION_CANCEL: {
                boolean handled = true;
                if (forwarding) {
                    forwarding = false;
                    handled = super.onTouch(v, e);
                }
                recycleVelocityTracker();
                return handled;
            }
            default:
                // 多指等其余事件：已进入转发态才交给原版，否则吞掉
                return forwarding ? super.onTouch(v, e) : true;
        }
    }

    /** 当前横向速度（px/s）；无 tracker 时为 0。 */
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
            // 提交判定「距离 OR 速度」（CurlGesture.commitRewriteX）：
            // 拖满 1/4 屏宽（v1.5.2），或快速轻划速度达标且同向
            // （v1.5.3），即改写 UP 的 x 到中线另一侧让上游按自己的
            // 中线判定完成翻页（CurlView.onTouch 对每个事件先
            // mPointerPos.set(x, y)，故只改 UP 的 x 即可改变判定）；
            // 都不满足则原样转发，保持原版回弹/越线判定。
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
        if (CurlGesture.isTap(dx, dy, dp(10))) {
            handleTap(e.getX(), e.getY());
        } else if (CurlGesture.isFlingTurn(dx, dy, vx, dp(24))) {
            // 极快划动没攒够拖动判定就抬手：按方向合成划页翻页，
            // 守卫与点按侧区同口径（见 sideTurn）。
            sideTurn(dx < 0, e.getY());
        }
        return true;
    }

    /** 点按三分区：与 ReaderView.handleTap 同口径（按 View 宽度三等分）。 */
    private void handleTap(float x, float y) {
        if (host == null) return;
        float w = getWidth();
        if (w <= 0) return;
        if (x < w / 3f) {
            sideTurn(false, y);
        } else if (x > w * 2f / 3f) {
            sideTurn(true, y);
        } else {
            host.onTapZone(1);
        }
    }

    /**
     * 侧向翻页（点按侧区与未转发态快划共用）：有相邻页则合成划页事件
     * 让原版动画翻页；已在首页/末页则回调 zone 0/2 交宿主切章。
     */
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

    /**
     * 合成一串快速划页事件让原版自己动画翻页：
     * 下一页 = 从右缘按下、划过中线、在左侧抬起（原版在 UP 时按指针
     * 位置判定 SET_CURL_TO_LEFT 完成翻页）；上一页镜像。
     */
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
