package com.pcpanel.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * "Geçiliyor..." durumunda dönen basit Canvas yay göstergesi (800 ms/tur).
 * onDraw içinde nesne oluşturmaz, API 17 uyumludur.
 */
public class SpinnerArcView extends View {

    private Paint trackPaint;
    private Paint arcPaint;
    private RectF arcRect;
    private float angle = 0f;
    private ValueAnimator animator;

    public SpinnerArcView(Context context) {
        super(context);
        init(context);
    }

    public SpinnerArcView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SpinnerArcView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float d = context.getResources().getDisplayMetrics().density;

        trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(2.4f * d);
        trackPaint.setColor(Color.parseColor("#1E2733"));

        arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(2.4f * d);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(Color.parseColor("#2DD4BF"));

        arcRect = new RectF();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startSpin();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopSpin();
    }

    private void startSpin() {
        if (animator != null && animator.isRunning()) {
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 360f);
        animator.setDuration(800);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                angle = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    private void stopSpin() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float pad = trackPaint.getStrokeWidth();
        arcRect.set(pad, pad, w - pad, h - pad);
        canvas.drawOval(arcRect, trackPaint);
        canvas.drawArc(arcRect, angle - 90f, 100f, false, arcPaint);
    }
}
