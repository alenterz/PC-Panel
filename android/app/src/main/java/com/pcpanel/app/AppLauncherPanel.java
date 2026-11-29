package com.pcpanel.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PC'deki uygulama ve oyunları 2 sütunlu dokunmatik kartlar halinde listeleyen,
 * sağdan kayarak açılan (250 ms) düz koyu başlatıcı paneli. API 17 uyumludur.
 */
public class AppLauncherPanel extends FrameLayout {

    public static class AppItem {
        public final String id;
        public final String name;
        public final String category;

        public AppItem(String id, String name, String category) {
            this.id = id;
            this.name = name;
            this.category = category;
        }
    }

    public interface OnAppLaunchListener {
        void onAppSelected(AppItem app);
    }

    private static final int ANIM_DURATION_MS = 250;
    private static final int COLOR_DRAWER_BG = Color.parseColor("#0F141B");
    private static final int COLOR_CARD = Color.parseColor("#121821");
    private static final int COLOR_BORDER = Color.parseColor("#1E2733");
    private static final int COLOR_GAME = Color.parseColor("#2DD4BF");
    private static final int COLOR_APP = Color.parseColor("#58A6FF");
    private static final int COLOR_TEXT = Color.parseColor("#E6EDF3");
    private static final int COLOR_SUB = Color.parseColor("#7D8A99");

    private LinearLayout drawerContainer;
    private LinearLayout listContainer;
    private Handler handler;
    private float density;

    private List<AppItem> apps = new ArrayList<AppItem>();
    private final Map<String, Bitmap> iconCache = new HashMap<String, Bitmap>();
    private String launchingId = null;
    private OnAppLaunchListener listener;

    private final Runnable clearLaunchingRunnable = new Runnable() {
        @Override
        public void run() {
            launchingId = null;
            if (getVisibility() == View.VISIBLE) {
                rebuildGrid();
            }
        }
    };

    public AppLauncherPanel(Context context) {
        super(context);
        init(context);
    }

