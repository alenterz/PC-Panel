package com.pcpanel.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/**
 * Cihaz adına göre hoparlör, kulaklık, TV/monitör veya genel ses vektör ikonu çizen View.
 * Resim dosyası kullanmaz, API 17 (Android 4.2.2) ile tam uyumludur.
 */
public class AudioIconView extends View {

    public static final int TYPE_GENERAL = 0;
    public static final int TYPE_SPEAKER = 1;
    public static final int TYPE_HEADPHONE = 2;
    public static final int TYPE_TV = 3;

    private Paint strokePaint;
    private Paint fillPaint;
    private RectF rect;
    private Path path;

    private int iconType = TYPE_GENERAL;
    private int iconColor = Color.parseColor("#2DD4BF");

    public AudioIconView(Context context) {
        super(context);
        init(context);
    }

    public AudioIconView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AudioIconView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;

        strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(2.0f * density);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setColor(iconColor);

        fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(iconColor);

        rect = new RectF();
        path = new Path();
    }

    /**
     * Cihaz adına göre ikon tipini otomatik belirler.
     */
    public void setDeviceName(String name) {
        int newType = resolveType(name);
        if (this.iconType != newType) {
            this.iconType = newType;
            invalidate();
        }
    }

    public void setIconColor(int color) {
        if (this.iconColor != color) {
            this.iconColor = color;
            strokePaint.setColor(color);
            fillPaint.setColor(color);
            invalidate();
        }
    }

    private int resolveType(String name) {
        if (name == null) {
            return TYPE_GENERAL;
        }
        String lower = name.toLowerCase(new Locale("tr", "TR"));
        String lowerEn = name.toLowerCase(Locale.US);
        if (containsAny(lower, lowerEn, "headphone", "kulaklık", "kulaklik", "headset", "bluetooth")) {
            return TYPE_HEADPHONE;
        }
        if (containsAny(lower, lowerEn, "hdmi", "tv", "display", "monitor", "monitör", "ultragear")) {
            return TYPE_TV;
        }
        if (containsAny(lower, lowerEn, "speaker", "hoparlör", "hoparlor", "realtek")) {
            return TYPE_SPEAKER;
        }
        return TYPE_GENERAL;
    }

    private boolean containsAny(String a, String b, String... keys) {
        for (String k : keys) {
            if (a.contains(k) || b.contains(k)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float s = Math.min(w, h);
        if (s <= 0) {
            return;
        }
        float ox = (w - s) / 2f;
        float oy = (h - s) / 2f;

        if (iconType == TYPE_SPEAKER) {
            drawSpeaker(canvas, ox, oy, s);
        } else if (iconType == TYPE_HEADPHONE) {
            drawHeadphone(canvas, ox, oy, s);
        } else if (iconType == TYPE_TV) {
            drawTv(canvas, ox, oy, s);
        } else {
            drawGeneralAudio(canvas, ox, oy, s);
        }
    }

    private void drawSpeaker(Canvas c, float ox, float oy, float s) {
        // Hoparlör kabini
        rect.set(ox + s * 0.24f, oy + s * 0.14f, ox + s * 0.76f, oy + s * 0.86f);
        c.drawRoundRect(rect, s * 0.08f, s * 0.08f, strokePaint);
        // Üst tiz ve alt bas sürücü
        c.drawCircle(ox + s * 0.50f, oy + s * 0.34f, s * 0.07f, fillPaint);
        c.drawCircle(ox + s * 0.50f, oy + s * 0.62f, s * 0.14f, strokePaint);
        c.drawCircle(ox + s * 0.50f, oy + s * 0.62f, s * 0.04f, fillPaint);
    }

    private void drawHeadphone(Canvas c, float ox, float oy, float s) {
        // Taç yayı
        rect.set(ox + s * 0.18f, oy + s * 0.18f, ox + s * 0.82f, oy + s * 0.80f);
        c.drawArc(rect, 180f, 180f, false, strokePaint);
        // Sol ve sağ kulaklık yastıkları
        rect.set(ox + s * 0.14f, oy + s * 0.48f, ox + s * 0.30f, oy + s * 0.78f);
        c.drawRoundRect(rect, s * 0.07f, s * 0.07f, strokePaint);
        rect.set(ox + s * 0.70f, oy + s * 0.48f, ox + s * 0.86f, oy + s * 0.78f);
        c.drawRoundRect(rect, s * 0.07f, s * 0.07f, strokePaint);
    }

    private void drawTv(Canvas c, float ox, float oy, float s) {
        // Ekran çerçevesi
        rect.set(ox + s * 0.10f, oy + s * 0.18f, ox + s * 0.90f, oy + s * 0.68f);
        c.drawRoundRect(rect, s * 0.06f, s * 0.06f, strokePaint);
        // Ayak ve taban
        c.drawLine(ox + s * 0.50f, oy + s * 0.68f, ox + s * 0.50f, oy + s * 0.82f, strokePaint);
        c.drawLine(ox + s * 0.30f, oy + s * 0.82f, ox + s * 0.70f, oy + s * 0.82f, strokePaint);
    }

    private void drawGeneralAudio(Canvas c, float ox, float oy, float s) {
        // Ses konisi
        path.reset();
        path.moveTo(ox + s * 0.16f, oy + s * 0.38f);
        path.lineTo(ox + s * 0.32f, oy + s * 0.38f);
        path.lineTo(ox + s * 0.54f, oy + s * 0.20f);
        path.lineTo(ox + s * 0.54f, oy + s * 0.80f);
        path.lineTo(ox + s * 0.32f, oy + s * 0.62f);
        path.lineTo(ox + s * 0.16f, oy + s * 0.62f);
        path.close();
        c.drawPath(path, strokePaint);

        // Ses dalgaları
        rect.set(ox + s * 0.48f, oy + s * 0.34f, ox + s * 0.72f, oy + s * 0.66f);
        c.drawArc(rect, -50f, 100f, false, strokePaint);
        rect.set(ox + s * 0.52f, oy + s * 0.22f, ox + s * 0.86f, oy + s * 0.78f);
        c.drawArc(rect, -50f, 100f, false, strokePaint);
    }
}
