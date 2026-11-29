package com.pcpanel.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Hi-Fi tarzı yatay ses seviyesi çubuğu.
 * - 14dp yuvarlak iz, 28dp tutamaç, min 56dp dokunma alanı
 * - %85 üzerinde turkuaz -> amber 2 duraklı gradyan
 * - Sessiz modda gri çubuk ve içi boş tutamaç halkası
 * - onDraw içinde nesne oluşturmaz, sürüklemede invalidate(Rect) kullanır.
 */
public class VolumeBarView extends View {

    public interface OnVolumeChangeListener {
        void onVolumeDragging(int volume, boolean isDragging);
        void onVolumeCommitted(int volume);
    }

    private static final int COLOR_TRACK = Color.parseColor("#1E2733");
    private static final int COLOR_TURQUOISE = Color.parseColor("#2DD4BF");
    private static final int COLOR_AMBER = Color.parseColor("#FBBF24");
    private static final int COLOR_MUTED = Color.parseColor("#4B5563");
    private static final int COLOR_OFFLINE = Color.parseColor("#2A3340");
    private static final int COLOR_THUMB_FILL = Color.parseColor("#E6EDF3");
    private static final int COLOR_CARD_BG = Color.parseColor("#121821");
    private static final int COLOR_TICK = Color.parseColor("#2D3846");

    private Paint trackPaint;
    private Paint fillPaint;
    private Paint thumbFillPaint;
    private Paint thumbStrokePaint;
    private Paint tickPaint;

    private RectF trackRect;
    private RectF fillRect;
    private Rect dirtyRect;
    private LinearGradient highVolGradient;

    private float density;
    private float trackHeightPx;
    private float thumbRadiusPx;
    private float tickWidthPx;
    private float tickHeightPx;

    private float displayVolume = 64f;
    private int targetVolume = 64;
    private float thumbScale = 1.0f;
    private boolean muted = false;
    private boolean dataAvailable = true;
    private boolean isDragging = false;

    private ValueAnimator slideAnimator;
    private ValueAnimator thumbAnimator;
    private OnVolumeChangeListener listener;

    public VolumeBarView(Context context) {
        super(context);
        init(context);
    }

    public VolumeBarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public VolumeBarView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        trackHeightPx = 14f * density;
        thumbRadiusPx = 14f * density; // 28dp çap
        tickWidthPx = 2f * density;
        tickHeightPx = 5f * density;

        trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(COLOR_TRACK);

        fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(COLOR_TURQUOISE);

        thumbFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        thumbFillPaint.setStyle(Paint.Style.FILL);
        thumbFillPaint.setColor(COLOR_THUMB_FILL);

        thumbStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        thumbStrokePaint.setStyle(Paint.Style.STROKE);
        thumbStrokePaint.setStrokeWidth(2.5f * density);
        thumbStrokePaint.setColor(COLOR_TURQUOISE);

        tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        tickPaint.setStyle(Paint.Style.FILL);
        tickPaint.setColor(COLOR_TICK);

