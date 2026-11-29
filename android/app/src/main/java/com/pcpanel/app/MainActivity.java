package com.pcpanel.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * PC'den gelen CPU, GPU, RAM, Disk, sıcaklık, ağ ve saat/tarih verilerini dairesel halkalarla
 * gösteren ana tam ekran aktivitesi. Android 4.2.2 (API 17) ile tam uyumludur.
 */
public class MainActivity extends Activity {

    private static final long REFRESH_INTERVAL_MS = 1000L;
    private static final long STALE_THRESHOLD_MS = 10000L;
    private static final String DATA_RELATIVE_PATH = "pcpanel/data.json";

    private TextView tvTimeMain;
    private TextView tvTimeSec;
    private TextView tvDate;
    private TextView tvBattery;
    private TextView tvNet;
    private TextView tvStatus;
    private TextView tvLastUpdate;
    private View viewStatusDot;
    private Button btnTvDisplay;
    private Button btnPcDisplay;
    private Button btnLock;

    private CircularRingView ringCpu;
    private CircularRingView ringGpu;
    private CircularRingView ringRam;
    private CircularRingView ringDisk;

    private View rootContainer;
    private View cardStatus;
    private View cardCpu;
    private View cardGpu;
    private View cardRam;
    private View cardDisk;
    private View cardAudio;
    private View cardAudioOutput;
    private AudioIconView iconAudioOutput;
    private TextView tvAudioOutBadge;
    private TextView tvAudioOutputName;
    private SpeakerMuteButton btnSpeakerMute;
    private VolumeBarView volumeBar;
    private View layoutVolumeReadout;
    private TextView tvVolumeValue;
    private TextView tvVolumeMuted;
    private MediaControlButton btnMediaPrev;
    private MediaControlButton btnMediaPlayPause;
    private MediaControlButton btnMediaNext;
    private ImageView ivMediaThumb;
    private TextView tvMediaSource;
    private TextView tvMediaTitle;
    private TextView tvMediaArtist;
    private View layoutMediaProgress;
    private ProgressBar pbMediaProgress;
    private TextView tvMediaPos;
    private TextView tvMediaDur;
    private HorizontalPagerView mainPager;
    private LinearLayout appsPageContainer;
    private LinearLayout shortcutsPageContainer;
    private View dotPage0;
    private View dotPage1;
    private View dotPage2;
    private AudioOutputPanel audioOutputPanel;
    private AppLauncherPanel appLauncherPanel;
    private View layoutWaiting;
    private View viewSleepBlack;
    private View layoutAutoReturnBanner;
    private TextView tvAutoReturnText;
    private Button btnAutoReturnNow;
    private Button btnAutoReturnStay;
    private ProgressBar pbAutoReturn;
    private ValueAnimator autoReturnAnimator;
    private static final long AUTO_RETURN_DELAY_MS = 10000L;
    private static final long IDLE_AUTO_RETURN_MS = 10000L;
    private boolean idleSuppressedOnCurrentPage = false;
    private final Runnable idleAutoReturnRunnable = new Runnable() {
        @Override
        public void run() {
            if (mainPager != null && mainPager.getCurrentPage() != 0 && !isSleepState) {
                scheduleAutoReturnToHome();
            }
        }
    };

    private String lastMediaThumbId = "";
    private String lastAppsSignature = "";
    private String lastShortcutsSignature = "";

    private int currentVolume = 64;
    private boolean currentMuted = false;
    private long lastAudioCommandMs = 0L;
    private boolean isSleepState = false;
    private long lastSeenTs = 0L;
    private long lastTsChangeMs = 0L;

    private Handler handler;
    private File dataFile;
    private SimpleDateFormat dateFormat;
    private Locale trLocale;