    public AppLauncherPanel(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AppLauncherPanel(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    public void setOnAppLaunchListener(OnAppLaunchListener listener) {
        this.listener = listener;
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        handler = new Handler(Looper.getMainLooper());
        setBackgroundColor(Color.TRANSPARENT);

        LinearLayout backdropRow = new LinearLayout(context);
        backdropRow.setOrientation(LinearLayout.HORIZONTAL);
        addView(backdropRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        View outsideArea = new View(context);
        outsideArea.setBackgroundColor(Color.parseColor("#55000000"));
        outsideArea.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAnimated();
            }
        });
        backdropRow.addView(outsideArea, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        drawerContainer = new LinearLayout(context);
        drawerContainer.setOrientation(LinearLayout.HORIZONTAL);
        drawerContainer.setBackgroundColor(COLOR_DRAWER_BG);
        drawerContainer.setClickable(true);
        backdropRow.addView(drawerContainer, new LinearLayout.LayoutParams(
                (int) (620 * density), LinearLayout.LayoutParams.MATCH_PARENT));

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

        // Başlık
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, (int) (12 * density));

        TextView title = new TextView(context);
        title.setText("U Y G U L A M A   V E   O Y U N L A R");
        title.setTextColor(COLOR_SUB);
        title.setTextSize(13f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnClose = new TextView(context);
        btnClose.setText("Kapat");
        btnClose.setTextColor(COLOR_SUB);
        btnClose.setTextSize(15f);
        btnClose.setPadding((int) (12 * density), (int) (6 * density), 0, (int) (6 * density));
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

        ScrollView scrollView = new ScrollView(context);
        listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(listContainer, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        inner.addView(scrollView, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public void updateApps(List<AppItem> newApps) {
        this.apps = newApps != null ? newApps : new ArrayList<AppItem>();
        if (getVisibility() == View.VISIBLE) {
            rebuildGrid();
        }
    }

    public void showAnimated() {
        if (getVisibility() == View.VISIBLE) {
            return;
        }
        rebuildGrid();
        setVisibility(View.VISIBLE);
        post(new Runnable() {
            @Override
            public void run() {
                float w = drawerContainer.getWidth() > 0 ? drawerContainer.getWidth() : (560f * density);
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
        float w = drawerContainer.getWidth() > 0 ? drawerContainer.getWidth() : (560f * density);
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

    private void rebuildGrid() {
        listContainer.removeAllViews();
        Context ctx = getContext();

        if (apps.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText("apps.json içinde uygulama bulunamadı");
            empty.setTextColor(COLOR_SUB);
            empty.setTextSize(15f);
            empty.setPadding(0, (int) (20 * density), 0, 0);
            listContainer.addView(empty);
            return;
        }

        for (int i = 0; i < apps.size(); i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = (int) (10 * density);

            row.addView(createAppCard(ctx, apps.get(i)), createCardLp(true));
            if (i + 1 < apps.size()) {
                row.addView(createAppCard(ctx, apps.get(i + 1)), createCardLp(false));
            } else {
                View spacer = new View(ctx);
                row.addView(spacer, createCardLp(false));
            }
            listContainer.addView(row, rowLp);
        }
    }

    private LinearLayout.LayoutParams createCardLp(boolean left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, (int) (78 * density), 1f);
        if (left) {
            lp.rightMargin = (int) (10 * density);
        }
        return lp;
    }

    private View createAppCard(Context ctx, final AppItem app) {
        boolean isGame = "game".equalsIgnoreCase(app.category);
        boolean isLaunching = app.id.equals(launchingId);
        int accent = isGame ? COLOR_GAME : COLOR_APP;

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(makeCardDrawable(isLaunching ? accent : COLOR_BORDER));

        // Sol 3dp kategori şeridi
        View strip = new View(ctx);
        strip.setBackgroundColor(accent);
        card.addView(strip, new LinearLayout.LayoutParams(
                (int) (3 * density), LinearLayout.LayoutParams.MATCH_PARENT));

        // Uygulama / Oyun simgesi (varsa PNG'den, yoksa baş harf rozeti)
        Bitmap iconBmp = loadAppIcon(app.id);
        int iconSize = (int) (44 * density);
        if (iconBmp != null) {
            ImageView iv = new ImageView(ctx);
            iv.setImageBitmap(iconBmp);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(iconSize, iconSize);
            ivLp.leftMargin = (int) (14 * density);
            card.addView(iv, ivLp);
        } else {
            TextView tvBadge = new TextView(ctx);
            tvBadge.setText(app.name.substring(0, 1).toUpperCase());
            tvBadge.setTextColor(accent);
            tvBadge.setTextSize(18f);
            tvBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            tvBadge.setGravity(Gravity.CENTER);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(10f * density);
            badgeBg.setColor(Color.parseColor("#1A222D"));
            tvBadge.setBackground(badgeBg);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(iconSize, iconSize);
            bLp.leftMargin = (int) (14 * density);
            card.addView(tvBadge, bLp);
        }

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        int padX = (int) (12 * density);
        textCol.setPadding(padX, 0, padX, 0);

        TextView tvCat = new TextView(ctx);
        tvCat.setText(isGame ? "OYUN" : "UYGULAMA");
        tvCat.setTextColor(accent);
        tvCat.setTextSize(12f);
        tvCat.setTypeface(null, android.graphics.Typeface.BOLD);
        textCol.addView(tvCat);

        TextView tvName = new TextView(ctx);
        tvName.setText(isLaunching ? "Başlatılıyor..." : app.name);
        tvName.setTextColor(isLaunching ? accent : COLOR_TEXT);
        tvName.setTextSize(20f);
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
        tvName.setSingleLine(true);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvName);

        card.addView(textCol, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        card.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                launchingId = app.id;
                rebuildGrid();
                handler.removeCallbacks(clearLaunchingRunnable);
                handler.postDelayed(clearLaunchingRunnable, 1500L);
                if (listener != null) {
                    listener.onAppSelected(app);
                }
            }
        });
        return card;
    }

    private Bitmap loadAppIcon(String appId) {
        if (iconCache.containsKey(appId)) {
            return iconCache.get(appId);
        }
        try {
            File file = new File(Environment.getExternalStorageDirectory(), "pcpanel/icons/" + appId + ".png");
            if (file.exists() && file.canRead()) {
                Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (bmp != null) {
                    iconCache.put(appId, bmp);
                    return bmp;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private GradientDrawable makeCardDrawable(int borderColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(12f * density);
        gd.setColor(COLOR_CARD);
        gd.setStroke((int) Math.max(1f, density), borderColor);
        return gd;
    }
}
