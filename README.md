# SmartWatering-S3 四层转接母板 · Android 管理端 App
#嘉立创EDA AI生态热身赛

面向 **SmartWatering-S3 四层转接母板（WaterS3 V4 / ESP32-S3）** 智能多路自动浇花系统的原生 Android 管理端应用，采用 **Kotlin + Jetpack Compose (Material 3) + OkHttp + SQLite** 开发，整体采用博朗复古科技风设计（风格 C）。

V4 母板采用四层 PCB。打样文件 `Gerber-Review.zip` 中的四个铜层依次为顶层（GTL）、内层 1（G1）、内层 2（G2）和底层（GBL）。

## 下载与安装

请前往本仓库 [Releases](https://github.com/hk61023/SmartWatering-S3/releases) 页面下载最新预编译安装包 **`WaterS3-Manager-v4.3.0.apk`**：

- **包名**：`com.smartwatering.v4`
- **当前版本**：`v4.3.0`（`versionCode 430`）
- **系统要求**：Android 8.0 及以上（`minSdk 26` / `targetSdk 34`）
- **SHA-256**：`AAD3AEFC0FB784AE768E156C63D01A8EA258DA5E5AD9C446FBD7F9C809380B6E`

## 核心特性

### 1. 简单 / 专家双模式
- **简单模式（默认）**：聚焦日常使用，仅展示已安装花盆、白话状态、预设时长档位与可视化控件（如 360° HSV 调色盘），降低理解与操作门槛。
- **专家模式**：开放完整 V4 硬件引脚映射（`CH1: GPIO4/11`，`CH2: GPIO5/12`，`CH3: GPIO6/13`）、`raw` ADC 读数、现场干湿标定、电平极性配置、持久停机维护锁（`systemHold`）与命令审计日志。

### 2. 连接方式
- **局域网直连（`DIRECT_LAN`，默认）**：手机与 ESP32-S3 处于同一 Wi-Fi 后，直接填入设备地址（默认示例 `http://192.168.31.188` 或 `http://watering.local`）；支持旧版固件优雅降级及可选 `X-Api-Token` 请求头。
- **V4 后台网关（`BACKEND_V4`，可选）**：可接入自建兼容后台网关（如 `:8090`），支持多设备与历史数据统一管理。

### 3. 安全与防误操作护栏
- **三路单泵互锁**：严格以通道 `state`（`idle` / `pumping` / `pausing`）判定运行态，`pumping` 与 `pausing` 间歇全程保持跨通道单泵互锁。
- **防重复浇水**：`OkHttpClient` 强制 `retryOnConnectionFailure(false)`；启动超时标记为 `UNCONFIRMED` 并先查询 `/api/status`（禁止盲目重试）；离线启动记为 `CANCELLED_OFFLINE`（禁止排队延迟补发）。
- **零原始 JSON 弹窗与高对比度提示**：统一提取 `msg` / `message` / `error` 并提供纯中文兜底文案，绝不向界面吐出原始 `{...}` JSON；`Snackbar` 显式配置深炭底 `#18181B` 与纯白字 `#FFFFFF`。
- **未安装 / 悬空探头防误导**：未安装通道显示灰态 `-- %` 与空进度条；已安装通道若 ADC `raw` 异常偏低（引脚悬空态），显示琥珀色「请检查探头接线」告警，避免误显示为满湿状态。
- **零虚构指标**：仅统计水泵实际通电秒数，不展示虚构的 `mL` 流量、水位百分比或充电电流/状态；保护未开启时显示灰态「保护未开启」，不误报「正常」。
- **凭据零落盘零回显**：源码、SQLite 数据库与导出 CSV 均不包含 Wi-Fi 密码或推送 Token；`wxToken` 与 `apiToken` 仅掩码输入、不落盘不回显。

## 功能模块

- **总览**：分离显示硬件版本（`HW: V4`）与固件版本、数据新鲜度（实时/陈旧/预计深睡/失联）、Deep Sleep 在线倒计时（轮询不重置倒计时）、全局紧急停泵、共享液位与电池卡片、按通道顺序排列的浇水分区卡片。
- **通道配置与校准**：自定义分区名、硬件已安装开关、启用与自动托管分离、湿度阈值 `5–90%`、单次通电 `0.5–30.0s`、间歇 `1–60s`、次数 `1–20`、冷却 `10–3600s` 及现场干湿标定。
- **历史**：基于本地 SQLite 的湿度与电压趋势折线图（离线/深睡段断线留白）、浇水事件流（区分设备补传 `DEVICE_EVENT` 与快照推断 `SNAPSHOT_INFERRED`）及累计通电秒数。
- **设置**：缺水/低电保护开关、电平极性、Deep Sleep 省电、单颗 WS2812 RGB 360° HSV 调色盘、微信推送配置（掩码输入）、轮询周期及脱敏 CSV 导出。
- **设备**：以稳定 `deviceId` 为主键管理多台设备、切换连接模式、查看只读 V4 硬件接线速查表与最近 50 条命令审计记录。

## 源码构建与测试

### 环境要求
- JDK 17
- Android SDK（`platforms;android-34`、`build-tools;34.0.0`）

### 构建命令
Linux / macOS：
```bash
./gradlew testDebugUnitTest assembleDebug --no-daemon
```

Windows (PowerShell)：
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

> **提示**：版本更新采用按序递增 `versionCode` / `versionName` 的归档方式，本地脚本 `build_versioned_apk.ps1` 会拒绝覆盖已有历史版本 APK。

## 硬件安全提醒

- `1S4P 21700` 电池组务必配备独立 1S 硬件保护板（BMS）。
- Y5230 非接触式水位传感器 `5V` 输出必须经分压电阻（如 `2×10kΩ`）后再接入 ESP32-S3 `GPIO15`。
- 可调升压模块接入负载前，请务必先用万用表确认输出电压为 `5.0V`。
- `J6` 为 `GPIO5/6/12/13` 复用排针，并非第 4 路独立水泵通道。

## 文档更新记录

- 2027-01-03 更正：WaterS3 V4 转接母板的铜层数由原文的“双层”更正为“四层”。本次仅修订文档，未修改硬件设计或 App。同步更正仓库简介及 v4.2.0、v4.3.0 发布说明。

## 开源协议

本项目基于 [MIT License](./LICENSE) 开源。
