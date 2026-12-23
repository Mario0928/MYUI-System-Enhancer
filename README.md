# myui系统增强 (MYUI System Enhancer)

面向摩托罗拉 / MYUI（Android 12–16）的六合一 LSPosed 系统增强模块，在一个应用与统一控制中心内整合 **MOTO 灵动岛**、**锁屏 PIN 输完自动确认解锁**、**Moto 原生实况相机**、**摩托行程同步（AI 出行）**、**Moto 笔记增强 + 2×2 待办桌面小组件** 与 **FCM + 华为 HMS 推送增强（方案 B 去国行 GMS 限制 + 放行 Moto 自启动拦截 + 防摩托安全中心强杀）**。

> **作者：Mario**  
> **包名**：`com.mario.myuienhance`  
> **当前版本**：`v1.4.3`  
> **适用环境**：已 Root（KernelSU / Magisk）+ Zygisk + LSPosed，实测机型 Motorola XT2533-4（Android 16 / MYUI）

---

## 核心功能

### 1. MOTO 灵动岛（SystemUI 级包挖孔悬浮岛）
基于 SystemUI 进程内直绘悬浮窗（`TYPE_SYSTEM_ERROR` + `layoutInDisplayCutoutMode`），精准包裹前置居中挖孔，120Hz 弹性动画流畅无卡顿，默认调校为黄金紧凑比例（63% 宽 / 10dp 顶部 / 27dp 高 / 34dp 挖孔避让），展开态自动恢复完整大卡片：
- **秒表 & 倒计时计时器**：原生适配摩托罗拉时钟（`com.motorola.cn.deskclock`）及主流时钟应用，实时走表、倒计时进度条，并直接触发原生「计次 / 暂停 / 继续 / 复位 / 停止」。
- **录音机实时胶囊**：原生适配摩托罗拉录音机（`com.motorola.audiorecorder`），带呼吸红点 + 实时录音时长，展开支持音波动画及一键「暂停/继续」「停止保存」。
- **音乐 / 媒体播放**：基于 `MediaSessionManager`，展示专辑封面与动态频谱音波，点击展开大图控制卡片。
- **消息通知弹岛 & 持续实时任务**：微信 / QQ / 短信弹岛，美团 / 饿了么 / 京东外卖、滴滴 / 高德打车与导航常驻胶囊。
- **系统状态微交互**：TurboPower 快充、蓝牙耳机电量、静音 / 震动 / 响铃切换。

### 2. 锁屏 PIN 输完自动确认解锁（支持 4 位 / 6 位 / 8 位）
- 复用 `com.android.systemui` 作用域，直接打通 Android 14–16 `KeyguardPinViewController` 原生自动确认机制，解除系统对 **4 位 PIN** 的长度限制。
- 输入完最后一位数字立即自动校验并直达桌面，无需再点右下角确认键；保留系统底层密码校验与「连续输错 5 次恢复确认键」原生保护，冷重启首次解锁同样生效。

### 3. Moto 原生实况相机（动态照片）
- 在 `com.motorola.camera5` 进程内动态修改 `mcf_config_*`（Blowfish-ECB + GZIP）中的 `best-shot-video` 参数，为全焦段传感器解锁原生 **ActivePhoto / Google MotionPhoto V1** 实况照片。
- 成片 `*_MP.jpg` 符合标准 MotionPhoto 规范，系统相册原生支持实况播放、选封面帧与视频导出；支持自定义快门前/后录制时长（0.5s – 2.5s）。

### 4. 摩托行程同步（AI 出行）
- 将 **铁路 12306「本人车票」**（含车次、起止站、发到时间、车厢、座号、席别及退改签自动清理）与 **航旅纵横航班行程** 自动同步至联想 / 摩托罗拉「**AI 出行**（`com.motorola.cn.smartservice`）」。
- 发车前 6 小时起约每 15 分钟自动复查检票口（仅向 Open CRH Tracker 发送车次号，不上传任何个人身份信息）。

### 5. Moto 笔记增强 & 2×2 待办桌面小组件（v1.2.0 新增）
针对自带「Moto 笔记」（`com.motorola.stylus`）：
- **空白笔记全选不复制空白**：根除新建笔记默认塞入的 207 行 `<p><br></p>` 空段落填充，并清理旧笔记末尾残留空行；编辑器 WebView 注入智能全选裁剪 + 复制净化脚本与剪贴板尾部空行兜底。
- **优化移除「绘图」选项**：精简底部导航栏为「笔记」「待办事项」双标签页并同步映射翻页索引，移除悬浮新建「绘图笔记」与编辑页底部「绘图模式」按钮。
- **2×2 待办事项桌面小组件**：基于 Android 12+ 原生 `RemoteViews.RemoteCollectionItems`（无需后台 Service 保活、免疫墓碑冻结），实时同步 `.mntc` 待办清单，支持桌面直接勾选回写、滚动浏览、点击文字直达对应清单、点击「＋」快速新建，并支持一键添加与深浅色自适应。

