package com.mario.myuienhance;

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
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.mario.myuienhance.camera.MotoLivePhotoHook;
import com.mario.myuienhance.fcm.FcmConfig;
import com.mario.myuienhance.island.IslandConfig;
import com.mario.myuienhance.notes.MntcCodec;
import com.mario.myuienhance.notes.NotesConfig;
import com.mario.myuienhance.notes.TodoCache;
import com.mario.myuienhance.notes.TodoWidgetProvider;
import com.mario.myuienhance.systemui.PinUnlockHook;
import com.xiaodi.tripsync.TripModel;

import java.io.BufferedReader;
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
    private static final String VERSION = "1.4.2";
    private static final String SYNC_ONCE = "/data/adb/tripsync/sync-once.sh";

    private IslandConfig islandConfig;
    private NotesConfig notesConfig;
    private FcmConfig fcmConfig;
    private SharedPreferences camPrefs;
    private SharedPreferences pinPrefs;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver pongReceiver;
    private boolean islandActive = false;
    private boolean pinHookActive = false;
    private boolean notesHookActive = false;
    private boolean fcmHookActive = false;

    private int activeTab = 0; // 0=灵动岛, 1=锁屏, 2=相机, 3=行程, 4=笔记, 5=FCM
    private final TextView[] tabBtns = new TextView[6];
    private final View[] tabPages = new View[6];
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
    private Button syncButton;
    private TextView tripDaemonBadge;

    // Notes tab refs
    private LinearLayout notesStatusCard;
    private TextView notesStatusTitle;
    private TextView notesStatusSub;
    private TextView todoSummaryTv;
    private LinearLayout todoPreviewList;

    // FCM tab refs
    private LinearLayout fcmStatusCard;
    private TextView fcmStatusTitle;
    private TextView fcmStatusSub;
    private TextView fcmMetricsTv;
    private TextView fcmAllowSummaryTv;
    private LinearLayout fcmScannedListContainer;
    private TextView guardProtectSummaryTv;
    private List<AppChoice> lastScannedFcmApps = new ArrayList<>();
    private boolean fcmCnGmsStripped = false;
    private int fcmWakeCount = 0;
    private int fcmDgBlockCount = 0;
    private int fcmHeartbeatCount = 0;
    private String fcmLastWakeInfo = "尚无记录";
    private String fcmLastDgBlockInfo = "尚无记录";

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        islandConfig = IslandConfig.load(this);
        notesConfig = NotesConfig.load(this);
        fcmConfig = FcmConfig.loadApp(this);
        camPrefs = getSharedPreferences(MotoLivePhotoHook.PREFS_NAME, MODE_PRIVATE);
        pinPrefs = getSharedPreferences(PinUnlockHook.PREFS_NAME, MODE_PRIVATE);
        pinAutoEnabled = pinPrefs.getBoolean(PinUnlockHook.KEY_ENABLED, true);
        pinLengthMode = pinPrefs.getInt(PinUnlockHook.KEY_LENGTH_MODE, 0);

        final LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);

        // Apply Android 15/16 edge-to-edge system bar & cutout insets so header and tabs are never occluded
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

        // Header + Tab bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(18), dp(12), dp(18), dp(10));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView appTitle = new TextView(this);
        appTitle.setText("myui系统增强");
        appTitle.setTextSize(22f);
        appTitle.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(appTitle);

        TextView authorTag = new TextView(this);
        authorTag.setText("v" + VERSION + " · 作者 Mario");
        authorTag.setTextSize(11.5f);
        authorTag.setAlpha(0.68f);
        titleCol.addView(authorTag);
        titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        checkUpdateBtn = new TextView(this);
        checkUpdateBtn.setText("检查更新");
        checkUpdateBtn.setTextSize(12f);
        checkUpdateBtn.setTypeface(Typeface.DEFAULT_BOLD);
        checkUpdateBtn.setTextColor(0xFFFFFFFF);
        checkUpdateBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable upBg = new GradientDrawable();
        upBg.setCornerRadius(dp(16));
        upBg.setColor(0xFF0F766E);
        checkUpdateBtn.setBackground(upBg);
        checkUpdateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { triggerUpdateCheck(false); }
        });
        titleRow.addView(checkUpdateBtn);
        header.addView(titleRow);

        // Segmented 6-tab bar
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setCornerRadius(dp(14));
        tbBg.setColor(0x18808080);
        tabBar.setBackground(tbBg);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.topMargin = dp(12);

        String[] names = new String[] { "灵动岛", "锁屏", "相机", "行程", "笔记", "FCM" };
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setTextSize(12f);
            tv.setSingleLine(true);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(2), dp(9), dp(2), dp(9));
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(idx); }
            });
            tabBtns[i] = tv;
            tabBar.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        header.addView(tabBar, tbLp);
        outer.addView(header);

        // Content container
        FrameLayout contentFrame = new FrameLayout(this);
        tabPages[0] = buildIslandTab();
        tabPages[1] = buildLockscreenTab();
        tabPages[2] = buildCameraTab();
        tabPages[3] = buildTripSyncTab();
        tabPages[4] = buildNotesTab();
        tabPages[5] = buildFcmTab();
        for (View p : tabPages) {
            contentFrame.addView(p, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        outer.addView(contentFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(outer);
        outer.requestApplyInsets();
        applySystemBarAppearance();
        selectTab(0);
        registerPongReceiver();
        triggerUpdateCheck(true);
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
        bg.setCornerRadius(dp(16));
        if (cachedReleaseInfo != null && cachedReleaseInfo.hasUpdate) {
            checkUpdateBtn.setText("有新版 " + cachedReleaseInfo.latestTag + " ●");
            bg.setColor(0xFFD97706);
        } else {
            checkUpdateBtn.setText("检查更新");
            bg.setColor(0xFF0F766E);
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
        for (int i = 0; i < 6; i++) {
            boolean sel = (i == idx);
            tabPages[i].setVisibility(sel ? View.VISIBLE : View.GONE);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(11));
            bg.setColor(sel ? 0xFF0F766E : 0x00000000);
            tabBtns[i].setBackground(bg);
            tabBtns[i].setTextColor(sel ? 0xFFFFFFFF : 0xAA888888);
        }
        if (idx == 0) pingSystemUI();
        if (idx == 1) pingPinHook();
        if (idx == 3) checkTripDaemonAsync();
        if (idx == 4) {
            pingNotesHook();
            refreshTodoPreview();
        }
        if (idx == 5) {
            pingFcmHook();
            refreshFcmListsSummary();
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

        Button resetBtn = new Button(this);
        resetBtn.setText("恢复摩托罗拉挖孔推荐默认值");
        resetBtn.setAllCaps(false);
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                islandConfig = new IslandConfig();
                pushIslandConfig();
                recreate();
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(8);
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

        LinearLayout lenRow = new LinearLayout(this);
        lenRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = new String[] { "自动(4位)", "固定 4 位", "固定 6 位", "固定 8 位" };
        for (int i = 0; i < 4; i++) {
            final int val = pinLenValues[i];
            TextView btn = new TextView(this);
            btn.setText(labels[i]);
            btn.setTextSize(12f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(4), dp(9), dp(4), dp(9));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            blp.leftMargin = dp(3);
            blp.rightMargin = dp(3);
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
            lenRow.addView(btn);
        }
        cfgCard.addView(lenRow);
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
        for (int i = 0; i < 4; i++) {
            if (pinLenBtns[i] == null) continue;
            boolean sel = (pinLenValues[i] == pinLengthMode);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            bg.setColor(sel ? 0xFF0F766E : 0x22808080);
            pinLenBtns[i].setBackground(bg);
            pinLenBtns[i].setTextColor(sel ? 0xFFFFFFFF : 0xCC9CA3AF);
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

        Button openCam = new Button(this);
        openCam.setText("打开系统相机验证");
        openCam.setAllCaps(false);
        openCam.setOnClickListener(new View.OnClickListener() {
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

        syncButton = new Button(this);
        syncButton.setText("立即同步到 AI 出行");
        syncButton.setTextColor(0xFF173A36);
        syncButton.setTextSize(15f);
        syncButton.setTypeface(Typeface.DEFAULT_BOLD);
        syncButton.setAllCaps(false);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setCornerRadius(dp(12));
        btnBg.setColor(0xFFC4EED8);
        syncButton.setBackground(btnBg);
        syncButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runTripSyncOnce(status); }
        });
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        sbLp.topMargin = dp(14);
        hero.addView(syncButton, sbLp);
        root.addView(hero);

        root.addView(makeSectionHeader("行程来源"));
        LinearLayout srcCard = makeCard(0x14808080);
        addTripSourceRow(srcCard, "铁", "铁路 12306", "刷新「本人车票」后自动同步车次、座位与席别；发车前 6 小时每 15 分钟自动复查检票口。", 0x3326654F, 0xFF34D399);
        View divider = new View(this);
        divider.setBackgroundColor(0x22808080);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(8);
        dlp.bottomMargin = dp(8);
        srcCard.addView(divider, dlp);
        addTripSourceRow(srcCard, "航", "航旅纵横", "刷新「行程」后自动同步航班号、起降时间与机场航站楼信息。", 0x33355D87, 0xFF60A5FA);
        root.addView(srcCard);

        Button help = new Button(this);
        help.setText("行程同步说明 · 内核 v" + TripModel.VERSION);
        help.setAllCaps(false);
        help.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("启用行程同步")
                        .setMessage("1. 在 LSPosed 中启用「myui系统增强」，确保作用域已勾选「AI 出行 (com.motorola.cn.smartservice)」；\n2. 后台自动同步依赖 /data/adb/tripsync 守护进程与 KernelSU Root 权限；\n3. 手动点击「立即同步」需在 KernelSU 中授予本应用 Root 权限。")
                        .setPositiveButton("知道了", null)
                        .show();
            }
        });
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
                try {
                    Process p = new ProcessBuilder("su", "-c", "pid=$(cat /data/adb/tripsync/daemon.pid 2>/dev/null); [ -n \"$pid\" ] && kill -0 \"$pid\" 2>/dev/null && echo RUNNING").start();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
                    String line = r.readLine();
                    p.waitFor();
                    running = line != null && line.contains("RUNNING");
                } catch (Throwable ignored) {}
                final boolean ok = running;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (tripDaemonBadge != null) {
                            tripDaemonBadge.setText(ok ? "后台守护进程：运行中 ✓ (/data/adb/tripsync)" : "后台守护进程：未检测到或未授予本应用 Root");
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

        Button openNotes = new Button(this);
        openNotes.setText("打开 Moto 笔记查看效果");
        openNotes.setAllCaps(false);
        openNotes.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                TodoWidgetProvider.openChecklistInMotoNotes(MainActivity.this, "");
            }
        });
        LinearLayout.LayoutParams onLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        onLp.topMargin = dp(8);
        widgetCard.addView(openNotes, onLp);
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
                if (!notesHookActive) updateNotesStatusUi(false);
            }
        }, 900L);
    }

    private void updateNotesStatusUi(boolean active) {
        if (notesStatusCard == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(active ? 0xFF065F46 : 0xFF7F1D1D);
        notesStatusCard.setBackground(bg);
        if (active) {
            notesStatusTitle.setText("Moto 笔记增强 Hook 运行中 ✓");
            notesStatusSub.setText("空白笔记防复制空白、去绘图选项与 2×2 待办小组件实时同步均已就绪。");
        } else {
            notesStatusTitle.setText("等待 Moto 笔记进程连接");
            notesStatusSub.setText("请确认 LSPosed「myui系统增强」作用域已勾选「Moto 笔记」，然后打开一次 Moto 笔记即可连通。");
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
        scanBtnRow.addView(makeActionBtn("重新扫描 FCM 应用", 0xFF0F766E, new View.OnClickListener() {
            @Override public void onClick(View v) {
                refreshFcmListsSummary();
                Toast.makeText(MainActivity.this, "已扫描到 " + lastScannedFcmApps.size() + " 个内置 FCM 组件的应用", Toast.LENGTH_SHORT).show();
            }
        }));
        scanBtnRow.addView(makeActionBtn("一键勾全 Play 版", 0xFF2563EB, new View.OnClickListener() {
            @Override public void onClick(View v) {
                int added = 0;
                for (AppChoice a : lastScannedFcmApps) {
                    if (a.playStore && fcmConfig.fcmAllowList.add(a.pkg)) added++;
                }
                pushFcmConfig();
                refreshFcmListsSummary();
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
        tip.setText("使用与省电说明：\n1. 上方列表会自动扫描手机内所有带 FCM 接收器的软件（含 Play 版、企业微信、钉钉、闲鱼、飞书、智能家居等），按需开启右侧开关即可；\n2. 不支持 FCM 但怕漏消息的软件（如 QQ、点外卖时的美团），可加入「防安全中心强杀保护名单」并在系统设置允许后台，配合 Android 16 原生冻结器省电不漏消息；\n3. 手动在系统设置点强行停止或卸载应用不受影响，仅拦截摩托安全中心 (DeviceGuard) 的后台强杀。");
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

    private List<AppChoice> scanFcmCapableApps() {
        PackageManager pm = getPackageManager();
        Set<String> pkgs = new LinkedHashSet<>();
        int qFlags = PackageManager.MATCH_ALL | PackageManager.MATCH_DISABLED_COMPONENTS;
        try {
            Intent q1 = new Intent("com.google.android.c2dm.intent.RECEIVE");
            q1.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            List<ResolveInfo> r1 = pm.queryBroadcastReceivers(q1, qFlags);
            if (r1 != null) {
                for (ResolveInfo ri : r1) {
                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                        pkgs.add(ri.activityInfo.packageName);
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
                        pkgs.add(ri.serviceInfo.packageName);
                    }
                }
            }
        } catch (Throwable ignored) {}

        // Fallback deep scan across all installed packages (catches stopped/exported=false Firebase components)
        try {
            int pFlags = PackageManager.GET_RECEIVERS | PackageManager.GET_SERVICES | PackageManager.MATCH_DISABLED_COMPONENTS;
            List<PackageInfo> allPkgs = pm.getInstalledPackages(pFlags);
            if (allPkgs != null) {
                for (PackageInfo pi : allPkgs) {
                    if (pi == null || pi.packageName == null || pkgs.contains(pi.packageName)) continue;
                    boolean hasFcm = false;
                    if (pi.receivers != null) {
                        for (ActivityInfo ri : pi.receivers) {
                            if (ri != null && ri.name != null) {
                                String n = ri.name.toLowerCase(Locale.US);
                                if (n.contains("firebaseinstanceidreceiver") || n.contains("gcmreceiver")
                                        || n.contains("fcmreceiver") || n.contains("firebasemessaging")) {
                                    hasFcm = true;
                                    break;
                                }
                            }
                        }
                    }
                    if (!hasFcm && pi.services != null) {
                        for (ServiceInfo si : pi.services) {
                            if (si != null && si.name != null) {
                                String n = si.name.toLowerCase(Locale.US);
                                if (n.contains("firebasemessagingservice") || n.contains("wcfirebasemessaging")
                                        || n.contains("fcminstanceid") || n.contains("firebase.pushnotification")) {
                                    hasFcm = true;
                                    break;
                                }
                            }
                        }
                    }
                    if (hasFcm) pkgs.add(pi.packageName);
                }
            }
        } catch (Throwable ignored) {}

        // Always include currently selected packages if installed
        pkgs.addAll(fcmConfig.fcmAllowList);

        List<AppChoice> list = new ArrayList<>();
        for (String p : pkgs) {
            if ("com.google.android.gms".equals(p) || "com.android.vending".equals(p)) continue;
            if (getPackageName().equals(p)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                // Keep user apps or updated system apps (like Gmail / Moto Recorder / Smart Connect)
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
                list.add(ac);
            } catch (Throwable ignored) {}
        }
        Collections.sort(list, new Comparator<AppChoice>() {
            @Override public int compare(AppChoice a, AppChoice b) {
                boolean ca = fcmConfig.fcmAllowList.contains(a.pkg);
                boolean cb = fcmConfig.fcmAllowList.contains(b.pkg);
                if (ca != cb) return ca ? -1 : 1;
                if (a.playStore != b.playStore) return a.playStore ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        android.util.Log.i("MYUI-FcmScan", "Scanned FCM-capable apps count=" + list.size());
        return list;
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
        final String[] names = new String[apps.size()];
        final boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            AppChoice a = apps.get(i);
            names[i] = a.label + "\n" + a.pkg;
            checked[i] = fcmConfig.guardProtectList.contains(a.pkg);
        }
        new AlertDialog.Builder(this)
                .setTitle("防安全中心 (DeviceGuard) 强杀名单")
                .setMultiChoiceItems(names, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which, boolean isChecked) {
                        checked[which] = isChecked;
                    }
                })
                .setPositiveButton("保存生效", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        fcmConfig.guardProtectList.clear();
                        for (int i = 0; i < apps.size(); i++) {
                            if (checked[i]) fcmConfig.guardProtectList.add(apps.get(i).pkg);
                        }
                        pushFcmConfig();
                        refreshFcmListsSummary();
                        Toast.makeText(MainActivity.this, "已更新防强杀保护名单", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void refreshFcmListsSummary() {
        if (fcmAllowSummaryTv == null || guardProtectSummaryTv == null || fcmScannedListContainer == null) return;
        PackageManager pm = getPackageManager();
        lastScannedFcmApps = scanFcmCapableApps();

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

                Switch sw = new Switch(this);
                sw.setChecked(fcmConfig.fcmAllowList.contains(app.pkg));
                sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean isChecked) {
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
            fcmMetricsTv.setText("已强行唤醒 FCM：" + fcmWakeCount + " 次 · 拦截安全中心强杀：" + fcmDgBlockCount
                    + " 次 · 已发心跳：" + fcmHeartbeatCount + " 次\n最近唤醒：" + fcmLastWakeInfo
                    + "\n最近拦截：" + fcmLastDgBlockInfo);
        } else {
            fcmStatusTitle.setText("等待系统框架 (android) Hook 生效");
            fcmStatusSub.setText("请在 LSPosed「myui系统增强」作用域中勾选「系统框架 (android)」，然后重启一次手机。");
            fcmMetricsTv.setText("当前系统 cn.google.services 状态：" + (hasCnFeature ? "存在（国行受限）" : "已清除 ✓"));
        }
    }

    // ==================== Lifecycle & IPC ====================
    @Override
    protected void onResume() {
        super.onResume();
        pingSystemUI();
        pingPinHook();
        pingNotesHook();
        pingFcmHook();
        refreshTodoPreview();
        refreshFcmListsSummary();
        if (activeTab == 3) checkTripDaemonAsync();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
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
                    fcmHeartbeatCount = intent.getIntExtra("heartbeatCount", 0);
                    String lw = intent.getStringExtra("lastWakeInfo");
                    String ld = intent.getStringExtra("lastDgBlockInfo");
                    if (lw != null) fcmLastWakeInfo = lw;
                    if (ld != null) fcmLastDgBlockInfo = ld;
                    updateFcmStatusUi(true);
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(IslandConfig.ACTION_PONG);
        f.addAction(PinUnlockHook.ACTION_PIN_PONG);
        f.addAction(NotesConfig.ACTION_PONG);
        f.addAction(NotesConfig.ACTION_TODOS_SNAPSHOT);
        f.addAction(FcmConfig.ACTION_PONG);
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

    // ==================== UI Helpers ====================
    private LinearLayout makeCard(int color) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(color);
        ll.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        ll.setLayoutParams(lp);
        return ll;
    }

    private TextView makeSectionHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setAlpha(0.75f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(6);
        lp.leftMargin = dp(4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private View makeTestBtn(String label, final String scene, int color) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(0xFFFFFFFF);
        btn.setTextSize(12.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(6), dp(10), dp(6), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(color);
        btn.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sendTest(scene); }
        });
        return btn;
    }

    private View makeActionBtn(String label, int color, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(12.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(11), dp(8), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(color);
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(l);
        return tv;
    }

    private interface OnToggle { void onToggle(boolean v); }
    private interface OnSlide { void onSlide(int val); }

    private void addSwitch(LinearLayout parent, String title, boolean checked, final OnToggle cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(13.5f);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) { cb.onToggle(isChecked); }
        });
        row.addView(sw);
        parent.addView(row);
    }

    private void addSlider(LinearLayout parent, final String title, final int min, int max, int current, final OnSlide cb) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(5), 0, dp(5));

        final TextView label = new TextView(this);
        label.setText(title + "：" + current);
        label.setTextSize(13f);
        wrap.addView(label);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, current - min)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = min + progress;
                label.setText(title + "：" + val);
                if (fromUser) cb.onSlide(val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        wrap.addView(sb);
        parent.addView(wrap);
    }

    private void addDeciSlider(LinearLayout parent, final String title, final int minDs, int maxDs, int currentDs, final OnSlide cb) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(5), 0, dp(5));

        final TextView label = new TextView(this);
        label.setText(String.format(Locale.US, "%s：%.1f 秒", title, currentDs / 10.0));
        label.setTextSize(13f);
        wrap.addView(label);

        SeekBar sb = new SeekBar(this);
        sb.setMax(maxDs - minDs);
        sb.setProgress(Math.max(0, Math.min(maxDs - minDs, currentDs - minDs)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = minDs + progress;
                label.setText(String.format(Locale.US, "%s：%.1f 秒", title, val / 10.0));
                if (fromUser) cb.onSlide(val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        wrap.addView(sb);
        parent.addView(wrap);
    }
}
