package com.pcpanel.app;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

/**
 * API 17 uyumlu, iki veya daha fazla tam ekran sayfayı yatay kaydırma ile
 * pürüzsüz şekilde değiştiren sayfa kapsayıcısı.
 */
public class HorizontalPagerView extends HorizontalScrollView {

    public interface OnPageChangeListener {
        void onPageChanged(int page);
    }

    private int currentPage = 0;
    private int pageWidth = 0;
    private float downX = 0f;
    private VelocityTracker velocityTracker;
    private OnPageChangeListener pageChangeListener;

    public HorizontalPagerView(Context context) {
        super(context);
        init();
    }

    public HorizontalPagerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public HorizontalPagerView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    public void setOnPageChangeListener(OnPageChangeListener listener) {
        this.pageChangeListener = listener;
    }

    public int getCurrentPage() {
        return currentPage;
    }

    public void setPage(final int page, final boolean smooth) {
        int count = getPageCount();
        if (count <= 0) {
            return;
        }
        final int clamped = Math.max(0, Math.min(count - 1, page));
        currentPage = clamped;
        if (pageChangeListener != null) {
            pageChangeListener.onPageChanged(clamped);
        }
        post(new Runnable() {
            @Override
            public void run() {
                int w = getWidth();
                if (w <= 0) {
                    return;
                }
                int targetX = clamped * w;
                if (smooth) {
                    smoothScrollTo(targetX, 0);
                } else {
                    scrollTo(targetX, 0);
                }
            }
        });
    }

    private int getPageCount() {
        if (getChildCount() == 0) {
            return 0;
        }
        View first = getChildAt(0);
        if (first instanceof ViewGroup) {
            return ((ViewGroup) first).getChildCount();
        }
        return 0;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0 && w != pageWidth) {
            pageWidth = w;
            resizePages(w, h);
        }
    }

    private void resizePages(final int w, final int h) {
        if (getChildCount() == 0) {
            return;
        }
        View container = getChildAt(0);
        if (!(container instanceof LinearLayout)) {
            return;
        }
        LinearLayout ll = (LinearLayout) container;
        for (int i = 0; i < ll.getChildCount(); i++) {
            View page = ll.getChildAt(i);
            ViewGroup.LayoutParams lp = page.getLayoutParams();
            if (lp == null) {
                lp = new LinearLayout.LayoutParams(w, h);
            } else {
                lp.width = w;
                lp.height = h;
            }
            page.setLayoutParams(lp);
        }
        post(new Runnable() {
            @Override
            public void run() {
                scrollTo(currentPage * w, 0);
            }
        });
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain();
        }
        velocityTracker.addMovement(ev);

        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            velocityTracker.computeCurrentVelocity(1000);
            float vx = velocityTracker.getXVelocity();
            velocityTracker.recycle();
            velocityTracker = null;

            int w = getWidth();
            int count = getPageCount();
            if (w > 0 && count > 0) {
                float dx = ev.getX() - downX;
                int target = currentPage;
                if (Math.abs(vx) > 450f) {
                    target = vx < 0 ? currentPage + 1 : currentPage - 1;
                } else if (Math.abs(dx) > w * 0.22f) {
                    target = dx < 0 ? currentPage + 1 : currentPage - 1;
                } else {
                    target = (getScrollX() + (w / 2)) / w;
                }
                setPage(target, true);
                return true;
            }
        }
        return super.onTouchEvent(ev);
    }
}
