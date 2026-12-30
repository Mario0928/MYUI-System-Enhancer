# myui系统增强 (MYUI System Enhancer)

面向摩托罗拉 / MYUI（Android 12–16）的九合一 LSPosed 系统增强模块，在一个应用与统一控制中心内整合 **MOTO 灵动岛**、**锁屏 PIN 输完自动确认解锁**、**Moto 原生实况相机**、**摩托行程同步（AI 出行）**、**Moto 笔记增强（开机自动静默唤醒 + 2×2 待办桌面小组件）**、**FCM + 华为 HMS 统一推送增强**、**三指下拉截屏 + 去除截屏/录屏限制 (`FLAG_SECURE`)**、**系统级微信通话双向自动录音** 以及 **通用五层相机防抖增强（微信/QQ/第三方应用全版本适用）**，每项核心增强均支持独立开关自由启停。

> **作者：Mario**  
> **包名**：`com.mario.myuienhance`  
> **当前版本**：`v1.8.1`  
> **适用环境**：已 Root（KernelSU / Magisk）+ Zygisk + LSPosed，实测机型 Motorola moto g100 / XT2533-4（Android 16 / MYUI）

---

## 核心功能

### 1. MOTO 灵动岛（SystemUI 级包挖孔悬浮岛）
基于 SystemUI 进程内直绘悬浮窗（`TYPE_SYSTEM_ERROR` + `layoutInDisplayCutoutMode`），精准包裹前置居中挖孔，120Hz 弹性动画流畅无卡顿，默认黄金紧凑比例（63% 宽 / 10dp 顶部 / 27dp 高 / 34dp 挖孔避让），展开态自动恢复完整大卡片：
- **秒表 & 倒计时计时器**：原生适配摩托罗拉时钟及主流时钟应用，支持实时走表与一键计次 / 暂停 / 复位 / 停止。
- **录音机实时胶囊**：原生适配摩托罗拉录音机，带呼吸红点与计时，展开支持一键暂停 / 停止保存。
- **音乐 / 媒体播放**：基于 `MediaSessionManager`，展示专辑封面、动态频谱与切歌控制。
- **消息通知弹岛 & 持续实时任务**：微信 / QQ / 短信弹岛，外卖 / 打车 / 导航常驻胶囊，TurboPower 快充与蓝牙耳机电量弹窗。

### 2. 锁屏 PIN 输完自动确认解锁（支持 4 位 / 6 位 / 8 位）
- 复用 `com.android.systemui` 作用域，打通 Android 14–16 `KeyguardPinViewController` 原生自动确认机制，解除系统对 **4 位 PIN** 的长度限制。
- 输入完最后一位数字立即自动校验并直达桌面，无需再点确认键；完整保留「连续输错 5 次恢复确认键」原生安全保护。

### 3. Moto 原生实况相机（动态照片）
- 在 `com.motorola.camera5` 进程内动态解锁 `mcf_config_*` 中的 `best-shot-video`，为全焦段传感器启用原生 **ActivePhoto / Google MotionPhoto V1** 实况照片（`*_MP.jpg`），支持自定义快门前后录制时长（0.5s – 2.5s）。

### 4. 摩托行程同步（AI 出行）（v1.5.1 深度休眠省电优化）
- 将 **铁路 12306「本人车票」** 与 **航旅纵横航班行程** 自动同步至联想 / 摩托罗拉「**AI 出行**（`com.motorola.cn.smartservice`）」，发车前 6 小时起约每 15 分钟自动复查检票口。
- **息屏深度休眠省电优化（v1.5.1）**：Root 守护脚本 `root/tripsyncd.sh` 通过背光 sysfs（`/sys/class/backlight/panel0-backlight/brightness`，自动回退 `dumpsys power`）判断亮息屏，息屏后自动暂停轮询与 `app_process` 导出不干扰 CPU 深度休眠；亮屏轮询前先通过轻量 `pidof com.MobileTicket` 过滤，未运行 12306 时零 `dumpsys activity` 调用，显著降低系统唤醒与待机功耗。

