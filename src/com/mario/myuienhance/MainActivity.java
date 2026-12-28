package com.mario.myuienhance;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.mario.myuienhance.callrec.CallRecConfig;
import com.mario.myuienhance.callrec.RecordingStore;
import com.mario.myuienhance.callrec.ShareFileProvider;
import com.mario.myuienhance.camera.MotoLivePhotoHook;
import com.mario.myuienhance.camstab.CameraTestActivity;
import com.mario.myuienhance.camstab.GyroStabilizerEngine;
import com.mario.myuienhance.camstab.StabConfig;
import com.mario.myuienhance.fcm.FcmConfig;
import com.mario.myuienhance.island.IslandConfig;
import com.mario.myuienhance.notes.MntcCodec;
import com.mario.myuienhance.notes.NotesConfig;
import com.mario.myuienhance.notes.TodoCache;
import com.mario.myuienhance.notes.TodoWidgetProvider;
import com.mario.myuienhance.screenshot.SwipeConfig;
import com.mario.myuienhance.screenshot.SystemEnhanceConfig;
import com.mario.myuienhance.systemui.PinUnlockHook;
import com.mario.myuienhance.ui.IosUi;
import com.xiaodi.tripsync.TripModel;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * myui系统增强 - 统一控制中心
 * 作者: Mario
 */
public class MainActivity extends Activity {
    private static final String VERSION = "1.7.0";
    private static final String SYNC_ONCE = "/data/adb/tripsync/sync-once.sh";
    private static final int TAB_COUNT = 9;
    private static final String[] MODULE_TITLES = new String[] {
            "灵动岛", "锁屏直进", "实况相机", "行程同步", "Moto 笔记",
            "推送增强", "截屏增强", "通话录音", "相机防抖"
    };
    private static final String[] CAM_STAB_TARGET_PKGS = new String[] {
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.eg.android.AlipayGphone",
            "com.motorola.camera5"
    };

    private IosUi.IosTheme iosTheme;
    private View homePage;
    private LinearLayout detailContainer;
    private TextView detailNavTitle;
    private boolean inDetailView = false;
    private TextView homeHealthTitle;
    private TextView homeHealthSub;
    private final IosUi.IosSwitch[] homeCardSwitches = new IosUi.IosSwitch[TAB_COUNT];
    private final TextView[] homeCardSubs = new TextView[TAB_COUNT];
    private LinearLayout pinLenRowContainer;
    private LinearLayout camStabFsRowContainer;

    private IslandConfig islandConfig;
    private NotesConfig notesConfig;
    private FcmConfig fcmConfig;
    private SwipeConfig swipeConfig;
    private SystemEnhanceConfig sysEnhanceConfig;
    private CallRecConfig callRecConfig;
    private StabConfig stabConfig;
    private SharedPreferences camPrefs;
    private SharedPreferences pinPrefs;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver pongReceiver;
    private boolean islandActive = false;
    private boolean pinHookActive = false;
    private boolean notesHookActive = false;
    private boolean fcmHookActive = false;
    private boolean swipeHookActive = false;
    private boolean swipeMonitorReady = false;
    private boolean swipeNativeEnabled = true;
    private int swipeCount = 0;
    private int swipeBlockedHoldCount = 0;
    private String swipeLastTriggerInfo = "尚无记录";
    private boolean sysEnhanceHookActive = false;
    private int secureBypassCount = 0;
    private int notesWakeCount = 0;
    private String lastNotesWakeInfo = "等待系统框架回报";
    private boolean autoWakeTriedThisSession = false;

    private int activeTab = 0; // 0=灵动岛, 1=锁屏, 2=实况, 3=行程, 4=笔记, 5=推送, 6=截屏, 7=录音, 8=防抖
    private final TextView[] tabBtns = new TextView[TAB_COUNT];
    private final View[] tabPages = new View[TAB_COUNT];
    private TextView checkUpdateBtn;
    private boolean checkingUpdate = false;
    private UpdateChecker.ReleaseInfo cachedReleaseInfo;

    // Island tab refs
    private LinearLayout islandStatusCard;
    private TextView islandStatusTitle;
    private TextView islandStatusSub;

    // Lockscreen PIN tab refs
    private LinearLayout pinStatusCard;
    private TextView pinStatusTitle;
    private TextView pinStatusSub;
    private boolean pinAutoEnabled = true;
    private int pinLengthMode = 0;
    private final TextView[] pinLenBtns = new TextView[4];
    private final int[] pinLenValues = new int[] { 0, 4, 6, 8 };

    // TripSync tab refs
    private TextView syncButton;
    private TextView tripDaemonBadge;

    // Notes tab refs
    private LinearLayout notesStatusCard;
    private TextView notesStatusTitle;
    private TextView notesStatusSub;
    private TextView todoSummaryTv;
    private LinearLayout todoPreviewList;

    // FCM + HMS unified push tab refs
    private LinearLayout fcmStatusCard;
    private TextView fcmStatusTitle;
    private TextView fcmStatusSub;
    private TextView fcmMetricsTv;
    private TextView hmsStatusSummaryTv;
    private TextView hmsScanCountTv;
    private TextView hmsBrowseBtn;
    private TextView fcmAllowSummaryTv;
    private LinearLayout fcmScannedListContainer;
    private TextView guardProtectSummaryTv;
    private List<AppChoice> lastScannedFcmApps = new ArrayList<>();
    private List<HmsAppChoice> lastScannedHmsApps = new ArrayList<>();
    private boolean pushScanRunning = false;
    private boolean fcmCnGmsStripped = false;
    private int fcmWakeCount = 0;
    private int fcmDgBlockCount = 0;
    private int fcmHmsBypassCount = 0;
    private int fcmHeartbeatCount = 0;
    private String fcmLastWakeInfo = "尚无记录";
    private String fcmLastDgBlockInfo = "尚无记录";
    private String fcmLastHmsBypassInfo = "尚无记录";

    // Screenshot + FLAG_SECURE tab refs
    private LinearLayout screenshotStatusCard;
    private TextView screenshotStatusTitle;
    private TextView screenshotStatusSub;
    private TextView screenshotMetricsTv;

    // WeChat Call Recorder tab refs
    private LinearLayout callRecStatusCard;
    private TextView callRecStatusTitle;
    private TextView callRecStatusSub;
    private TextView callRecTelemetryTv;
    private TextView callRecManualBtn;
    private LinearLayout callRecPlayerCard;
    private TextView callRecPlayerTitle;
    private TextView callRecPlayerTime;
    private TextView callRecPlayerPlayPauseBtn;
    private SeekBar callRecPlayerSeek;
    private TextView callRecListCountTv;
    private LinearLayout callRecListContainer;
    private TextView btnRecFmtM4a, btnRecFmtWav;
    private TextView btnRecChMono, btnRecChStereo;
    private TextView btnRecSrcAuto, btnRecSrcVr, btnRecSrcMic, btnRecSrcRaw;
    private boolean callRecHookActive = false;
    private boolean callRecLiveRecording = false;
    private MediaPlayer callRecMediaPlayer;
    private String callRecPlayingFile;
    private boolean callRecUserSeeking = false;

    // Camera Stabilizer tab refs
    private LinearLayout camStabStatusCard;
    private TextView camStabStatusTitle;
    private TextView camStabStatusSub;
    private TextView camStabGyroLiveTv;
    private TextView camStabHookSummaryTv;
    private TextView camStabFastShutterValTv;
    private final TextView[] camStabFsBtns = new TextView[3];
    private final StringBuilder camStabPongLog = new StringBuilder();
    private int camStabPongCount = 0;
    private boolean camStabGyroAcquired = false;
    private final Runnable camStabGyroTicker = new Runnable() {
        @Override public void run() {
            if (activeTab == 8 && camStabGyroAcquired && camStabGyroLiveTv != null) {
                float dps = GyroStabilizerEngine.get().getAngularSpeedDps();
                boolean steady = dps <= stabConfig.steadyThresholdDps;
                camStabGyroLiveTv.setText(String.format(Locale.US,
                        "实时陀螺仪抖动：%.1f °/s  (%s · 阈值 %d °/s)",
                        dps, steady ? "当前稳态，快门可直拍" : "检测到抖动，稳手快门将缓冲避抖",
                        stabConfig.steadyThresholdDps));
                camStabGyroLiveTv.setTextColor(steady ? 0xFF6EE7B7 : 0xFFFBBF24);
                handler.postDelayed(this, 100L);
            }
        }
    };
    private final Runnable callRecPollTicker = new Runnable() {
        @Override public void run() {
            if (callRecLiveRecording) {
                sendCallRecCmd(CallRecConfig.CMD_PING, false);
                handler.postDelayed(this, 1000L);
            }
        }
    };
    private final Runnable callRecPlayerTicker = new Runnable() {
        @Override public void run() {
            if (callRecMediaPlayer != null) {
                try {
                    if (callRecMediaPlayer.isPlaying()) {
                        int pos = callRecMediaPlayer.getCurrentPosition();
                        int dur = Math.max(1, callRecMediaPlayer.getDuration());
                        if (!callRecUserSeeking) {
                            callRecPlayerSeek.setMax(dur);
                            callRecPlayerSeek.setProgress(pos);
                        }
                        callRecPlayerTime.setText(formatMs(pos) + " / " + formatMs(dur));
                        handler.postDelayed(this, 250L);
                    }
                } catch (Throwable ignored) {}
            }
        }
    };

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        iosTheme = IosUi.IosTheme.from(this);
        islandConfig = IslandConfig.load(this);
        notesConfig = NotesConfig.load(this);
        fcmConfig = FcmConfig.loadApp(this);
        swipeConfig = SwipeConfig.load(this);
        sysEnhanceConfig = SystemEnhanceConfig.loadApp(this);
        callRecConfig = CallRecConfig.fromPrefs(this);
        stabConfig = StabConfig.loadFromApp(this);
        camPrefs = getSharedPreferences(MotoLivePhotoHook.PREFS_NAME, MODE_PRIVATE);
        pinPrefs = getSharedPreferences(PinUnlockHook.PREFS_NAME, MODE_PRIVATE);
        pinAutoEnabled = pinPrefs.getBoolean(PinUnlockHook.KEY_ENABLED, true);
        pinLengthMode = pinPrefs.getInt(PinUnlockHook.KEY_LENGTH_MODE, 0);

        getWindow().getDecorView().setBackgroundColor(iosTheme.bg);

        final FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(iosTheme.bg);

