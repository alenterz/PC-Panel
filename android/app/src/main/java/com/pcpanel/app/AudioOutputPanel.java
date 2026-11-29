package com.pcpanel.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Sağdan kayarak açılan 360dp genişliğinde düz koyu ses çıkış cihazı seçim paneli.
 * 250 ms decelerate animasyonu sırasında geçici LAYER_TYPE_HARDWARE kullanır.
 * Veri okuma / cmd.json yazma mantığı korunmuştur. API 17 uyumludur.
 */
public class AudioOutputPanel extends FrameLayout {

    public static class AudioDevice {
        public final String id;
        public final String name;

        public AudioDevice(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static final int ANIM_DURATION_MS = 250;
    private static final long SWITCH_TIMEOUT_MS = 5000L;
    private static final String CMD_RELATIVE_PATH = "pcpanel/cmd.json";
    private static final String CMD_TMP_RELATIVE_PATH = "pcpanel/cmd.json.tmp";

    private static final int COLOR_DRAWER_BG = Color.parseColor("#0F141B");
    private static final int COLOR_ROW_DEFAULT = Color.parseColor("#121821");
    private static final int COLOR_ROW_ACTIVE = Color.parseColor("#16202B");
    private static final int COLOR_BORDER = Color.parseColor("#1E2733");
    private static final int COLOR_ACCENT = Color.parseColor("#2DD4BF");
    private static final int COLOR_TEXT = Color.parseColor("#E6EDF3");
    private static final int COLOR_SUB = Color.parseColor("#7D8A99");
    private static final int COLOR_ERROR = Color.parseColor("#F87171");

    private LinearLayout drawerContainer;
    private LinearLayout listContainer;
    private Handler handler;
    private float density;

    private List<AudioDevice> devices = new ArrayList<AudioDevice>();
    private String activeDeviceId = "";
    private String pendingDeviceId = null;
    private String errorDeviceId = null;

    private final Runnable timeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (pendingDeviceId != null) {
                errorDeviceId = pendingDeviceId;
                pendingDeviceId = null;
                rebuildList();
            }
        }
    };

    public AudioOutputPanel(Context context) {
        super(context);
        init(context);
    }

    public AudioOutputPanel(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AudioOutputPanel(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        handler = new Handler(Looper.getMainLooper());
        setBackgroundColor(Color.TRANSPARENT);

        LinearLayout backdropRow = new LinearLayout(context);
        backdropRow.setOrientation(LinearLayout.HORIZONTAL);
        addView(backdropRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Sol dış alan: dokununca paneli kapatır
        View outsideArea = new View(context);
        outsideArea.setBackgroundColor(Color.parseColor("#44000000"));
        outsideArea.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAnimated();
            }
        });
        backdropRow.addView(outsideArea, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        // Sağ 360dp düz koyu panel (#0F141B)
        drawerContainer = new LinearLayout(context);
        drawerContainer.setOrientation(LinearLayout.HORIZONTAL);
        drawerContainer.setBackgroundColor(COLOR_DRAWER_BG);
        drawerContainer.setClickable(true);
        backdropRow.addView(drawerContainer, new LinearLayout.LayoutParams(
                (int) (360 * density), LinearLayout.LayoutParams.MATCH_PARENT));

        // Sol ince ayırıcı çizgi (#1E2733)
        View divider = new View(context);
        divider.setBackgroundColor(COLOR_BORDER);
        drawerContainer.addView(divider, new LinearLayout.LayoutParams(
                (int) Math.max(1f, density), LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout inner = new LinearLayout(context);
        inner.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * density);
        inner.setPadding(pad, pad, pad, pad);
        drawerContainer.addView(inner, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        // Üst başlık
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, (int) (14 * density));

        TextView title = new TextView(context);
        title.setText("Ç I K I Ş   C İ H A Z I");
        title.setTextColor(COLOR_SUB);
        title.setTextSize(13f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClose = new TextView(context);
        btnClose.setText("Kapat");
        btnClose.setTextColor(COLOR_SUB);
        btnClose.setTextSize(14f);
        btnClose.setPadding((int) (10 * density), (int) (6 * density), 0, (int) (6 * density));
        btnClose.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAnimated();
            }
        });
        header.addView(btnClose);
        inner.addView(header);

