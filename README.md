# myui系统增强 (MYUI System Enhancer)

面向摩托罗拉 / MYUI（Android 12–16）的多合一 LSPosed 系统增强模块，在一个应用与统一控制中心内整合 **MOTO 灵动岛**、**锁屏 PIN 输完自动确认解锁**、**Moto 原生实况相机** 与 **摩托行程同步（AI 出行）**。

> **作者：Mario**  
> **包名**：`com.mario.myuienhance`  
> **适用环境**：已 Root（KernelSU / Magisk）+ Zygisk + LSPosed，实测机型 Motorola XT2533-4（Android 16 / MYUI）

---

## 核心功能

### 1. MOTO 灵动岛（SystemUI 级包挖孔悬浮岛）
基于 SystemUI 进程内直绘悬浮窗（`TYPE_SYSTEM_ERROR` + `layoutInDisplayCutoutMode`），精准包裹前置居中挖孔，120Hz 弹性动画流畅无卡顿，支持锁屏显示与横屏自动隐藏：
- **秒表 & 倒计时计时器（新增）**：原生适配摩托罗拉时钟（`com.motorola.cn.deskclock`）及主流时钟应用，解析自定义 `RemoteViews` 与 `Chronometer`，收起态与展开态实时等宽走表、倒计时进度条，并直接触发原生「计次 / 暂停 / 继续 / 复位 / 停止」按钮。
- **录音机实时胶囊（新增）**：原生适配摩托罗拉录音机（`com.motorola.audiorecorder`），带呼吸红点 + 实时录音时长，展开支持音波动画及一键「暂停/继续」「停止保存」。
- **音乐 / 媒体播放**：基于 `MediaSessionManager`，展示专辑封面、动态频谱音波，点击展开大图控制卡片（上一首 / 播放暂停 / 下一首 / 进度条）。
- **消息通知弹岛**：微信、QQ、短信、钉钉、飞书等新消息自动弹出摘要，支持点击直达、上滑收起。
- **持续实时任务**：美团 / 饿了么 / 京东外卖、滴滴 / 高德打车与导航、实时通话等持续常驻胶囊。
- **系统状态微交互**：TurboPower 快充插入与电量环动画、蓝牙耳机连接与电量弹窗、静音 / 震动 / 响铃模式切换提示。
- **可视化调校 & 一键预览**：内置 9 个实时场景测试按钮，以及顶部偏移、胶囊高度、挖孔避让间距、停留时长实时拖动微调。

### 2. 锁屏 PIN 输完自动确认解锁（支持 4 位 / 6 位 / 8 位）
- 复用 `com.android.systemui` 作用域，直接打通 Android 14–16 `KeyguardPinViewController` 原生自动确认机制，解除系统对 **4 位 PIN** 的长度限制。
- 输入完最后一位数字立即自动校验并直达桌面，无需再点右下角确认键；完全沿用系统底层密码校验与「连续输错 5 次恢复确认键」原生保护，冷重启首次解锁同样生效。

### 3. Moto 原生实况相机（动态照片）
- 在 `com.motorola.camera5` 进程内动态拦截并修改 `mcf_config_*`（Blowfish-ECB + GZIP）中的 `best-shot-video` 参数，为全焦段传感器解锁原生 **ActivePhoto / Google MotionPhoto V1** 实况照片。
- 拍摄生成的 `*_MP.jpg` 符合标准 MotionPhoto 规范，系统相册原生支持实况播放、选封面帧与视频导出。
- 控制中心支持自定义开启/关闭，以及快门前 / 快门后录制时长（0.5s – 2.5s）。

### 4. 摩托行程同步（AI 出行）
- 将 **铁路 12306「本人车票」**（含车次、起止站、发到时间、车厢、座号、席别及退改签自动清理）与 **航旅纵横航班行程** 自动同步至联想 / 摩托罗拉「**AI 出行**（`com.motorola.cn.smartservice`）」。
- 发车前 6 小时起约每 15 分钟自动复查检票口（仅向 Open CRH Tracker 发送车次号，不上传任何个人身份信息）。
- 控制中心支持查看后台守护进程状态与一键手动触发同步。

---

## 安装与启用步骤

### 第一步：安装模块 APK
从 [Releases](../../releases) 下载最新 `myui系统增强-v1.0.0.apk` 安装到手机主用户（多用户设备请确保安装至 User 0）：
```bash
adb install --user 0 -r myui系统增强-v1.0.0.apk
```

### 第二步：在 LSPosed 中启用并勾选作用域
1. 打开 **LSPosed 管理器 → 模块 → myui系统增强**，开启模块开关。
2. 确认以下 **3 个推荐作用域** 均已勾选（按需开启对应功能）：
   - `com.android.systemui`（系统界面 —— 灵动岛）
   - `com.motorola.camera5`（相机 —— 原生实况照片）
   - `com.motorola.cn.smartservice`（AI 出行 —— 行程同步）
3. 如果此前单独安装过旧版「Moto 灵动岛」「Moto 实况相机」「摩托行程同步」，建议在 LSPosed 中取消启用旧版模块，避免重复 Hook。
4. 重启手机（或仅重启 `SystemUI`、强停重开相机与 AI 出行）即可生效。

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
> 若手机上此前已安装过 `MotoTripSync` 的 `/data/adb/tripsync/` 守护进程，本模块完全向后兼容（沿用 `com.xiaodi.tripsync.PUSH` 协议），**无需重新部署守护进程**即可无缝衔接。

---

## 目录结构

```text
MYUI-System-Enhancer/
├── AndroidManifest.xml
├── build.ps1                          # 轻量无 Android Studio 依赖的编译签名脚本
├── assets/xposed_init                 # 统一 LSPosed 入口 com.mario.myuienhance.MainHook
├── res/values/                        # 应用名称、描述与推荐作用域配置
├── root/                              # 行程同步 Root 守护脚本
├── scripts/ApkSignHelper.java         # APK v1/v2/v3 签名工具
└── src/
    ├── com/mario/myuienhance/
    │   ├── MainHook.java              # 多合一作用域分发入口
    │   ├── MainActivity.java          # 四标签统一控制中心（灵动岛 / 锁屏 / 实况相机 / 行程同步）
    │   ├── camera/
    │   │   └── MotoLivePhotoHook.java # MotCamera5 实况照片动态解锁
    │   ├── island/                    # SystemUI 灵动岛引擎（含秒表/倒计时/录音 RemoteViews 解析）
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

构建产物将生成于 `dist\myui系统增强-v1.0.0.apk` 与 `dist\tripsync-engine.jar`。

---

## 隐私与安全说明

- 灵动岛与实况相机全程完全在本地系统进程内运行，不请求联网权限，不收集或上传任何通知或照片数据。
- 行程同步仅在本地读取 12306 与航旅纵横缓存；检票口复查仅发送车次号至 Open CRH Tracker，不传输姓名、身份证号或订单号。

---

## License

[MIT License](LICENSE) © 2026 Mario