### 5. Moto 笔记增强 & 开机自动静默唤醒 & 2×2 待办小组件（v1.5.0 增强）
针对自带「Moto 笔记」（`com.motorola.stylus`）：
- **开机解锁后自动静默唤醒（v1.5.0 新增）**：在系统框架（`android`）监听解锁/开机完成事件，通过后台 `ContentProvider` 静默拉起 `com.motorola.stylus` 主进程与 `:UI` 进程（完全不弹前台界面），自动完成 LSPosed Hook 注入并立刻同步 2×2 桌面待办小组件；控制中心「笔记」页亦提供总开关与「静默唤醒注入 Hook」一键按钮，彻底告别重启后需手动打开一次 Moto 笔记的烦恼。
- **空白笔记全选不复制空白**：根除 207 行空段落填充，支持旧笔记空行清理、智能全选裁剪与剪贴板尾部净化。
- **优化移除「绘图」选项**：精简底部导航栏为「笔记」「待办事项」双标签页，移除悬浮新建绘图与编辑页绘图模式按钮。
- **2×2 待办事项桌面小组件**：基于 Android 12+ 原生 `RemoteViews.RemoteCollectionItems`，免疫墓碑冻结，支持桌面直接勾选回写与快速新建。

### 6. FCM + 华为 HMS 统一推送增强 + 方案 B 去国行 GMS + 防安全中心强杀
- **方案 B 纯 LSPosed 去除国行 GMS 限制**：内存级屏蔽 `cn.google.services` 与 `com.google.android.feature.services_updater`，解锁完整国际版 GMS。
- **FCM / HMS 强行唤醒停止应用 & 解除 Doze 延迟**：适配 Android 15/16 `BroadcastController.broadcastIntentLockedTraced`，划掉后台照样秒推。
- **定向放行华为推送免受 Moto 自启动拦截**：Hook `MotoBatteryCareServiceInternalImpl.isSelfStartAllowed`，放行 `HMS Core` 与 `HMSPush`。
- **定时 MCS 心跳保活** & **防摩托罗拉安全中心（`DeviceGuard`）后台强杀**（带可搜索应用选择器与 FCM + HMS 统一推送扫描中心）。

### 7. Moto 三指下拉截屏 + 去除截屏/录屏限制 (`FLAG_SECURE`)（v1.5.0 新增）
控制中心新增独立 **「截屏」** 标签页，两项功能各自拥有独立总开关，随时开启或关闭即时生效：
- **Moto 三指下拉截屏**（作用域 `com.motorola.actions`）：复用摩托罗拉原生全局触摸通道 `moto_actions_input_channel` 与 `TakeScreenshotService`，将原生三指点触长按改造为更顺手的**三指下拉截屏**（完整保留原生截屏编辑与长截屏能力）；支持屏蔽原长按与冲突弹窗、`pilferPointers` 截断底层误滚、震动反馈、通话防误触、下滑距离 dp 与落指容差 ms 精细调节，且仅在主用户（User 0）生效防分身双触发。
- **去除截屏 / 录屏限制 (`FLAG_SECURE`)**（作用域 `android`）：精准适配 Android 15/16 `WindowState.isSecureLocked`、`WindowManagerService.getDisableSecureWindows`、`SensitiveContentPackages.shouldBlockScreenCaptureForApp`、`ScreenCapture.CaptureArgs.Builder` 与 `showToastIfBlockingScreenCapture`，解除银行/隐私页面截屏与录屏黑屏限制；可选同步屏蔽 `notifyScreenshotListeners` 截屏监听回调，且开关切换**即时生效无需重启**。

### 8. 系统级微信通话双向自动录音（v1.5.0 新增）
控制中心新增独立 **「录音」** 标签页，拥有独立总开关与完整本地录音管理：
- **纯系统级零 Hook 微信本体**（作用域 `android`）：不注入 `com.tencent.mm`，无封号风险且兼容后续微信版本更新；自动监控微信主空间（User 0）与微信分身（User 900）的 `VOICE_COMMUNICATION` 语音/视频/群通话（语音消息与响铃不误触），自带 1–6 秒挂断防抖防止切换免提/蓝牙断录，并可选扩展支持 QQ / 企业微信 / 钉钉 / 飞书 / Telegram / WhatsApp。
- **双向数字直采 + 实时混音编码**：对方语音通过 `system_server` 原生权限注册 `AudioPolicy (ROUTE_FLAG_LOOP_BACK_RENDER)` 混音层直采（听筒 / 扬声器 / 有线 / 蓝牙耳机全部清晰），己方麦克风以 `setPrivacySensitive(false)` 并发采集绝不干扰微信原通话；支持 **M4A (AAC-LC)** / **WAV 无损**、**单声道混音（软限幅防爆音 + 独立增益）** / **双声道分离（左己/右对）**；采用系统临时目录编码 + 256 KB Binder 分片回传避开 Android 16 FUSE SELinux 限制，并自动同步导出到 `/sdcard/Recordings/WeChatCalls/`。
- **内置回放与管理**：支持「5秒自检录音」、手动开始/停止、实时双声道音量诊断、内置进度条播放器、一键系统分享、修改联系人备注与删除。

