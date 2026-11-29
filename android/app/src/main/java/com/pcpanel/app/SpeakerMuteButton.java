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
 * 56dp yuvarlak hoparlör / sessiz düğmesi.
 * Ses seviyesine göre 0 (üstü çarpılı), 1, 2 veya 3 dalga çizer.
 * onDraw içinde nesne oluşturmaz, API 17 uyumludur.
 */
public class SpeakerMuteButton extends View {

    private static final int COLOR_BG_NORMAL = Color.parseColor("#1A222D");
    private static final int COLOR_BG_PRESSED = Color.parseColor("#232D3A");
    private static final int COLOR_BORDER = Color.parseColor("#1E2733");
    private static final int COLOR_ACTIVE = Color.parseColor("#2DD4BF");
    private static final int COLOR_MUTED = Color.parseColor("#4B5563");

    private Paint bgPaint;
    private Paint borderPaint;
    private Paint iconPaint;
    private Path speakerPath;
    private RectF arcRect;

    private float density;
    private boolean pressedState = false;
    private boolean muted = false;
    private int volume = 64;
    private boolean dataAvailable = true;

    public SpeakerMuteButton(Context context) {
        super(context);
        init(context);
    }

    public SpeakerMuteButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SpeakerMuteButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);

        bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(COLOR_BG_NORMAL);

        borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.5f * density);
        borderPaint.setColor(COLOR_BORDER);

        iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        iconPaint.setStyle(Paint.Style.STROKE);
        iconPaint.setStrokeWidth(2.2f * density);
        iconPaint.setStrokeCap(Paint.Cap.ROUND);
        iconPaint.setStrokeJoin(Paint.Join.ROUND);
        iconPaint.setColor(COLOR_ACTIVE);

        speakerPath = new Path();
        arcRect = new RectF();
    }

    public void setState(int volume, boolean muted, boolean dataAvailable) {
        int clamped = Math.max(0, Math.min(100, volume));
        if (this.volume != clamped || this.muted != muted || this.dataAvailable != dataAvailable) {
            this.volume = clamped;
            this.muted = muted;
            this.dataAvailable = dataAvailable;
            setEnabled(dataAvailable);
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float s = Math.min(w, h) * 0.48f;
        float ox = (w - s) / 2f;
        float oy = (h - s) / 2f;

        speakerPath.reset();
        speakerPath.moveTo(ox + s * 0.08f, oy + s * 0.36f);
        speakerPath.lineTo(ox + s * 0.28f, oy + s * 0.36f);
        speakerPath.lineTo(ox + s * 0.52f, oy + s * 0.16f);
        speakerPath.lineTo(ox + s * 0.52f, oy + s * 0.84f);
        speakerPath.lineTo(ox + s * 0.28f, oy + s * 0.64f);
        speakerPath.lineTo(ox + s * 0.08f, oy + s * 0.64f);
        speakerPath.close();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f - 2f * density;

        bgPaint.setColor(pressedState && dataAvailable ? COLOR_BG_PRESSED : COLOR_BG_NORMAL);
        canvas.drawCircle(cx, cy, r, bgPaint);
        canvas.drawCircle(cx, cy, r, borderPaint);

        iconPaint.setColor((!dataAvailable || muted) ? COLOR_MUTED : COLOR_ACTIVE);
        canvas.drawPath(speakerPath, iconPaint);

        float s = Math.min(w, h) * 0.48f;
        float ox = (w - s) / 2f;
        float oy = (h - s) / 2f;

        if (muted || volume == 0) {
            // 0 dalga + çarpı çizgisi
            canvas.drawLine(ox + s * 0.66f, oy + s * 0.36f, ox + s * 0.92f, oy + s * 0.64f, iconPaint);
            canvas.drawLine(ox + s * 0.92f, oy + s * 0.36f, ox + s * 0.66f, oy + s * 0.64f, iconPaint);
        } else {
            int waves = volume <= 33 ? 1 : (volume <= 66 ? 2 : 3);
            if (waves >= 1) {
                arcRect.set(ox + s * 0.46f, oy + s * 0.34f, ox + s * 0.70f, oy + s * 0.66f);
                canvas.drawArc(arcRect, -50f, 100f, false, iconPaint);
            }
            if (waves >= 2) {
                arcRect.set(ox + s * 0.50f, oy + s * 0.22f, ox + s * 0.84f, oy + s * 0.78f);
                canvas.drawArc(arcRect, -50f, 100f, false, iconPaint);
            }
            if (waves >= 3) {
                arcRect.set(ox + s * 0.54f, oy + s * 0.10f, ox + s * 0.98f, oy + s * 0.90f);
                canvas.drawArc(arcRect, -50f, 100f, false, iconPaint);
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
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pressedState = false;
            invalidate();
        }
        return super.onTouchEvent(event);
    }
}
