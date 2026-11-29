package com.pcpanel.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Önceki (48dp), Oynat/Duraklat (64dp turkuaz dolu) ve Sonraki (48dp) medya düğmeleri.
 * Vektör çizim (2.5dp yuvarlak uç), basılınca %92 ölçek animasyonu (80 ms),
 * oynat/duraklat geçişinde 150 ms ölçek geçişi uygular.
 */
public class MediaControlButton extends View {

    public static final int TYPE_PREV = 0;
    public static final int TYPE_PLAY_PAUSE = 1;
    public static final int TYPE_NEXT = 2;

    private static final int COLOR_SIDE_BG = Color.parseColor("#1A222D");
    private static final int COLOR_SIDE_PRESSED = Color.parseColor("#232D3A");
    private static final int COLOR_BORDER = Color.parseColor("#1E2733");
    private static final int COLOR_TURQUOISE = Color.parseColor("#2DD4BF");
    private static final int COLOR_MUTED = Color.parseColor("#4B5563");
    private static final int COLOR_ICON_LIGHT = Color.parseColor("#E6EDF3");
    private static final int COLOR_ICON_DARK = Color.parseColor("#080C12");

    private Paint bgPaint;
    private Paint borderPaint;
    private Paint iconStrokePaint;
    private Paint iconFillPaint;
    private Path iconPath;
    private RectF barRect;

    private float density;
    private int buttonType = TYPE_PLAY_PAUSE;
    private boolean playing = false;
    private boolean muted = false;
    private boolean dataAvailable = true;
    private boolean pressedState = false;

    public MediaControlButton(Context context) {
        super(context);
        init(context);
    }

    public MediaControlButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public MediaControlButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);

        Object tag = getTag();
        if ("prev".equals(tag)) {
            buttonType = TYPE_PREV;
        } else if ("next".equals(tag)) {
            buttonType = TYPE_NEXT;
        } else {
            buttonType = TYPE_PLAY_PAUSE;
        }

        bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setStyle(Paint.Style.FILL);

        borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.5f * density);
        borderPaint.setColor(COLOR_BORDER);

        iconStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        iconStrokePaint.setStyle(Paint.Style.STROKE);
        iconStrokePaint.setStrokeWidth(2.5f * density);
        iconStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        iconStrokePaint.setStrokeJoin(Paint.Join.ROUND);

        iconFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        iconFillPaint.setStyle(Paint.Style.FILL);

        iconPath = new Path();
        barRect = new RectF();
    }

    public void setPlaying(boolean isPlaying, boolean animate) {
        if (this.playing == isPlaying) {
            return;
        }
        this.playing = isPlaying;
        if (animate && buttonType == TYPE_PLAY_PAUSE) {
            // Oynat/duraklat geçişinde 150 ms ölçek geçişi
            setScaleX(0.75f);
            setScaleY(0.75f);
            invalidate();
            animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start();
        } else {
            invalidate();
        }
    }

    public boolean isPlaying() {
        return playing;
    }

    public void setMutedAndAvailable(boolean muted, boolean dataAvailable) {
        if (this.muted != muted || this.dataAvailable != dataAvailable) {
            this.muted = muted;
            this.dataAvailable = dataAvailable;
            setEnabled(dataAvailable);
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float radius = Math.min(w, h) / 2f - 2f * density;

        if (buttonType == TYPE_PLAY_PAUSE) {
            bgPaint.setColor(!dataAvailable ? COLOR_SIDE_BG : (muted ? COLOR_MUTED : COLOR_TURQUOISE));
            canvas.drawCircle(cx, cy, radius, bgPaint);

            int iconColor = dataAvailable ? COLOR_ICON_DARK : COLOR_MUTED;
            iconStrokePaint.setColor(iconColor);
            iconFillPaint.setColor(iconColor);

            float s = Math.min(w, h) * 0.40f;
            float ox = cx - s / 2f;
            float oy = cy - s / 2f;

            if (playing) {
                // Duraklat (iki dikey çubuk)
                barRect.set(ox + s * 0.16f, oy + s * 0.12f, ox + s * 0.38f, oy + s * 0.88f);
                canvas.drawRoundRect(barRect, 2f * density, 2f * density, iconFillPaint);
                barRect.set(ox + s * 0.62f, oy + s * 0.12f, ox + s * 0.84f, oy + s * 0.88f);
                canvas.drawRoundRect(barRect, 2f * density, 2f * density, iconFillPaint);
            } else {
                // Oynat üçgeni
                iconPath.reset();
                iconPath.moveTo(ox + s * 0.24f, oy + s * 0.12f);
                iconPath.lineTo(ox + s * 0.86f, oy + s * 0.50f);
                iconPath.lineTo(ox + s * 0.24f, oy + s * 0.88f);
                iconPath.close();
                canvas.drawPath(iconPath, iconFillPaint);
                canvas.drawPath(iconPath, iconStrokePaint);
            }
        } else {
            bgPaint.setColor(pressedState && dataAvailable ? COLOR_SIDE_PRESSED : COLOR_SIDE_BG);
            canvas.drawCircle(cx, cy, radius, bgPaint);
            canvas.drawCircle(cx, cy, radius, borderPaint);

            int iconColor = dataAvailable ? COLOR_ICON_LIGHT : COLOR_MUTED;
            iconStrokePaint.setColor(iconColor);
            iconFillPaint.setColor(iconColor);

            float s = Math.min(w, h) * 0.44f;
            float ox = cx - s / 2f;
            float oy = cy - s / 2f;

            if (buttonType == TYPE_PREV) {
                canvas.drawLine(ox + s * 0.18f, oy + s * 0.18f, ox + s * 0.18f, oy + s * 0.82f, iconStrokePaint);
                iconPath.reset();
                iconPath.moveTo(ox + s * 0.82f, oy + s * 0.18f);
                iconPath.lineTo(ox + s * 0.34f, oy + s * 0.50f);
                iconPath.lineTo(ox + s * 0.82f, oy + s * 0.82f);
                iconPath.close();
                canvas.drawPath(iconPath, iconFillPaint);
                canvas.drawPath(iconPath, iconStrokePaint);
            } else {
                iconPath.reset();
                iconPath.moveTo(ox + s * 0.18f, oy + s * 0.18f);
                iconPath.lineTo(ox + s * 0.66f, oy + s * 0.50f);
                iconPath.lineTo(ox + s * 0.18f, oy + s * 0.82f);
                iconPath.close();
                canvas.drawPath(iconPath, iconFillPaint);
                canvas.drawPath(iconPath, iconStrokePaint);
                canvas.drawLine(ox + s * 0.82f, oy + s * 0.18f, ox + s * 0.82f, oy + s * 0.82f, iconStrokePaint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!dataAvailable) {
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressedState = true;
            invalidate();
            animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).start();
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pressedState = false;
            invalidate();
            animate().scaleX(1.0f).scaleY(1.0f).setDuration(80).start();
        }
        return super.onTouchEvent(event);
    }
}