### 6. FCM + 华为 HMS 推送增强 + 方案 B 去国行 GMS + 防安全中心强杀（v1.3.0 新增，v1.4.3 升级）
基于系统框架（`android`）纯 LSPosed 一体化实现，**无需额外安装 `fcmfix` 或任何 KernelSU 分区挂载模块**：
- **纯 LSPosed 去除国行 GMS 限制（方案 B）**：在 `SystemConfig` 与 `PackageManagerService` 阶段内存级屏蔽 `cn.google.services` 与 `com.google.android.feature.services_updater`，解锁完整国际版 GMS 特性。
- **FCM / HMS 推送强行唤醒停止应用 & 解除 Doze 延迟**：精准适配 Android 15/16 `BroadcastController.broadcastIntentLockedTraced`，为白名单应用的 GMS FCM 广播及 `HMS Core` 华为推送广播自动追加 `FLAG_INCLUDE_STOPPED_PACKAGES` / `FLAG_RECEIVER_FOREGROUND`，并通过 `BroadcastOptions` 取消延迟策略（`DEFERRAL_POLICY_NONE`）及授予 15 秒临时 Doze/前台服务白名单，划掉后台照样秒推。
- **定向放行华为推送免受 Moto 自启动拦截（v1.4.3 新增）**：Hook 摩托罗拉 `MotoBatteryCareServiceInternalImpl.isSelfStartAllowed`，定向放行 `HMS Core`（`com.huawei.hwid`）与 `HMSPush`（`one.yufz.hmspush`），彻底解决 MYUI `PackageManager.filterSelfStart` 隐藏未运行 HMS 应用及拦截后台推送唤醒的问题，同时完整保留普通应用间的防自启/防互唤能力。
- **定时 MCS 心跳保活**：通过 `AlarmManager.setAndAllowWhileIdle` 在深度休眠下亦能按设定间隔（默认 240s，支持 90s–600s 调节及一键手动触发）向 GMS 发送 `MCS_HEARTBEAT`，防止国内 NAT 断连。
- **防摩托罗拉安全中心（`com.motorola.deviceguard`）后台强杀**：Hook `ActivityManagerService.forceStopPackageInternalLocked`，拦截 `DeviceGuard` 对白名单应用（默认含 `FlClash`、`HMS Core`、`HMSPush`、微信、Outlook、Telegram、Gmail、ChatGPT、闲鱼等）发起的 30 秒倒计时强杀，同时完全保留手动强停与卸载功能；「选择防强杀保护名单」弹窗支持按应用名/包名实时搜索过滤。
- **FCM + HMS 统一推送中心（v1.4.3 升级）**：控制中心「推送」标签页单次后台异步扫描本机全部内置 FCM 与华为 HMS 推送 SDK 的应用；内联平铺 FCM 应用开关，新增「华为 HMS 推送协同中心」状态卡与可搜索的「查看支持 HMS 应用」弹窗（支持「全部 / 纯HMS / 双通道」筛选与 `纯HMS` / `FCM+HMS` / `已开FCM` / `防强杀` 徽章，点击应用即可快捷打开注册、跳转应用详情或切换防强杀保护）。

### 7. 应用内检查更新（v1.4.0 新增）
- 控制中心顶部常驻 **「检查更新」** 入口，直连本仓库 GitHub Releases 发布页（`https://github.com/Mario0928/MYUI-System-Enhancer/releases`）。
- 支持启动静默检测新版本徽章提醒、GitHub API + 无速率限制 302 重定向双通道解析、更新日志弹窗、一键打开 GitHub 发布页或直接下载 APK 安装包。

---

## 安装与启用步骤

### 第一步：安装模块 APK
从 [Releases](../../releases) 下载最新 `myui系统增强-v1.4.3.apk` 安装到手机主用户（多用户设备请确保安装至 User 0）：
```bash
adb install --user 0 -r myui系统增强-v1.4.3.apk
```

### 第二步：在 LSPosed 中启用并勾选作用域
1. 打开 **LSPosed 管理器 → 模块 → myui系统增强**，开启模块开关。
2. 确认以下 **5 个推荐作用域** 均已勾选（按需开启对应功能）：
   - `android`（系统框架 —— FCM 推送增强 + 方案 B 去国行 GMS 限制 + 防安全中心强杀）
   - `com.android.systemui`（系统界面 —— 灵动岛 + 锁屏 PIN 自动确认解锁）
   - `com.motorola.camera5`（相机 —— 原生实况照片）
   - `com.motorola.cn.smartservice`（AI 出行 —— 行程同步）
   - `com.motorola.stylus`（Moto 笔记 —— 防复制空白 + 去绘图选项 + 2×2 待办小组件）