### 9. 通用五层相机防抖增强（v1.6.0 新增，全版本微信/QQ/第三方应用通用）
控制中心新增独立 **「防抖」** 标签页（升级为 3×3 九宫格标签栏），专为无物理 OIS 机型及第三方应用拍照抖动/糊片场景设计，仅 Hook 标准 Android 框架层接口（`Camera` / `Camera2` / `TextureView` / `SurfaceView`），**完全不依赖微信或 QQ 特定版本与混淆类**：
- **硬件 EIS / Vidhance 强制启用**：在 Camera1 与 Camera2 `SessionParameters` / `CaptureRequest` 中强启电子防抖（带 HAL 拒参自动回滚保护；有 OIS 机型自动优先 OIS）。
- **高通 MFNR 多帧对齐 + ZSL + 连续对焦**：注入 `org.codeaurora.qcamera3.sessionParameters.enableMFNR = 1`，自动将 `auto` 对焦升级为 `continuous-picture`，并启用 ZSL 与高画质降噪锐化。
- **防糊高速快门策略**：三档可选（关闭 / 稳健锁 24–30fps / 强力叠加 `ACTION` 运动防糊场景），彻底避免微信室内掉到 1/15s 慢快门糊片。
- **200Hz 陀螺仪「稳手快门」**：仅在相机开启期间运行（关闭立即注销零待机耗电），按下快门瞬间检测到手抖时非阻塞微缓冲至手稳瞬间抓拍，手本就稳则 `0ms` 直拍。
- **120Hz 实时陀螺仪取景防抖 + 内置对比测试台**：反向抵消高频手抖且严防露黑边；内置「实时防抖对比测试台」可一键切换「防抖开 / 关」实测预览稳度、快门速度、ISO 与拉普拉斯清晰度评分。

### 10. 应用内检查更新
控制中心顶部常驻 **「检查更新」** 入口，直连本仓库 GitHub Releases 发布页（`https://github.com/Mario0928/MYUI-System-Enhancer/releases`），支持启动静默检查新版本与一键下载。

---

## 安装与启用步骤

### 第一步：安装模块 APK
从 [Releases](../../releases) 下载最新 `myui系统增强-v1.8.1.apk` 安装到手机主用户（多用户设备请确保安装至 User 0）：
```bash
adb install --user 0 -r myui系统增强-v1.8.1.apk
```
> 若此前安装了独立测试版 **Moto三指下拉截屏**、**微信通话录音** 或 **相机防抖增强**，请在启用 `myui系统增强 v1.6.0` 后于 LSPosed 中关闭或卸载旧的独立测试模块，避免重复 Hook。

### 第二步：在 LSPosed 中启用并勾选作用域
1. 打开 **LSPosed 管理器 → 模块 → myui系统增强**，开启模块开关。
2. 确认以下 **6 个核心作用域** 与 **可选相机防抖作用域** 按需勾选（各功能在控制中心内均有独立开关可随时启停）：
   - `android`（系统框架 —— FCM/HMS 推送增强、去国行 GMS、防强杀、去除截屏限制、微信通话录音、开机自动唤醒 Moto 笔记）
   - `com.android.systemui`（系统界面 —— 灵动岛、锁屏 PIN 自动确认解锁）
   - `com.motorola.actions`（Moto 操作 —— 三指下拉截屏）
   - `com.motorola.camera5`（相机 —— 原生实况照片 + 相机防抖）
   - `com.motorola.cn.smartservice`（AI 出行 —— 行程同步）
   - `com.motorola.stylus`（Moto 笔记 —— 防复制空白、去绘图选项、2×2 待办小组件）
   - `com.tencent.mm`（微信 —— **可选**，仅用于微信内置相机五层防抖；不依赖微信版本，QQ/支付宝等其他应用亦可按需勾选；其余 8 项功能含微信通话录音均无需勾选微信）
3. 重启一次手机，所有八合一增强功能即刻生效。

---

## 目录结构