        // Apply Android 15/16 edge-to-edge system bar & cutout insets cleanly
        outer.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                } else {
                    v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                }
                return insets;
            }
        });

        // 1. Apple Control-Center / Shortcuts style Home Dashboard
        homePage = buildHomeOverview();
        outer.addView(homePage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Detail Page Container (Sticky iOS NavBar + InsetGrouped Module Detail)
        detailContainer = new LinearLayout(this);
        detailContainer.setOrientation(LinearLayout.VERTICAL);
        detailContainer.setBackgroundColor(iosTheme.bg);
        detailContainer.setVisibility(View.GONE);

        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER_VERTICAL);
        navBar.setBackgroundColor(iosTheme.navBg);
        navBar.setPadding(dp(10), dp(10), dp(12), dp(10));

        TextView backBtn = new TextView(this);
        backBtn.setText("‹ 首页");
        backBtn.setTextColor(iosTheme.accent);
        backBtn.setTextSize(15.5f);
        backBtn.setTypeface(Typeface.DEFAULT_BOLD);
        backBtn.setPadding(dp(6), dp(6), dp(12), dp(6));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { backToHome(); }
        });
        navBar.addView(backBtn);

        detailNavTitle = new TextView(this);
        detailNavTitle.setText("MYUI 增强");
        detailNavTitle.setTextColor(iosTheme.fg);
        detailNavTitle.setTextSize(16.5f);
        detailNavTitle.setTypeface(Typeface.DEFAULT_BOLD);
        detailNavTitle.setGravity(Gravity.CENTER);
        navBar.addView(detailNavTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView refreshBtn = new TextView(this);
        refreshBtn.setText("刷新");
        refreshBtn.setTextColor(iosTheme.accent);
        refreshBtn.setTextSize(14f);
        refreshBtn.setPadding(dp(12), dp(6), dp(6), dp(6));
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                selectTab(activeTab);
                Toast.makeText(MainActivity.this, "已刷新状态", Toast.LENGTH_SHORT).show();
            }
        });
        navBar.addView(refreshBtn);
        detailContainer.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View navSep = new View(this);
        navSep.setBackgroundColor(iosTheme.sep);
        detailContainer.addView(navSep, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f))));

        FrameLayout contentFrame = new FrameLayout(this);
        tabPages[0] = buildIslandTab();
        tabPages[1] = buildLockscreenTab();
        tabPages[2] = buildCameraTab();
        tabPages[3] = buildTripSyncTab();
        tabPages[4] = buildNotesTab();
        tabPages[5] = buildFcmTab();
        tabPages[6] = buildScreenshotTab();
        tabPages[7] = buildCallRecTab();
        tabPages[8] = buildCamStabTab();
        for (View p : tabPages) {
            contentFrame.addView(p, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        detailContainer.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(detailContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(outer);
        outer.requestApplyInsets();
        applySystemBarAppearance();
        registerPongReceiver();
        syncHomeCardsUi();

        if (getIntent() != null && getIntent().hasExtra("open_tab")) {
            int initTab = getIntent().getIntExtra("open_tab", 0);
            if (initTab >= 0 && initTab < TAB_COUNT) {
                openDetailPage(initTab, false);
            }
        }
        triggerUpdateCheck(true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasExtra("open_tab")) {
            int t = intent.getIntExtra("open_tab", 0);
            if (t >= 0 && t < TAB_COUNT) openDetailPage(t, true);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (inDetailView) {
            backToHome();
        } else {
            super.onBackPressed();
        }
    }

    private View buildHomeOverview() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(30));
        scroll.addView(root);

        // iOS Large Title Row with Plan C Ceramic M Icon
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = dp(14);

        ImageView logoIv = new ImageView(this);
        logoIv.setImageResource(R.drawable.ic_launcher);
        logoIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoIv.setElevation(dp(2));
        LinearLayout.LayoutParams lgLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        lgLp.rightMargin = dp(11);
        titleRow.addView(logoIv, lgLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView appTitle = new TextView(this);
        appTitle.setText("MYUI 增强");
        appTitle.setTextColor(iosTheme.fg);
        appTitle.setTextSize(25f);
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(appTitle);

        TextView authorTag = new TextView(this);
        authorTag.setText("v" + VERSION + " · 作者 Mario");
        authorTag.setTextColor(iosTheme.sub);
        authorTag.setTextSize(12f);
        titleCol.addView(authorTag);
        titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        checkUpdateBtn = new TextView(this);
        checkUpdateBtn.setText("检查更新");
        checkUpdateBtn.setTextSize(12.5f);
        checkUpdateBtn.setTypeface(Typeface.DEFAULT_BOLD);
        checkUpdateBtn.setPadding(dp(13), dp(8), dp(13), dp(8));
        checkUpdateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { triggerUpdateCheck(false); }
        });
        refreshUpdateBtnStyle();
        titleRow.addView(checkUpdateBtn);
        root.addView(titleRow, trLp);

        // Apple Health-style Live Status Banner
        LinearLayout healthCard = IosUi.makeIosCard(this, iosTheme);
        healthCard.setOrientation(LinearLayout.HORIZONTAL);
        healthCard.setGravity(Gravity.CENTER_VERTICAL);
        healthCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        healthCard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pingAllHooksForHome();
                Toast.makeText(MainActivity.this, "正在刷新所有模块在线状态…", Toast.LENGTH_SHORT).show();
            }
        });

        IosUi.IosIconBadge checkBadge = new IosUi.IosIconBadge(this, IosUi.ICON_CHECK, 0xFF34D399, 0xFF16A34A, 38);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        cbLp.rightMargin = dp(12);
        healthCard.addView(checkBadge, cbLp);

        LinearLayout hCol = new LinearLayout(this);
        hCol.setOrientation(LinearLayout.VERTICAL);
        homeHealthTitle = new TextView(this);
        homeHealthTitle.setText("LSPosed 系统增强运行中");
        homeHealthTitle.setTextColor(iosTheme.fg);
        homeHealthTitle.setTextSize(14.5f);
        homeHealthTitle.setTypeface(Typeface.DEFAULT_BOLD);
        hCol.addView(homeHealthTitle);

        homeHealthSub = new TextView(this);
        homeHealthSub.setText("9 / 9 项模块就绪 · 点此刷新状态");
        homeHealthSub.setTextColor(iosTheme.sub);
        homeHealthSub.setTextSize(12f);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsLp.topMargin = dp(2);
        hCol.addView(homeHealthSub, hsLp);
        healthCard.addView(hCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(iosTheme.green);
        dot.setBackground(dotBg);
        healthCard.addView(dot, new LinearLayout.LayoutParams(dp(9), dp(9)));
        root.addView(healthCard);

        // Section Label Row
        LinearLayout secRow = new LinearLayout(this);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        secRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(4);
        srLp.bottomMargin = dp(8);
        srLp.leftMargin = dp(4);
        srLp.rightMargin = dp(4);
        TextView secL = new TextView(this);
        secL.setText("核心增强模块");
        secL.setTextColor(iosTheme.sub);
        secL.setTextSize(12.5f);
        secL.setTypeface(Typeface.DEFAULT_BOLD);
        secRow.addView(secL, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView secR = new TextView(this);
        secR.setText("点卡片进设置 · 点开关启停");
        secR.setTextColor(iosTheme.muted);
        secR.setTextSize(11.5f);
        secRow.addView(secR);
        root.addView(secRow, srLp);

        // Featured Full-width Card: 相机防抖 (idx=8)
        root.addView(buildHomeFeaturedCard(8, "相机防抖", "五层防抖 · 微信全版本通用",
                IosUi.ICON_CAMSTAB, 0xFF38BDF8, 0xFF0284C7, stabConfig.enabled,
                new IosUi.IosSwitch.OnCheckedListener() {
                    @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                        stabConfig.enabled = v;
                        pushCamStabConfig();
                        syncHomeCardsUi();
                    }
                }));

        // 2-Column Apple Control-Center Grid (4 rows x 2 cols = 8 cards)
        root.addView(makeHomeGridRow(
                buildHomeGridCard(0, "灵动岛", "挖孔胶囊 · 120Hz", IosUi.ICON_ISLAND, 0xFF818CF8, 0xFF4F46E5,
                        true, islandConfig.enabled, new IosUi.IosSwitch.OnCheckedListener() {
                            @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                                islandConfig.enabled = v;
                                pushIslandConfig();
                                syncHomeCardsUi();
                            }
                        }),
                buildHomeGridCard(1, "锁屏直进", "4位 PIN 免确认", IosUi.ICON_PIN, 0xFFFBBF24, 0xFFF97316,
                        true, pinAutoEnabled, new IosUi.IosSwitch.OnCheckedListener() {
                            @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                                pinAutoEnabled = v;
                                pushPinConfig();
                                syncHomeCardsUi();
                            }
                        })
        ));

        root.addView(makeHomeGridRow(
                buildHomeGridCard(2, "实况相机", "动态照片 · 全焦段", IosUi.ICON_LIVECAM, 0xFFFB7185, 0xFFE11D48,
                        true, camPrefs.getBoolean("live_photo_enabled", true), new IosUi.IosSwitch.OnCheckedListener() {
                            @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                                pushCameraConfig(v, camPrefs.getInt("pre_capture_ds", 15), camPrefs.getInt("post_capture_ds", 15));
                                syncHomeCardsUi();
                            }
                        }),
                buildHomeGridCard(3, "行程同步", "12306 / 航旅纵横", IosUi.ICON_TRIP, 0xFF34D399, 0xFF059669,
                        false, true, null)
        ));

        root.addView(makeHomeGridRow(
                buildHomeGridCard(4, "Moto 笔记", "开机唤醒 · 2×2待办", IosUi.ICON_NOTES, 0xFFFACC15, 0xFFCA8A04,
                        true, sysEnhanceConfig.autoWakeNotesOnBoot, new IosUi.IosSwitch.OnCheckedListener() {
                            @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                                sysEnhanceConfig.autoWakeNotesOnBoot = v;
                                pushSysEnhanceConfig();
                                syncHomeCardsUi();
                            }
                        }),
                buildHomeGridCard(5, "推送增强", "FCM + HMS 秒推", IosUi.ICON_PUSH, 0xFF22D3EE, 0xFF0891B2,
                        true, fcmConfig.fcmEnabled, new IosUi.IosSwitch.OnCheckedListener() {
                            @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                                fcmConfig.fcmEnabled = v;
                                pushFcmConfig();
                                syncHomeCardsUi();
                            }
                        })
        ));

        root.addView(makeHomeGridRow(
                buildHomeGridCard(6, "截屏增强", "三指下拉 · 去黑屏", IosUi.ICON_SHOT, 0xFF6366F1, 0xFF4338CA,
                        true, swipeConfig.enabled, new IosUi.IosSwitch.OnCheckedListener() {
                            @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                                swipeConfig.enabled = v;
                                pushSwipeConfig();
                                syncHomeCardsUi();
                            }
                        }),
                buildHomeGridCard(7, "通话录音", "系统级双向 · 零注入", IosUi.ICON_CALLREC, 0xFFF87171, 0xFFDC2626,
                        true, callRecConfig.enabled, new IosUi.IosSwitch.OnCheckedListener() {
                            @Override public void onCheckedChanged(IosUi.IosSwitch sw, boolean v) {
                                callRecConfig.enabled = v;
                                saveAndSyncCallRec();
                                syncHomeCardsUi();
                            }
                        })
        ));

        return scroll;
    }

    private LinearLayout buildHomeFeaturedCard(final int idx, String title, String sub,
                                               int iconType, int cStart, int cEnd,
                                               boolean checked, IosUi.IosSwitch.OnCheckedListener toggleListener) {
        LinearLayout card = IosUi.makeIosCard(this, iosTheme);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDetailPage(idx, true); }
        });

        IosUi.IosIconBadge badge = new IosUi.IosIconBadge(this, iconType, cStart, cEnd, 42);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        bLp.rightMargin = dp(12);
        card.addView(badge, bLp);

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topLine = new LinearLayout(this);
        topLine.setOrientation(LinearLayout.HORIZONTAL);
        topLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(iosTheme.fg);
        tTv.setTextSize(15.5f);
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        topLine.addView(tTv);

        TextView newPill = new TextView(this);
        newPill.setText("NEW");
        newPill.setTextColor(0xFFFFFFFF);
        newPill.setTextSize(9.5f);
        newPill.setTypeface(Typeface.DEFAULT_BOLD);
        newPill.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable nBg = new GradientDrawable();
        nBg.setCornerRadius(dp(8));
        nBg.setColor(iosTheme.accent);
        newPill.setBackground(nBg);
        LinearLayout.LayoutParams npLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        npLp.leftMargin = dp(7);
        topLine.addView(newPill, npLp);
        copy.addView(topLine);

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(iosTheme.sub);
        sTv.setTextSize(12f);
        sTv.setSingleLine(true);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        copy.addView(sTv, sLp);
        homeCardSubs[idx] = sTv;
        card.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        IosUi.IosSwitch sw = new IosUi.IosSwitch(this, iosTheme, false);
        sw.setCheckedSilent(checked);
        sw.setOnCheckedListener(toggleListener);
        homeCardSwitches[idx] = sw;
        card.addView(sw);
        return card;
    }

    private LinearLayout buildHomeGridCard(final int idx, String title, String sub,
                                           int iconType, int cStart, int cEnd,
                                           boolean hasSwitch, boolean checked,
                                           IosUi.IosSwitch.OnCheckedListener toggleListener) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(13), dp(13), dp(13), dp(13));
        card.setBackground(IosUi.cardDrawable(this, iosTheme, iosTheme.card, 18f));
        if (!iosTheme.dark) card.setElevation(dp(1.5f));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDetailPage(idx, true); }
        });

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        IosUi.IosIconBadge icon = new IosUi.IosIconBadge(this, iconType, cStart, cEnd, 36);
        top.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        if (hasSwitch) {
            IosUi.IosSwitch sw = new IosUi.IosSwitch(this, iosTheme, true);
            sw.setCheckedSilent(checked);
            sw.setOnCheckedListener(toggleListener);
            homeCardSwitches[idx] = sw;
            top.addView(sw);
        } else {
            TextView arrow = new TextView(this);
            arrow.setText("›");
            arrow.setTextColor(iosTheme.muted);
            arrow.setTextSize(20f);
            arrow.setPadding(dp(4), 0, dp(2), 0);
            top.addView(arrow);
        }
        card.addView(top);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(iosTheme.fg);
        tTv.setTextSize(14.5f);
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(11);
        card.addView(tTv, tLp);

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(iosTheme.sub);
        sTv.setTextSize(11.5f);
        sTv.setSingleLine(true);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        card.addView(sTv, sLp);
        homeCardSubs[idx] = sTv;
        return card;
    }

    private LinearLayout makeHomeGridRow(View left, View right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(10);
        row.setLayoutParams(rlp);

        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.rightMargin = dp(5);
        row.addView(left, llp);

        LinearLayout.LayoutParams rrlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rrlp.leftMargin = dp(5);
        row.addView(right, rrlp);
        return row;
    }

    private void openDetailPage(int idx, boolean animate) {
        if (idx < 0 || idx >= TAB_COUNT) return;
        inDetailView = true;
        if (detailNavTitle != null) detailNavTitle.setText(MODULE_TITLES[idx]);
        selectTab(idx);
        detailContainer.setVisibility(View.VISIBLE);
        if (animate) {
            detailContainer.setTranslationX(dp(56));
            detailContainer.setAlpha(0f);
            detailContainer.animate().translationX(0f).alpha(1f).setDuration(200L).start();
        } else {
            detailContainer.setTranslationX(0f);
            detailContainer.setAlpha(1f);
        }
    }

    private void backToHome() {
        inDetailView = false;
        stopCamStabGyroPreview();
        syncHomeCardsUi();
        detailContainer.animate().translationX(dp(48)).alpha(0f).setDuration(160L)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!inDetailView) {
                            detailContainer.setVisibility(View.GONE);
                            detailContainer.setTranslationX(0f);
                            detailContainer.setAlpha(1f);
                        }
                    }
                }).start();
    }

    private void syncHomeCardsUi() {
        boolean liveCamOn = camPrefs.getBoolean("live_photo_enabled", true);
        boolean[] states = new boolean[] {
                islandConfig.enabled, pinAutoEnabled, liveCamOn, true,
                sysEnhanceConfig.autoWakeNotesOnBoot, fcmConfig.fcmEnabled,
                swipeConfig.enabled, callRecConfig.enabled, stabConfig.enabled
        };
        String[] activeDescs = new String[] {
                islandActive ? "已激活 · 挖孔胶囊" : "挖孔胶囊 · 120Hz",
                pinHookActive ? "已激活 · 免按确认键" : "4位 PIN 免确认",
                "动态照片 · 全焦段",
                "12306 / 航旅纵横",
                notesHookActive ? "已连接 · 2×2 待办" : "开机唤醒 · 2×2待办",
                fcmHookActive ? "已激活 · FCM + HMS" : "FCM + HMS 秒推",
                swipeHookActive ? "已激活 · 三指+去黑屏" : "三指下拉 · 去黑屏",
                callRecHookActive ? "已激活 · 系统级内录" : "系统级双向 · 零注入",
                "五层防抖 · 微信全版本通用"
        };
        int onCount = 0;
        for (int i = 0; i < TAB_COUNT; i++) {
            if (states[i]) onCount++;
            if (homeCardSwitches[i] != null) homeCardSwitches[i].setCheckedSilent(states[i]);
            if (homeCardSubs[i] != null) {
                homeCardSubs[i].setText(states[i] ? activeDescs[i] : "已关闭");
            }
        }
        int onlineScopes = 0;
        if (islandActive || pinHookActive) onlineScopes++;
        if (fcmHookActive || sysEnhanceHookActive || callRecHookActive) onlineScopes++;
        if (swipeHookActive) onlineScopes++;
        if (notesHookActive) onlineScopes++;
        if (homeHealthSub != null) {
            homeHealthSub.setText(onCount + " / " + TAB_COUNT + " 项功能已启用"
                    + (onlineScopes > 0 ? (" · " + onlineScopes + " 组系统作用域在线") : " · 点此检测在线状态"));
        }
    }

    private void pingAllHooksForHome() {
        pingSystemUI();
        pingPinHook();
        pingNotesHook();
        pingFcmHook();
        pingSwipeHook();
        pingSysEnhanceHook();
        sendCallRecCmd(CallRecConfig.CMD_PING, false);
        checkTripDaemonAsync();
    }

    private void triggerUpdateCheck(final boolean silent) {
        if (checkingUpdate) return;
        checkingUpdate = true;
        if (!silent && checkUpdateBtn != null) {
            checkUpdateBtn.setText("检查中…");
        }
        UpdateChecker.checkLatestAsync(VERSION, new UpdateChecker.Callback() {
            @Override
            public void onResult(UpdateChecker.ReleaseInfo info) {
                checkingUpdate = false;
                if (isFinishing() || isDestroyed()) return;
                if (info.success) {
                    cachedReleaseInfo = info;
                }
                refreshUpdateBtnStyle();
                if (!silent) {
                    showUpdateResultDialog(info);
                }
            }
        });
    }

    private void refreshUpdateBtnStyle() {
        if (checkUpdateBtn == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        if (cachedReleaseInfo != null && cachedReleaseInfo.hasUpdate) {
            checkUpdateBtn.setText("有新版 " + cachedReleaseInfo.latestTag + " ●");
            checkUpdateBtn.setTextColor(0xFFFFFFFF);
            bg.setColor(iosTheme.orange);
        } else {
            checkUpdateBtn.setText("检查更新");
            checkUpdateBtn.setTextColor(iosTheme.accent);
            bg.setColor(iosTheme.card);
            bg.setStroke(Math.max(1, dp(0.5f)), iosTheme.stroke);
            if (!iosTheme.dark) checkUpdateBtn.setElevation(dp(1.5f));
        }
        checkUpdateBtn.setBackground(bg);
    }

    private void showUpdateResultDialog(final UpdateChecker.ReleaseInfo info) {
        if (info == null || !info.success) {
            String err = (info != null && info.errorMessage != null) ? info.errorMessage : "网络连接超时";
            new AlertDialog.Builder(this)
                    .setTitle("检查更新失败")
                    .setMessage("无法自动连接 GitHub Releases（" + err + "）。\n\n发布页地址：\n" + UpdateChecker.RELEASES_PAGE_URL)
                    .setPositiveButton("打开 GitHub 发布页", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            UpdateChecker.openUrlInBrowser(MainActivity.this, UpdateChecker.RELEASES_PAGE_URL);
                        }
                    })
                    .setNeutralButton("重试", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { triggerUpdateCheck(false); }
                    })
                    .setNegativeButton("关闭", null)
                    .show();
            return;
        }

        if (info.hasUpdate) {
            StringBuilder msg = new StringBuilder();
            msg.append("当前版本：v").append(info.currentVersion).append('\n');
            msg.append("最新版本：").append(info.latestTag);
            if (info.publishedAt != null && !info.publishedAt.isEmpty()) {
                msg.append("\n发布时间：").append(info.publishedAt);
            }
            if (info.releaseNotes != null && !info.releaseNotes.isEmpty()) {
                String notes = info.releaseNotes.length() > 800
                        ? info.releaseNotes.substring(0, 800) + "\n…"
                        : info.releaseNotes;
                msg.append("\n\n更新说明：\n").append(notes);
            }
            AlertDialog.Builder b = new AlertDialog.Builder(this)
                    .setTitle("发现新版本 " + info.latestTag)
                    .setMessage(msg.toString())
                    .setPositiveButton("打开 GitHub 发布页", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            UpdateChecker.openUrlInBrowser(MainActivity.this, info.htmlUrl);
                        }
                    })
                    .setNegativeButton("稍后再说", null);
            if (info.apkDownloadUrl != null && !info.apkDownloadUrl.isEmpty()) {
                b.setNeutralButton("直接下载 APK", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        UpdateChecker.openUrlInBrowser(MainActivity.this, info.apkDownloadUrl);
                    }
                });
            }
            b.show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("当前已是最新版本 ✓")
                    .setMessage("当前版本：v" + info.currentVersion
                            + "\nGitHub 最新版本：" + info.latestTag
                            + "\n\n发布页地址：\n" + UpdateChecker.RELEASES_PAGE_URL)
                    .setPositiveButton("打开 GitHub 发布页", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            UpdateChecker.openUrlInBrowser(MainActivity.this, info.htmlUrl);
                        }
                    })
                    .setNegativeButton("关闭", null)
                    .show();
        }
    }

    private void applySystemBarAppearance() {
        try {
            boolean isNight = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController ctrl = getWindow().getInsetsController();
                if (ctrl != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(isNight ? 0 : mask, mask);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void selectTab(int idx) {
        activeTab = idx;
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean sel = (i == idx);
            if (tabPages[i] != null) tabPages[i].setVisibility(sel ? View.VISIBLE : View.GONE);
        }
        if (idx == 0) pingSystemUI();
        if (idx == 1) pingPinHook();
        if (idx == 3) checkTripDaemonAsync();
        if (idx == 4) {
            pingSysEnhanceHook();
            pingNotesHook();
            refreshTodoPreview();
        }
        if (idx == 5) {
            pingFcmHook();
            refreshFcmListsSummary();
        }
        if (idx == 6) {
            pingSwipeHook();
            pingSysEnhanceHook();
        }
        if (idx == 7) {
            ensureNotifPermission();
            sendCallRecCmd(CallRecConfig.CMD_PING, false);
            refreshCallRecList();
        }
        if (idx == 8 && inDetailView) {
            startCamStabGyroPreview();
            probeCamStabHardware();
            pingCamStabTargets();
        } else {
            stopCamStabGyroPreview();
        }
    }

    // ==================== TAB 0: 灵动岛 ====================
    private View buildIslandTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        islandStatusCard = makeCard(0xFF1F2937);
        islandStatusTitle = new TextView(this);
        islandStatusTitle.setText("正在检测 SystemUI 灵动岛状态...");
        islandStatusTitle.setTextColor(0xFFFFFFFF);
        islandStatusTitle.setTextSize(15.5f);
        islandStatusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        islandStatusCard.addView(islandStatusTitle);

        islandStatusSub = new TextView(this);
        islandStatusSub.setText("请在 LSPosed 中启用「myui系统增强」并勾选「系统界面 (com.android.systemui)」。");
        islandStatusSub.setTextColor(0xCCFFFFFF);
        islandStatusSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        islandStatusCard.addView(islandStatusSub, slp);
        root.addView(islandStatusCard);

        root.addView(makeSectionHeader("实时效果预览（点击立即在挖孔处弹岛）"));
        LinearLayout testCard = makeCard(0x14808080);

        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(makeTestBtn("音乐岛", "music", 0xFF059669));
        r1.addView(makeTestBtn("秒表", "stopwatch", 0xFF0284C7));
        r1.addView(makeTestBtn("倒计时", "timer", 0xFFD97706));
        testCard.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(8);
        r2.addView(makeTestBtn("录音机", "record", 0xFFDC2626));
        r2.addView(makeTestBtn("外卖岛", "delivery", 0xFFEA580C));
        r2.addView(makeTestBtn("微信消息", "wechat", 0xFF16A34A));
        testCard.addView(r2, r2Lp);

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3Lp.topMargin = dp(8);
        r3.addView(makeTestBtn("快充动画", "charge", 0xFF10B981));
        r3.addView(makeTestBtn("蓝牙耳机", "buds", 0xFF2563EB));
        r3.addView(makeTestBtn("立即隐藏", "hide", 0xFF4B5563));
        testCard.addView(r3, r3Lp);
        root.addView(testCard);

        root.addView(makeSectionHeader("场景开关"));
        LinearLayout featCard = makeCard(0x14808080);
        addSwitch(featCard, "灵动岛总开关", islandConfig.enabled, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enabled = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "音乐 / 媒体播放胶囊（音波 + 切歌控制）", islandConfig.enableMusic, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableMusic = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "秒表 / 倒计时计时器（实时走表 + 快捷控制）", islandConfig.enableTimer, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableTimer = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "录音机实时胶囊（呼吸红点 + 计时 + 暂停/保存）", islandConfig.enableRecording, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableRecording = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "新消息弹岛（微信 / QQ / 短信等）", islandConfig.enableNotifications, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableNotifications = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "持续实时任务（外卖 / 打车 / 导航 / 通话）", islandConfig.enableOngoing, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableOngoing = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "插拔充电动画（TurboPower 闪充提示）", islandConfig.enableCharging, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableCharging = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "蓝牙耳机连接与电量弹窗", islandConfig.enableBluetooth, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableBluetooth = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "静音 / 震动 / 响铃切换提示", islandConfig.enableRinger, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.enableRinger = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "横屏游戏 / 视频时自动隐藏", islandConfig.hideInLandscape, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.hideInLandscape = v; pushIslandConfig(); }
        });
        addSwitch(featCard, "锁屏界面显示灵动岛", islandConfig.showOnLockscreen, new OnToggle() {
            public void onToggle(boolean v) { islandConfig.showOnLockscreen = v; pushIslandConfig(); }
        });
        root.addView(featCard);

        root.addView(makeSectionHeader("挖孔位置与尺寸微调（拖动即时生效）"));
        LinearLayout geoCard = makeCard(0x14808080);
        addSlider(geoCard, "收起胶囊宽度比例 (%)", 55, 100, islandConfig.widthScalePct, new OnSlide() {
            public void onSlide(int val) { islandConfig.widthScalePct = val; pushIslandConfig(); }
        });
        addSlider(geoCard, "顶部垂直偏移 (dp)", 0, 24, islandConfig.topMarginDp, new OnSlide() {
            public void onSlide(int val) { islandConfig.topMarginDp = val; pushIslandConfig(); }
        });
        addSlider(geoCard, "收起胶囊高度 (dp)", 24, 40, islandConfig.compactHeightDp, new OnSlide() {
            public void onSlide(int val) { islandConfig.compactHeightDp = val; pushIslandConfig(); }
        });
        addSlider(geoCard, "居中挖孔避让间距 (dp)", 24, 56, islandConfig.cutoutGapDp, new OnSlide() {
            public void onSlide(int val) { islandConfig.cutoutGapDp = val; pushIslandConfig(); }
        });
        addSlider(geoCard, "消息弹岛停留时长 (秒)", 2, 10, islandConfig.popupDurationSec, new OnSlide() {
            public void onSlide(int val) { islandConfig.popupDurationSec = val; pushIslandConfig(); }
        });

        TextView resetBtn = IosUi.makePillBtn(this, "恢复摩托罗拉挖孔推荐默认值",
                iosTheme.pillSecondaryBg, iosTheme.accent, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        islandConfig = new IslandConfig();
                        pushIslandConfig();
                        recreate();
                    }
                });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        geoCard.addView(resetBtn, rlp);
        root.addView(geoCard);

        return scroll;
    }

    // ==================== TAB 1: 锁屏增强 ====================
    private View buildLockscreenTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        pinStatusCard = makeCard(0xFF1F2937);
        pinStatusTitle = new TextView(this);
        pinStatusTitle.setText("正在检测锁屏 PIN 自动解锁状态...");
        pinStatusTitle.setTextColor(0xFFFFFFFF);
        pinStatusTitle.setTextSize(15.5f);
        pinStatusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        pinStatusCard.addView(pinStatusTitle);

        pinStatusSub = new TextView(this);
        pinStatusSub.setText("复用 SystemUI 作用域，无需额外勾选；输入完 4 位或多位 PIN 后自动校验并直达桌面。");
        pinStatusSub.setTextColor(0xCCFFFFFF);
        pinStatusSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        pinStatusCard.addView(pinStatusSub, slp);
        root.addView(pinStatusCard);

        root.addView(makeSectionHeader("锁屏 PIN 输完自动确认（免按确认键）"));
        LinearLayout cfgCard = makeCard(0x14808080);

        addSwitch(cfgCard, "开启锁屏 PIN 输完自动解锁", pinAutoEnabled, new OnToggle() {
            public void onToggle(boolean v) {
                pinAutoEnabled = v;
                pushPinConfig();
            }
        });

        TextView lenTitle = new TextView(this);
        lenTitle.setText("PIN 位数模式（修改后下次亮屏解锁即生效）");
        lenTitle.setTextSize(13f);
        lenTitle.setAlpha(0.8f);
        LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltLp.topMargin = dp(8);
        ltLp.bottomMargin = dp(8);
        cfgCard.addView(lenTitle, ltLp);

        pinLenRowContainer = new LinearLayout(this);
        pinLenRowContainer.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = new String[] { "自动(4位)", "固定 4 位", "固定 6 位", "固定 8 位" };
        for (int i = 0; i < 4; i++) {
            final int val = pinLenValues[i];
            TextView btn = new TextView(this);
            btn.setText(labels[i]);
            btn.setTextSize(12.2f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(4), dp(8), dp(4), dp(8));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            btn.setLayoutParams(blp);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pinLengthMode = val;
                    updatePinLenButtonsUi();
                    pushPinConfig();
                }
            });
            pinLenBtns[i] = btn;
            pinLenRowContainer.addView(btn);
        }
        cfgCard.addView(pinLenRowContainer);
        updatePinLenButtonsUi();
        root.addView(cfgCard);

        LinearLayout noteCard = makeCard(0x14808080);
        TextView note = new TextView(this);
        note.setText("安全与原理说明：\n1. 直接启用 Android 16 原生 KeyguardPinViewController 内置自动确认机制，解除系统对 4 位 PIN 的长度限制；\n2. 密码校验仍完全由系统底层安全芯片 / Gatekeeper 执行，不读取也不保存你的任何密码内容；\n3. 保留系统原生安全兜底：若连续输错 5 次会自动恢复显示右下角确认键，绝不会因改换密码位数而锁死；\n4. 配置保存于设备加密分区（Device Protected Storage），冷重启后首次输密码同样生效。");
        note.setTextSize(12.5f);
        note.setAlpha(0.85f);
        note.setLineSpacing(dp(3), 1f);
        noteCard.addView(note);
        root.addView(noteCard);

        return scroll;
    }

    private void updatePinLenButtonsUi() {
        int selIdx = 0;
        for (int i = 0; i < 4; i++) {
            if (pinLenValues[i] == pinLengthMode) selIdx = i;
        }
        if (pinLenRowContainer != null) {
            IosUi.styleSegmentedRow(this, iosTheme, pinLenRowContainer, pinLenBtns, selIdx);
        }
    }

    // ==================== TAB 2: 实况相机 ====================
    private View buildCameraTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        LinearLayout hero = makeCard(0xFF1E3A5F);
        TextView hTitle = new TextView(this);
        hTitle.setText("Moto 原生实况照片（动态照片）");
        hTitle.setTextColor(0xFFFFFFFF);
        hTitle.setTextSize(16.5f);
        hTitle.setTypeface(Typeface.DEFAULT_BOLD);
        hero.addView(hTitle);

        TextView hSub = new TextView(this);
        hSub.setText("通过 LSPosed 动态解锁 MotCamera5 内置的 ActivePhoto 引擎（best-shot-video），为全焦段传感器启用标准 Google MotionPhoto V1 实况照片，系统相册原生支持实况播放与编辑。");
        hSub.setTextColor(0xD8FFFFFF);
        hSub.setTextSize(12.5f);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsLp.topMargin = dp(6);
        hero.addView(hSub, hsLp);

        TextView openCam = IosUi.makePillBtn(this, "打开系统相机验证", 0xFFFFFFFF, 0xFF1C4E80, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent li = getPackageManager().getLaunchIntentForPackage("com.motorola.camera5");
                    if (li != null) startActivity(li);
                    else Toast.makeText(MainActivity.this, "未找到系统相机 (com.motorola.camera5)", Toast.LENGTH_SHORT).show();
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, "打开失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams ocLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ocLp.topMargin = dp(12);
        hero.addView(openCam, ocLp);
        root.addView(hero);

        root.addView(makeSectionHeader("实况参数配置（修改后强停重开相机生效）"));
        LinearLayout cfgCard = makeCard(0x14808080);

        final boolean[] liveEnabled = new boolean[] { camPrefs.getBoolean("live_photo_enabled", true) };
        final int[] preDs = new int[] { camPrefs.getInt("pre_capture_ds", 15) };
        final int[] postDs = new int[] { camPrefs.getInt("post_capture_ds", 15) };

        addSwitch(cfgCard, "开启系统相机实况照片解锁", liveEnabled[0], new OnToggle() {
            public void onToggle(boolean v) {
                liveEnabled[0] = v;
                pushCameraConfig(liveEnabled[0], preDs[0], postDs[0]);
            }
        });
        addDeciSlider(cfgCard, "快门前录制时长 (秒)", 5, 25, preDs[0], new OnSlide() {
            public void onSlide(int val) {
                preDs[0] = val;
                pushCameraConfig(liveEnabled[0], preDs[0], postDs[0]);
            }
        });
        addDeciSlider(cfgCard, "快门后录制时长 (秒)", 5, 25, postDs[0], new OnSlide() {
            public void onSlide(int val) {
                postDs[0] = val;
                pushCameraConfig(liveEnabled[0], preDs[0], postDs[0]);
            }
        });
        root.addView(cfgCard);

        LinearLayout noteCard = makeCard(0x14808080);
        TextView note = new TextView(this);
        note.setText("使用说明：\n1. 在 LSPosed 作用域中确认勾选「相机 (com.motorola.camera5)」；\n2. 打开系统相机 → 在顶部快捷控制栏点开「动态照片」图标即可拍摄；\n3. 成片文件名带 _MP.jpg，可在自带相册直接以「实况照片」播放、选封面帧或导出视频。");
        note.setTextSize(12.5f);
        note.setAlpha(0.85f);
        note.setLineSpacing(dp(3), 1f);
        noteCard.addView(note);
        root.addView(noteCard);

        return scroll;
    }

    // ==================== TAB 2: 行程同步 ====================
    private View buildTripSyncTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        LinearLayout hero = makeCard(0xFF173A36);
        TextView title = new TextView(this);
        title.setText("摩托行程同步 · AI 出行");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(17.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        hero.addView(title);

        final TextView status = new TextView(this);
        status.setText(getPreferences(0).getString("lastManual", "尚未手动同步"));
        status.setTextColor(0xFFCEE2D9);
        status.setTextSize(13f);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(6);
        hero.addView(status, stLp);

        tripDaemonBadge = new TextView(this);
        tripDaemonBadge.setText("后台守护进程：检测中...");
        tripDaemonBadge.setTextColor(0xFFA7F3D0);
        tripDaemonBadge.setTextSize(12f);
        LinearLayout.LayoutParams dmLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dmLp.topMargin = dp(4);
        hero.addView(tripDaemonBadge, dmLp);

        syncButton = IosUi.makePillBtn(this, "立即同步到 AI 出行", 0xFFFFFFFF, 0xFF0F6B54, new View.OnClickListener() {
            @Override public void onClick(View v) { runTripSyncOnce(status); }
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(14);
        hero.addView(syncButton, sbLp);
        root.addView(hero);

        root.addView(makeSectionHeader("行程来源"));
        LinearLayout srcCard = makeCard(0x14808080);
        addTripSourceRow(srcCard, "铁", "铁路 12306", "刷新「本人车票」后自动同步车次、座位与席别；发车前 6 小时每 15 分钟自动复查检票口。", 0x3326654F, 0xFF34D399);
        srcCard.addView(IosUi.makeHairline(this, iosTheme, 52));
        addTripSourceRow(srcCard, "航", "航旅纵横", "刷新「行程」后自动同步航班号、起降时间与机场航站楼信息。", 0x33355D87, 0xFF60A5FA);
        root.addView(srcCard);

        TextView help = IosUi.makePillBtn(this, "行程同步说明 · 内核 v" + TripModel.VERSION,
                iosTheme.card, iosTheme.accent, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("启用行程同步")
                                .setMessage("1. 在 LSPosed 中启用「myui系统增强」，确保作用域已勾选「AI 出行 (com.motorola.cn.smartservice)」；\n2. 后台自动同步依赖 /data/adb/tripsync 守护进程与 KernelSU Root 权限；\n3. 手动点击「立即同步」需在 KernelSU 中授予本应用 Root 权限。")
                                .setPositiveButton("知道了", null)
                                .show();
                    }
                });
        help.setBackground(IosUi.cardDrawable(this, iosTheme, iosTheme.card, 14f));
        root.addView(help);

        return scroll;
    }

    private void addTripSourceRow(LinearLayout parent, String mark, String name, String desc, int tint, int color) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView icon = new TextView(this);
        icon.setText(mark);
        icon.setTextSize(16f);
        icon.setTextColor(color);
        icon.setTypeface(Typeface.DEFAULT_BOLD);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setCornerRadius(dp(12));
        ibg.setColor(tint);
        icon.setBackground(ibg);
        row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(12);

        TextView nTv = new TextView(this);
        nTv.setText(name);
        nTv.setTextSize(15f);
        nTv.setTypeface(Typeface.DEFAULT_BOLD);
        copy.addView(nTv);

        TextView dTv = new TextView(this);
        dTv.setText(desc);
        dTv.setTextSize(12.5f);
        dTv.setAlpha(0.75f);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(2);
        copy.addView(dTv, dLp);

        row.addView(copy, clp);
        parent.addView(row);
    }

    private void checkTripDaemonAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean running = false;
                boolean powerOpt = false;
                try {
                    Process p = new ProcessBuilder("su", "-c",
                            "pid=$(cat /data/adb/tripsync/daemon.pid 2>/dev/null); "
                                    + "if [ -n \"$pid\" ] && kill -0 \"$pid\" 2>/dev/null; then "
                                    + "grep -q 'is_screen_on' /data/adb/tripsync/tripsyncd.sh 2>/dev/null && echo RUNNING_OPT || echo RUNNING; "
                                    + "fi").start();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
                    String line = r.readLine();
                    p.waitFor();
                    running = line != null && line.contains("RUNNING");
                    powerOpt = line != null && line.contains("RUNNING_OPT");
                } catch (Throwable ignored) {}
                final boolean ok = running;
                final boolean opt = powerOpt;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (tripDaemonBadge != null) {
                            tripDaemonBadge.setText(ok
                                    ? (opt ? "后台守护进程：运行中 ✓（息屏休眠省电版）" : "后台守护进程：运行中 ✓ (/data/adb/tripsync)")
                                    : "后台守护进程：未检测到或未授予本应用 Root");
                        }
                    }
                });
            }
        }).start();
    }

    private void runTripSyncOnce(final TextView status) {
        syncButton.setEnabled(false);
        status.setText("正在发送同步请求…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder sb = new StringBuilder();
                int code = -1;
                try {
                    Process p = new ProcessBuilder("su", "-c", "sh " + SYNC_ONCE).redirectErrorStream(true).start();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line).append('\n');
                    code = p.waitFor();
                } catch (Exception e) {
                    sb.append("failed: ").append(e);
                }
                final String text = sb.toString();
                final int exit = code;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String stamp = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date());
                        String result = stamp + (exit == 0 ? "  ·  同步请求已发送" : "  ·  同步请求失败");
                        getPreferences(0).edit().putString("lastManual", result).apply();
                        if (isFinishing() || isDestroyed()) return;
                        syncButton.setEnabled(true);
                        status.setText(result);
                        if (exit != 0) {
                            Toast.makeText(MainActivity.this, "同步脚本未成功（exit " + exit + "）", Toast.LENGTH_LONG).show();
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("同步输出")
                                    .setMessage(text.trim().length() == 0 ? "(无输出，exit " + exit + ")" : text.trim())
                                    .setPositiveButton("好的", null)
                                    .show();
                        }
                    }
                });
            }
        }, "MYUI-TripSync-once").start();
    }

    // ==================== TAB 4: Moto 笔记增强 ====================
    private View buildNotesTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        notesStatusCard = makeCard(0xFF1F2937);
        notesStatusTitle = new TextView(this);
        notesStatusTitle.setText("正在检测 Moto 笔记增强状态...");
        notesStatusTitle.setTextColor(0xFFFFFFFF);
        notesStatusTitle.setTextSize(15.5f);
        notesStatusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        notesStatusCard.addView(notesStatusTitle);

        notesStatusSub = new TextView(this);
        notesStatusSub.setText("请在 LSPosed 中为「myui系统增强」勾选「Moto 笔记 (com.motorola.stylus)」，然后打开一次 Moto 笔记即可激活同步。");
        notesStatusSub.setTextColor(0xCCFFFFFF);
        notesStatusSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        notesStatusCard.addView(notesStatusSub, slp);
        root.addView(notesStatusCard);

        root.addView(makeSectionHeader("编辑器与界面增强"));
        LinearLayout featCard = makeCard(0x14808080);
        addSwitch(featCard, "空白笔记全选不复制空白（去除 207 行空段落填充 + 智能全选裁剪）", notesConfig.fixBlankSelectCopy, new OnToggle() {
            public void onToggle(boolean v) { notesConfig.fixBlankSelectCopy = v; pushNotesConfig(); }
        });
        addSwitch(featCard, "隐藏主页「绘图」底部标签与新建绘图入口（重启笔记生效）", notesConfig.hideDrawTab, new OnToggle() {
            public void onToggle(boolean v) { notesConfig.hideDrawTab = v; pushNotesConfig(); }
        });
        addSwitch(featCard, "隐藏笔记编辑页底部「绘图模式」工具按钮（重启笔记生效）", notesConfig.hideDrawTool, new OnToggle() {
            public void onToggle(boolean v) { notesConfig.hideDrawTool = v; pushNotesConfig(); }
        });
        addSwitch(featCard, "开机解锁后自动静默唤醒 Moto 笔记（自动注入 Hook 与同步待办，不弹界面）", sysEnhanceConfig.autoWakeNotesOnBoot, new OnToggle() {
            public void onToggle(boolean v) { sysEnhanceConfig.autoWakeNotesOnBoot = v; pushSysEnhanceConfig(); }
        });
        root.addView(featCard);

        root.addView(makeSectionHeader("待办事项桌面小组件（2×2）"));
        LinearLayout widgetCard = makeCard(0x14808080);

        todoSummaryTv = new TextView(this);
        todoSummaryTv.setTextSize(13.5f);
        todoSummaryTv.setTypeface(Typeface.DEFAULT_BOLD);
        widgetCard.addView(todoSummaryTv);

        todoPreviewList = new LinearLayout(this);
        todoPreviewList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plLp.topMargin = dp(8);
        plLp.bottomMargin = dp(8);
        widgetCard.addView(todoPreviewList, plLp);

        addSwitch(widgetCard, "小组件隐藏已完成的待办事项", notesConfig.widgetHideCompleted, new OnToggle() {
            public void onToggle(boolean v) {
                notesConfig.widgetHideCompleted = v;
                notesConfig.save(MainActivity.this);
                TodoWidgetProvider.refreshAllWidgets(MainActivity.this);
                refreshTodoPreview();
            }
        });

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(10);
        btnRow.addView(makeActionBtn("一键添加 2×2 小组件", 0xFF0F766E, new View.OnClickListener() {
            @Override public void onClick(View v) { requestPinTodoWidget(); }
        }));
        btnRow.addView(makeActionBtn("立即同步待办", 0xFF2563EB, new View.OnClickListener() {
            @Override public void onClick(View v) {
                TodoWidgetProvider.requestSyncFromMotoNotes(MainActivity.this);
                pingNotesHook();
                Toast.makeText(MainActivity.this, "已向 Moto 笔记发送同步请求", Toast.LENGTH_SHORT).show();
            }
        }));
        widgetCard.addView(btnRow, brLp);

        LinearLayout wakeRow = new LinearLayout(this);
        wakeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams wrLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrLp.topMargin = dp(8);
        wakeRow.addView(makeActionBtn("静默唤醒注入 Hook", 0xFF7C3AED, new View.OnClickListener() {
            @Override public void onClick(View v) {
                requestSilentWakeNotes(true);
            }
        }));
        wakeRow.addView(makeActionBtn("打开 Moto 笔记", 0xFF374151, new View.OnClickListener() {
            @Override public void onClick(View v) {
                TodoWidgetProvider.openChecklistInMotoNotes(MainActivity.this, "");
            }
        }));
        widgetCard.addView(wakeRow, wrLp);
        root.addView(widgetCard);

        LinearLayout noteCard = makeCard(0x14808080);
        TextView tip = new TextView(this);
        tip.setText("使用说明：\n1. 在 LSPosed「myui系统增强」作用域中勾选「Moto 笔记 (com.motorola.stylus)」，强停并重开一次 Moto 笔记即可激活；\n2. 桌面 2×2 小组件基于 Android 原生 RemoteCollectionItems，无需 Root 也不怕后台冻结；\n3. 点左侧圆圈可直接勾选同步回 Moto 笔记，点文字直达对应清单，点右上角「＋」快速新建待办。");
        tip.setTextSize(12.5f);
        tip.setAlpha(0.85f);
        tip.setLineSpacing(dp(3), 1f);
        noteCard.addView(tip);
        root.addView(noteCard);

        refreshTodoPreview();
        return scroll;
    }

    private void pingNotesHook() {
        notesHookActive = false;
        Intent ping = new Intent(NotesConfig.ACTION_PING);
        ping.setPackage(NotesConfig.TARGET_PKG);
        sendBroadcast(ping);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!notesHookActive) {
                    updateNotesStatusUi(false);
                    if (sysEnhanceHookActive && sysEnhanceConfig.autoWakeNotesOnBoot && !autoWakeTriedThisSession) {
                        autoWakeTriedThisSession = true;
                        requestSilentWakeNotes(false);
                    }
                }
            }
        }, 900L);
    }

    private void requestSilentWakeNotes(boolean showToast) {
        Intent i = new Intent(SystemEnhanceConfig.ACTION_WAKE_NOTES);
        i.setPackage("android");
        sendBroadcast(i);
        if (showToast) {
            Toast.makeText(this, "已通知系统框架后台静默唤醒 Moto 笔记…", Toast.LENGTH_SHORT).show();
        }
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                pingNotesHook();
                pingSysEnhanceHook();
            }
        }, 1500L);
    }

    private void updateNotesStatusUi(boolean active) {
        if (notesStatusCard == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(active ? 0xFF065F46 : 0xFF7F1D1D);
        notesStatusCard.setBackground(bg);
        String wakeLine = "\n开机自动静默唤醒：" + (sysEnhanceConfig.autoWakeNotesOnBoot ? "已开启" : "已关闭")
                + (sysEnhanceHookActive ? (" · 最近：" + lastNotesWakeInfo) : "");
        if (active) {
            notesStatusTitle.setText("Moto 笔记增强 Hook 运行中 ✓");
            notesStatusSub.setText("空白笔记防复制空白、去绘图选项与 2×2 待办小组件实时同步均已就绪。" + wakeLine);
        } else {
            notesStatusTitle.setText("等待 Moto 笔记进程连接");
            notesStatusSub.setText("点击下方「静默唤醒注入 Hook」或打开一次 Moto 笔记即可连通（勾选系统框架后开机将自动静默唤醒）。" + wakeLine);
        }
    }

    private void pushNotesConfig() {
        notesConfig.save(this);
        sendBroadcast(notesConfig.toBroadcastIntent());
    }

    private void refreshTodoPreview() {
        if (todoSummaryTv == null || todoPreviewList == null) return;
        int checklists = TodoCache.getChecklistCount(this);
        int pending = TodoCache.getPendingCount(this);
        List<MntcCodec.TodoEntry> items = TodoCache.loadDisplayItems(this);
        todoSummaryTv.setText("已同步 " + checklists + " 份清单 · 当前 " + pending + " 项未完成待办");

        todoPreviewList.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无已同步的待办（勾选作用域后打开一次 Moto 笔记即会自动同步）");
            empty.setTextSize(12.5f);
            empty.setAlpha(0.68f);
            todoPreviewList.addView(empty);
            return;
        }
        int limit = Math.min(5, items.size());
        for (int i = 0; i < limit; i++) {
            MntcCodec.TodoEntry e = items.get(i);
            TextView row = new TextView(this);
            row.setText((e.checked ? "✓  " : "○  ") + e.content);
            row.setTextSize(13f);
            row.setAlpha(e.checked ? 0.55f : 0.92f);
            row.setPadding(dp(4), dp(3), dp(4), dp(3));
            todoPreviewList.addView(row);
        }
        if (items.size() > limit) {
            TextView more = new TextView(this);
            more.setText("… 还有 " + (items.size() - limit) + " 项，在桌面 2×2 小组件中可滚动查看全部");
            more.setTextSize(11.5f);
            more.setAlpha(0.62f);
            todoPreviewList.addView(more);
        }
    }

    private void requestPinTodoWidget() {
        try {
            AppWidgetManager awm = AppWidgetManager.getInstance(this);
            ComponentName provider = new ComponentName(this, TodoWidgetProvider.class);
            if (awm.isRequestPinAppWidgetSupported()) {
                Bundle extras = new Bundle();
                extras.putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW,
                        TodoWidgetProvider.buildPinPreviewRemoteViews(this));
                Intent cb = new Intent(this, TodoWidgetProvider.class);
                cb.setAction(NotesConfig.ACTION_WIDGET_PINNED);
                PendingIntent successCb = PendingIntent.getBroadcast(
                        this, 1009, cb, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                boolean ok = awm.requestPinAppWidget(provider, extras, successCb);
                if (!ok) {
                    Toast.makeText(this, "请长按桌面空白处 → 小组件 → 选择「Moto 待办事项 (2×2)」", Toast.LENGTH_LONG).show();
                }
            } else {
                Toast.makeText(this, "当前桌面不支持一键添加，请长按桌面空白处 → 小组件 → 选择「Moto 待办事项」", Toast.LENGTH_LONG).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "请长按桌面空白处 → 小组件 → 选择「Moto 待办事项」", Toast.LENGTH_LONG).show();
        }
    }

    // ==================== TAB 5: FCM 推送增强 ====================
    private View buildFcmTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        fcmStatusCard = makeCard(0xFF1F2937);
        fcmStatusTitle = new TextView(this);
        fcmStatusTitle.setText("正在检测系统框架 FCM 增强状态...");
        fcmStatusTitle.setTextColor(0xFFFFFFFF);
        fcmStatusTitle.setTextSize(15.5f);
        fcmStatusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        fcmStatusCard.addView(fcmStatusTitle);

        fcmStatusSub = new TextView(this);
        fcmStatusSub.setText("请在 LSPosed「myui系统增强」作用域中勾选「系统框架 (android)」并重启手机，即可一体启用 FCM 唤醒、方案 B 去国行 GMS 限制与防安全中心强杀。");
        fcmStatusSub.setTextColor(0xCCFFFFFF);
        fcmStatusSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        fcmStatusCard.addView(fcmStatusSub, slp);

        fcmMetricsTv = new TextView(this);
        fcmMetricsTv.setTextColor(0xFFE2E8F0);
        fcmMetricsTv.setTextSize(11.8f);
        fcmMetricsTv.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(8);
        fcmStatusCard.addView(fcmMetricsTv, mlp);
        root.addView(fcmStatusCard);

        root.addView(makeSectionHeader("核心增强开关"));
        LinearLayout cfgCard = makeCard(0x14808080);
        addSwitch(cfgCard, "开启 FCM 推送强行唤醒（划掉后台 / 休眠 Doze 秒唤醒）", fcmConfig.fcmEnabled, new OnToggle() {
            public void onToggle(boolean v) { fcmConfig.fcmEnabled = v; pushFcmConfig(); }
        });
        addSwitch(cfgCard, "方案 B 去除国行 GMS 限制（屏蔽 cn.google.services，重启生效）", fcmConfig.removeCnGms, new OnToggle() {
            public void onToggle(boolean v) { fcmConfig.removeCnGms = v; pushFcmConfig(); }
        });
        addSwitch(cfgCard, "防摩托罗拉安全中心 (DeviceGuard) 强杀保护名单应用", fcmConfig.blockDeviceGuardKill, new OnToggle() {
            public void onToggle(boolean v) { fcmConfig.blockDeviceGuardKill = v; pushFcmConfig(); }
        });
        addSwitch(cfgCard, "放行华为推送 (HMS Core / HMSPush) 免受 Moto 自启动拦截", fcmConfig.hmsSelfStartBypass, new OnToggle() {
            public void onToggle(boolean v) { fcmConfig.hmsSelfStartBypass = v; pushFcmConfig(); refreshHmsStatusCard(); }
        });
        addSwitch(cfgCard, "定时发送 GMS 心跳保活（防国内 NAT 断连与推送延迟）", fcmConfig.heartbeatEnabled, new OnToggle() {
            public void onToggle(boolean v) { fcmConfig.heartbeatEnabled = v; pushFcmConfig(); }
        });
        addSlider(cfgCard, "FCM 心跳保活间隔 (秒，推荐 180–240)", 90, 600, fcmConfig.heartbeatIntervalSec, new OnSlide() {
            public void onSlide(int val) { fcmConfig.heartbeatIntervalSec = val; pushFcmConfig(); }
        });

        LinearLayout hbRow = new LinearLayout(this);
        hbRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams hbrLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hbrLp.topMargin = dp(8);
        hbRow.addView(makeActionBtn("立即发送心跳", 0xFF0F766E, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(FcmConfig.ACTION_HEARTBEAT_NOW);
                i.setPackage("android");
                sendBroadcast(i);
                Toast.makeText(MainActivity.this, "已通知系统框架向 GMS 发送 MCS 心跳", Toast.LENGTH_SHORT).show();
            }
        }));
        hbRow.addView(makeActionBtn("刷新状态", 0xFF2563EB, new View.OnClickListener() {
            @Override public void onClick(View v) {
                pingFcmHook();
                refreshFcmListsSummary();
            }
        }));
        cfgCard.addView(hbRow, hbrLp);
        root.addView(cfgCard);

        root.addView(makeSectionHeader("华为 HMS 推送协同中心（国产非 FCM 应用推荐）"));
        LinearLayout hmsCard = makeCard(0x14808080);

        hmsStatusSummaryTv = new TextView(this);
        hmsStatusSummaryTv.setText("正在检测 HMS Core 与 HMSPush 状态…");
        hmsStatusSummaryTv.setTextSize(13f);
        hmsStatusSummaryTv.setTypeface(Typeface.DEFAULT_BOLD);
        hmsStatusSummaryTv.setLineSpacing(dp(2), 1f);
        hmsCard.addView(hmsStatusSummaryTv);

        hmsScanCountTv = new TextView(this);
        hmsScanCountTv.setText("正在扫描本机内置华为推送 SDK 的应用…");
        hmsScanCountTv.setTextSize(12f);
        hmsScanCountTv.setAlpha(0.78f);
        hmsScanCountTv.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams hscLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hscLp.topMargin = dp(4);
        hmsCard.addView(hmsScanCountTv, hscLp);

        LinearLayout hmsBtnRow = new LinearLayout(this);
        hmsBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams hmsBrLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hmsBrLp.topMargin = dp(10);
        hmsBrowseBtn = (TextView) makeActionBtn("查看支持 HMS 应用", 0xFFD97706, new View.OnClickListener() {
            @Override public void onClick(View v) { showHmsAppsDialog(); }
        });
        hmsBtnRow.addView(hmsBrowseBtn);
        hmsBtnRow.addView(makeActionBtn("打开 HMSPush", 0xFF0F766E, new View.OnClickListener() {
            @Override public void onClick(View v) { launchHmsPushApp(); }
        }));
        hmsCard.addView(hmsBtnRow, hmsBrLp);
        root.addView(hmsCard);

        root.addView(makeSectionHeader("本机支持 FCM 应用（自动扫描 · 开关即生效）"));
        LinearLayout listCard = makeCard(0x14808080);

        fcmAllowSummaryTv = new TextView(this);
        fcmAllowSummaryTv.setTextSize(13f);
        fcmAllowSummaryTv.setTypeface(Typeface.DEFAULT_BOLD);
        fcmAllowSummaryTv.setLineSpacing(dp(2), 1f);
        listCard.addView(fcmAllowSummaryTv);

        LinearLayout scanBtnRow = new LinearLayout(this);
        scanBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sbrLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbrLp.topMargin = dp(8);
        sbrLp.bottomMargin = dp(6);
        scanBtnRow.addView(makeActionBtn("重新扫描全部推送", 0xFF0F766E, new View.OnClickListener() {
            @Override public void onClick(View v) {
                refreshFcmListsSummary(true);
            }
        }));
        scanBtnRow.addView(makeActionBtn("一键勾全 Play 版", 0xFF2563EB, new View.OnClickListener() {
            @Override public void onClick(View v) {
                int added = 0;
                for (AppChoice a : lastScannedFcmApps) {
                    if (a.playStore && fcmConfig.fcmAllowList.add(a.pkg)) added++;
                }
                pushFcmConfig();
                renderFcmScannedList();
                refreshGuardSummaryOnly();
                Toast.makeText(MainActivity.this,
                        added > 0 ? ("已新增勾选 " + added + " 个 Play 版应用") : "所有已装 Play 版 FCM 应用均已勾选",
                        Toast.LENGTH_SHORT).show();
            }
        }));
        listCard.addView(scanBtnRow, sbrLp);

        fcmScannedListContainer = new LinearLayout(this);
        fcmScannedListContainer.setOrientation(LinearLayout.VERTICAL);
        listCard.addView(fcmScannedListContainer);
        root.addView(listCard);

        root.addView(makeSectionHeader("防安全中心强杀保护（适用于 QQ / FlClash 等非 FCM 软件）"));
        LinearLayout guardCard = makeCard(0x14808080);

        guardProtectSummaryTv = new TextView(this);
        guardProtectSummaryTv.setTextSize(12.5f);
        guardProtectSummaryTv.setAlpha(0.85f);
        guardProtectSummaryTv.setLineSpacing(dp(2), 1f);
        guardCard.addView(guardProtectSummaryTv);

        LinearLayout pickRow = new LinearLayout(this);
        pickRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = dp(10);
        pickRow.addView(makeActionBtn("选择防强杀保护名单（全部应用）", 0xFF6D28D9, new View.OnClickListener() {
            @Override public void onClick(View v) { showGuardAppPickerDialog(); }
        }));
        guardCard.addView(pickRow, prLp);
        root.addView(guardCard);

        LinearLayout tipCard = makeCard(0x14808080);
        TextView tip = new TextView(this);
        tip.setText("FCM + HMS 分流建议：\n1. 海外版 / Play 版以及上方带 FCM 组件的应用优先走 FCM（开关即生效，自动受防强杀保护）；\n2. 不支持 FCM 的国产应用（如 QQ、支付宝、淘宝、美团、京东等）推荐走华为 HMSPush：在上方「查看支持 HMS 应用」中筛选「纯 HMS」，去 LSPosed 的 HMSPush 作用域勾选后，点一下应用即可打开注册；\n3. 同时支持 FCM 和 HMS 的双通道应用（如闲鱼、飞书、小红书）二选一即可，避免重复推送；防强杀仅拦截 Moto 安全中心，不影响手动强停或卸载。");
        tip.setTextSize(12.5f);
        tip.setAlpha(0.85f);
        tip.setLineSpacing(dp(3), 1f);
        tipCard.addView(tip);
        root.addView(tipCard);

        refreshFcmListsSummary();
        return scroll;
    }

    private static final class AppChoice {
        String pkg;
        String label;
        String versionName;
        boolean playStore;
    }

    private static final class HmsAppChoice {
        String pkg;
        String label;
        String versionName;
        boolean hasFcm;
    }

    private void launchHmsPushApp() {
        try {
            Intent li = getPackageManager().getLaunchIntentForPackage("one.yufz.hmspush");
            if (li != null) {
                startActivity(li);
            } else {
                Toast.makeText(this, "未检测到 HMSPush (one.yufz.hmspush)", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "打开 HMSPush 失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshHmsStatusCard() {
        if (hmsStatusSummaryTv == null || hmsScanCountTv == null) return;
        PackageManager pm = getPackageManager();
        String coreStr = "未安装";
        try {
            PackageInfo pi = pm.getPackageInfo("com.huawei.hwid", 0);
            coreStr = "v" + (pi.versionName != null ? pi.versionName : "?") + " ✓";
        } catch (Throwable ignored) {}
        String pushStr = "未安装";
        try {
            PackageInfo pi = pm.getPackageInfo("one.yufz.hmspush", 0);
            pushStr = "v" + (pi.versionName != null ? pi.versionName : "?") + " ✓";
        } catch (Throwable ignored) {}

        String bypassStr = fcmConfig.hmsSelfStartBypass ? "Moto 拦截放行：已开启 ✓" : "Moto 拦截放行：已关闭";
        hmsStatusSummaryTv.setText("HMS Core：" + coreStr + " · HMSPush：" + pushStr + "\n" + bypassStr);

        int totalHms = lastScannedHmsApps.size();
        int dualCount = 0;
        for (HmsAppChoice h : lastScannedHmsApps) {
            if (h.hasFcm) dualCount++;
        }
        int pureHms = totalHms - dualCount;
        hmsScanCountTv.setText("已扫描到 " + totalHms + " 个内置华为推送 SDK 应用（纯 HMS " + pureHms
                + " 个 · 双通道 FCM+HMS " + dualCount + " 个）");
        if (hmsBrowseBtn != null) {
            hmsBrowseBtn.setText("查看支持 HMS 应用 (" + totalHms + ")");
        }
    }

    private void showHmsAppsDialog() {
        if (lastScannedHmsApps.isEmpty()) {
            Toast.makeText(this, "正在扫描或未检测到支持华为 HMS 推送的应用", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<HmsAppChoice> allHms = new ArrayList<>(lastScannedHmsApps);
        final List<HmsAppChoice> filtered = new ArrayList<>(allHms);
        final int[] mode = new int[] { 0 }; // 0=全部, 1=纯HMS, 2=双通道

        int dualTotal = 0;
        for (HmsAppChoice h : allHms) {
            if (h.hasFcm) dualTotal++;
        }
        final int pureTotal = allHms.size() - dualTotal;

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(10), dp(16), dp(4));

        // Search box
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sBg = new GradientDrawable();
        sBg.setCornerRadius(dp(12));
        sBg.setColor(0x18808080);
        searchRow.setBackground(sBg);
        searchRow.setPadding(dp(12), dp(2), dp(8), dp(2));

        final EditText searchInput = new EditText(this);
        searchInput.setHint("搜索应用名或包名（如 淘宝 / 美团 / qq）");
        searchInput.setSingleLine(true);
        searchInput.setTextSize(14f);
        searchInput.setBackground(null);
        searchInput.setPadding(0, dp(8), dp(6), dp(8));
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView clearBtn = new TextView(this);
        clearBtn.setText("✕");
        clearBtn.setTextSize(14f);
        clearBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setPadding(dp(8), dp(6), dp(8), dp(6));
        clearBtn.setAlpha(0.65f);
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { searchInput.setText(""); }
        });
        searchRow.addView(clearBtn);
        container.addView(searchRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Filter chips row: 全部 / 纯HMS / 双通道
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(8);
        crLp.bottomMargin = dp(6);
        final TextView[] chips = new TextView[3];
        String[] chipLabels = new String[] {
                "全部(" + allHms.size() + ")",
                "纯HMS(" + pureTotal + ")",
                "双通道(" + dualTotal + ")"
        };

        final TextView countTv = new TextView(this);
        countTv.setTextSize(11.5f);
        countTv.setAlpha(0.72f);

        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return filtered.size(); }
            @Override public HmsAppChoice getItem(int pos) { return filtered.get(pos); }
            @Override public long getItemId(int pos) { return pos; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                TextView titleTv;
                TextView badgeTv;
                TextView guardTv;
                TextView pkgTv;
                if (convertView == null) {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(4), dp(8), dp(4), dp(8));

                    LinearLayout topLine = new LinearLayout(MainActivity.this);
                    topLine.setOrientation(LinearLayout.HORIZONTAL);
                    topLine.setGravity(Gravity.CENTER_VERTICAL);

                    titleTv = new TextView(MainActivity.this);
                    titleTv.setTextSize(14f);
                    titleTv.setTypeface(Typeface.DEFAULT_BOLD);
                    titleTv.setSingleLine(true);
                    topLine.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    guardTv = new TextView(MainActivity.this);
                    guardTv.setText("防强杀");
                    guardTv.setTextSize(9.5f);
                    guardTv.setTypeface(Typeface.DEFAULT_BOLD);
                    guardTv.setTextColor(0xFFFFFFFF);
                    guardTv.setPadding(dp(5), dp(1), dp(5), dp(1));
                    GradientDrawable gBg = new GradientDrawable();
                    gBg.setCornerRadius(dp(6));
                    gBg.setColor(0xFF6D28D9);
                    guardTv.setBackground(gBg);
                    LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    gLp.leftMargin = dp(4);
                    topLine.addView(guardTv, gLp);

                    badgeTv = new TextView(MainActivity.this);
                    badgeTv.setTextSize(9.5f);
                    badgeTv.setTypeface(Typeface.DEFAULT_BOLD);
                    badgeTv.setTextColor(0xFFFFFFFF);
                    badgeTv.setPadding(dp(6), dp(1), dp(6), dp(1));
                    LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    bLp.leftMargin = dp(4);
                    topLine.addView(badgeTv, bLp);

                    row.addView(topLine);

                    pkgTv = new TextView(MainActivity.this);
                    pkgTv.setTextSize(11.2f);
                    pkgTv.setAlpha(0.62f);
                    pkgTv.setSingleLine(true);
                    row.addView(pkgTv);

                    row.setTag(new Object[] { titleTv, badgeTv, guardTv, pkgTv });
                } else {
                    row = (LinearLayout) convertView;
                    Object[] h = (Object[]) row.getTag();
                    titleTv = (TextView) h[0];
                    badgeTv = (TextView) h[1];
                    guardTv = (TextView) h[2];
                    pkgTv = (TextView) h[3];
                }
                HmsAppChoice a = filtered.get(position);
                titleTv.setText(a.label);
                String ver = (a.versionName != null && !a.versionName.isEmpty()) ? (" · v" + a.versionName) : "";
                pkgTv.setText(a.pkg + ver);

                boolean fcmOn = fcmConfig.fcmAllowList.contains(a.pkg);
                GradientDrawable bBg = new GradientDrawable();
                bBg.setCornerRadius(dp(6));
                if (fcmOn) {
                    badgeTv.setText("已开FCM");
                    bBg.setColor(0xFF059669);
                } else if (a.hasFcm) {
                    badgeTv.setText("FCM+HMS");
                    bBg.setColor(0xFF3B82F6);
                } else {
                    badgeTv.setText("纯HMS");
                    bBg.setColor(0xFFD97706);
                }
                badgeTv.setBackground(bBg);

                guardTv.setVisibility(fcmConfig.isGuardProtected(a.pkg) ? View.VISIBLE : View.GONE);
                return row;
            }
        };

        final Runnable applyFilter = new Runnable() {
            @Override public void run() {
                String q = searchInput.getText() != null ? searchInput.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
                clearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                filtered.clear();
                for (HmsAppChoice a : allHms) {
                    if (mode[0] == 1 && a.hasFcm) continue;
                    if (mode[0] == 2 && !a.hasFcm) continue;
                    if (!q.isEmpty() && !a.label.toLowerCase(Locale.ROOT).contains(q)
                            && !a.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                        continue;
                    }
                    filtered.add(a);
                }
                for (int i = 0; i < 3; i++) {
                    boolean sel = (i == mode[0]);
                    GradientDrawable cBg = new GradientDrawable();
                    cBg.setCornerRadius(dp(10));
                    cBg.setColor(sel ? 0xFFD97706 : 0x20808080);
                    chips[i].setBackground(cBg);
                    chips[i].setTextColor(sel ? 0xFFFFFFFF : 0xCC9CA3AF);
                }
                countTv.setText("点击任意应用可快捷打开注册、查看详情或切换防强杀 · 当前 " + filtered.size() + " 个");
                adapter.notifyDataSetChanged();
            }
        };

        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(chipLabels[i]);
            chip.setTextSize(12f);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), dp(7), dp(4), dp(7));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(3);
            lp.rightMargin = dp(3);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    mode[0] = idx;
                    applyFilter.run();
                }
            });
            chips[i] = chip;
            chipRow.addView(chip);
        }
        container.addView(chipRow, crLp);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(6);
        container.addView(countTv, cLp);

        ListView lv = new ListView(this);
        lv.setAdapter(adapter);
        lv.setDividerHeight(dp(1));
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= filtered.size()) return;
                final HmsAppChoice app = filtered.get(position);
                final boolean inGuard = fcmConfig.guardProtectList.contains(app.pkg);
                String[] actions = new String[] {
                        "打开应用（触发 HMS 推送注册）",
                        "打开系统应用详情（可强行停止）",
                        inGuard ? "移出防安全中心强杀名单" : "加入防安全中心强杀名单"
                };
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(app.label)
                        .setItems(actions, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                if (which == 0) {
                                    try {
                                        Intent li = getPackageManager().getLaunchIntentForPackage(app.pkg);
                                        if (li != null) startActivity(li);
                                        else Toast.makeText(MainActivity.this, "该应用没有桌面启动入口", Toast.LENGTH_SHORT).show();
                                    } catch (Throwable t) {
                                        Toast.makeText(MainActivity.this, "打开失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
                                    }
                                } else if (which == 1) {
                                    try {
                                        Intent si = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:" + app.pkg));
                                        startActivity(si);
                                    } catch (Throwable t) {
                                        Toast.makeText(MainActivity.this, "打开应用信息失败", Toast.LENGTH_SHORT).show();
                                    }
                                } else if (which == 2) {
                                    if (inGuard) fcmConfig.guardProtectList.remove(app.pkg);
                                    else fcmConfig.guardProtectList.add(app.pkg);
                                    pushFcmConfig();
                                    refreshGuardSummaryOnly();
                                    adapter.notifyDataSetChanged();
                                    Toast.makeText(MainActivity.this,
                                            inGuard ? ("已移出防强杀：" + app.label) : ("已加入防强杀：" + app.label),
                                            Toast.LENGTH_SHORT).show();
                                }
                            }
                        })
                        .show();
            }
        });
        int listHeight = Math.min(dp(380), Math.round(getResources().getDisplayMetrics().heightPixels * 0.45f));
        container.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listHeight));

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { applyFilter.run(); }
        });
        applyFilter.run();

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("本机支持华为 HMS 推送的应用")
                .setView(container)
                .setPositiveButton("打开 HMSPush", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { launchHmsPushApp(); }
                })
                .setNegativeButton("关闭", null)
                .create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) {
                dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        } catch (Throwable ignored) {}
    }

    private static final class PushScanResult {
        final List<AppChoice> fcmApps = new ArrayList<>();
        final List<HmsAppChoice> hmsApps = new ArrayList<>();
    }

    private PushScanResult scanPushCapableApps() {
        PackageManager pm = getPackageManager();
        Set<String> fcmPkgs = new LinkedHashSet<>();
        Set<String> hmsPkgs = new LinkedHashSet<>();
        int qFlags = PackageManager.MATCH_ALL | PackageManager.MATCH_DISABLED_COMPONENTS;

        // 1. Intent queries for FCM
        try {
            Intent q1 = new Intent("com.google.android.c2dm.intent.RECEIVE");
            q1.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            List<ResolveInfo> r1 = pm.queryBroadcastReceivers(q1, qFlags);
            if (r1 != null) {
                for (ResolveInfo ri : r1) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        fcmPkgs.add(ri.activityInfo.packageName);
                    }
                }
            }
        } catch (Throwable ignored) {}
        try {
            Intent q2 = new Intent("com.google.firebase.MESSAGING_EVENT");
            q2.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            List<ResolveInfo> r2 = pm.queryIntentServices(q2, qFlags);
            if (r2 != null) {
                for (ResolveInfo ri : r2) {
                    if (ri.serviceInfo != null && ri.serviceInfo.packageName != null) {
                        fcmPkgs.add(ri.serviceInfo.packageName);
                    }
                }
            }
        } catch (Throwable ignored) {}

        // 2. Intent queries for Huawei HMS Push
        try {
            Intent h1 = new Intent("com.huawei.android.push.intent.REGISTRATION");
            h1.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            List<ResolveInfo> hr1 = pm.queryBroadcastReceivers(h1, qFlags);
            if (hr1 != null) {
                for (ResolveInfo ri : hr1) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        hmsPkgs.add(ri.activityInfo.packageName);
                    }
                }
            }
        } catch (Throwable ignored) {}
        String[] hmsSvcActions = new String[] {
                "com.huawei.push.msg.NOTIFY_MSG",
                "com.huawei.push.action.MESSAGING_EVENT"
        };
        for (String act : hmsSvcActions) {
            try {
                Intent h2 = new Intent(act);
                h2.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                List<ResolveInfo> hr2 = pm.queryIntentServices(h2, qFlags);
                if (hr2 != null) {
                    for (ResolveInfo ri : hr2) {
                        if (ri.serviceInfo != null && ri.serviceInfo.packageName != null) {
                            hmsPkgs.add(ri.serviceInfo.packageName);
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 3. Single-pass deep scan over installed packages (catches stopped/non-exported & Moto-filtered apps)
        try {
            int pFlags = PackageManager.GET_RECEIVERS | PackageManager.GET_SERVICES | PackageManager.MATCH_DISABLED_COMPONENTS;
            List<PackageInfo> allPkgs = pm.getInstalledPackages(pFlags);
            if (allPkgs != null) {
                for (PackageInfo pi : allPkgs) {
                    if (pi == null || pi.packageName == null) continue;
                    String p = pi.packageName;
                    boolean needFcm = !fcmPkgs.contains(p);
                    boolean needHms = !hmsPkgs.contains(p);
                    if (!needFcm && !needHms) continue;

                    boolean hasFcm = false;
                    boolean hasHms = false;
                    if (pi.receivers != null) {
                        for (ActivityInfo ri : pi.receivers) {
                            if (ri == null || ri.name == null) continue;
                            String n = ri.name.toLowerCase(Locale.US);
                            if (needFcm && !hasFcm && (n.contains("firebaseinstanceidreceiver") || n.contains("gcmreceiver")
                                    || n.contains("fcmreceiver") || n.contains("firebasemessaging"))) {
                                hasFcm = true;
                            }
                            if (needHms && !hasHms && (n.contains("com.huawei.hms.support.api.push.pushreceiver")
                                    || n.contains("com.huawei.hms.support.api.push.pushmsgreceiver")
                                    || n.contains("huaweipushreceiver"))) {
                                hasHms = true;
                            }
                            if ((!needFcm || hasFcm) && (!needHms || hasHms)) break;
                        }
                    }
                    if (((needFcm && !hasFcm) || (needHms && !hasHms)) && pi.services != null) {
                        for (ServiceInfo si : pi.services) {
                            if (si == null || si.name == null) continue;
                            String n = si.name.toLowerCase(Locale.US);
                            if (needFcm && !hasFcm && (n.contains("firebasemessagingservice") || n.contains("wcfirebasemessaging")
                                    || n.contains("fcminstanceid") || n.contains("firebase.pushnotification"))) {
                                hasFcm = true;
                            }
                            if (needHms && !hasHms && (n.contains("com.huawei.hms.support.api.push.service.hmsmsgservice")
                                    || n.contains("hmsmessageservice") || n.contains("huaweipushmessageservice"))) {
                                hasHms = true;
                            }
                            if ((!needFcm || hasFcm) && (!needHms || hasHms)) break;
                        }
                    }
                    if (hasFcm) fcmPkgs.add(p);
                    if (hasHms) hmsPkgs.add(p);
                }
            }
        } catch (Throwable ignored) {}

        // Always include currently enabled FCM packages if installed
        fcmPkgs.addAll(fcmConfig.fcmAllowList);

        PushScanResult res = new PushScanResult();
        for (String p : fcmPkgs) {
            if ("com.google.android.gms".equals(p) || "com.android.vending".equals(p)) continue;
            if (getPackageName().equals(p)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                boolean isUser = (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                        || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                        || "com.google.android.gm".equals(p);
                if (!isUser) continue;
                AppChoice ac = new AppChoice();
                ac.pkg = p;
                CharSequence lbl = pm.getApplicationLabel(ai);
                ac.label = lbl != null ? lbl.toString() : p;
                try {
                    PackageInfo pi = pm.getPackageInfo(p, 0);
                    ac.versionName = (pi != null && pi.versionName != null) ? pi.versionName : "";
                } catch (Throwable ignored) {
                    ac.versionName = "";
                }
                try {
                    String inst = pm.getInstallSourceInfo(p).getInstallingPackageName();
                    ac.playStore = "com.android.vending".equals(inst);
                } catch (Throwable ignored) {}
                res.fcmApps.add(ac);
            } catch (Throwable ignored) {}
        }

        for (String p : hmsPkgs) {
            if ("com.huawei.hwid".equals(p) || "one.yufz.hmspush".equals(p) || getPackageName().equals(p)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                boolean isUser = (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                        || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                if (!isUser) continue;
                HmsAppChoice hc = new HmsAppChoice();
                hc.pkg = p;
                CharSequence lbl = pm.getApplicationLabel(ai);
                hc.label = lbl != null ? lbl.toString() : p;
                try {
                    PackageInfo pi = pm.getPackageInfo(p, 0);
                    hc.versionName = (pi != null && pi.versionName != null) ? pi.versionName : "";
                } catch (Throwable ignored) {
                    hc.versionName = "";
                }
                hc.hasFcm = fcmPkgs.contains(p);
                res.hmsApps.add(hc);
            } catch (Throwable ignored) {}
        }

        Collections.sort(res.fcmApps, new Comparator<AppChoice>() {
            @Override public int compare(AppChoice a, AppChoice b) {
                boolean ca = fcmConfig.fcmAllowList.contains(a.pkg);
                boolean cb = fcmConfig.fcmAllowList.contains(b.pkg);
                if (ca != cb) return ca ? -1 : 1;
                if (a.playStore != b.playStore) return a.playStore ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        Collections.sort(res.hmsApps, new Comparator<HmsAppChoice>() {
            @Override public int compare(HmsAppChoice a, HmsAppChoice b) {
                // Pure HMS apps first (best candidates for HMSPush), then dual-channel
                if (a.hasFcm != b.hasFcm) return a.hasFcm ? 1 : -1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        android.util.Log.i("MYUI-PushScan", "Scanned push apps: fcm=" + res.fcmApps.size() + " hms=" + res.hmsApps.size());
        return res;
    }

    private List<AppChoice> scanUserAppsForGuard() {
        PackageManager pm = getPackageManager();
        List<AppChoice> list = new ArrayList<>();
        try {
            List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.MATCH_ALL);
            for (ApplicationInfo ai : apps) {
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && !"com.google.android.gm".equals(ai.packageName)) {
                    continue;
                }
                if (getPackageName().equals(ai.packageName)) continue;
                AppChoice ac = new AppChoice();
                ac.pkg = ai.packageName;
                CharSequence lbl = pm.getApplicationLabel(ai);
                ac.label = lbl != null ? lbl.toString() : ai.packageName;
                list.add(ac);
            }
        } catch (Throwable ignored) {}
        Collections.sort(list, new Comparator<AppChoice>() {
            @Override public int compare(AppChoice a, AppChoice b) {
                boolean ca = fcmConfig.guardProtectList.contains(a.pkg);
                boolean cb = fcmConfig.guardProtectList.contains(b.pkg);
                if (ca != cb) return ca ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return list;
    }

    private void showGuardAppPickerDialog() {
        final List<AppChoice> apps = scanUserAppsForGuard();
        if (apps.isEmpty()) {
            Toast.makeText(this, "未获取到应用列表", Toast.LENGTH_SHORT).show();
            return;
        }
        final Set<String> selected = new LinkedHashSet<>(fcmConfig.guardProtectList);
        final List<AppChoice> filtered = new ArrayList<>(apps);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(10), dp(16), dp(4));

        // Search row (input + clear button)
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable sBg = new GradientDrawable();
        sBg.setCornerRadius(dp(12));
        sBg.setColor(0x18808080);
        searchRow.setBackground(sBg);
        searchRow.setPadding(dp(12), dp(2), dp(8), dp(2));

        final EditText searchInput = new EditText(this);
        searchInput.setHint("搜索应用名或包名（如 淘宝 / qq / hms）");
        searchInput.setSingleLine(true);
        searchInput.setTextSize(14f);
        searchInput.setBackground(null);
        searchInput.setPadding(0, dp(8), dp(6), dp(8));
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView clearBtn = new TextView(this);
        clearBtn.setText("✕");
        clearBtn.setTextSize(14f);
        clearBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setPadding(dp(8), dp(6), dp(8), dp(6));
        clearBtn.setAlpha(0.65f);
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { searchInput.setText(""); }
        });
        searchRow.addView(clearBtn);
        container.addView(searchRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Status count line
        final TextView countTv = new TextView(this);
        countTv.setTextSize(12f);
        countTv.setAlpha(0.72f);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = dp(8);
        cLp.bottomMargin = dp(6);
        container.addView(countTv, cLp);

        final Runnable updateCount = new Runnable() {
            @Override public void run() {
                int selInstalled = 0;
                for (AppChoice a : apps) {
                    if (selected.contains(a.pkg)) selInstalled++;
                }
                countTv.setText("已勾选 " + selInstalled + " 个 · 显示 " + filtered.size() + " / " + apps.size() + " 个应用");
            }
        };
        updateCount.run();

        // Filterable ListView
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return filtered.size(); }
            @Override public AppChoice getItem(int pos) { return filtered.get(pos); }
            @Override public long getItemId(int pos) { return pos; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                TextView titleTv;
                TextView pkgTv;
                CheckBox cb;
                if (convertView == null) {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(4), dp(8), dp(4), dp(8));

                    LinearLayout col = new LinearLayout(MainActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);

                    titleTv = new TextView(MainActivity.this);
                    titleTv.setTextSize(14f);
                    titleTv.setTypeface(Typeface.DEFAULT_BOLD);
                    titleTv.setSingleLine(true);
                    col.addView(titleTv);

                    pkgTv = new TextView(MainActivity.this);
                    pkgTv.setTextSize(11.5f);
                    pkgTv.setAlpha(0.62f);
                    pkgTv.setSingleLine(true);
                    col.addView(pkgTv);

                    row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    cb = new CheckBox(MainActivity.this);
                    cb.setClickable(false);
                    cb.setFocusable(false);
                    cb.setFocusableInTouchMode(false);
                    row.addView(cb);

                    row.setTag(new Object[] { titleTv, pkgTv, cb });
                } else {
                    row = (LinearLayout) convertView;
                    Object[] h = (Object[]) row.getTag();
                    titleTv = (TextView) h[0];
                    pkgTv = (TextView) h[1];
                    cb = (CheckBox) h[2];
                }
                AppChoice a = filtered.get(position);
                titleTv.setText(a.label);
                pkgTv.setText(a.pkg);
                cb.setChecked(selected.contains(a.pkg));
                return row;
            }
        };

        ListView lv = new ListView(this);
        lv.setAdapter(adapter);
        lv.setDividerHeight(dp(1));
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= filtered.size()) return;
                String pkg = filtered.get(position).pkg;
                if (selected.contains(pkg)) selected.remove(pkg);
                else selected.add(pkg);
                updateCount.run();
                adapter.notifyDataSetChanged();
            }
        });
        int listHeight = Math.min(dp(400), Math.round(getResources().getDisplayMetrics().heightPixels * 0.48f));
        container.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listHeight));

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                String q = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                clearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                filtered.clear();
                if (q.isEmpty()) {
                    filtered.addAll(apps);
                } else {
                    for (AppChoice a : apps) {
                        if (a.label.toLowerCase(Locale.ROOT).contains(q)
                                || a.pkg.toLowerCase(Locale.ROOT).contains(q)) {
                            filtered.add(a);
                        }
                    }
                }
                updateCount.run();
                adapter.notifyDataSetChanged();
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("防安全中心 (DeviceGuard) 强杀名单")
                .setView(container)
                .setPositiveButton("保存生效", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        fcmConfig.guardProtectList.clear();
                        fcmConfig.guardProtectList.addAll(selected);
                        pushFcmConfig();
                        refreshFcmListsSummary();
                        Toast.makeText(MainActivity.this, "已更新防强杀保护名单", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        dialog.show();
        try {
            if (dialog.getWindow() != null) {
                dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        } catch (Throwable ignored) {}
    }

    private void refreshFcmListsSummary() {
        refreshFcmListsSummary(false);
    }

    private void refreshFcmListsSummary(final boolean showToast) {
        if (fcmAllowSummaryTv == null || guardProtectSummaryTv == null || fcmScannedListContainer == null) return;
        refreshGuardSummaryOnly();
        refreshHmsStatusCard();
        if (pushScanRunning) return;
        pushScanRunning = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final PushScanResult res = scanPushCapableApps();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        pushScanRunning = false;
                        if (isFinishing() || isDestroyed()) return;
                        lastScannedFcmApps = res.fcmApps;
                        lastScannedHmsApps = res.hmsApps;
                        renderFcmScannedList();
                        refreshHmsStatusCard();
                        refreshGuardSummaryOnly();
                        if (showToast) {
                            Toast.makeText(MainActivity.this,
                                    "扫描完成：FCM " + lastScannedFcmApps.size() + " 个 · HMS " + lastScannedHmsApps.size() + " 个",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }, "MYUI-PushScan").start();
    }

    private void renderFcmScannedList() {
        if (fcmAllowSummaryTv == null || fcmScannedListContainer == null) return;
        int enabledCount = 0;
        for (AppChoice a : lastScannedFcmApps) {
            if (fcmConfig.fcmAllowList.contains(a.pkg)) enabledCount++;
        }
        fcmAllowSummaryTv.setText("已自动扫描到 " + lastScannedFcmApps.size()
                + " 个支持 FCM 应用 · 当前开启 " + enabledCount + " 个");

        fcmScannedListContainer.removeAllViews();
        if (lastScannedFcmApps.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂未扫描到带 FCM 组件的第三方应用");
            empty.setTextSize(12.5f);
            empty.setAlpha(0.68f);
            empty.setPadding(dp(4), dp(6), dp(4), dp(6));
            fcmScannedListContainer.addView(empty);
        } else {
            for (int i = 0; i < lastScannedFcmApps.size(); i++) {
                final AppChoice app = lastScannedFcmApps.get(i);
                if (i > 0) {
                    View div = new View(this);
                    div.setBackgroundColor(0x1E808080);
                    fcmScannedListContainer.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                }
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(2), dp(7), dp(2), dp(7));

                LinearLayout infoCol = new LinearLayout(this);
                infoCol.setOrientation(LinearLayout.VERTICAL);

                LinearLayout nameLine = new LinearLayout(this);
                nameLine.setOrientation(LinearLayout.HORIZONTAL);
                nameLine.setGravity(Gravity.CENTER_VERTICAL);

                TextView nameTv = new TextView(this);
                nameTv.setText(app.label);
                nameTv.setTextSize(13.5f);
                nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                nameLine.addView(nameTv);

                TextView badge = new TextView(this);
                badge.setText(app.playStore ? "Play版" : "内置FCM");
                badge.setTextSize(10f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(0xFFFFFFFF);
                badge.setPadding(dp(6), dp(1), dp(6), dp(1));
                GradientDrawable bBg = new GradientDrawable();
                bBg.setCornerRadius(dp(6));
                bBg.setColor(app.playStore ? 0xFF059669 : 0xFF3B82F6);
                badge.setBackground(bBg);
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bLp.leftMargin = dp(6);
                nameLine.addView(badge, bLp);
                infoCol.addView(nameLine);

                TextView subTv = new TextView(this);
                String verPart = (app.versionName != null && !app.versionName.isEmpty()) ? (" · v" + app.versionName) : "";
                subTv.setText(app.pkg + verPart);
                subTv.setTextSize(11f);
                subTv.setAlpha(0.62f);
                subTv.setSingleLine(true);
                infoCol.addView(subTv);

                row.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                IosUi.IosSwitch sw = new IosUi.IosSwitch(this, iosTheme, true);
                sw.setCheckedSilent(fcmConfig.fcmAllowList.contains(app.pkg));
                sw.setOnCheckedListener(new IosUi.IosSwitch.OnCheckedListener() {
                    @Override public void onCheckedChanged(IosUi.IosSwitch b, boolean isChecked) {
                        if (isChecked) fcmConfig.fcmAllowList.add(app.pkg);
                        else fcmConfig.fcmAllowList.remove(app.pkg);
                        pushFcmConfig();
                        int cnt = 0;
                        for (AppChoice x : lastScannedFcmApps) {
                            if (fcmConfig.fcmAllowList.contains(x.pkg)) cnt++;
                        }
                        fcmAllowSummaryTv.setText("已自动扫描到 " + lastScannedFcmApps.size()
                                + " 个支持 FCM 应用 · 当前开启 " + cnt + " 个");
                    }
                });
                row.addView(sw);
                fcmScannedListContainer.addView(row);
            }
        }
    }

    private void refreshGuardSummaryOnly() {
        if (guardProtectSummaryTv == null) return;
        PackageManager pm = getPackageManager();
        List<String> gdNames = new ArrayList<>();
        for (String p : fcmConfig.guardProtectList) {
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                gdNames.add(pm.getApplicationLabel(ai).toString());
            } catch (Throwable ignored) {}
        }
        guardProtectSummaryTv.setText("当前额外防强杀名单（本机已装 " + gdNames.size() + " 个，以上已开启的 FCM 应用也会自动受保护）：\n"
                + (gdNames.isEmpty() ? "未勾选" : joinLabels(gdNames)));
    }

    private static String joinLabels(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private void pingFcmHook() {
        fcmHookActive = false;
        Intent ping = new Intent(FcmConfig.ACTION_PING);
        ping.setPackage("android");
        sendBroadcast(ping);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!fcmHookActive) updateFcmStatusUi(false);
            }
        }, 900L);
    }

    private void pushFcmConfig() {
        fcmConfig.saveApp(this);
        sendBroadcast(fcmConfig.toConfigBroadcastIntent());
    }

    private void updateFcmStatusUi(boolean active) {
        if (fcmStatusCard == null) return;
        boolean hasCnFeature = false;
        try {
            hasCnFeature = getPackageManager().hasSystemFeature("cn.google.services");
        } catch (Throwable ignored) {}

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(active ? 0xFF065F46 : 0xFF7F1D1D);
        fcmStatusCard.setBackground(bg);

        if (active) {
            fcmStatusTitle.setText("系统框架 FCM 增强运行中 ✓");
            String cnStr = !hasCnFeature
                    ? (fcmCnGmsStripped ? "已清除 ✓（方案 B 纯 LSPosed 生效）" : "已清除 ✓（完整国际版 GMS）")
                    : "仍存在（请开启去国行开关并重启）";
            fcmStatusSub.setText("国行 cn.google.services 限制：" + cnStr);
            fcmMetricsTv.setText("已强行唤醒 FCM：" + fcmWakeCount + " 次 · 放行 HMS 推送：" + fcmHmsBypassCount
                    + " 次 · 拦截强杀：" + fcmDgBlockCount + " 次 · 心跳：" + fcmHeartbeatCount + " 次\n最近唤醒：" + fcmLastWakeInfo
                    + "\n最近 HMS 放行：" + fcmLastHmsBypassInfo
                    + "\n最近拦截：" + fcmLastDgBlockInfo);
        } else {
            fcmStatusTitle.setText("等待系统框架 (android) Hook 生效");
            fcmStatusSub.setText("请在 LSPosed「myui系统增强」作用域中勾选「系统框架 (android)」，然后重启一次手机。");
            fcmMetricsTv.setText("当前系统 cn.google.services 状态：" + (hasCnFeature ? "存在（国行受限）" : "已清除 ✓"));
        }
    }

    // ==================== TAB 6: 截屏增强（三指下拉 + 去除截屏限制） ====================
    private View buildScreenshotTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        screenshotStatusCard = makeCard(0xFF1F2937);
        screenshotStatusTitle = new TextView(this);
        screenshotStatusTitle.setText("正在检测截屏增强状态...");
        screenshotStatusTitle.setTextColor(0xFFFFFFFF);
        screenshotStatusTitle.setTextSize(15.5f);
        screenshotStatusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        screenshotStatusCard.addView(screenshotStatusTitle);

        screenshotStatusSub = new TextView(this);
        screenshotStatusSub.setText("三指下拉需在 LSPosed 勾选「Moto 操作 (com.motorola.actions)」，去除截屏限制复用「系统框架 (android)」。");
        screenshotStatusSub.setTextColor(0xCCFFFFFF);
        screenshotStatusSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        screenshotStatusCard.addView(screenshotStatusSub, slp);

        screenshotMetricsTv = new TextView(this);
        screenshotMetricsTv.setTextColor(0xFFE2E8F0);
        screenshotMetricsTv.setTextSize(11.8f);
        screenshotMetricsTv.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(8);
        screenshotStatusCard.addView(screenshotMetricsTv, mlp);
        root.addView(screenshotStatusCard);

        root.addView(makeSectionHeader("去除截屏 / 录屏限制（FLAG_SECURE · 系统框架）"));
        LinearLayout secCard = makeCard(0x14808080);
        addSwitch(secCard, "开启去除截屏 / 录屏限制（自由开启或关闭，即时生效）", sysEnhanceConfig.disableSecureFlag, new OnToggle() {
            public void onToggle(boolean v) { sysEnhanceConfig.disableSecureFlag = v; pushSysEnhanceConfig(); }
        });
        addSwitch(secCard, "屏蔽应用截屏监听回调（防止部分 App 弹出“检测到截屏”提示）", sysEnhanceConfig.blockCaptureNotify, new OnToggle() {
            public void onToggle(boolean v) { sysEnhanceConfig.blockCaptureNotify = v; pushSysEnhanceConfig(); }
        });
        root.addView(secCard);

        root.addView(makeSectionHeader("Moto 三指下拉截屏（com.motorola.actions）"));
        LinearLayout swipeCard = makeCard(0x14808080);
        addSwitch(swipeCard, "开启三指下拉截屏总开关（关闭则恢复系统原手势）", swipeConfig.enabled, new OnToggle() {
            public void onToggle(boolean v) { swipeConfig.enabled = v; pushSwipeConfig(); }
        });
        addSwitch(swipeCard, "屏蔽原生三指点触长按截屏与冲突弹窗", swipeConfig.disableOriginalHold, new OnToggle() {
            public void onToggle(boolean v) { swipeConfig.disableOriginalHold = v; pushSwipeConfig(); }
        });
        addSwitch(swipeCard, "触发时截断底层触摸（pilferPointers，防列表误滚动）", swipeConfig.pilferPointers, new OnToggle() {
            public void onToggle(boolean v) { swipeConfig.pilferPointers = v; pushSwipeConfig(); }
        });
        addSwitch(swipeCard, "触发截屏时轻震反馈", swipeConfig.vibrateOnTrigger, new OnToggle() {
            public void onToggle(boolean v) { swipeConfig.vibrateOnTrigger = v; pushSwipeConfig(); }
        });
        addSwitch(swipeCard, "遵循 Moto 系统三指截屏禁用应用列表", swipeConfig.respectBlockedApps, new OnToggle() {
            public void onToggle(boolean v) { swipeConfig.respectBlockedApps = v; pushSwipeConfig(); }
        });
        addSwitch(swipeCard, "普通通话中跳过三指截屏防误触", swipeConfig.skipDuringCall, new OnToggle() {
            public void onToggle(boolean v) { swipeConfig.skipDuringCall = v; pushSwipeConfig(); }
        });
        addSlider(swipeCard, "三指下滑触发距离 (dp，推荐 65)", 35, 140, swipeConfig.swipeDistanceDp, new OnSlide() {
            public void onSlide(int val) { swipeConfig.swipeDistanceDp = val; pushSwipeConfig(); }
        });
        addSlider(swipeCard, "三指落指同步容差 (ms，推荐 450)", 200, 800, swipeConfig.maxJoinMs, new OnSlide() {
            public void onSlide(int val) { swipeConfig.maxJoinMs = val; pushSwipeConfig(); }
        });

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = dp(10);
        actRow.addView(makeActionBtn("测试原生截屏", 0xFF0F766E, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(SwipeConfig.ACTION_TEST_SCREENSHOT);
                i.setPackage(SwipeConfig.TARGET_PKG);
                sendBroadcast(i);
                Toast.makeText(MainActivity.this, "已触发 Moto 原生截屏测试", Toast.LENGTH_SHORT).show();
            }
        }));
        actRow.addView(makeActionBtn("刷新状态", 0xFF2563EB, new View.OnClickListener() {
            @Override public void onClick(View v) {
                pingSwipeHook();
                pingSysEnhanceHook();
            }
        }));
        swipeCard.addView(actRow, arLp);
        root.addView(swipeCard);

        LinearLayout tipCard = makeCard(0x14808080);
        TextView tip = new TextView(this);
        tip.setText("使用提示：\n1. 首次升级到 v1.5.0 后，请到 LSPosed → myui系统增强 作用域中补充勾选「Moto 操作 (com.motorola.actions)」，并停用/卸载此前单独安装的测试版模块以免重复生效；\n2. 去除截屏限制可解决银行、支付、隐私模式或视频软件截屏/录屏黑屏问题，不用时可随时关闭开关即时还原。");
        tip.setTextSize(12.5f);
        tip.setAlpha(0.85f);
        tip.setLineSpacing(dp(3), 1f);
        tipCard.addView(tip);
        root.addView(tipCard);

        return scroll;
    }

    private void pingSwipeHook() {
        swipeHookActive = false;
        Intent ping = new Intent(SwipeConfig.ACTION_PING);
        ping.setPackage(SwipeConfig.TARGET_PKG);
        sendBroadcast(ping);
        handler.postDelayed(new Runnable() {
            @Override public void run() { updateScreenshotStatusUi(); }
        }, 900L);
    }

    private void pushSwipeConfig() {
        swipeConfig.save(this);
        sendBroadcast(swipeConfig.toConfigIntent());
        updateScreenshotStatusUi();
    }

    private void pingSysEnhanceHook() {
        sysEnhanceHookActive = false;
        Intent ping = new Intent(SystemEnhanceConfig.ACTION_PING);
        ping.setPackage("android");
        sendBroadcast(ping);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                updateScreenshotStatusUi();
                updateNotesStatusUi(notesHookActive);
            }
        }, 900L);
    }

    private void pushSysEnhanceConfig() {
        sysEnhanceConfig.saveApp(this);
        sendBroadcast(sysEnhanceConfig.toConfigIntent());
        updateScreenshotStatusUi();
        updateNotesStatusUi(notesHookActive);
    }

    private void updateScreenshotStatusUi() {
        if (screenshotStatusCard == null) return;
        boolean bothOk = swipeHookActive && sysEnhanceHookActive;
        boolean anyOk = swipeHookActive || sysEnhanceHookActive;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(bothOk ? 0xFF065F46 : (anyOk ? 0xFF92400E : 0xFF7F1D1D));
        screenshotStatusCard.setBackground(bg);

        if (bothOk) {
            screenshotStatusTitle.setText("截屏增强已全部就绪 ✓");
        } else if (anyOk) {
            screenshotStatusTitle.setText("截屏增强部分生效");
        } else {
            screenshotStatusTitle.setText("等待截屏增强 Hook 生效");
        }

        String swipeStr = swipeHookActive
                ? (swipeConfig.enabled
                    ? (swipeMonitorReady ? "运行中 ✓（已接管输入通道）" : "已注入（等待开启系统三指截屏）")
                    : "已关闭（总开关关闭）")
                : "未激活（请勾选 Moto 操作）";
        String secStr = sysEnhanceHookActive
                ? (sysEnhanceConfig.disableSecureFlag ? "已解除限制 ✓" : "已关闭（恢复系统默认）")
                : "未激活（请重启系统框架）";
        screenshotStatusSub.setText("三指下拉截屏：" + swipeStr + "\n去除截屏限制：" + secStr);
        screenshotMetricsTv.setText("本次开机三指下拉触发：" + swipeCount + " 次 · 拦截原长按：" + swipeBlockedHoldCount
                + " 次 · 解除 FLAG_SECURE：" + secureBypassCount + " 次\n最近下拉：" + swipeLastTriggerInfo
                + (swipeHookActive && !swipeNativeEnabled ? "\n提示：系统设置 → 手势 → 三指截屏当前未开启，请先打开。" : ""));
    }

    // ==================== TAB 7: 微信通话录音 ====================
    private View buildCallRecTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        callRecStatusCard = makeCard(0xFF1F2937);
        callRecStatusTitle = new TextView(this);
        callRecStatusTitle.setText("正在检测系统级通话录音引擎...");
        callRecStatusTitle.setTextColor(0xFFFFFFFF);
        callRecStatusTitle.setTextSize(15.5f);
        callRecStatusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        callRecStatusCard.addView(callRecStatusTitle);

        callRecStatusSub = new TextView(this);
        callRecStatusSub.setText("纯系统框架级双向录音（不 Hook 微信本体）；更新 v1.5.0 后重启一次手机即生效。");
        callRecStatusSub.setTextColor(0xCCFFFFFF);
        callRecStatusSub.setTextSize(12.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(4);
        callRecStatusCard.addView(callRecStatusSub, slp);

        callRecTelemetryTv = new TextView(this);
        callRecTelemetryTv.setText("最近记录：等待连接系统服务...");
        callRecTelemetryTv.setTextColor(0xFFE2E8F0);
        callRecTelemetryTv.setTextSize(11.8f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(6);
        callRecStatusCard.addView(callRecTelemetryTv, tlp);

        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        ctrlRow.addView(makeActionBtn("刷新状态", 0xFF374151, new View.OnClickListener() {
            @Override public void onClick(View v) {
                sendCallRecCmd(CallRecConfig.CMD_PING, false);
                refreshCallRecList();
            }
        }));
        ctrlRow.addView(makeActionBtn("5秒自检", 0xFF0284C7, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!callRecHookActive) {
                    Toast.makeText(MainActivity.this, "请先重启手机使系统框架 Hook 生效", Toast.LENGTH_SHORT).show();
                    return;
                }
                sendCallRecCmd(CallRecConfig.CMD_SELF_TEST, true);
                Toast.makeText(MainActivity.this, "已开始 5 秒系统音频自检，请说句话测试…", Toast.LENGTH_SHORT).show();
            }
        }));
        callRecManualBtn = (TextView) makeActionBtn("手动录音", 0xFF059669, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!callRecHookActive) {
                    Toast.makeText(MainActivity.this, "请先重启手机使系统框架 Hook 生效", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (callRecLiveRecording) {
                    sendCallRecCmd(CallRecConfig.CMD_MANUAL_STOP, false);
                } else {
                    sendCallRecCmd(CallRecConfig.CMD_MANUAL_START, true);
                }
            }
        });
        ctrlRow.addView(callRecManualBtn);
        callRecStatusCard.addView(ctrlRow, clp);
        root.addView(callRecStatusCard);

        // Inline audio player card (hidden until playing)
        callRecPlayerCard = makeCard(0xFF1E293B);
        callRecPlayerCard.setVisibility(View.GONE);
        LinearLayout pTop = new LinearLayout(this);
        pTop.setOrientation(LinearLayout.HORIZONTAL);
        pTop.setGravity(Gravity.CENTER_VERTICAL);
        callRecPlayerTitle = new TextView(this);
        callRecPlayerTitle.setTextColor(0xFFFFFFFF);
        callRecPlayerTitle.setTextSize(13.5f);
        callRecPlayerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        callRecPlayerTitle.setSingleLine(true);
        callRecPlayerTitle.setEllipsize(TextUtils.TruncateAt.END);
        pTop.addView(callRecPlayerTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView closeP = new TextView(this);
        closeP.setText("关闭");
        closeP.setTextColor(0xFF94A3B8);
        closeP.setTextSize(12.5f);
        closeP.setPadding(dp(10), dp(4), dp(4), dp(4));
        closeP.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stopCallRecPlayback(); }
        });
        pTop.addView(closeP);
        callRecPlayerCard.addView(pTop);

        LinearLayout pCtrl = new LinearLayout(this);
        pCtrl.setOrientation(LinearLayout.HORIZONTAL);
        pCtrl.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pcp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcp.topMargin = dp(8);
        callRecPlayerPlayPauseBtn = (TextView) makeActionBtn("暂停", 0xFF059669, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleCallRecPlayPause(); }
        });
        pCtrl.addView(callRecPlayerPlayPauseBtn, new LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT));
        callRecPlayerSeek = new SeekBar(this);
        callRecPlayerSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser && callRecMediaPlayer != null) {
                    callRecPlayerTime.setText(formatMs(p) + " / " + formatMs(sb.getMax()));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { callRecUserSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                callRecUserSeeking = false;
                if (callRecMediaPlayer != null) {
                    try { callRecMediaPlayer.seekTo(sb.getProgress()); } catch (Throwable ignored) {}
                }
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        seekLp.leftMargin = dp(6);
        seekLp.rightMargin = dp(6);
        pCtrl.addView(callRecPlayerSeek, seekLp);
        callRecPlayerTime = new TextView(this);
        callRecPlayerTime.setText("00:00 / 00:00");
        callRecPlayerTime.setTextColor(0xFFCBD5E1);
        callRecPlayerTime.setTextSize(11f);
        pCtrl.addView(callRecPlayerTime);
        callRecPlayerCard.addView(pCtrl, pcp);
        root.addView(callRecPlayerCard);

        // Recordings list card
        LinearLayout recHdr = new LinearLayout(this);
        recHdr.setOrientation(LinearLayout.HORIZONTAL);
        recHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView recTitle = makeSectionHeader("通话录音记录");
        recHdr.addView(recTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        callRecListCountTv = new TextView(this);
        callRecListCountTv.setText("0 条");
        callRecListCountTv.setTextSize(12f);
        callRecListCountTv.setAlpha(0.7f);
        recHdr.addView(callRecListCountTv);
        root.addView(recHdr);

        LinearLayout listCard = makeCard(0x14808080);
        callRecListContainer = new LinearLayout(this);
        callRecListContainer.setOrientation(LinearLayout.VERTICAL);
        listCard.addView(callRecListContainer);
        root.addView(listCard);

        // Settings card
        root.addView(makeSectionHeader("微信通话录音设置（修改即时生效）"));
        LinearLayout cfgCard = makeCard(0x14808080);
        addSwitch(cfgCard, "开启微信通话自动录音总开关", callRecConfig.enabled, new OnToggle() {
            public void onToggle(boolean v) { callRecConfig.enabled = v; saveAndSyncCallRec(); }
        });
        addSwitch(cfgCard, "同时录制微信分身 (User 900)", callRecConfig.includeDualWeChat, new OnToggle() {
            public void onToggle(boolean v) { callRecConfig.includeDualWeChat = v; saveAndSyncCallRec(); }
        });
        addSwitch(cfgCard, "扩展录制其他语音通话 (QQ / 钉钉 / 企业微信 / 飞书 / TG / WA)", callRecConfig.includeOtherVoip, new OnToggle() {
            public void onToggle(boolean v) { callRecConfig.includeOtherVoip = v; saveAndSyncCallRec(); }
        });

        TextView fmtLbl = new TextView(this);
        fmtLbl.setText("录音编码格式");
        fmtLbl.setTextSize(13f);
        fmtLbl.setPadding(0, dp(8), 0, dp(5));
        cfgCard.addView(fmtLbl);
        LinearLayout fmtRow = new LinearLayout(this);
        fmtRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRecFmtM4a = makeRecChoiceBtn("M4A (AAC · 体积小)", new Runnable() {
            @Override public void run() { callRecConfig.format = CallRecConfig.FMT_M4A; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        btnRecFmtWav = makeRecChoiceBtn("WAV (无损 PCM)", new Runnable() {
            @Override public void run() { callRecConfig.format = CallRecConfig.FMT_WAV; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        fmtRow.addView(btnRecFmtM4a);
        fmtRow.addView(btnRecFmtWav);
        cfgCard.addView(fmtRow);

        TextView chLbl = new TextView(this);
        chLbl.setText("声道模式");
        chLbl.setTextSize(13f);
        chLbl.setPadding(0, dp(8), 0, dp(5));
        cfgCard.addView(chLbl);
        LinearLayout chRow = new LinearLayout(this);
        chRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRecChMono = makeRecChoiceBtn("单声道混音（推荐）", new Runnable() {
            @Override public void run() { callRecConfig.channelMode = CallRecConfig.CH_MONO; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        btnRecChStereo = makeRecChoiceBtn("双声道分离（左己/右对）", new Runnable() {
            @Override public void run() { callRecConfig.channelMode = CallRecConfig.CH_STEREO; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        chRow.addView(btnRecChMono);
        chRow.addView(btnRecChStereo);
        cfgCard.addView(chRow);

        TextView srcLbl = new TextView(this);
        srcLbl.setText("己方麦克风采集源（均不干扰微信通话）");
        srcLbl.setTextSize(13f);
        srcLbl.setPadding(0, dp(8), 0, dp(5));
        cfgCard.addView(srcLbl);
        LinearLayout srcRow1 = new LinearLayout(this);
        srcRow1.setOrientation(LinearLayout.HORIZONTAL);
        btnRecSrcAuto = makeRecChoiceBtn("自动智能（推荐）", new Runnable() {
            @Override public void run() { callRecConfig.txSourceMode = CallRecConfig.TX_SRC_AUTO; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        btnRecSrcVr = makeRecChoiceBtn("VOICE_RECOGNITION", new Runnable() {
            @Override public void run() { callRecConfig.txSourceMode = CallRecConfig.TX_SRC_VOICE_RECOGNITION; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        srcRow1.addView(btnRecSrcAuto);
        srcRow1.addView(btnRecSrcVr);
        cfgCard.addView(srcRow1);

        LinearLayout srcRow2 = new LinearLayout(this);
        srcRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sr2Lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sr2Lp.topMargin = dp(6);
        btnRecSrcMic = makeRecChoiceBtn("标准 MIC", new Runnable() {
            @Override public void run() { callRecConfig.txSourceMode = CallRecConfig.TX_SRC_MIC; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        btnRecSrcRaw = makeRecChoiceBtn("UNPROCESSED", new Runnable() {
            @Override public void run() { callRecConfig.txSourceMode = CallRecConfig.TX_SRC_UNPROCESSED; refreshCallRecChoices(); saveAndSyncCallRec(); }
        });
        srcRow2.addView(btnRecSrcMic);
        srcRow2.addView(btnRecSrcRaw);
        cfgCard.addView(srcRow2, sr2Lp);

        addSlider(cfgCard, "对方声音增益 (×0.1，12=1.2x)", 5, 30, Math.round(callRecConfig.rxGain * 10f), new OnSlide() {
            public void onSlide(int val) { callRecConfig.rxGain = val / 10.0f; saveAndSyncCallRec(); }
        });
        addSlider(cfgCard, "己方声音增益 (×0.1，12=1.2x)", 5, 30, Math.round(callRecConfig.txGain * 10f), new OnSlide() {
            public void onSlide(int val) { callRecConfig.txGain = val / 10.0f; saveAndSyncCallRec(); }
        });
        addSlider(cfgCard, "挂断防抖延迟 (秒，切换免提/蓝牙不断录)", 1, 6, callRecConfig.hangupDebounceMs / 1000, new OnSlide() {
            public void onSlide(int val) { callRecConfig.hangupDebounceMs = val * 1000; saveAndSyncCallRec(); }
        });
        addSwitch(cfgCard, "同步导出至 /sdcard/Recordings/WeChatCalls/", callRecConfig.exportToMediaStore, new OnToggle() {
            public void onToggle(boolean v) { callRecConfig.exportToMediaStore = v; saveAndSyncCallRec(); }
        });
        addSwitch(cfgCard, "显示录音状态与保存完成通知", callRecConfig.showNotification, new OnToggle() {
            public void onToggle(boolean v) {
                callRecConfig.showNotification = v;
                if (v) ensureNotifPermission();
                saveAndSyncCallRec();
            }
        });
        root.addView(cfgCard);

        refreshCallRecChoices();
        refreshCallRecList();
        return scroll;
    }

    private void ensureNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 202);
            }
        }
    }

    private TextView makeRecChoiceBtn(String label, final Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(6), dp(9), dp(6), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(3);
        lp.rightMargin = dp(3);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return tv;
    }

    private void refreshCallRecChoices() {
        styleRecChoice(btnRecFmtM4a, CallRecConfig.FMT_M4A.equals(callRecConfig.format));
        styleRecChoice(btnRecFmtWav, CallRecConfig.FMT_WAV.equals(callRecConfig.format));
        styleRecChoice(btnRecChMono, CallRecConfig.CH_MONO.equals(callRecConfig.channelMode));
        styleRecChoice(btnRecChStereo, CallRecConfig.CH_STEREO.equals(callRecConfig.channelMode));
        styleRecChoice(btnRecSrcAuto, callRecConfig.txSourceMode == CallRecConfig.TX_SRC_AUTO);
        styleRecChoice(btnRecSrcVr, callRecConfig.txSourceMode == CallRecConfig.TX_SRC_VOICE_RECOGNITION);
        styleRecChoice(btnRecSrcMic, callRecConfig.txSourceMode == CallRecConfig.TX_SRC_MIC);
        styleRecChoice(btnRecSrcRaw, callRecConfig.txSourceMode == CallRecConfig.TX_SRC_UNPROCESSED);
    }

    private void styleRecChoice(TextView tv, boolean sel) {
        if (tv == null) return;
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(10));
        if (sel) {
            d.setColor(iosTheme.accent);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            d.setColor(iosTheme.segBg);
            tv.setTextColor(iosTheme.sub);
            tv.setTypeface(Typeface.DEFAULT);
        }
        tv.setBackground(d);
    }

    private void saveAndSyncCallRec() {
        callRecConfig.saveToPrefs(this);
        sendCallRecCmd(CallRecConfig.CMD_RELOAD_CONFIG, true);
    }

    private void sendCallRecCmd(String cmd, boolean includeConfig) {
        Intent i = new Intent(CallRecConfig.ACTION_CMD);
        i.setPackage("android");
        i.putExtra(CallRecConfig.EXTRA_CMD, cmd);
        if (includeConfig) i.putExtra(CallRecConfig.EXTRA_CONFIG_JSON, callRecConfig.toJson());
        sendBroadcast(i);
    }

    private void applyCallRecStatusJson(String json) {
        if (json == null || json.isEmpty() || callRecStatusCard == null) return;
        try {
            JSONObject j = new JSONObject(json);
            callRecHookActive = j.optBoolean("hookActive", false);
            callRecLiveRecording = j.optBoolean("recording", false);
            String activeLabel = j.optString("activeLabel", "");
            String lastSummary = j.optString("lastSummary", "尚未录制");
            String lastError = j.optString("lastError", "");
            int totalCount = j.optInt("totalRecordedCount", 0);

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(16));
            if (callRecLiveRecording) {
                bg.setColor(0xFF991B1B);
                long liveMs = j.optLong("liveDurationMs", 0L);
                callRecStatusTitle.setText("● 正在录音 · " + activeLabel + " (" + formatMs(liveMs) + ")");
                double rxDb = j.optDouble("liveRxPeakDb", -96.0);
                double txDb = j.optDouble("liveTxPeakDb", -96.0);
                boolean txSil = j.optBoolean("liveTxSilenced", false);
                callRecStatusSub.setText(String.format(Locale.US,
                        "对方(%s): %.0f dB · 己方(%s): %.0f dB%s",
                        j.optString("liveRxStatus", ""), rxDb,
                        j.optString("liveTxStatus", ""), txDb,
                        txSil ? " [系统静音]" : ""));
                callRecManualBtn.setText("停止录音");
                GradientDrawable mb = new GradientDrawable();
                mb.setCornerRadius(dp(12));
                mb.setColor(0xFFDC2626);
                callRecManualBtn.setBackground(mb);
                handler.removeCallbacks(callRecPollTicker);
                handler.postDelayed(callRecPollTicker, 1000L);
            } else if (callRecHookActive) {
                bg.setColor(callRecConfig.enabled ? 0xFF065F46 : 0xFF374151);
                callRecStatusTitle.setText(callRecConfig.enabled
                        ? "系统级微信通话录音已激活 ✓"
                        : "系统级微信通话录音已关闭");
                callRecStatusSub.setText(callRecConfig.enabled
                        ? "自动监控微信主空间与分身通话中（本次开机已录制 " + totalCount + " 次）"
                        : "总开关已关闭，开启下方开关后下次通话立即生效。");
                callRecManualBtn.setText("手动录音");
                GradientDrawable mb = new GradientDrawable();
                mb.setCornerRadius(dp(12));
                mb.setColor(0xFF059669);
                callRecManualBtn.setBackground(mb);
                handler.removeCallbacks(callRecPollTicker);
            } else {
                bg.setColor(0xFF7F1D1D);
                callRecStatusTitle.setText("等待系统框架 (android) Hook 生效");
                callRecStatusSub.setText("请确认 LSPosed 已勾选「系统框架 (android)」并重启手机一次。");
            }
            callRecStatusCard.setBackground(bg);

            if (lastError != null && !lastError.isEmpty()) {
                callRecTelemetryTv.setText("最近错误：" + lastError);
            } else {
                callRecTelemetryTv.setText("最近结果：" + lastSummary);
            }
        } catch (Throwable ignored) {}
    }

    private void refreshCallRecList() {
        if (callRecListContainer == null || callRecListCountTv == null) return;
        List<RecordingStore.RecordItem> items = RecordingStore.listAll(this);
        callRecListCountTv.setText(items.size() + " 条");
        callRecListContainer.removeAllViews();

        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无通话录音。接通微信语音/视频通话将自动双向录制并显示于此，也可点上方「5秒自检」快速验证。");
            empty.setTextSize(12.5f);
            empty.setAlpha(0.72f);
            empty.setLineSpacing(dp(3), 1f);
            callRecListContainer.addView(empty);
            return;
        }

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        for (int i = 0; i < items.size(); i++) {
            final RecordingStore.RecordItem item = items.get(i);
            if (i > 0) {
                View div = new View(this);
                div.setBackgroundColor(0x22808080);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
                dlp.topMargin = dp(6);
                dlp.bottomMargin = dp(6);
                callRecListContainer.addView(div, dlp);
            }

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView nameTv = new TextView(this);
            nameTv.setText(item.label != null && !item.label.isEmpty() ? item.label : item.fileName);
            nameTv.setTextSize(14f);
            nameTv.setTypeface(Typeface.DEFAULT_BOLD);
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            top.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView badge = new TextView(this);
            String fmtTag = (item.format != null ? item.format.toUpperCase(Locale.US) : "M4A")
                    + (CallRecConfig.CH_STEREO.equals(item.channelMode) ? " · 双声道" : "");
            badge.setText(fmtTag);
            badge.setTextSize(10.5f);
            badge.setTextColor(0xFFFFFFFF);
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            GradientDrawable bbg = new GradientDrawable();
            bbg.setColor(0xFF0F766E);
            bbg.setCornerRadius(dp(6));
            badge.setBackground(bbg);
            top.addView(badge);
            row.addView(top);

            String dateStr = item.startWallMs > 0 ? sdf.format(new Date(item.startWallMs)) : "";
            String durStr = item.durationMs > 0 ? formatMs(item.durationMs) : "--:--";
            String sizeStr = formatBytes(item.fileSize);
            String trackInfo = (item.rxHasAudio && item.txHasAudio) ? "双向✓"
                    : (item.rxHasAudio ? (item.txSilenced ? "仅对方(己方被静音)" : "仅对方")
                    : (item.txHasAudio ? "仅己方" : "低音量"));
            TextView metaTv = new TextView(this);
            metaTv.setText(dateStr + " · " + durStr + " · " + sizeStr + " · " + trackInfo);
            metaTv.setTextSize(11.5f);
            metaTv.setAlpha(0.75f);
            metaTv.setPadding(0, dp(3), 0, dp(6));
            row.addView(metaTv);

            LinearLayout acts = new LinearLayout(this);
            acts.setOrientation(LinearLayout.HORIZONTAL);
            boolean playing = item.fileName.equals(callRecPlayingFile);
            acts.addView(makeActionBtn(playing ? "播放中" : "播放", 0xFF059669, new View.OnClickListener() {
                @Override public void onClick(View v) { playCallRecItem(item); }
            }));
            acts.addView(makeActionBtn("分享", 0xFF2563EB, new View.OnClickListener() {
                @Override public void onClick(View v) { shareCallRecItem(item); }
            }));
            acts.addView(makeActionBtn("备注", 0xFF4B5563, new View.OnClickListener() {
                @Override public void onClick(View v) { showRenameCallRecDialog(item); }
            }));
            acts.addView(makeActionBtn("删除", 0xFFDC2626, new View.OnClickListener() {
                @Override public void onClick(View v) { confirmDeleteCallRec(item); }
            }));
            row.addView(acts);
            callRecListContainer.addView(row);
        }
    }

    private void playCallRecItem(RecordingStore.RecordItem item) {
        File f = RecordingStore.getFile(this, item.fileName);
        if (f == null || !f.exists()) {
            Toast.makeText(this, "录音文件不存在", Toast.LENGTH_SHORT).show();
            refreshCallRecList();
            return;
        }
        stopCallRecPlayback();
        try {
            callRecMediaPlayer = new MediaPlayer();
            callRecMediaPlayer.setDataSource(f.getAbsolutePath());
            callRecMediaPlayer.prepare();
            callRecMediaPlayer.start();
            callRecPlayingFile = item.fileName;

            callRecPlayerTitle.setText(item.label != null ? item.label : item.fileName);
            callRecPlayerSeek.setMax(Math.max(1, callRecMediaPlayer.getDuration()));
            callRecPlayerSeek.setProgress(0);
            callRecPlayerTime.setText("00:00 / " + formatMs(callRecMediaPlayer.getDuration()));
            callRecPlayerPlayPauseBtn.setText("暂停");
            callRecPlayerCard.setVisibility(View.VISIBLE);

            callRecMediaPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) {
                    callRecPlayerPlayPauseBtn.setText("重播");
                    callRecPlayerSeek.setProgress(callRecPlayerSeek.getMax());
                }
            });
            handler.post(callRecPlayerTicker);
            refreshCallRecList();
        } catch (Throwable t) {
            Toast.makeText(this, "播放失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
            stopCallRecPlayback();
        }
    }

    private void toggleCallRecPlayPause() {
        if (callRecMediaPlayer == null) return;
        try {
            if (callRecMediaPlayer.isPlaying()) {
                callRecMediaPlayer.pause();
                callRecPlayerPlayPauseBtn.setText("播放");
                handler.removeCallbacks(callRecPlayerTicker);
            } else {
                callRecMediaPlayer.start();
                callRecPlayerPlayPauseBtn.setText("暂停");
                handler.post(callRecPlayerTicker);
            }
        } catch (Throwable ignored) {}
    }

    private void stopCallRecPlayback() {
        handler.removeCallbacks(callRecPlayerTicker);
        if (callRecMediaPlayer != null) {
            try { callRecMediaPlayer.stop(); } catch (Throwable ignored) {}
            try { callRecMediaPlayer.release(); } catch (Throwable ignored) {}
            callRecMediaPlayer = null;
        }
        callRecPlayingFile = null;
        if (callRecPlayerCard != null) callRecPlayerCard.setVisibility(View.GONE);
    }

    private void shareCallRecItem(RecordingStore.RecordItem item) {
        try {
            Uri uri = ShareFileProvider.uriForFile(item.fileName);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(CallRecConfig.FMT_WAV.equals(item.format) ? "audio/wav" : "audio/mp4");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, item.label);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "分享通话录音"));
        } catch (Throwable t) {
            Toast.makeText(this, "分享失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showRenameCallRecDialog(final RecordingStore.RecordItem item) {
        final EditText et = new EditText(this);
        et.setText(item.label != null ? item.label : "");
        et.setHint("输入联系人姓名或备注");
        et.setPadding(dp(18), dp(12), dp(18), dp(12));
        new AlertDialog.Builder(this)
                .setTitle("修改录音备注")
                .setView(et)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String nv = et.getText().toString().trim();
                        if (!nv.isEmpty()) {
                            RecordingStore.rename(MainActivity.this, item.fileName, nv);
                            refreshCallRecList();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDeleteCallRec(final RecordingStore.RecordItem item) {
        new AlertDialog.Builder(this)
                .setTitle("删除录音")
                .setMessage("确认删除「" + item.label + "」？（仅删除应用内文件，不影响公共目录导出备份）")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (item.fileName.equals(callRecPlayingFile)) stopCallRecPlayback();
                        RecordingStore.delete(MainActivity.this, item.fileName);
                        refreshCallRecList();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static String formatMs(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    // ==================== Lifecycle & IPC ====================
    @Override
    protected void onResume() {
        super.onResume();
        pingSystemUI();
        pingPinHook();
        pingNotesHook();
        pingFcmHook();
        pingSwipeHook();
        pingSysEnhanceHook();
        sendCallRecCmd(CallRecConfig.CMD_PING, false);
        refreshTodoPreview();
        refreshFcmListsSummary();
        refreshCallRecList();
        if (inDetailView && activeTab == 3) checkTripDaemonAsync();
        if (inDetailView && activeTab == 8) {
            startCamStabGyroPreview();
            probeCamStabHardware();
            pingCamStabTargets();
        }
        syncHomeCardsUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(callRecPollTicker);
        stopCamStabGyroPreview();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopCallRecPlayback();
        if (pongReceiver != null) {
            try { unregisterReceiver(pongReceiver); } catch (Throwable ignored) {}
        }
    }

    private void registerPongReceiver() {
        pongReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String act = intent.getAction();
                if (IslandConfig.ACTION_PONG.equals(act)) {
                    islandActive = true;
                    updateIslandStatusUi(true);
                } else if (PinUnlockHook.ACTION_PIN_PONG.equals(act)) {
                    pinHookActive = true;
                    boolean en = intent.getBooleanExtra(PinUnlockHook.KEY_ENABLED, pinAutoEnabled);
                    long sysLen = intent.getLongExtra("sys_pin_len", -1L);
                    long effLen = intent.getLongExtra("effective_pin_len", 4L);
                    updatePinStatusUi(true, en, sysLen, effLen);
                } else if (NotesConfig.ACTION_PONG.equals(act)) {
                    notesHookActive = true;
                    updateNotesStatusUi(true);
                } else if (NotesConfig.ACTION_TODOS_SNAPSHOT.equals(act)) {
                    String json = intent.getStringExtra("snapshot_json");
                    if (json != null && !json.isEmpty()) {
                        TodoCache.saveSnapshot(MainActivity.this, json);
                        refreshTodoPreview();
                    }
                } else if (FcmConfig.ACTION_PONG.equals(act)) {
                    fcmHookActive = true;
                    fcmCnGmsStripped = intent.getBooleanExtra("cnGmsStripped", false);
                    fcmWakeCount = intent.getIntExtra("wakeCount", 0);
                    fcmDgBlockCount = intent.getIntExtra("dgBlockCount", 0);
                    fcmHmsBypassCount = intent.getIntExtra("hmsBypassCount", 0);
                    fcmHeartbeatCount = intent.getIntExtra("heartbeatCount", 0);
                    String lw = intent.getStringExtra("lastWakeInfo");
                    String ld = intent.getStringExtra("lastDgBlockInfo");
                    String lh = intent.getStringExtra("lastHmsBypassInfo");
                    if (lw != null) fcmLastWakeInfo = lw;
                    if (ld != null) fcmLastDgBlockInfo = ld;
                    if (lh != null) fcmLastHmsBypassInfo = lh;
                    updateFcmStatusUi(true);
                } else if (SwipeConfig.ACTION_PONG.equals(act)) {
                    swipeHookActive = true;
                    swipeMonitorReady = intent.getBooleanExtra("monitorReady", false);
                    swipeNativeEnabled = intent.getBooleanExtra("nativeEnabled", true);
                    swipeCount = intent.getIntExtra("swipeCount", 0);
                    swipeBlockedHoldCount = intent.getIntExtra("blockedHoldCount", 0);
                    String li = intent.getStringExtra("lastTriggerInfo");
                    if (li != null) swipeLastTriggerInfo = li;
                    updateScreenshotStatusUi();
                } else if (SystemEnhanceConfig.ACTION_PONG.equals(act)) {
                    sysEnhanceHookActive = intent.getBooleanExtra("hooksReady", true);
                    secureBypassCount = intent.getIntExtra("secureBypassCount", 0);
                    notesWakeCount = intent.getIntExtra("notesWakeCount", 0);
                    String wn = intent.getStringExtra("lastNotesWakeInfo");
                    if (wn != null) lastNotesWakeInfo = wn;
                    updateScreenshotStatusUi();
                    updateNotesStatusUi(notesHookActive);
                } else if (CallRecConfig.ACTION_STATUS_REPLY.equals(act)) {
                    applyCallRecStatusJson(intent.getStringExtra(CallRecConfig.EXTRA_STATUS_JSON));
                } else if (CallRecConfig.ACTION_RECORDINGS_UPDATED.equals(act)) {
                    refreshCallRecList();
                    sendCallRecCmd(CallRecConfig.CMD_PING, false);
                } else if (StabConfig.ACTION_PONG.equals(act)) {
                    onCamStabPong(intent);
                }
                syncHomeCardsUi();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(IslandConfig.ACTION_PONG);
        f.addAction(PinUnlockHook.ACTION_PIN_PONG);
        f.addAction(NotesConfig.ACTION_PONG);
        f.addAction(NotesConfig.ACTION_TODOS_SNAPSHOT);
        f.addAction(FcmConfig.ACTION_PONG);
        f.addAction(SwipeConfig.ACTION_PONG);
        f.addAction(SystemEnhanceConfig.ACTION_PONG);
        f.addAction(CallRecConfig.ACTION_STATUS_REPLY);
        f.addAction(CallRecConfig.ACTION_RECORDINGS_UPDATED);
        f.addAction(StabConfig.ACTION_PONG);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pongReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(pongReceiver, f);
    }

    private void pingPinHook() {
        pinHookActive = false;
        Intent ping = new Intent(PinUnlockHook.ACTION_PIN_PING);
        ping.setPackage("com.android.systemui");
        sendBroadcast(ping);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!pinHookActive) updatePinStatusUi(false, pinAutoEnabled, -1L, 4L);
            }
        }, 900L);
    }

    private void updatePinStatusUi(boolean active, boolean enabled, long sysLen, long effLen) {
        if (pinStatusCard == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(active ? (enabled ? 0xFF065F46 : 0xFF374151) : 0xFF7F1D1D);
        pinStatusCard.setBackground(bg);
        if (!active) {
            pinStatusTitle.setText("锁屏增强尚未在 SystemUI 生效");
            pinStatusSub.setText("请确认 LSPosed 已启用「myui系统增强」并勾选「系统界面」，然后重启 SystemUI。");
        } else if (enabled) {
            pinStatusTitle.setText("锁屏 PIN 自动解锁已激活 ✓");
            String lenDesc = sysLen >= 4
                    ? ("系统记录 " + sysLen + " 位，当前生效 " + effLen + " 位")
                    : ("当前生效 " + effLen + " 位（解锁一次后将同步系统位数）");
            pinStatusSub.setText(lenDesc + "；输满位数即刻自动验证直达桌面，无需按确认键。");
        } else {
            pinStatusTitle.setText("锁屏 PIN 自动解锁已关闭");
            pinStatusSub.setText("当前使用系统原生锁屏逻辑（需手动点击确认键），开启下方开关后下次亮屏即生效。");
        }
    }

    private void pushPinConfig() {
        pinPrefs.edit()
                .putBoolean(PinUnlockHook.KEY_ENABLED, pinAutoEnabled)
                .putInt(PinUnlockHook.KEY_LENGTH_MODE, pinLengthMode)
                .apply();
        Intent i = new Intent(PinUnlockHook.ACTION_PIN_CONFIG);
        i.setPackage("com.android.systemui");
        i.putExtra(PinUnlockHook.KEY_ENABLED, pinAutoEnabled);
        i.putExtra(PinUnlockHook.KEY_LENGTH_MODE, pinLengthMode);
        sendBroadcast(i);
    }

    private void pingSystemUI() {
        islandActive = false;
        Intent ping = new Intent(IslandConfig.ACTION_PING);
        ping.setPackage("com.android.systemui");
        sendBroadcast(ping);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!islandActive) updateIslandStatusUi(false);
            }
        }, 900L);
    }

    private void updateIslandStatusUi(boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(active ? 0xFF065F46 : 0xFF7F1D1D);
        islandStatusCard.setBackground(bg);
        if (active) {
            islandStatusTitle.setText("SystemUI 灵动岛已激活运行中 ✓");
            islandStatusSub.setText("支持音乐、秒表/倒计时、录音机、消息、外卖、快充与蓝牙耳机；点击下方按钮立即测试。");
        } else {
            islandStatusTitle.setText("灵动岛尚未在 SystemUI 生效");
            islandStatusSub.setText("请打开 LSPosed → 模块 → 启用「myui系统增强」并勾选 系统界面 / 相机 / AI 出行，然后重启系统界面。");
        }
    }

    private void pushIslandConfig() {
        islandConfig.save(this);
        sendBroadcast(islandConfig.toBroadcastIntent());
    }

    private void pushCameraConfig(boolean enabled, int preDs, int postDs) {
        camPrefs.edit()
                .putBoolean("live_photo_enabled", enabled)
                .putInt("pre_capture_ds", preDs)
                .putInt("post_capture_ds", postDs)
                .apply();
        Intent i = new Intent(MotoLivePhotoHook.ACTION_CAMERA_CONFIG);
        i.setPackage("com.motorola.camera5");
        i.putExtra("live_photo_enabled", enabled);
        i.putExtra("pre_capture_ds", preDs);
        i.putExtra("post_capture_ds", postDs);
        sendBroadcast(i);
    }

    private void sendTest(String scene) {
        Intent i = new Intent(IslandConfig.ACTION_TEST);
        i.setPackage("com.android.systemui");
        i.putExtra("scene", scene);
        sendBroadcast(i);
    }

    // ==================== TAB 8: 相机防抖增强 ====================
    private View buildCamStabTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(28));
        scroll.addView(root);

        camStabStatusCard = makeCard(0xFF112338);
        camStabStatusTitle = new TextView(this);
        camStabStatusTitle.setText("正在检测相机硬件防抖能力...");
        camStabStatusTitle.setTextColor(0xFFFFFFFF);
        camStabStatusTitle.setTextSize(15.5f);
        camStabStatusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        camStabStatusCard.addView(camStabStatusTitle);

        camStabStatusSub = new TextView(this);
        camStabStatusSub.setText("支持任意版本微信、QQ、支付宝与系统相机（纯 Android 框架层 Hook，无特定版本限制）。");
        camStabStatusSub.setTextColor(0xD8FFFFFF);
        camStabStatusSub.setTextSize(12.2f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(5);
        camStabStatusCard.addView(camStabStatusSub, slp);

        camStabGyroLiveTv = new TextView(this);
        camStabGyroLiveTv.setText("实时陀螺仪：待开启");
        camStabGyroLiveTv.setTextColor(0xFF6EE7B7);
        camStabGyroLiveTv.setTextSize(12.2f);
        camStabGyroLiveTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(6);
        camStabStatusCard.addView(camStabGyroLiveTv, glp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(10);
        btnRow.addView(makeActionBtn("实时防抖测试台", iosTheme.accent, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, CameraTestActivity.class));
            }
        }));
        btnRow.addView(makeActionBtn("刷新应用遥测", 0x33FFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { pingCamStabTargets(); }
        }));
        camStabStatusCard.addView(btnRow, brLp);
        root.addView(camStabStatusCard);

        LinearLayout hookCard = makeCard(0x14808080);
        TextView hkTitle = new TextView(this);
        hkTitle.setText("已挂载应用实时遥测");
        hkTitle.setTextSize(13.5f);
        hkTitle.setTypeface(Typeface.DEFAULT_BOLD);
        hookCard.addView(hkTitle);

        camStabHookSummaryTv = new TextView(this);
        camStabHookSummaryTv.setText("等待目标应用（微信 / QQ / 相机等）回报...");
        camStabHookSummaryTv.setTextSize(12f);
        camStabHookSummaryTv.setAlpha(0.85f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(4);
        hookCard.addView(camStabHookSummaryTv, hlp);
        root.addView(hookCard);

        root.addView(makeSectionHeader("一、总开关与底层 HAL 防抖 / 防糊快门"));
        LinearLayout halCard = makeCard(0x14808080);
        addSwitch(halCard, "开启通用相机防抖增强", stabConfig.enabled, new OnToggle() {
            public void onToggle(boolean v) {
                stabConfig.enabled = v;
                pushCamStabConfig();
            }
        });
        addSwitch(halCard, "硬件 EIS / Vidhance 强制启用（有 OIS 优先 OIS）", stabConfig.hwEisEnabled, new OnToggle() {
            public void onToggle(boolean v) {
                stabConfig.hwEisEnabled = v;
                pushCamStabConfig();
            }
        });
        addSwitch(halCard, "高通 MFNR 多帧对齐 + ZSL + 连续对焦", stabConfig.hwMfnrZslEnabled, new OnToggle() {
            public void onToggle(boolean v) {
                stabConfig.hwMfnrZslEnabled = v;
                pushCamStabConfig();
            }
        });

        camStabFastShutterValTv = new TextView(this);
        camStabFastShutterValTv.setText("防糊高速快门策略：" + StabConfig.fastShutterLabel(stabConfig.fastShutterMode));
        camStabFastShutterValTv.setTextSize(13f);
        camStabFastShutterValTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams fslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fslp.topMargin = dp(8);
        fslp.bottomMargin = dp(6);
        halCard.addView(camStabFastShutterValTv, fslp);

        camStabFsRowContainer = new LinearLayout(this);
        camStabFsRowContainer.setOrientation(LinearLayout.HORIZONTAL);
        String[] fsLabels = new String[] { "关闭", "稳健(推荐)", "强力高速" };
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            TextView b = new TextView(this);
            b.setText(fsLabels[i]);
            b.setTextSize(12.2f);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(6), dp(8), dp(6), dp(8));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b.setLayoutParams(blp);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    stabConfig.fastShutterMode = mode;
                    updateCamStabFsBtnsUi();
                    pushCamStabConfig();
                }
            });
            camStabFsBtns[i] = b;
            camStabFsRowContainer.addView(b);
        }
        halCard.addView(camStabFsRowContainer);
        updateCamStabFsBtnsUi();
        root.addView(halCard);

        root.addView(makeSectionHeader("二、200Hz 陀螺仪「稳手快门」（根治按快门瞬间手抖）"));
        LinearLayout steadyCard = makeCard(0x14808080);
        addSwitch(steadyCard, "启用陀螺仪稳手快门（手稳 0ms 直拍，手抖自动避抖）", stabConfig.steadyShutterEnabled, new OnToggle() {
            public void onToggle(boolean v) {
                stabConfig.steadyShutterEnabled = v;
                pushCamStabConfig();
            }
        });
        addSlider(steadyCard, "稳态判定阈值 (°/s，越小越严格)", 4, 35, stabConfig.steadyThresholdDps, new OnSlide() {
            public void onSlide(int val) {
                stabConfig.steadyThresholdDps = val;
                pushCamStabConfig();
            }
        });
        addSlider(steadyCard, "最大等待稳态上限 (ms，超时强制拍不漏拍)", 100, 600, stabConfig.steadyMaxWaitMs, new OnSlide() {
            public void onSlide(int val) {
                stabConfig.steadyMaxWaitMs = (val / 10) * 10;
                pushCamStabConfig();
            }
        });
        root.addView(steadyCard);

        root.addView(makeSectionHeader("三、120Hz 实时陀螺仪取景防抖（无 OIS 救星）"));
        LinearLayout previewCard = makeCard(0x14808080);
        addSwitch(previewCard, "启用取景画面实时防抖（兼容 TextureView / GLSurfaceView）", stabConfig.previewGyroEnabled, new OnToggle() {
            public void onToggle(boolean v) {
                stabConfig.previewGyroEnabled = v;
                pushCamStabConfig();
            }
        });
        addSlider(previewCard, "取景防抖补偿强度 (%)", 0, 120, stabConfig.previewStrengthPct, new OnSlide() {
            public void onSlide(int val) {
                stabConfig.previewStrengthPct = val;
                pushCamStabConfig();
            }
        });
        addSlider(previewCard, "防抖边缘裁切余量 (% 绝不露黑边)", 4, 18, stabConfig.previewOverscanPct, new OnSlide() {
            public void onSlide(int val) {
                stabConfig.previewOverscanPct = val;
                pushCamStabConfig();
            }
        });
        addSwitch(previewCard, "取景顶部显示迷你稳手状态胶囊", stabConfig.showHudIndicator, new OnToggle() {
            public void onToggle(boolean v) {
                stabConfig.showHudIndicator = v;
                pushCamStabConfig();
            }
        });
        root.addView(previewCard);

        LinearLayout tipCard = makeCard(0x14808080);
        TextView tip = new TextView(this);
        tip.setText("使用与兼容性说明：\n"
                + "1. 全版本通用：仅 Hook Android 标准框架接口（Camera / Camera2 / TextureView / SurfaceView），不依赖微信或 QQ 的任何特定版本与内部混淆类，后续升级微信同样生效；\n"
                + "2. LSPosed 勾选：在 LSPosed → myui系统增强 中按需勾选微信、QQ、支付宝或任意相机应用，强停重开对应应用即生效（无需重启手机）；如此前安装过独立版「相机防抖增强」，请停用或卸载以免重复生效；\n"
                + "3. 微信零注入备用法：若不希望在 LSPosed 中勾选微信，聊天内长按「相册」也可直接调用 Moto 系统相机拍照。");
        tip.setTextSize(12.2f);
        tip.setAlpha(0.85f);
        tip.setLineSpacing(dp(3), 1f);
        tipCard.addView(tip);
        root.addView(tipCard);

        return scroll;
    }

    private void updateCamStabFsBtnsUi() {
        if (camStabFastShutterValTv != null) {
            camStabFastShutterValTv.setText("防糊高速快门策略：" + StabConfig.fastShutterLabel(stabConfig.fastShutterMode));
        }
        if (camStabFsRowContainer != null) {
            IosUi.styleSegmentedRow(this, iosTheme, camStabFsRowContainer, camStabFsBtns, stabConfig.fastShutterMode);
        }
    }

    private void startCamStabGyroPreview() {
        if (!camStabGyroAcquired) {
            GyroStabilizerEngine.get().acquire(this);
            camStabGyroAcquired = true;
        }
        handler.removeCallbacks(camStabGyroTicker);
        handler.post(camStabGyroTicker);
    }

    private void stopCamStabGyroPreview() {
        handler.removeCallbacks(camStabGyroTicker);
        if (camStabGyroAcquired) {
            GyroStabilizerEngine.get().release();
            camStabGyroAcquired = false;
        }
    }

    private void probeCamStabHardware() {
        if (camStabStatusTitle == null || camStabStatusSub == null) return;
        boolean xprefsOk = StabConfig.isLSPosedXPrefsActive(this);
        boolean hasOis = false, hasEis = false, hasPreviewEis = false, hasMfnr = false;
        String gyroName = "未检测到";
        try {
            SensorManager sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
            Sensor g = sm != null ? sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) : null;
            if (g != null) gyroName = g.getName() + " (" + (1000000 / Math.max(1000, g.getMinDelay())) + "Hz)";
        } catch (Throwable ignored) {}
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            CameraCharacteristics cc = cm.getCameraCharacteristics("0");
            int[] ois = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
            if (ois != null) for (int v : ois) if (v == 1) hasOis = true;
            int[] eis = cc.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
            if (eis != null) {
                for (int v : eis) {
                    if (v == 1) hasEis = true;
                    if (v == 2) hasPreviewEis = true;
                }
            }
            List<CaptureRequest.Key<?>> skeys = cc.getAvailableSessionKeys();
            if (skeys != null) {
                for (CaptureRequest.Key<?> k : skeys) {
                    if (k != null && "org.codeaurora.qcamera3.sessionParameters.enableMFNR".equals(k.getName())) {
                        hasMfnr = true;
                    }
                }
            }
        } catch (Throwable ignored) {}

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(xprefsOk ? 0xFF0B6E4F : 0xFF1C4E80);
        if (camStabStatusCard != null) camStabStatusCard.setBackground(bg);

        camStabStatusTitle.setText(xprefsOk
                ? "相机防抖跨进程同步已就绪 ✓ (v" + VERSION + ")"
                : "相机防抖就绪（待在 LSPosed 启用并勾选目标应用）");
        camStabStatusSub.setText(String.format(Locale.US,
                "后置主摄：OIS=%s · 硬件EIS=%s · 高通MFNR=%s\n陀螺仪：%s",
                hasOis ? "有" : "无（五层协同防抖生效）",
                hasPreviewEis ? "预览+视频EIS" : (hasEis ? "Vidhance/EISv2" : "无"),
                hasMfnr ? "支持" : "标准",
                gyroName));
    }

    private void pushCamStabConfig() {
        stabConfig.saveToApp(this);
        for (String pkg : CAM_STAB_TARGET_PKGS) {
            try { sendBroadcast(stabConfig.toConfigIntent(pkg)); } catch (Throwable ignored) {}
        }
    }

    private void pingCamStabTargets() {
        camStabPongLog.setLength(0);
        camStabPongCount = 0;
        if (camStabHookSummaryTv != null) {
            camStabHookSummaryTv.setText("正在探测已勾选作用域的应用进程...");
        }
        for (String pkg : CAM_STAB_TARGET_PKGS) {
            try {
                Intent ping = new Intent(StabConfig.ACTION_PING);
                ping.setPackage(pkg);
                sendBroadcast(ping);
            } catch (Throwable ignored) {}
        }
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (camStabPongCount == 0 && camStabHookSummaryTv != null) {
                    camStabHookSummaryTv.setText("暂未收到已运行目标应用响应。\n请在 LSPosed → myui系统增强 中勾选微信 / QQ / 相机并重开该应用，再点击「刷新应用遥测」。");
                }
            }
        }, 700L);
    }

    private void onCamStabPong(Intent intent) {
        String pkg = intent.getStringExtra("pkg");
        String api = intent.getStringExtra("lastApiUsed");
        int eis = intent.getIntExtra("hwEisCount", 0);
        int sess = intent.getIntExtra("sessionParamCount", 0);
        int mfnr = intent.getIntExtra("mfnrCount", 0);
        int fast = intent.getIntExtra("fastShutterCount", 0);
        int steady = intent.getIntExtra("steadyShutterCount", 0);
        int delayed = intent.getIntExtra("steadyDelayedCount", 0);
        long avgWait = intent.getLongExtra("avgWaitMs", 0L);
        String lastEv = intent.getStringExtra("lastEvent");
        camStabPongCount++;
        String line = String.format(Locale.US,
                "✓ %s [%s]\n   EIS:%d · Session:%d · MFNR:%d · 提速:%d · 稳手:%d(避抖%d次/均%dms)\n   最近: %s",
                pkg, api, eis, sess, mfnr, fast, steady, delayed, avgWait, lastEv);
        if (camStabPongLog.length() > 0) camStabPongLog.append("\n");
        camStabPongLog.append(line);
        if (camStabHookSummaryTv != null) {
            camStabHookSummaryTv.setText(camStabPongLog.toString());
        }
    }

    // ==================== Apple iOS UI Helpers ====================
    private LinearLayout makeCard(int color) {
        if (color == 0x14808080) {
            return IosUi.makeIosCard(this, iosTheme);
        }
        // Calibrate legacy dark hero colors into crisp Apple-grade Hero Cards
        int refined = color;
        if (color == 0xFF1F2937) refined = iosTheme.dark ? 0xFF1C1C1E : 0xFF1E293B;
        else if (color == 0xFF1E3A5F) refined = 0xFF1C4E80;
        else if (color == 0xFF173A36) refined = 0xFF0F6B54;
        else if (color == 0xFF112338) refined = 0xFF163C6B;

        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(16), dp(15), dp(16), dp(15));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(refined);
        bg.setStroke(Math.max(1, dp(0.5f)), 0x22FFFFFF);
        ll.setBackground(bg);
        if (!iosTheme.dark) ll.setElevation(dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        ll.setLayoutParams(lp);
        return ll;
    }

    private TextView makeSectionHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(iosTheme.sub);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(6);
        lp.leftMargin = dp(12);
        tv.setLayoutParams(lp);
        return tv;
    }

    private View makeTestBtn(String label, final String scene, int color) {
        TextView btn = IosUi.makePillBtn(this, label, color, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { sendTest(scene); }
        });
        btn.setTextSize(12.5f);
        btn.setPadding(dp(6), dp(10), dp(6), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        btn.setLayoutParams(lp);
        return btn;
    }

    private View makeActionBtn(String label, int color, View.OnClickListener l) {
        TextView tv = IosUi.makePillBtn(this, label, color, 0xFFFFFFFF, l);
        tv.setTextSize(13f);
        tv.setSingleLine(true);
        tv.setPadding(dp(10), dp(11), dp(10), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private interface OnToggle { void onToggle(boolean v); }
    private interface OnSlide { void onSlide(int val); }

    private void addSwitch(LinearLayout parent, String title, boolean checked, final OnToggle cb) {
        if (parent.getChildCount() > 0) {
            parent.addView(IosUi.makeHairline(this, iosTheme, 0));
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(iosTheme.fg);
        tv.setTextSize(14f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = dp(10);
        row.addView(tv, tlp);

        final IosUi.IosSwitch sw = new IosUi.IosSwitch(this, iosTheme, false);
        sw.setCheckedSilent(checked);
        sw.setOnCheckedListener(new IosUi.IosSwitch.OnCheckedListener() {
            @Override public void onCheckedChanged(IosUi.IosSwitch view, boolean isChecked) {
                cb.onToggle(isChecked);
                syncHomeCardsUi();
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.toggle(); }
        });
        row.addView(sw);
        parent.addView(row);
    }

    private void addSlider(LinearLayout parent, final String title, final int min, int max, int current, final OnSlide cb) {
        if (parent.getChildCount() > 0) {
            parent.addView(IosUi.makeHairline(this, iosTheme, 0));
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(6), 0, dp(4));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(iosTheme.fg);
        label.setTextSize(13.5f);
        top.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView valTv = new TextView(this);
        valTv.setText(String.valueOf(current));
        valTv.setTextColor(iosTheme.accent);
        valTv.setTextSize(13.5f);
        valTv.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(valTv);
        wrap.addView(top);

        IosUi.IosSlider slider = new IosUi.IosSlider(this, iosTheme, min, max, current);
        slider.setOnSlideListener(new IosUi.IosSlider.OnSlideListener() {
            @Override public void onSlide(int val, boolean fromUser) {
                valTv.setText(String.valueOf(val));
                if (fromUser) cb.onSlide(val);
            }
        });
        wrap.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(wrap);
    }

    private void addDeciSlider(LinearLayout parent, final String title, final int minDs, int maxDs, int currentDs, final OnSlide cb) {
        if (parent.getChildCount() > 0) {
            parent.addView(IosUi.makeHairline(this, iosTheme, 0));
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(6), 0, dp(4));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(iosTheme.fg);
        label.setTextSize(13.5f);
        top.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView valTv = new TextView(this);
        valTv.setText(String.format(Locale.US, "%.1f 秒", currentDs / 10.0));
        valTv.setTextColor(iosTheme.accent);
        valTv.setTextSize(13.5f);
        valTv.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(valTv);
        wrap.addView(top);

        IosUi.IosSlider slider = new IosUi.IosSlider(this, iosTheme, minDs, maxDs, currentDs);
        slider.setOnSlideListener(new IosUi.IosSlider.OnSlideListener() {
            @Override public void onSlide(int val, boolean fromUser) {
                valTv.setText(String.format(Locale.US, "%.1f 秒", val / 10.0));
                if (fromUser) cb.onSlide(val);
            }
        });
        wrap.addView(slider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(wrap);
    }
}