3. 重启一次手机，所有系统框架及应用层增强即可同时生效。

### 第三步（可选）：部署行程同步 Root 守护进程
如尚未部署过 `/data/adb/tripsync/` 守护进程，可将仓库 `root/` 目录下的脚本与 Release 中的 `tripsync-engine.jar` 推送到手机：
```bash
adb shell su -c "mkdir -p /data/adb/tripsync /data/adb/service.d && chmod 700 /data/adb/tripsync"
adb push dist/tripsync-engine.jar /data/local/tmp/
adb push root/tripsyncd.sh root/start-daemon.sh root/sync-once.sh root/uninstall.sh root/tripsync-service.sh /data/local/tmp/
adb shell su -c '
  cp /data/local/tmp/tripsync-engine.jar /data/adb/tripsync/
  cp /data/local/tmp/tripsyncd.sh /data/local/tmp/start-daemon.sh /data/local/tmp/sync-once.sh /data/local/tmp/uninstall.sh /data/adb/tripsync/
  cp /data/local/tmp/tripsync-service.sh /data/adb/service.d/tripsync.sh
  chmod 700 /data/adb/tripsync/*.sh /data/adb/service.d/tripsync.sh
  chmod 600 /data/adb/tripsync/tripsync-engine.jar
  sh /data/adb/tripsync/start-daemon.sh
'
```
> 若此前已部署 `/data/adb/tripsync/` 守护进程，本模块完全向后兼容，**无需重新部署**。

---

## 目录结构

```text
MYUI-System-Enhancer/
├── AndroidManifest.xml
├── build.ps1                          # 轻量无 Android Studio 依赖的编译签名脚本
├── assets/xposed_init                 # 统一 LSPosed 入口 com.mario.myuienhance.MainHook
├── res/                               # 图标、主题、2×2 待办小组件布局与推荐作用域
├── root/                              # 行程同步 Root 守护脚本
├── scripts/ApkSignHelper.java         # APK v1/v2/v3 签名工具
└── src/
    ├── com/mario/myuienhance/
    │   ├── MainHook.java              # 六合一作用域分发入口
    │   ├── MainActivity.java          # 六标签统一控制中心（灵动岛 / 锁屏 / 相机 / 行程 / 笔记 / 推送）+ 顶栏检查更新
    │   ├── UpdateChecker.java         # GitHub Releases 应用内版本检查与发布页跳转
    │   ├── camera/
    │   │   └── MotoLivePhotoHook.java # MotCamera5 实况照片动态解锁
    │   ├── fcm/
    │   │   ├── FcmConfig.java         # FCM/HMS 推送与防强杀名单配置持久化
    │   │   └── FcmSystemHook.java     # 系统框架 FCM/HMS 唤醒、Moto 自启动放行、方案 B 去国行 GMS 与防 DeviceGuard 强杀
    │   ├── island/                    # SystemUI 灵动岛引擎（含秒表/倒计时/录音 RemoteViews 解析）
    │   ├── notes/                     # Moto 笔记增强 Hook、.mntc 编解码与 2×2 待办桌面小组件
    │   └── systemui/
    │       └── PinUnlockHook.java     # 锁屏 PIN 输完自动确认解锁（支持 4/6/8 位）
    └── com/xiaodi/tripsync/           # AI 出行行程同步桥接与解析引擎
```

---

## 本地构建

无需安装完整 Android Studio，准备 `android.jar`（API 35+）、Xposed `api-82.jar`、`ecj.jar`、`dx.jar`、`apksig.jar` 以及 Android Build-Tools 的 `aapt2.exe` / `zipalign.exe` 和 Java 8+ / Python 3 后执行：

```powershell
.\build.ps1 `
  -ToolsDir "path\to\tools" `
  -BuildToolsDir "path\to\build-tools" `
  -JavaBin "path\to\jdk\bin"
```

构建产物将生成于 `dist\myui系统增强-v1.4.3.apk` 与 `dist\tripsync-engine.jar`。

---

## 隐私与安全说明

- 灵动岛、锁屏增强、实况相机、Moto 笔记增强与 FCM 系统框架 Hook 全程在本地进程内运行，不收集或上传任何通知、照片、密码、推送载荷或笔记内容。
- 控制中心应用请求 `INTERNET` 权限仅用于在用户打开设置界面或点击「检查更新」时查询 GitHub Releases 版本信息。
- 行程同步仅在本地读取 12306 与航旅纵横缓存；检票口复查仅发送车次号至 Open CRH Tracker，不传输姓名、身份证号或订单号。

---

## License

[MIT License](LICENSE) © 2026 Mario