```text
MYUI-System-Enhancer/
├── AndroidManifest.xml
├── build.ps1                          # 轻量编译、4KB 页对齐与 v1/v2/v3 签名脚本
├── assets/xposed_init                 # 统一 LSPosed 入口 com.mario.myuienhance.MainHook
├── res/                               # 图标、主题、2×2 待办小组件布局与 7 项推荐作用域
├── root/                              # 行程同步 Root 守护脚本
├── scripts/ApkSignHelper.java         # APK v1/v2/v3 签名工具
└── src/
    ├── com/mario/myuienhance/
    │   ├── MainHook.java              # 九合一作用域分发入口
    │   ├── MainActivity.java          # Apple iOS 风格控制中心（首页双列总览 + 二级 InsetGrouped 详情页）
    │   ├── UpdateChecker.java         # GitHub Releases 应用内版本检查
    │   ├── callrec/                   # 系统级微信通话双向录音引擎、存储与回放桥接
    │   ├── camera/                    # MotCamera5 实况照片动态解锁
    │   ├── camstab/                   # 通用五层相机防抖引擎、陀螺仪取景稳定与对比测试台
    │   ├── fcm/                       # FCM/HMS 推送增强、方案 B 去国行 GMS 与防 DeviceGuard 强杀
    │   ├── island/                    # SystemUI 灵动岛引擎
    │   ├── notes/                     # Moto 笔记增强 Hook、.mntc 编解码与 2×2 待办小组件
    │   ├── screenshot/                # Moto 三指下拉截屏 + FLAG_SECURE 解除 + 开机静默唤醒 Moto 笔记
    │   ├── systemui/                  # 锁屏 PIN 输完自动确认解锁
    │   └── ui/                        # Apple iOS 风格纯原生自绘控件库 (IosSwitch / IosSlider / IosIconBadge)
    └── com/xiaodi/tripsync/           # AI 出行行程同步桥接与解析引擎
```

---

## 更新日志

### v1.8.1
- **彻底修复灵动岛动画结束抖动**：
  - 将 SystemUI 灵动岛外层悬浮窗改为固定尺寸画布（展开、过冲、收起全程 **0 次 `relayoutWindow`**），通过 `ViewTreeObserver.OnComputeInternalInsetsListener`（`TOUCHABLE_INSETS_REGION`）仅对胶囊本体区域响应触摸，其余透明区域 100% 透传点击不遮挡状态栏与操作。
  - 动画监听严格区分正常结束与 `cancel()`，并对胶囊宽度做屏幕奇偶像素对称对齐，消除收尾跳动与 1px 偏移。
- **彻底修复微信视频通话界面/挂断按钮晃动问题 & 相机防抖全面加固**：
  - 识别 `AudioManager` 通话模式（`MODE_IN_COMMUNICATION` / `MODE_IN_CALL` / `MODE_RINGTONE`）与 VoIP / Flutter / 直播 / 扫码 / 刷脸页面，视频通话期间自动停用软件取景防抖和稳手快门延迟，杜绝微信新版 Flutter 视频通话界面连同挂断按钮一起放大晃动点不了的问题。
  - 视图过滤严格排除 `FlutterSurfaceView` / `FlutterTextureView` / `WebView` / `MapView` / `WebRTC` 等 UI 渲染层，并记录 `Camera1` / `Camera2` 实际绑定的预览 Surface 做精准归属匹配。
  - 跳过隔离进程与 `:webview` / `:gpu` / `:sandboxed_process` 等辅助子进程；`Camera2` `createCaptureSessionInternal` 改为按参数类型定位 `CaptureRequest.class` 后再注入，避免不同系统重载签名下误覆盖参数导致崩溃。

### v1.8.0
- **全面迁移至 libxposed API 102（现代 LSPosed 接口）**：修复 v1.7.0 在最新版 LSPosed 上无法加载的兼容性问题。入口改为 `XposedModule`（`META-INF/xposed/java_init.list` / `module.prop` / `scope.list`），移除旧版 `assets/xposed_init` 与 `de.robv.android.xposed` 依赖；各 Hook 通过 `hooks/HookBridge` 适配层统一接入，单个功能初始化失败不会影响其他功能。
- **相机防抖配置改用 LSPosed Remote Preferences**：通过 `XposedService` 远程偏好跨进程实时同步，取代已被新版框架废弃的 `XSharedPreferences` / `MODE_WORLD_READABLE`，微信 / QQ / 系统相机内修改即时生效。
- 签名与包名保持不变，可直接覆盖安装 v1.7.0；升级后请在 LSPosed 中重新确认模块已启用并勾选作用域（`系统框架` / `系统界面` / `Moto 操作` / `相机` / `AI 出行` / `Moto 笔记`，微信可选），重启一次手机。
### v1.7.0
- **全新极简白瓷「M」自适应图标（方案 C）**：纯白陶瓷微渐变底板 + 曜石黑几何圆角单字母「M」+ 蓝绿灵动光点，完整支持 Android Adaptive Icon 任意裁切形状与单色主题图标（`monochrome`）。
- **Apple iOS 风格控制中心 UI 全面重塑**：
  - 首页重构为 **iOS 大标题 + 系统运行总览卡片 + 双列控制中心卡片网格**（相机防抖置顶通栏卡 + 其余 8 大模块双列卡片），卡片自带快捷开关可一键启停，点击卡片平滑推入二级 **iOS `InsetGrouped` 设置详情页**（带顶部 `‹ 首页` 导航栏与返回手势支持）。
  - 全量引入纯原生自绘 iOS 控件套件（[IosUi.java](src/com/mario/myuienhance/ui/IosUi.java)）：苹果绿弹簧动画 `IosSwitch`、细轨白圆头 `IosSlider`、滑动胶囊分段器 `IosSegmented`、SF 风格矢量渐变圆角图标徽章 `IosIconBadge` 与 `0.5dp` 细分割线，浅色（`#F2F2F7` + 纯白卡片）与深色（`#000000` + `#1C1C1E` 卡片）自动跟随系统。