        View topDivider = new View(context);
        topDivider.setBackgroundColor(COLOR_BORDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) Math.max(1f, density));
        divLp.bottomMargin = (int) (14 * density);
        inner.addView(topDivider, divLp);

        // Kaydırılabilir cihaz listesi
        ScrollView scrollView = new ScrollView(context);
        listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(listContainer, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        inner.addView(scrollView, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public void showAnimated() {
        if (getVisibility() == View.VISIBLE) {
            return;
        }
        errorDeviceId = null;
        rebuildList();
        setVisibility(View.VISIBLE);
        post(new Runnable() {
            @Override
            public void run() {
                float w = drawerContainer.getWidth() > 0 ? drawerContainer.getWidth() : (360f * density);
                drawerContainer.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                TranslateAnimation anim = new TranslateAnimation(w, 0f, 0f, 0f);
                anim.setDuration(ANIM_DURATION_MS);
                anim.setInterpolator(new DecelerateInterpolator());
                anim.setAnimationListener(new Animation.AnimationListener() {
                    @Override
                    public void onAnimationStart(Animation animation) {
                    }

                    @Override
                    public void onAnimationEnd(Animation animation) {
                        drawerContainer.setLayerType(View.LAYER_TYPE_NONE, null);
                    }

                    @Override
                    public void onAnimationRepeat(Animation animation) {
                    }
                });
                drawerContainer.startAnimation(anim);
            }
        });
    }

    public void hideAnimated() {
        if (getVisibility() != View.VISIBLE) {
            return;
        }
        float w = drawerContainer.getWidth() > 0 ? drawerContainer.getWidth() : (360f * density);
        drawerContainer.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        TranslateAnimation anim = new TranslateAnimation(0f, w, 0f, 0f);
        anim.setDuration(ANIM_DURATION_MS);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.setAnimationListener(new Animation.AnimationListener() {
            @Override
            public void onAnimationStart(Animation animation) {
            }

            @Override
            public void onAnimationEnd(Animation animation) {
                drawerContainer.setLayerType(View.LAYER_TYPE_NONE, null);
                setVisibility(View.GONE);
            }

            @Override
            public void onAnimationRepeat(Animation animation) {
            }
        });
        drawerContainer.startAnimation(anim);
    }

    public void updateDevices(List<AudioDevice> newDevices, String newActiveId) {
        this.devices = newDevices != null ? newDevices : new ArrayList<AudioDevice>();
        this.activeDeviceId = newActiveId != null ? newActiveId : "";

        if (pendingDeviceId != null && pendingDeviceId.equals(this.activeDeviceId)) {
            pendingDeviceId = null;
            errorDeviceId = null;
            handler.removeCallbacks(timeoutRunnable);
        }

        if (getVisibility() == View.VISIBLE) {
            rebuildList();
        }
    }

    private void rebuildList() {
        listContainer.removeAllViews();
        Context ctx = getContext();

        if (devices.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText("Etkin ses çıkış cihazı bulunamadı");
            empty.setTextColor(COLOR_SUB);
            empty.setTextSize(15f);
            empty.setPadding(0, (int) (20 * density), 0, 0);
            listContainer.addView(empty);
            return;
        }

        for (final AudioDevice dev : devices) {
            boolean isActive = dev.id.equals(activeDeviceId);
            boolean isPending = dev.id.equals(pendingDeviceId);
            boolean hasError = dev.id.equals(errorDeviceId);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight((int) (64 * density));
            row.setBackground(makeRowDrawable(isActive ? COLOR_ROW_ACTIVE : COLOR_ROW_DEFAULT));

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = (int) (10 * density);

            // Aktif satırın solunda 3dp turkuaz dikey şerit
            if (isActive) {
                View strip = new View(ctx);
                strip.setBackgroundColor(COLOR_ACCENT);
                row.addView(strip, new LinearLayout.LayoutParams(
                        (int) (3 * density), (int) (64 * density)));
            }

            // İçerik alanı
            LinearLayout content = new LinearLayout(ctx);
            content.setOrientation(LinearLayout.HORIZONTAL);
            content.setGravity(Gravity.CENTER_VERTICAL);
            int leftPad = isActive ? (int) (13 * density) : (int) (16 * density);
            content.setPadding(leftPad, (int) (10 * density), (int) (16 * density), (int) (10 * density));
            row.addView(content, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            // Sol ikon
            AudioIconView icon = new AudioIconView(ctx);
            icon.setDeviceName(dev.name);
            icon.setIconColor((isActive || isPending) ? COLOR_ACCENT : COLOR_SUB);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                    (int) (24 * density), (int) (24 * density));
            iconLp.rightMargin = (int) (12 * density);
            content.addView(icon, iconLp);

            // Orta cihaz adı (+ varsa hata satırı)
            LinearLayout textCol = new LinearLayout(ctx);
            textCol.setOrientation(LinearLayout.VERTICAL);

            TextView tvName = new TextView(ctx);
            tvName.setText(dev.name);
            tvName.setTextColor(COLOR_TEXT);
            tvName.setTextSize(15f);
            tvName.setTypeface(null, isActive ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            tvName.setSingleLine(true);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(tvName);

            if (hasError) {
                TextView tvErr = new TextView(ctx);
                tvErr.setText("Cihaz değiştirilemedi");
                tvErr.setTextColor(COLOR_ERROR);
                tvErr.setTextSize(12f);
                textCol.addView(tvErr);
            }

            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            textLp.rightMargin = (int) (10 * density);
            content.addView(textCol, textLp);

            // Sağda dönen yay veya turkuaz tik
            if (isPending) {
                SpinnerArcView spinner = new SpinnerArcView(ctx);
                content.addView(spinner, new LinearLayout.LayoutParams(
                        (int) (20 * density), (int) (20 * density)));
            } else if (isActive) {
                TextView tvTick = new TextView(ctx);
                tvTick.setText("✓");
                tvTick.setTextColor(COLOR_ACCENT);
                tvTick.setTextSize(20f);
                tvTick.setTypeface(null, android.graphics.Typeface.BOLD);
                content.addView(tvTick);
            }

            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    onDeviceClicked(dev);
                }
            });

            listContainer.addView(row, rowLp);
        }
    }

    private void onDeviceClicked(final AudioDevice dev) {
        if (dev.id.equals(activeDeviceId) && pendingDeviceId == null) {
            hideAnimated();
            return;
        }
        errorDeviceId = null;
        pendingDeviceId = dev.id;
        rebuildList();

        handler.removeCallbacks(timeoutRunnable);
        handler.postDelayed(timeoutRunnable, SWITCH_TIMEOUT_MS);

        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = writeCommandJson(dev.id);
                if (!ok) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            handler.removeCallbacks(timeoutRunnable);
                            errorDeviceId = dev.id;
                            pendingDeviceId = null;
                            rebuildList();
                        }
                    });
                }
            }
        }).start();
    }

    private boolean writeCommandJson(String deviceId) {
        try {
            File ext = Environment.getExternalStorageDirectory();
            File dir = new File(ext, "pcpanel");
            if (!dir.exists() && !dir.mkdirs()) {
                return false;
            }
            File tmp = new File(ext, CMD_TMP_RELATIVE_PATH);
            File target = new File(ext, CMD_RELATIVE_PATH);

            JSONObject obj = new JSONObject();
            obj.put("id", System.currentTimeMillis());
            obj.put("audio_device", deviceId);

            if (NetTransport.sendCommandHttp(getContext(), obj)) {
                return true;
            }

            OutputStreamWriter writer = new OutputStreamWriter(
                    new FileOutputStream(tmp), "UTF-8");
            writer.write(obj.toString());
            writer.flush();
            writer.close();

            if (target.exists()) {
                target.delete();
            }
            return tmp.renameTo(target);
        } catch (Exception e) {
            return false;
        }
    }

    private GradientDrawable makeRowDrawable(int fillColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(12f * density);
        gd.setColor(fillColor);
        gd.setStroke((int) Math.max(1f, density), COLOR_BORDER);
        return gd;
    }
}