        trackRect = new RectF();
        fillRect = new RectF();
        dirtyRect = new Rect();
    }

    public void setOnVolumeChangeListener(OnVolumeChangeListener listener) {
        this.listener = listener;
    }

    /**
     * PC'den gelen ses değerini 250 ms yumuşak geçişle uygular (sürükleme sırasında çalışmaz).
     */
    public void setVolumeFromPc(final int volume) {
        final int clamped = Math.max(0, Math.min(100, volume));
        if (isDragging) {
            return;
        }
        if (clamped == targetVolume && Math.round(displayVolume) == clamped) {
            return;
        }
        targetVolume = clamped;
        if (slideAnimator != null && slideAnimator.isRunning()) {
            slideAnimator.cancel();
        }
        slideAnimator = ValueAnimator.ofFloat(displayVolume, clamped);
        slideAnimator.setDuration(250);
        slideAnimator.setInterpolator(new DecelerateInterpolator());
        slideAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                displayVolume = (Float) animation.getAnimatedValue();
                invalidateBarRegion();
            }
        });
        slideAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (!isDragging) {
                    displayVolume = clamped;
                    invalidate();
                }
            }
        });
        slideAnimator.start();
    }

    public void setMuted(boolean muted) {
        if (this.muted != muted) {
            this.muted = muted;
            invalidateBarRegion();
        }
    }

    public void setDataAvailable(boolean available) {
        if (this.dataAvailable != available) {
            this.dataAvailable = available;
            setEnabled(available);
            invalidate();
        }
    }

    public int getCurrentVolume() {
        return Math.round(displayVolume);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float padX = thumbRadiusPx * 1.2f + 4f * density;
        float barLeft = padX;
        float barRight = Math.max(barLeft + 10f, w - padX);
        // 2 duraklı gradyan yalnızca boyut değiştiğinde oluşturulur
        highVolGradient = new LinearGradient(
                barLeft + (barRight - barLeft) * 0.75f, 0f,
                barRight, 0f,
                COLOR_TURQUOISE, COLOR_AMBER, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        float padX = thumbRadiusPx * 1.2f + 4f * density;
        float barLeft = padX;
        float barRight = Math.max(barLeft + 10f, w - padX);
        float centerY = h * 0.44f;
        float halfTrack = trackHeightPx / 2f;
        float corner = halfTrack;

        // 1. Arka soluk iz
        trackRect.set(barLeft, centerY - halfTrack, barRight, centerY + halfTrack);
        canvas.drawRoundRect(trackRect, corner, corner, trackPaint);

        // 2. Dolu kısım
        float ratio = Math.max(0f, Math.min(1f, displayVolume / 100f));
        float thumbX = barLeft + (barRight - barLeft) * ratio;

        if (!dataAvailable) {
            fillPaint.setShader(null);
            fillPaint.setColor(COLOR_OFFLINE);
        } else if (muted) {
            fillPaint.setShader(null);
            fillPaint.setColor(COLOR_MUTED);
        } else if (displayVolume > 85f && highVolGradient != null) {
            fillPaint.setShader(highVolGradient);
        } else {
            fillPaint.setShader(null);
            fillPaint.setColor(COLOR_TURQUOISE);
        }

        if (ratio > 0.01f) {
            float rightEdge = Math.max(barLeft + trackHeightPx, thumbX);
            fillRect.set(barLeft, centerY - halfTrack, Math.min(barRight, rightEdge), centerY + halfTrack);
            canvas.drawRoundRect(fillRect, corner, corner, fillPaint);
        }

        // 3. Alt çentikler (0, 25, 50, 75, 100)
        float tickTop = centerY + halfTrack + 8f * density;
        float tickBottom = tickTop + tickHeightPx;
        for (int i = 0; i <= 4; i++) {
            float tx = barLeft + (barRight - barLeft) * (i * 0.25f);
            canvas.drawRect(tx - tickWidthPx / 2f, tickTop, tx + tickWidthPx / 2f, tickBottom, tickPaint);
        }

        // 4. Tutamaç (Thumb)
        float r = thumbRadiusPx * thumbScale;
        if (!dataAvailable) {
            thumbFillPaint.setColor(COLOR_OFFLINE);
            thumbStrokePaint.setColor(COLOR_MUTED);
            canvas.drawCircle(thumbX, centerY, r, thumbFillPaint);
            canvas.drawCircle(thumbX, centerY, r, thumbStrokePaint);
        } else if (muted) {
            // Sessiz modda içi boş (sadece halka)
            thumbFillPaint.setColor(COLOR_CARD_BG);
            thumbStrokePaint.setColor(COLOR_MUTED);
            canvas.drawCircle(thumbX, centerY, r, thumbFillPaint);
            canvas.drawCircle(thumbX, centerY, r, thumbStrokePaint);
        } else {
            thumbFillPaint.setColor(COLOR_THUMB_FILL);
            thumbStrokePaint.setColor(displayVolume > 85f ? COLOR_AMBER : COLOR_TURQUOISE);
            canvas.drawCircle(thumbX, centerY, r, thumbFillPaint);
            canvas.drawCircle(thumbX, centerY, r, thumbStrokePaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!dataAvailable) {
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            isDragging = true;
            if (slideAnimator != null && slideAnimator.isRunning()) {
                slideAnimator.cancel();
            }
            animateThumbScale(1.15f);
            updateVolumeFromTouch(event.getX(), true);
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            updateVolumeFromTouch(event.getX(), true);
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            isDragging = false;
            animateThumbScale(1.0f);
            updateVolumeFromTouch(event.getX(), false);
            if (listener != null) {
                listener.onVolumeCommitted(Math.round(displayVolume));
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void updateVolumeFromTouch(float x, boolean dragging) {
        float padX = thumbRadiusPx * 1.2f + 4f * density;
        float barLeft = padX;
        float barRight = Math.max(barLeft + 10f, getWidth() - padX);
        float ratio = Math.max(0f, Math.min(1f, (x - barLeft) / (barRight - barLeft)));
        displayVolume = ratio * 100f;
        targetVolume = Math.round(displayVolume);
        invalidateBarRegion();
        if (listener != null) {
            listener.onVolumeDragging(targetVolume, dragging);
        }
    }

    private void animateThumbScale(float target) {
        if (thumbAnimator != null && thumbAnimator.isRunning()) {
            thumbAnimator.cancel();
        }
        thumbAnimator = ValueAnimator.ofFloat(thumbScale, target);
        thumbAnimator.setDuration(120);
        thumbAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                thumbScale = (Float) animation.getAnimatedValue();
                invalidateBarRegion();
            }
        });
        thumbAnimator.start();
    }

    private void invalidateBarRegion() {
        dirtyRect.set(0, 0, getWidth(), getHeight());
        invalidate(dirtyRect);
    }
}