    private final Runnable updateRunnable = new Runnable() {
        @Override
        public void run() {
            readAndUpdate();
            handler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    // MonitorService'ten gelen UYKU / AKTİF durum değişimlerini dinleyen alıcı
    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            int state = intent.getIntExtra(
                    MonitorService.EXTRA_STATE, MonitorService.STATE_ACTIVE);
            if (state == MonitorService.STATE_SLEEP) {
                enterSleepMode();
            } else {
                enterActiveMode();
            }
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBatteryUi(intent);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        applyWindowFlags();

        setContentView(R.layout.activity_main);
        hideSystemBars();

        tvTimeMain = (TextView) findViewById(R.id.tvTimeMain);
        tvTimeSec = (TextView) findViewById(R.id.tvTimeSec);
        tvDate = (TextView) findViewById(R.id.tvDate);
        tvBattery = (TextView) findViewById(R.id.tvBattery);
        tvNet = (TextView) findViewById(R.id.tvNet);
        tvStatus = (TextView) findViewById(R.id.tvStatus);
        tvLastUpdate = (TextView) findViewById(R.id.tvLastUpdate);
        viewStatusDot = findViewById(R.id.viewStatusDot);
        btnTvDisplay = (Button) findViewById(R.id.btnTvDisplay);
        btnPcDisplay = (Button) findViewById(R.id.btnPcDisplay);
        btnLock = (Button) findViewById(R.id.btnLock);

        ringCpu = (CircularRingView) findViewById(R.id.ringCpu);
        ringGpu = (CircularRingView) findViewById(R.id.ringGpu);
        ringRam = (CircularRingView) findViewById(R.id.ringRam);
        ringDisk = (CircularRingView) findViewById(R.id.ringDisk);

        rootContainer = findViewById(R.id.rootContainer);
        cardStatus = findViewById(R.id.cardStatus);
        cardCpu = findViewById(R.id.cardCpu);
        cardGpu = findViewById(R.id.cardGpu);
        cardRam = findViewById(R.id.cardRam);
        cardDisk = findViewById(R.id.cardDisk);
        cardAudio = findViewById(R.id.cardAudio);
        cardAudioOutput = findViewById(R.id.cardAudioOutput);
        iconAudioOutput = (AudioIconView) findViewById(R.id.iconAudioOutput);
        tvAudioOutBadge = (TextView) findViewById(R.id.tvAudioOutBadge);
        tvAudioOutputName = (TextView) findViewById(R.id.tvAudioOutputName);
        btnSpeakerMute = (SpeakerMuteButton) findViewById(R.id.btnSpeakerMute);
        volumeBar = (VolumeBarView) findViewById(R.id.volumeBar);
        layoutVolumeReadout = findViewById(R.id.layoutVolumeReadout);
        tvVolumeValue = (TextView) findViewById(R.id.tvVolumeValue);
        tvVolumeMuted = (TextView) findViewById(R.id.tvVolumeMuted);
        btnMediaPrev = (MediaControlButton) findViewById(R.id.btnMediaPrev);
        btnMediaPlayPause = (MediaControlButton) findViewById(R.id.btnMediaPlayPause);
        btnMediaNext = (MediaControlButton) findViewById(R.id.btnMediaNext);
        ivMediaThumb = (ImageView) findViewById(R.id.ivMediaThumb);
        tvMediaSource = (TextView) findViewById(R.id.tvMediaSource);
        tvMediaTitle = (TextView) findViewById(R.id.tvMediaTitle);
        tvMediaArtist = (TextView) findViewById(R.id.tvMediaArtist);
        layoutMediaProgress = findViewById(R.id.layoutMediaProgress);
        pbMediaProgress = (ProgressBar) findViewById(R.id.pbMediaProgress);
        tvMediaPos = (TextView) findViewById(R.id.tvMediaPos);
        tvMediaDur = (TextView) findViewById(R.id.tvMediaDur);
        mainPager = (HorizontalPagerView) findViewById(R.id.mainPager);
        appsPageContainer = (LinearLayout) findViewById(R.id.appsPageContainer);
        shortcutsPageContainer = (LinearLayout) findViewById(R.id.shortcutsPageContainer);
        dotPage0 = findViewById(R.id.dotPage0);
        dotPage1 = findViewById(R.id.dotPage1);
        dotPage2 = findViewById(R.id.dotPage2);
        audioOutputPanel = (AudioOutputPanel) findViewById(R.id.audioOutputPanel);
        appLauncherPanel = (AppLauncherPanel) findViewById(R.id.appLauncherPanel);
        layoutWaiting = findViewById(R.id.layoutWaiting);
        viewSleepBlack = findViewById(R.id.viewSleepBlack);
        initAutoReturnBanner();

        updatePageDots(0);
        if (mainPager != null) {
            mainPager.setOnPageChangeListener(new HorizontalPagerView.OnPageChangeListener() {
                @Override
                public void onPageChanged(int page) {
                    updatePageDots(page);
                    idleSuppressedOnCurrentPage = false;
                    if (page == 0) {
                        cancelAutoReturnBanner(false);
                    } else {
                        resetIdleAutoReturnTimer();
                    }
                }
            });
        }
        if (dotPage0 != null) {
            dotPage0.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (mainPager != null) {
                        mainPager.setPage(0, true);
                    }
                }
            });
        }
        if (dotPage1 != null) {
            dotPage1.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (mainPager != null) {
                        mainPager.setPage(1, true);
                    }
                }
            });
        }
        if (dotPage2 != null) {
            dotPage2.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (mainPager != null) {
                        mainPager.setPage(2, true);
                    }
                }
            });
        }

        appLauncherPanel.setOnAppLaunchListener(new AppLauncherPanel.OnAppLaunchListener() {
            @Override
            public void onAppSelected(AppLauncherPanel.AppItem app) {
                sendAudioCommand("launch_app", app.id);
            }
        });

        cardAudioOutput.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                audioOutputPanel.showAnimated();
            }
        });
        volumeBar.setOnVolumeChangeListener(new VolumeBarView.OnVolumeChangeListener() {
            @Override
            public void onVolumeDragging(int volume, boolean isDragging) {
                currentVolume = volume;
                tvVolumeValue.setText(String.valueOf(volume));
                tvVolumeValue.setAlpha(isDragging ? 1.0f : 0.85f);
                btnSpeakerMute.setState(volume, currentMuted, true);
            }

            @Override
            public void onVolumeCommitted(int volume) {
                tvVolumeValue.setAlpha(0.85f);
                lastAudioCommandMs = System.currentTimeMillis();
                sendAudioCommand("volume", volume);
            }
        });
        btnSpeakerMute.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean nextMuted = !currentMuted;
                lastAudioCommandMs = System.currentTimeMillis();
                applyAudioVisualState(currentVolume, nextMuted, true);
                sendAudioCommand("mute", nextMuted);
            }
        });
        btnMediaPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendAudioCommand("media", "prev");
            }
        });
        btnMediaPlayPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lastAudioCommandMs = System.currentTimeMillis();
                btnMediaPlayPause.setPlaying(!btnMediaPlayPause.isPlaying(), true);
                sendAudioCommand("media", "play_pause");
            }
        });
        btnMediaNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendAudioCommand("media", "next");
            }
        });
        setAudioSectionDisabled();

        btnTvDisplay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendAudioCommand("display_target", "tv");
                updateDisplayTargetButtons("tv");
            }
        });
        btnPcDisplay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendAudioCommand("display_target", "pc");
                updateDisplayTargetButtons("pc");
            }
        });
        btnLock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lockTabletNow();
            }
        });

        rootContainer.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                return true;
            }
        });

        handler = new Handler(Looper.getMainLooper());
        dataFile = new File(Environment.getExternalStorageDirectory(), DATA_RELATIVE_PATH);
        trLocale = new Locale("tr", "TR");
        dateFormat = new SimpleDateFormat("EEEE, d MMMM", trLocale);

        IntentFilter filter = new IntentFilter();
        filter.addAction(MonitorService.ACTION_STATE_CHANGED);
        registerReceiver(stateReceiver, filter);

        // Sürekli izleme servisinin çalıştığından emin ol
        startService(new Intent(this, MonitorService.class));

        Intent stickyBattery = registerReceiver(
                batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (stickyBattery != null) {
            updateBatteryUi(stickyBattery);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (MonitorService.lastKnownState == MonitorService.STATE_ACTIVE) {
            enterActiveMode();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (MonitorService.lastKnownState == MonitorService.STATE_SLEEP) {
            isSleepState = true;
        } else {
            isSleepState = false;
            enterActiveMode();
        }
        hideSystemBars();
        applyTheme();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(updateRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(stateReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        try {
            unregisterReceiver(batteryReceiver);
        } catch (IllegalArgumentException ignored) {
        }
    }

    private void enterActiveMode() {
        isSleepState = false;
        applyWindowFlags();
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
        if (viewSleepBlack != null) {
            viewSleepBlack.setVisibility(View.GONE);
        }
        handler.removeCallbacks(updateRunnable);
        handler.post(updateRunnable);
    }

    private void enterSleepMode() {
        isSleepState = true;
        cancelAutoReturnBanner(false);
        // Uyku modunda ekranı tekrar uyandırmaması için tüm uyandırma/kilit açma bayraklarını temizle
        handler.removeCallbacks(updateRunnable);
        getWindow().clearFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        );
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = 0.01f;
        getWindow().setAttributes(lp);

        // Device Admin izni yoksa tam siyah ekran göster; izni varsa Activity'yi arka plana al
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(this, PcAdminReceiver.class);
        boolean hasAdmin = dpm != null && dpm.isAdminActive(admin);
        if (viewSleepBlack != null) {
            viewSleepBlack.setVisibility(hasAdmin ? View.GONE : View.VISIBLE);
        }
        if (hasAdmin) {
            moveTaskToBack(true);
        }
    }

    private void applyWindowFlags() {
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        );
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    private void hideSystemBars() {
        View decorView = getWindow().getDecorView();
        if (decorView != null) {
            if (Build.VERSION.SDK_INT >= 19) {
                decorView.setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_FULLSCREEN
                );
            } else {
                decorView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LOW_PROFILE);
            }
        }
    }

    private void readAndUpdate() {
        if (dataFile == null || !dataFile.exists() || !dataFile.canRead()) {
            showWaitingState();
            return;
        }

        String jsonText = readFileContent(dataFile);
        if (jsonText == null || jsonText.length() == 0) {
            showWaitingState();
            return;
        }

        try {
            JSONObject obj = new JSONObject(jsonText);
            int cpu = clampPercent(obj.optInt("cpu", -1));
            int ram = clampPercent(obj.optInt("ram", -1));
            int disk = clampPercent(obj.optInt("disk", -1));
            String time = obj.optString("time", "--:--:--");
            long ts = obj.optLong("ts", 0L);

            if (cpu < 0 || ram < 0 || disk < 0 || ts <= 0L) {
                showWaitingState();
                return;
            }

            long nowMs = System.currentTimeMillis();
            if (ts != lastSeenTs) {
                lastSeenTs = ts;
                lastTsChangeMs = nowMs;
            } else if (lastTsChangeMs > 0L && (nowMs - lastTsChangeMs) > STALE_THRESHOLD_MS) {
                showWaitingState();
                return;
            }

            // Saat (HH:mm) ve saniye (:ss) ayrımı
            if (time.length() >= 8) {
                tvTimeMain.setText(time.substring(0, 5));
                tvTimeSec.setText(time.substring(5, 8));
            } else {
                tvTimeMain.setText(time);
                tvTimeSec.setText("");
            }

            String dateStr = obj.optString("date", "");
            if (dateStr.length() == 0) {
                dateStr = dateFormat.format(new Date(ts * 1000L));
            }
            tvDate.setText(dateStr.toUpperCase(trLocale));

            layoutWaiting.setVisibility(View.GONE);
            tvStatus.setText("P C   B A Ğ L I");
            tvStatus.setTextColor(Color.parseColor("#E2E8F0"));
            viewStatusDot.setBackgroundResource(R.drawable.status_dot_ok);
            tvLastUpdate.setText("Son: " + time);

            String netDown = obj.optString("net_down", "0 KB/s");
            String netUp = obj.optString("net_up", "0 KB/s");
            tvNet.setText("↓ " + netDown + "   ↑ " + netUp);

            // CPU Halkası
            ringCpu.setProgress(cpu);
            ringCpu.setRingColor(getUsageColor(cpu, "#22E3E8"));
            int cpuTemp = obj.optInt("cpu_temp", -1);
            String cpuFreq = obj.optString("cpu_freq", "");
            if (cpuTemp >= 0) {
                ringCpu.setSubText(cpuFreq.length() > 0 ? (cpuFreq + " · " + cpuTemp + "°C") : (cpuTemp + "°C"));
            } else {
                ringCpu.setSubText(cpuFreq);
            }

            // GPU Halkası
            int gpu = clampPercent(obj.optInt("gpu", 0));
            int gpuTemp = obj.optInt("gpu_temp", -1);
            ringGpu.setProgress(gpu);
            ringGpu.setRingColor(getUsageColor(gpu, "#A855F7"));
            ringGpu.setSubText(gpuTemp >= 0 ? (gpuTemp + "°C") : obj.optString("gpu_name", ""));

            // RAM Halkası
            ringRam.setProgress(ram);
            ringRam.setRingColor(getUsageColor(ram, "#FBBF24"));
            ringRam.setSubText(obj.optString("ram_info", ""));

            // DİSK Halkası
            ringDisk.setProgress(disk);
            ringDisk.setRingColor(getUsageColor(disk, "#FF5A5F"));
            ringDisk.setSubText(obj.optString("disk_info", ""));

            // Ses seviyesi, mute, medya durumu ve çıkış cihazları (komuttan hemen sonra 2 sn eski veriyi yoksay)
            if (System.currentTimeMillis() - lastAudioCommandMs > 2000L) {
                int vol = obj.optInt("volume", currentVolume);
                boolean muted = obj.optBoolean("muted", false);
                applyAudioVisualState(vol, muted, true);
                if (obj.has("media_playing")) {
                    btnMediaPlayPause.setPlaying(obj.optBoolean("media_playing", false), false);
                }
            }
            updateMediaInfoUi(
                    obj.optString("media_title", ""),
                    obj.optString("media_artist", ""),
                    obj.optString("media_source", ""),
                    obj.optString("media_thumb_id", ""),
                    obj.optInt("media_pos", 0),
                    obj.optInt("media_dur", 0)
            );
            updateAudioOutputSection(obj);
            updateAppsSection(obj);
            updateShortcutsSection(obj);
            updateDisplayTargetButtons(obj.optString("display_target", ""));
        } catch (Exception e) {
            showWaitingState();
        }
    }

    private void updateMediaInfoUi(String title, String artist, String source, String thumbId, int posSec, int durSec) {
        if (tvMediaTitle == null || tvMediaArtist == null) {
            return;
        }
        if (title != null && title.length() > 0) {
            boolean hasThumb = false;
            if (ivMediaThumb != null && thumbId != null && thumbId.length() > 0) {
                if (!thumbId.equals(lastMediaThumbId) || ivMediaThumb.getVisibility() != View.VISIBLE) {
                    File thumbFile = new File(Environment.getExternalStorageDirectory(), "pcpanel/media_thumb.jpg");
                    if (thumbFile.exists() && thumbFile.canRead()) {
                        Bitmap raw = BitmapFactory.decodeFile(thumbFile.getAbsolutePath());
                        if (raw != null) {
                            float d = getResources().getDisplayMetrics().density;
                            ivMediaThumb.setImageBitmap(createRoundedBitmap(raw, 12f * d));
                            if (!raw.isRecycled()) {
                                raw.recycle();
                            }
                            lastMediaThumbId = thumbId;
                        }
                    }
                }
                hasThumb = ivMediaThumb.getDrawable() != null;
                ivMediaThumb.setVisibility(hasThumb ? View.VISIBLE : View.GONE);
            } else if (ivMediaThumb != null) {
                ivMediaThumb.setVisibility(View.GONE);
                lastMediaThumbId = "";
            }

            if (tvMediaSource != null) {
                if (source != null && source.length() > 0) {
                    tvMediaSource.setText(source);
                    tvMediaSource.setGravity(hasThumb ? Gravity.LEFT : Gravity.CENTER);
                    tvMediaSource.setVisibility(View.VISIBLE);
                } else {
                    tvMediaSource.setVisibility(View.GONE);
                }
            }

            tvMediaTitle.setText(title);
            tvMediaTitle.setTextColor(Color.parseColor("#E6EDF3"));
            tvMediaTitle.setGravity(hasThumb ? Gravity.LEFT : Gravity.CENTER);

            if (artist != null && artist.length() > 0) {
                tvMediaArtist.setText(artist);
                tvMediaArtist.setGravity(hasThumb ? Gravity.LEFT : Gravity.CENTER);
                tvMediaArtist.setVisibility(View.VISIBLE);
            } else {
                tvMediaArtist.setVisibility(View.GONE);
            }
            updateMediaProgressUi(posSec, durSec);
        } else {
            lastMediaThumbId = "";
            if (ivMediaThumb != null) {
                ivMediaThumb.setVisibility(View.GONE);
                ivMediaThumb.setImageDrawable(null);
            }
            if (tvMediaSource != null) {
                tvMediaSource.setVisibility(View.GONE);
            }
            tvMediaTitle.setText("Medya yok");
            tvMediaTitle.setTextColor(Color.parseColor("#4B5563"));
            tvMediaTitle.setGravity(Gravity.CENTER);
            tvMediaArtist.setVisibility(View.GONE);
            updateMediaProgressUi(0, 0);
        }
    }

    private void updateMediaProgressUi(int posSec, int durSec) {
        if (layoutMediaProgress == null || pbMediaProgress == null || tvMediaPos == null || tvMediaDur == null) {
            return;
        }
        if (durSec > 0) {
            int clampedPos = Math.max(0, Math.min(durSec, posSec));
            pbMediaProgress.setMax(durSec);
            pbMediaProgress.setProgress(clampedPos);
            tvMediaPos.setText(formatDurationSec(clampedPos));
            tvMediaDur.setText(formatDurationSec(durSec));
            layoutMediaProgress.setVisibility(View.VISIBLE);
        } else {
            layoutMediaProgress.setVisibility(View.GONE);
        }
    }

    private String formatDurationSec(int totalSec) {
        int s = Math.max(0, totalSec);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int sec = s % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        }
        return String.format(Locale.US, "%d:%02d", m, sec);
    }

    private Bitmap createRoundedBitmap(Bitmap src, float radiusPx) {
        int w = src.getWidth();
        int h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Rect rect = new Rect(0, 0, w, h);
        RectF rectF = new RectF(rect);
        canvas.drawRoundRect(rectF, radiusPx, radiusPx, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, rect, rect, paint);
        return out;
    }

    private void updatePageDots(int activePage) {
        if (dotPage0 == null || dotPage1 == null) {
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        applyDotStyle(dotPage0, activePage == 0, d);
        applyDotStyle(dotPage1, activePage == 1, d);
        if (dotPage2 != null) {
            applyDotStyle(dotPage2, activePage == 2, d);
        }
    }

    private void applyDotStyle(View dot, boolean active, float density) {
        android.view.ViewGroup.LayoutParams lp = dot.getLayoutParams();
        if (lp != null) {
            lp.width = (int) ((active ? 22f : 8f) * density);
            lp.height = (int) (7f * density);
            dot.setLayoutParams(lp);
        }
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(4f * density);
        gd.setColor(active ? Color.parseColor("#2DD4BF") : Color.parseColor("#334155"));
        dot.setBackground(gd);
    }

    private void applyAudioVisualState(int volume, boolean muted, boolean available) {
        currentVolume = Math.max(0, Math.min(100, volume));
        currentMuted = muted;

        volumeBar.setDataAvailable(available);
        volumeBar.setMuted(muted);
        if (available) {
            volumeBar.setVolumeFromPc(currentVolume);
        }
        btnSpeakerMute.setState(currentVolume, muted, available);
        btnMediaPrev.setMutedAndAvailable(muted, available);
        btnMediaPlayPause.setMutedAndAvailable(muted, available);
        btnMediaNext.setMutedAndAvailable(muted, available);

        if (!available) {
            layoutVolumeReadout.setVisibility(View.VISIBLE);
            tvVolumeMuted.setVisibility(View.GONE);
            tvVolumeValue.setText("--");
            tvVolumeValue.setTextColor(Color.parseColor("#4B5563"));
        } else if (muted) {
            layoutVolumeReadout.setVisibility(View.GONE);
            tvVolumeMuted.setVisibility(View.VISIBLE);
        } else {
            layoutVolumeReadout.setVisibility(View.VISIBLE);
            tvVolumeMuted.setVisibility(View.GONE);
            tvVolumeValue.setText(String.valueOf(currentVolume));
            tvVolumeValue.setTextColor(Color.parseColor("#E6EDF3"));
        }
    }

    private void updateAudioOutputSection(JSONObject obj) {
        JSONArray arr = obj.optJSONArray("audio_devices");
        String activeId = obj.optString("audio_active", "");
        if (arr == null || arr.length() == 0) {
            setAudioSectionDisabled();
            audioOutputPanel.updateDevices(new ArrayList<AudioOutputPanel.AudioDevice>(), "");
            return;
        }

        List<AudioOutputPanel.AudioDevice> list = new ArrayList<AudioOutputPanel.AudioDevice>();
        String activeName = "";
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) {
                continue;
            }
            String id = item.optString("id", "");
            String name = item.optString("name", "");
            if (id.length() > 0 && name.length() > 0) {
                list.add(new AudioOutputPanel.AudioDevice(id, name));
                if (id.equals(activeId)) {
                    activeName = name;
                }
            }
        }

        if (list.isEmpty()) {
            setAudioSectionDisabled();
            audioOutputPanel.updateDevices(list, "");
            return;
        }

        if (activeName.length() == 0) {
            activeName = list.get(0).name;
            activeId = list.get(0).id;
        }

        cardAudioOutput.setEnabled(true);
        cardAudioOutput.setClickable(true);
        cardAudioOutput.setAlpha(1.0f);
        tvAudioOutputName.setText(activeName);
        tvAudioOutputName.setTextColor(Color.parseColor("#7D8A99"));
        int accent = currentMuted ? Color.parseColor("#4B5563") : Color.parseColor("#2DD4BF");
        tvAudioOutBadge.setTextColor(accent);
        iconAudioOutput.setDeviceName(activeName);
        iconAudioOutput.setIconColor(accent);

        audioOutputPanel.updateDevices(list, activeId);
    }

    private void setAudioSectionDisabled() {
        cardAudioOutput.setEnabled(false);
        cardAudioOutput.setClickable(false);
        cardAudioOutput.setAlpha(0.45f);
        tvAudioOutputName.setText("Çıkış cihazı yok");
        tvAudioOutputName.setTextColor(Color.parseColor("#4B5563"));
        tvAudioOutBadge.setTextColor(Color.parseColor("#4B5563"));
        iconAudioOutput.setDeviceName("");
        iconAudioOutput.setIconColor(Color.parseColor("#4B5563"));
    }

    private void updateAppsSection(JSONObject obj) {
        JSONArray arr = obj.optJSONArray("apps");
        List<AppLauncherPanel.AppItem> list = new ArrayList<AppLauncherPanel.AppItem>();
        StringBuilder sig = new StringBuilder();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String id = item.optString("id", "");
                String name = item.optString("name", "");
                String cat = item.optString("category", "app");
                if (id.length() > 0 && name.length() > 0) {
                    list.add(new AppLauncherPanel.AppItem(id, name, cat));
                    sig.append(id).append(':').append(name).append('|');
                }
            }
        }
        if (appLauncherPanel != null) {
            appLauncherPanel.updateApps(list);
        }
        String newSig = sig.toString();
        if (!newSig.equals(lastAppsSignature)) {
            lastAppsSignature = newSig;
            rebuildAppsPageGrid(list);
        }
    }

    private void rebuildAppsPageGrid(List<AppLauncherPanel.AppItem> apps) {
        if (appsPageContainer == null) {
            return;
        }
        appsPageContainer.removeAllViews();
        if (apps == null || apps.isEmpty()) {
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        int cols = 4;
        int gap = (int) (10f * d);
        int cardH = (int) (144f * d);
        File iconsDir = new File(Environment.getExternalStorageDirectory(), "pcpanel/icons");

        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                rlp.bottomMargin = gap;
                appsPageContainer.addView(row, rlp);
            }

            final AppLauncherPanel.AppItem item = apps.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            int pad = (int) (12f * d);
            card.setPadding(pad, pad, pad, pad);

            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(16f * d);
            gd.setColor(Color.parseColor("#111722"));
            gd.setStroke((int) Math.max(1f, d), Color.parseColor("#1E2733"));
            card.setBackground(gd);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, cardH, 1f);
            if (i % cols != cols - 1) {
                clp.rightMargin = gap;
            }

            ImageView iconView = new ImageView(this);
            int iconSize = (int) (54f * d);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSize, iconSize);
            ilp.bottomMargin = (int) (8f * d);
            File iconFile = new File(iconsDir, item.id + ".png");
            if (iconFile.exists()) {
                Bitmap bmp = BitmapFactory.decodeFile(iconFile.getAbsolutePath());
                if (bmp != null) {
                    iconView.setImageBitmap(bmp);
                }
            }
            if (iconView.getDrawable() == null) {
                iconView.setImageResource(android.R.drawable.sym_def_app_icon);
            }
            card.addView(iconView, ilp);

            TextView tvName = new TextView(this);
            tvName.setText(item.name);
            tvName.setTextColor(Color.parseColor("#E6EDF3"));
            tvName.setTextSize(15f);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setGravity(Gravity.CENTER);
            tvName.setSingleLine(true);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(tvName);

            TextView tvCat = new TextView(this);
            boolean isGame = "game".equalsIgnoreCase(item.category);
            tvCat.setText(isGame ? "OYUN" : "UYGULAMA");
            tvCat.setTextColor(isGame ? Color.parseColor("#A855F7") : Color.parseColor("#2DD4BF"));
            tvCat.setTextSize(11f);
            tvCat.setTypeface(null, Typeface.BOLD);
            tvCat.setGravity(Gravity.CENTER);
            tvCat.setSingleLine(true);
            LinearLayout.LayoutParams catLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            catLp.topMargin = (int) (4f * d);
            card.addView(tvCat, catLp);

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.setAlpha(0.6f);
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            v.setAlpha(1.0f);
                        }
                    }, 180L);
                    sendAudioCommand("launch_app", item.id);
                    scheduleAutoReturnToHome();
                }
            });

            row.addView(card, clp);
        }

        // Son satır eksikse hizalamayı korumak için boş yer tutucu ekle
        int rem = apps.size() % cols;
        if (rem != 0 && row != null) {
            for (int k = rem; k < cols; k++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, cardH, 1f);
                if (k != cols - 1) {
                    slp.rightMargin = gap;
                }
                row.addView(spacer, slp);
            }
        }
    }

    private static class ShortcutItem {
        final String id;
        final String label;
        final String icon;
        final String color;

        ShortcutItem(String id, String label, String icon, String color) {
            this.id = id;
            this.label = label;
            this.icon = icon;
            this.color = color;
        }
    }

    private void updateShortcutsSection(JSONObject obj) {
        JSONArray arr = obj.optJSONArray("shortcuts");
        List<ShortcutItem> list = new ArrayList<ShortcutItem>();
        StringBuilder sig = new StringBuilder();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String id = item.optString("id", "");
                String label = item.optString("label", "");
                String icon = item.optString("icon", "");
                String color = item.optString("color", "#2DD4BF");
                if (id.length() > 0 && label.length() > 0) {
                    list.add(new ShortcutItem(id, label, icon, color));
                    sig.append(id).append(':').append(label).append('|');
                }
            }
        }
        String newSig = sig.toString();
        if (!newSig.equals(lastShortcutsSignature)) {
            lastShortcutsSignature = newSig;
            rebuildShortcutsPageGrid(list);
        }
    }

    private void rebuildShortcutsPageGrid(List<ShortcutItem> shortcuts) {
        if (shortcutsPageContainer == null) {
            return;
        }
        shortcutsPageContainer.removeAllViews();
        if (shortcuts == null || shortcuts.isEmpty()) {
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        int cols = 4;
        int gap = (int) (12f * d);
        int cardH = (int) (142f * d);

        LinearLayout row = null;
        for (int i = 0; i < shortcuts.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                rlp.bottomMargin = gap;
                shortcutsPageContainer.addView(row, rlp);
            }

            final ShortcutItem item = shortcuts.get(i);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            int pad = (int) (12f * d);
            card.setPadding(pad, pad, pad, pad);

            int accentColor;
            try {
                accentColor = Color.parseColor(item.color);
            } catch (Exception e) {
                accentColor = Color.parseColor("#2DD4BF");
            }
            int tintBg = Color.argb(28, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));
            int border = Color.argb(110, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor));

            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(18f * d);
            gd.setColor(tintBg);
            gd.setStroke((int) Math.max(1.5f * d, 1f), border);
            card.setBackground(gd);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, cardH, 1f);
            if (i % cols != cols - 1) {
                clp.rightMargin = gap;
            }

            if ("shutdown".equals(item.id)) {
                final int powerRed = Color.parseColor("#EF4444");
                final float strokeW = 3.5f * d;
                View powerIcon = new View(this) {
                    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                    private final RectF oval = new RectF();
                    @Override
                    protected void onDraw(Canvas canvas) {
                        super.onDraw(canvas);
                        float cx = getWidth() / 2f;
                        float cy = getHeight() / 2f;
                        float r = Math.min(cx, cy) - strokeW * 1.4f;
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(strokeW);
                        p.setStrokeCap(Paint.Cap.ROUND);
                        p.setColor(Color.argb(50, 239, 68, 68));
                        canvas.drawCircle(cx, cy, r + strokeW * 0.5f, p);
                        p.setColor(powerRed);
                        oval.set(cx - r, cy - r, cx + r, cy + r);
                        canvas.drawArc(oval, -52f, 284f, false, p);
                        canvas.drawLine(cx, cy - r * 1.05f, cx, cy - r * 0.1f, p);
                    }
                };
                int iconSz = (int) (46f * d);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSz, iconSz);
                ilp.bottomMargin = (int) (10f * d);
                card.addView(powerIcon, ilp);
            } else {
                TextView tvIcon = new TextView(this);
                tvIcon.setText(item.icon);
                tvIcon.setTextSize(34f);
                tvIcon.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                ilp.bottomMargin = (int) (10f * d);
                card.addView(tvIcon, ilp);
            }

            TextView tvLabel = new TextView(this);
            tvLabel.setText(item.label);
            tvLabel.setTextColor(Color.parseColor("#E6EDF3"));
            tvLabel.setTextSize(16f);
            tvLabel.setTypeface(null, Typeface.BOLD);
            tvLabel.setGravity(Gravity.CENTER);
            tvLabel.setSingleLine(true);
            tvLabel.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(tvLabel);

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    v.setAlpha(0.55f);
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            v.setAlpha(1.0f);
                        }
                    }, 180L);
                    sendAudioCommand("shortcut", item.id);
                    if (!"shutdown".equals(item.id)) {
                        scheduleAutoReturnToHome();
                    }
                }
            });

            row.addView(card, clp);
        }

        int rem = shortcuts.size() % cols;
        if (rem != 0 && row != null) {
            for (int k = rem; k < cols; k++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, cardH, 1f);
                if (k != cols - 1) {
                    slp.rightMargin = gap;
                }
                row.addView(spacer, slp);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (mainPager != null && mainPager.getCurrentPage() != 0) {
            mainPager.setPage(0, true);
            return;
        }
        if (appLauncherPanel != null && appLauncherPanel.getVisibility() == View.VISIBLE) {
            appLauncherPanel.hideAnimated();
            return;
        }
        if (audioOutputPanel != null && audioOutputPanel.getVisibility() == View.VISIBLE) {
            audioOutputPanel.hideAnimated();
            return;
        }
        super.onBackPressed();
    }

    private int getUsageColor(int percent, String defaultHex) {
        if (percent >= 85) {
            return Color.parseColor("#FF5A5F");
        }
        return Color.parseColor(defaultHex);
    }

    private void showWaitingState() {
        layoutWaiting.setVisibility(View.VISIBLE);
        applyAudioVisualState(currentVolume, currentMuted, false);
        tvStatus.setText("B A Ğ L A N T I   Y O K");
        tvStatus.setTextColor(getResources().getColor(R.color.status_warn));
        viewStatusDot.setBackgroundResource(R.drawable.status_dot_warn);
    }

    private int clampPercent(int value) {
        if (value < 0) {
            return -1;
        }
        return Math.min(value, 100);
    }

    private void updateBatteryUi(Intent intent) {
        if (intent == null || tvBattery == null) {
            return;
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        if (level < 0 || scale <= 0) {
            tvBattery.setText("Pil --%");
            return;
        }
        int pct = Math.max(0, Math.min(100, (level * 100) / scale));
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        tvBattery.setText(charging ? ("Pil %" + pct + " ⚡") : ("Pil %" + pct));

        if (pct <= 20 && !charging) {
            tvBattery.setTextColor(getResources().getColor(R.color.status_warn));
        } else if (pct < 50 && !charging) {
            tvBattery.setTextColor(getResources().getColor(R.color.temp_warm));
        } else {
            tvBattery.setTextColor(getResources().getColor(R.color.status_ok));
        }
    }

    private void lockTabletNow() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(this, PcAdminReceiver.class);
        if (dpm != null && dpm.isAdminActive(admin)) {
            dpm.lockNow();
        } else {
            Toast.makeText(this, "Ekranı kilitlemek için Cihaz Yöneticisi izni verin.", Toast.LENGTH_SHORT).show();
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin);
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_explain));
            startActivity(intent);
        }
    }

    private void applyTheme() {
        int themeId = Prefs.getThemeId(this);
        int bgColor;
        int cardColor;
        int borderColor;
        int trackColor;
        int waitingColor;

        if (themeId == Prefs.THEME_AMOLED) {
            bgColor = Color.parseColor("#000000");
            cardColor = Color.parseColor("#0A0D12");
            borderColor = Color.parseColor("#1E242E");
            trackColor = Color.parseColor("#181D26");
            waitingColor = Color.parseColor("#EE000000");
        } else if (themeId == Prefs.THEME_MIDNIGHT) {
            bgColor = Color.parseColor("#06101E");
            cardColor = Color.parseColor("#0D1B2E");
            borderColor = Color.parseColor("#1B314E");
            trackColor = Color.parseColor("#172A45");
            waitingColor = Color.parseColor("#EE06101E");
        } else if (themeId == Prefs.THEME_CRIMSON) {
            bgColor = Color.parseColor("#12090C");
            cardColor = Color.parseColor("#1C0F13");
            borderColor = Color.parseColor("#381D24");
            trackColor = Color.parseColor("#2B171D");
            waitingColor = Color.parseColor("#EE12090C");
        } else if (themeId == Prefs.THEME_EMERALD) {
            bgColor = Color.parseColor("#07140F");
            cardColor = Color.parseColor("#0E2119");
            borderColor = Color.parseColor("#1D4233");
            trackColor = Color.parseColor("#163327");
            waitingColor = Color.parseColor("#EE07140F");
        } else if (themeId == Prefs.THEME_PURPLE) {
            bgColor = Color.parseColor("#100A1C");
            cardColor = Color.parseColor("#1A112E");
            borderColor = Color.parseColor("#322254");
            trackColor = Color.parseColor("#261A40");
            waitingColor = Color.parseColor("#EE100A1C");
        } else if (themeId == Prefs.THEME_AMBER) {
            bgColor = Color.parseColor("#141008");
            cardColor = Color.parseColor("#211A0D");
            borderColor = Color.parseColor("#3F3118");
            trackColor = Color.parseColor("#302512");
            waitingColor = Color.parseColor("#EE141008");
        } else if (themeId == Prefs.THEME_ICE) {
            bgColor = Color.parseColor("#09131A");
            cardColor = Color.parseColor("#11212D");
            borderColor = Color.parseColor("#1F3B4E");
            trackColor = Color.parseColor("#172D3C");
            waitingColor = Color.parseColor("#EE09131A");
        } else {
            bgColor = Color.parseColor("#080C12");
            cardColor = Color.parseColor("#121821");
            borderColor = Color.parseColor("#1E2733");
            trackColor = Color.parseColor("#1E2838");
            waitingColor = Color.parseColor("#EE080C12");
        }

        rootContainer.setBackgroundColor(bgColor);
        layoutWaiting.setBackgroundColor(waitingColor);
        ringCpu.setTrackColor(trackColor);
        ringGpu.setTrackColor(trackColor);
        ringRam.setTrackColor(trackColor);
        ringDisk.setTrackColor(trackColor);

        applyCardStyle(cardCpu, cardColor, borderColor);
        applyCardStyle(cardGpu, cardColor, borderColor);
        applyCardStyle(cardRam, cardColor, borderColor);
        applyCardStyle(cardDisk, cardColor, borderColor);
        applyCardStyle(cardStatus, cardColor, borderColor);
        applyCardStyle(cardAudio, cardColor, borderColor);
        applyCardStyle(tvBattery, cardColor, borderColor);
        applyCardStyle(btnTvDisplay, cardColor, borderColor);
        applyCardStyle(btnPcDisplay, cardColor, borderColor);
        applyCardStyle(btnLock, cardColor, borderColor);
    }

    private void updateDisplayTargetButtons(String target) {
        if (btnTvDisplay == null || btnPcDisplay == null) {
            return;
        }
        int activeColor = Color.parseColor("#2DD4BF");
        int inactiveColor = Color.parseColor("#7D8A99");
        boolean tvActive = "tv".equals(target) || "both".equals(target);
        boolean pcActive = "pc".equals(target) || "both".equals(target);
        btnTvDisplay.setTextColor(tvActive ? activeColor : inactiveColor);
        btnPcDisplay.setTextColor(pcActive ? activeColor : inactiveColor);
    }

    private void applyCardStyle(View view, int fillColor, int borderColor) {
        if (view == null) {
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(16f * d);
        gd.setColor(fillColor);
        gd.setStroke((int) Math.max(1f, d), borderColor);
        view.setBackground(gd);
    }

    private void sendAudioCommand(final String key, final Object value) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File ext = Environment.getExternalStorageDirectory();
                    File dir = new File(ext, "pcpanel");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File tmp = new File(ext, "pcpanel/cmd.json.tmp");
                    File target = new File(ext, "pcpanel/cmd.json");

                    JSONObject obj = new JSONObject();
                    obj.put("id", System.currentTimeMillis());
                    obj.put(key, value);

                    if (NetTransport.sendCommandHttp(MainActivity.this, obj)) {
                        return;
                    }

                    OutputStreamWriter writer = new OutputStreamWriter(
                            new FileOutputStream(tmp), "UTF-8");
                    writer.write(obj.toString());
                    writer.flush();
                    writer.close();

                    if (target.exists()) {
                        target.delete();
                    }
                    tmp.renameTo(target);
                } catch (Exception ignored) {
                }
            }
        }).start();
    }

    private String readFileContent(File file) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
                    if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void initAutoReturnBanner() {
        layoutAutoReturnBanner = findViewById(R.id.layoutAutoReturnBanner);
        tvAutoReturnText = (TextView) findViewById(R.id.tvAutoReturnText);
        btnAutoReturnNow = (Button) findViewById(R.id.btnAutoReturnNow);
        btnAutoReturnStay = (Button) findViewById(R.id.btnAutoReturnStay);
        pbAutoReturn = (ProgressBar) findViewById(R.id.pbAutoReturn);

        float d = getResources().getDisplayMetrics().density;
        if (layoutAutoReturnBanner != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(18f * d);
            bg.setColor(Color.parseColor("#F0111722"));
            bg.setStroke((int) Math.max(1f, d), Color.parseColor("#2DD4BF"));
            layoutAutoReturnBanner.setBackground(bg);
        }
        if (btnAutoReturnNow != null) {
            GradientDrawable nowBg = new GradientDrawable();
            nowBg.setCornerRadius(12f * d);
            nowBg.setColor(Color.parseColor("#2DD4BF"));
            btnAutoReturnNow.setBackground(nowBg);
            btnAutoReturnNow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cancelAutoReturnBanner(true);
                    if (mainPager != null) {
                        mainPager.setPage(0, true);
                    }
                }
            });
        }
        if (btnAutoReturnStay != null) {
            GradientDrawable stayBg = new GradientDrawable();
            stayBg.setCornerRadius(12f * d);
            stayBg.setColor(Color.parseColor("#1E2733"));
            btnAutoReturnStay.setBackground(stayBg);
            btnAutoReturnStay.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    idleSuppressedOnCurrentPage = true;
                    cancelAutoReturnBanner(true);
                }
            });
        }
    }

    private void scheduleAutoReturnToHome() {
        if (mainPager == null || mainPager.getCurrentPage() == 0 || layoutAutoReturnBanner == null) {
            return;
        }
        cancelAutoReturnAnimator();

        final float d = getResources().getDisplayMetrics().density;
        layoutAutoReturnBanner.animate().cancel();
        layoutAutoReturnBanner.setVisibility(View.VISIBLE);
        layoutAutoReturnBanner.setAlpha(0f);
        layoutAutoReturnBanner.setTranslationY(24f * d);
        layoutAutoReturnBanner.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(null)
                .start();

        if (pbAutoReturn != null) {
            pbAutoReturn.setProgress(1000);
        }
        if (tvAutoReturnText != null) {
            tvAutoReturnText.setText("Ana sayfaya dönülüyor • 10 sn");
        }

        autoReturnAnimator = ValueAnimator.ofInt(1000, 0);
        autoReturnAnimator.setDuration(AUTO_RETURN_DELAY_MS);
        autoReturnAnimator.setInterpolator(new LinearInterpolator());
        autoReturnAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                int val = (Integer) animation.getAnimatedValue();
                if (pbAutoReturn != null) {
                    pbAutoReturn.setProgress(val);
                }
                if (tvAutoReturnText != null) {
                    int secLeft = (int) Math.ceil((val * AUTO_RETURN_DELAY_MS) / 1000000.0);
                    if (secLeft < 1) {
                        secLeft = 1;
                    }
                    tvAutoReturnText.setText("Ana sayfaya dönülüyor • " + secLeft + " sn");
                }
            }
        });
        autoReturnAnimator.addListener(new AnimatorListenerAdapter() {
            private boolean wasCancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                wasCancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (wasCancelled) {
                    return;
                }
                cancelAutoReturnBanner(true);
                if (mainPager != null && mainPager.getCurrentPage() != 0) {
                    mainPager.setPage(0, true);
                }
            }
        });
        autoReturnAnimator.start();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (mainPager != null
                    && mainPager.getCurrentPage() != 0
                    && !idleSuppressedOnCurrentPage
                    && (layoutAutoReturnBanner == null
                            || layoutAutoReturnBanner.getVisibility() != View.VISIBLE)) {
                resetIdleAutoReturnTimer();
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void resetIdleAutoReturnTimer() {
        if (handler == null) {
            return;
        }
        handler.removeCallbacks(idleAutoReturnRunnable);
        if (mainPager != null && mainPager.getCurrentPage() != 0 && !idleSuppressedOnCurrentPage && !isSleepState) {
            handler.postDelayed(idleAutoReturnRunnable, IDLE_AUTO_RETURN_MS);
        }
    }

    private void cancelAutoReturnAnimator() {
        if (handler != null) {
            handler.removeCallbacks(idleAutoReturnRunnable);
        }
        if (autoReturnAnimator != null) {
            autoReturnAnimator.cancel();
            autoReturnAnimator = null;
        }
    }

    private void cancelAutoReturnBanner(boolean animate) {
        cancelAutoReturnAnimator();
        if (layoutAutoReturnBanner == null || layoutAutoReturnBanner.getVisibility() != View.VISIBLE) {
            return;
        }
        layoutAutoReturnBanner.animate().cancel();
        if (!animate) {
            layoutAutoReturnBanner.setVisibility(View.GONE);
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        layoutAutoReturnBanner.animate()
                .alpha(0f)
                .translationY(18f * d)
                .setDuration(180L)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (layoutAutoReturnBanner != null) {
                            layoutAutoReturnBanner.setVisibility(View.GONE);
                        }
                    }
                })
                .start();
    }
}
