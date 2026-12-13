<div align="center">

<img src="docs/assets/icon.png" width="128" height="128" alt="抖音TV">

# 抖音TV

**为电视与投影仪重做的原生大屏抖音客户端——曜石影院 UI、多账号免密切换、手机一键遥控投屏。**

抖音第三方 **Android TV / 投影仪纯原生客户端**

[![Version](https://img.shields.io/badge/version-2.0.0-FE2C55?style=flat-square)](https://github.com/Amor5207/douyin-tv/releases/latest)
[![Android](https://img.shields.io/badge/Android-6.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white)](#系统要求与安装)
[![Arch](https://img.shields.io/badge/arch-ARMv7%20%7C%20ARM64%20%7C%20x86%20%7C%20x86__64-16a34a?style=flat-square)](https://github.com/Amor5207/douyin-tv/releases/latest)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue?style=flat-square)](LICENSE)

[下载 2.0.0](https://github.com/Amor5207/douyin-tv/releases/latest) · [2.0 升级亮点](#20-全新重做亮点) · [遥控器操作](#遥控器快捷键) · [构建项目](#构建项目) · [致谢](#致谢)

</div>

## 简介

**抖音TV 2.0.0** 是一次面向智能电视、投影仪与 Android TV 盒子的全面重做：

- **全新影院视觉与品牌图标**：采用 **Obsidian Stage（曜石深色 `#090A0D`）+ 暖象牙白高对比焦点 + 抖音脉冲红点缀**，同步提供 **暖纸浅色 / 跟随系统** 主题，并更换全新 2.0 矢量应用图标与 TV Banner。
- **纯原生零依赖架构**：纯 Java + Media3 ExoPlayer 实现，无 WebView 抓页、无平台 `.so` 库、无 Gradle 依赖；单个 APK 通用 **ARMv7 / ARM64 / x86 / x86_64**，最低兼容 **Android 6.0（API 23）**。
- **大屏遥控体验优先**：围绕 10-foot 客厅观看距离重新规划焦点链、顶部悬浮胶囊导航与快捷功能栏，单手方向键即可完成全部操作。

---

## 2.0 全新重做亮点

- **YouTube TV 风格多账号切换**：冷启动弹出「谁在观看？」大屏选号页，默认聚焦上次账号按一次 OK 秒进；支持保存多个家庭成员抖音账号并一键免密切换，推荐流、关注页与观看历史按账号完全隔离。
- **局域网手机遥控伴侣 & 一键投屏**：内置轻量 HTTP 伴侣服务（默认 `8899` 端口），手机同一 Wi-Fi 扫码即变成大屏遥控器——支持方向键/播放暂停/点赞收藏/弹幕开关/频道切换/切号，支持直接粘贴抖音视频分享链接、直播间链接或房间号一键投屏，以及手机键盘远程搜片；手机端发出任意指令后电视二维码页自动收起返回播放。
- **全新「关注」独立频道**：顶部横向展示正在开播的关注主播与常看博主，下方瀑布网格展示关注视频动态，支持直达指定直播间。
- **搜索防风控治理 & 实时热搜**：登录态搜索补齐 `bd-ticket-guard` 与会话签名，移除高危混打通道，新增首屏防抖保护（避免刚加载完就并发连打第 2 页）、3.2–4.4s 拟人节流、10 分钟本地缓存与风控熔断冷却；内置免风控实时抖音热搜词一键点选。
- **右侧原生评论抽屉 & 真实评论弹幕**：播放页支持呼出半透明侧边评论抽屉浏览热评与展开回复，同时支持将真实评论作为弹幕叠层显示（可自定义速度、字号、透明度）。
- **高清流畅播放与跨端去重**：Media3 ExoPlayer 硬件解码支持 1080P / HEVC / 4K 高码率直链，配合线路探测记忆、播放进度记忆、窗口自适应缩放与账号级历史去重，切集更稳、不重复刷到旧视频。

---

## 遥控器快捷键

| 场景 | 按键 | 操作 |
| --- | --- | --- |
| 推荐 / 直播播放 | `↑` / `↓` | 切换上一条 / 下一条视频或直播间 |
| 推荐 / 直播播放 | `OK` / 确认键 | 播放 / 暂停（长按或展开右侧栏可点赞/收藏/看评论） |
| 推荐 / 直播播放 | `←` / `→` | 呼出控制层、快退 / 快进或切入右侧操作栏 |
| 推荐 / 直播播放 | `菜单键` | 打开播放设置（清晰度、倍速、弹幕、画面旋转、扫码分享等） |
| 推荐 / 直播播放 | `返回键` | 呼出顶部悬浮导航栏（`直播 / 关注 / 推荐 / 搜索 / 我的` + `遥控` + `切号`） |
| 多账号选号页 | `←` / `→` / `OK` | 选定账号免密进入；按 `↓` 可管理/移除已保存账号 |

---

## 版本信息

| 项目 | 数值 |
| --- | --- |
| 当前版本 | `2.0.0` |
| 内部版本号 | `2000` |
| Android 包名 | `ink.pengfei.douyin` |
| 最低系统 | Android 6.0（API 23）及以上 |
| 架构兼容 | 纯 Java，ARMv7 / ARM64 / x86 / x86_64 全架构通用单包 |

---

## 系统要求与安装

1. 从 [Releases](https://github.com/Amor5207/douyin-tv/releases/latest) 下载 `DouyinTV-2.0.0.apk`。
2. 通过 U 盘、局域网传输或 ADB 安装到电视或投影仪（与 1.x 使用同一签名，可直接覆盖升级并保留原有登录态）。
3. 打开应用后使用手机抖音 App 扫码登录即可开始刷视频、看直播；如需添加家人账号，在顶部右侧点击头像进入「谁在观看？」页添加即可。

---

## 反馈与日志

应用内置诊断日志记录，遇到起播慢、风控、闪退或遥控焦点问题时，请附上日志提 Issue：

```bash
sh tools/adb-debug.sh
```

Windows 使用 `tools\adb-debug.bat`。详细说明见 [docs/DEBUG.md](docs/DEBUG.md)。

---

## 构建项目

无需 Gradle，直接使用 Android SDK 工具链（JDK 17+、Android SDK Platform 35 与 Build-Tools 35.0.0）即可独立构建：

```shell
sh build.sh
```

如需自定义版本号或签名密钥，可通过环境变量覆盖：

```shell
DOUYIN_VERSION_NAME=2.0.0 DOUYIN_VERSION_CODE=2000 sh build.sh
```

首次构建时若 `libs/media3/jars` 不存在，脚本会自动运行 `tools/FetchMedia3.java` 拉取 Media3 1.5.1 依赖并预编译 DEX。

---

## 项目结构

| 目录 | 说明 |
| --- | --- |
| `src/ink/pengfei/douyin/` | 应用入口、主界面、多账号选号页、扫码登录、作者主页、全屏播放与手机遥控页 |
| `src/ink/pengfei/douyin/net/` | 抖音接口请求、TicketGuard / Abogus 签名、Cookie 与直播弹幕客户端 |
| `src/ink/pengfei/douyin/model/` | 视频、直播间、用户与评论数据模型及清晰度选流策略 |
| `src/ink/pengfei/douyin/ui/` | Obsidian Stage 影院主题系统、大屏播放页、评论抽屉、弹幕层、关注/搜索/我的页面 |
| `src/ink/pengfei/douyin/update/` | 应用内自更新检查、下载、SHA-256 校验与安装流程 |
| `src/ink/pengfei/douyin/util/` | 多账号保险库、局域网遥控伴侣服务、播放记忆、缓存与二维码生成 |
| `tools/` | Media3 依赖自动拉取脚本（`FetchMedia3.java`）与 ADB 诊断脚本 |

---

## 致谢

感谢以下社区贡献者与开源项目对 **抖音TV 2.0** 的直接贡献与启发：

- **[@benjamin1108](https://github.com/benjamin1108)**（[PR #11](https://github.com/Amor5207/douyin-tv/pull/11)）：贡献了 YouTube TV 风格冷启动选号与多账号免密切换、TicketGuard 认证推荐流、云端历史去重、原生 HUD 交互与播放进度记忆等核心思路与实现。
- **[@clxiny](https://github.com/clxiny)**（[PR #9](https://github.com/Amor5207/douyin-tv/pull/9)）：贡献了关注博主与指定直播间直达播放功能，以及窗口自适应缩放修复。
- **[@ForthgoerGa](https://github.com/ForthgoerGa)**（[PR #5](https://github.com/Amor5207/douyin-tv/pull/5) / [PR #6](https://github.com/Amor5207/douyin-tv/pull/6) / [PR #7](https://github.com/Amor5207/douyin-tv/pull/7)）：贡献了 HEVC/4K 硬件解码、SurfaceView 播放优化、大屏搜索基础框架、推荐流持久化去重与签名观看历史上报。
- **[AndroidX Media3 (ExoPlayer)](https://github.com/androidx/media)**：提供稳定高效的视频与直播流硬件解码播放内核。
- **[ZXing](https://github.com/zxing/zxing)**：提供本地轻量二维码生成能力（扫码登录、扫码分享与手机遥控）。

---

## 使用声明

本项目仅供个人学习与研究使用，与抖音及其关联公司无关，未获其任何授权或背书。项目本身不提供、不存储、不分发任何视频或直播内容，所有媒体资源与内容版权归原权利人所有。登录凭证仅保存在使用者本地设备，可随时退出或清除。

## 开源协议

本项目采用 [GNU General Public License v3.0](LICENSE) 开源协议。