### v1.6.0
- 新增 **通用五层相机防抖增强** 并集成至控制中心独立 **「防抖」** 标签页（升级为 **3×3 九宫格标签栏**）：
  - 覆盖硬件 EIS/Vidhance 强制启用（Camera1 + Camera2 `SessionParameters` + 拒参安全回滚）、高通 `enableMFNR` + ZSL + 连续对焦、三档防糊高速快门、200Hz 陀螺仪「稳手快门」与 120Hz 实时陀螺仪取景防抖，内置「实时防抖对比测试台」。
  - 仅 Hook 标准 Android 框架接口，**全版本微信、QQ、支付宝与任意第三方相机应用通用**，自动跳过 `:push` 后台子进程；新增 `xposedsharedprefs` 支持实现零延迟跨进程配置同步。

### v1.5.1
- **行程同步守护进程深度休眠省电优化**（`root/tripsyncd.sh`）：
  - 新增 `is_screen_on()`（直读背光 sysfs `/sys/class/backlight/panel0-backlight/brightness` 并兼容回退 `dumpsys power`），息屏后暂停全部轮询、`stat`、`dumpsys` 与 `app_process` 导出，避免阻止手机进入深度休眠。
  - 新增 `is_12306_foreground()` 前置 `pidof com.MobileTicket` 快速检查，12306 未运行时跳过 `dumpsys activity activities`，消除每 4 秒无效唤醒 `system_server`。
  - 增强 `daemon.pid` 单实例防护（增加 `old != $$` 判断防同 PID 误退），内层等待循环在息屏或切入 12306 时即时响应。
- **系统框架广播规范化**（`FcmSystemHook`）：`sendGmsHeartbeat` 与 `sendPong` 改为 `sendBroadcastAsUser(..., UserHandle.SYSTEM/0)` + `Binder.clearCallingIdentity()`，消除 `system_server` 中的 `ContextImpl` 未指定用户告警日志。
- **控制中心状态提示**：行程同步页守护进程状态栏自动识别并标注「息屏休眠省电版」；实测验证 `com.motorola.actions 08.78.10`（targetSdk 37）三指下拉截屏兼容正常。

### v1.5.0
- 新增 **Moto 三指下拉截屏**（`com.motorola.actions`）并集成至控制中心「截屏」页，支持独立总开关、屏蔽原长按/冲突弹窗、`pilferPointers` 截断、震动反馈、触发距离与落指容差调节。
- 新增 **去除截屏 / 录屏限制 (`FLAG_SECURE`)**（`android`），全面适配 Android 15/16 `WindowState.isSecureLocked`、`WindowManagerService.getDisableSecureWindows`、`SensitiveContentPackages` 与 `ScreenCapture.CaptureArgs`，支持屏蔽截屏监听回调且开关即时生效无需重启。
- 新增 **系统级微信通话双向自动录音**（`android`）并集成至控制中心「录音」页，零 Hook 微信本体，支持独立总开关、微信主空间与分身、扩展其他 VoIP 应用、M4A/WAV、单声道混音/双声道分离、实时增益与挂断防抖、内置播放器与一键分享，采用 256 KB Binder 分片避开 Android 16 FUSE SELinux 限制。
- 新增 **开机解锁后自动静默唤醒 Moto 笔记**（`android`），后台静默拉起 `com.motorola.stylus` 主进程与 `:UI` 进程自动注入 Hook 并同步 2×2 待办小组件，并在「笔记」页新增独立开关与「静默唤醒注入 Hook」一键按钮。
- 控制中心升级为 **2×4 八标签布局**，所有 8 大模块一屏直达；构建脚本内置 4KB 页对齐，摆脱外部 `zipalign.exe` 依赖。

### v1.4.3
- 新增 Moto 自启动拦截定向放行华为推送（`HMS Core` / `HMSPush`）、统一 FCM + HMS 推送中心与可搜索应用选择器。

---

## 许可证

MIT License — Copyright (c) Mario
