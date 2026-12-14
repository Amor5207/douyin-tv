<div align="center">

<img src="docs/assets/icon.png" width="128" height="128" alt="抖音TV">

# 抖音TV

**用遥控器大屏刷抖音、看直播，沉浸式电视与投影仪体验。**

抖音第三方 **Android 电视 / 投影仪客户端**

[![Version](https://img.shields.io/badge/version-26.12-2ea44f?style=flat-square)](../../releases)
[![Android](https://img.shields.io/badge/Android-4.4%2B-3ddc84?style=flat-square&logo=android&logoColor=white)](#系统要求与安装)
[![Arch](https://img.shields.io/badge/arch-ARMv7%20%7C%20ARM64%20%7C%20x86%20%7C%20x86__64-16a34a?style=flat-square)](../../releases)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue?style=flat-square)](LICENSE)

[下载 26.12](../../releases) · [界面预览](#界面预览) · [功能特性](#功能特性) · [构建项目](#构建项目)

<br>

<img src="docs/screenshots/tv-feed.jpg" width="880" alt="抖音TV 推荐播放">

</div>

## 简介

**抖音TV 26.12** 是面向智能电视、投影仪、老平板与 Android TV 盒子的抖音第三方原生客户端：

- **纯原生大屏设计**：基于 1920×1080 大屏与遥控器方向键交互打造，无多余广告与复杂层级，打开即看推荐流与直播。
- **全架构通用单包**：纯 Java 实现，不含平台原生 `.so` 库，单个安装包通用 **ARMv7（32 位）/ ARM64（64 位）/ x86 / x86_64** 架构，最低兼容 **Android 4.4（API 19）**。
- **推荐流去重**：按账号持久化记住已看视频（最近 1000 条），重启或刷久了也不再重复推送；观看历史按条带签名上报，登录后会把手机端看过的视频并入去重池。
- **高清流畅播放**：内置 Media3 ExoPlayer 硬件解码，支持 1080P / HEVC / 4K 高码率直链播放；起播前并行探测播放线路并记住最快的线路，后续优先直开，线路变慢时重新探测。
- **稳定的直播加载**：直播流首次失败会原地重试再换源，弱网下不再频繁跳过直播间。

---

## 界面预览

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/tv-feed.jpg" alt="电视端推荐播放"></td>
    <td width="50%"><img src="docs/screenshots/tv-live.jpg" alt="电视端直播播放"></td>
  </tr>
  <tr>
    <td align="center"><sub>推荐流大屏播放与磨砂浮层控制</sub></td>
    <td align="center"><sub>直播流播放与实时弹幕</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/tv-me.jpg" alt="我的主页与设置"></td>
    <td width="50%"><img src="docs/screenshots/tv-share.jpg" alt="扫码分享视频"></td>
  </tr>
  <tr>
    <td align="center"><sub>个人主页（作品 / 喜欢 / 收藏 / 历史 / 设置）</sub></td>
    <td align="center"><sub>本地生成二维码一键扫码分享</sub></td>
  </tr>
</table>

---

## 功能特性

- **遥控器原生大屏交互**：顶部「直播 / 推荐 / 搜索 / 我的」胶囊导航栏默认聚焦居中「推荐」，无操作自动隐藏进入全屏播放；播放中按返回键直达顶部导航，左右键呼出控制层，上下键切视频/切直播间。
- **大屏搜索**：新增搜索标签页，支持遥控器输入、历史搜索词，以及在手机浏览器扫码输入中文关键词后立即在电视上展示结果；结果支持网格浏览与全屏连播。搜索请求带完整签名并做了节流与冷却，避免频繁触发抖音风控。
- **高清推荐流与无感切集**：采用 Media3 ExoPlayer 硬件解码与 1080P 高码率优先选流策略，配合边播边缓与自适应起播，上下切换更快；支持点赞/取消点赞、倍速、画面旋转、自动连播与作者主页浏览。
- **实时直播与智能兜底**：启动时后台预载直播列表，支持 FLV / HLS 协议交替兜底与首帧/断流自动超时跳过，避免死链长时间转圈；内置实时直播弹幕与清晰度/协议切换。
- **真实评论弹幕**：视频弹幕来源于作品真实评论，支持自由开关及滚动速度、字号、不透明度自定义。
- **扫码登录与安全验证**：支持抖音 App 扫码登录、二维码自动续期，并在触发短信安全验证时提供原生数字键盘内联验证码输入体验。
- **个人中心与云端同步**：登录态下同步查看「作品 / 喜欢 / 收藏 / 历史」，支持历史记录自动续播与手机局域网投送链接。
- **收藏与本地历史**：播放页右侧栏可一键收藏，个人中心按时间分页浏览收藏与历史，支持一键清空。
- **手机遥控伴侣**：手机扫码进入中转页，即可用手机当遥控器（方向键、播放暂停、点赞、收藏、评论、切标签），也可一键把视频投到电视上播放。
- **扫码分享视频**：播放页一键生成当前视频的抖音官方链接二维码，使用手机抖音或微信扫一扫即可快速转发给好友。
- **应用内自更新（默认关闭）**：内置版本检测、SHA-256 校验与系统安装器唤起流程；仓库不内置任何更新源地址（`src/.../update/UpdateConfig.java` 里的 `BASE` 留空即整体停用），自建更新服务后填回即可生效。

---

## 版本信息

| 项目 | 数值 |
| --- | --- |
| 当前版本 | `26.12` |
| 内部版本号 | `1168` |
| Android 包名 | `com.android.douyin.tv` |

---

## 系统要求与安装

| 项目 | 要求 |
| --- | --- |
| 系统版本 | Android 4.4（API 19）及以上 |
| 适用设备 | 智能电视、投影仪、Android TV 盒子、Android 4.4+ 老平板（触摸版） |
| 解码能力 | 支持 H.264 / H.265 硬件解码 |
| 架构兼容 | 纯 Java 实现，32 位 / 64 位 ARM 与 x86 全架构通用 |

1. 从 [Releases](../../releases) 下载 `DouyinTV-26.12.apk`。
2. 通过 U 盘、局域网传输或 ADB 安装到电视或投影仪。
3. 打开应用后使用手机抖音 App 扫码登录即可开始刷视频、看直播。

---

## 反馈与日志

应用会自动记录诊断日志，遇到起播慢、卡住、闪退或登录问题时请附上日志：

```bash
sh tools/adb-debug.sh
```

Windows 使用 `tools\adb-debug.bat`。详细说明见 [docs/DEBUG.md](docs/DEBUG.md)。

---

## 构建项目

无需 Gradle，直接使用 Android SDK 命令行工具链（Android SDK Platform 35 + Build-Tools 35.0.0）。

本仓库是 **api19 主线**，依赖已随仓库提供（`libs/exo2` 为兼容层 jar 与预编译 DEX，开箱即用）：

```shell
export ANDROID_SDK_ROOT=/path/to/android-sdk     # 需 platform-35 与 build-tools 35.0.0
# JDK 8 的 javac 用于按 API 19 校验 java.* 签名；boot19.jar 为 Android 4.4 的 android.jar 存副本
JAVAC_BIN=$JAVA8_HOME/bin/javac JAVAC_BOOT=/path/to/boot19.jar sh build.sh
```

`JAVAC_BOOT` 可省略（只按 `android-19/android.jar` 校验应用 API），但更推荐带上，能避免 JDK8 把 `java.util.concurrent` 的协变返回类型编成 4.4 上不存在的签名。

如需自定义版本号或签名密钥，可通过环境变量覆盖：

```shell
DOUYIN_VERSION_NAME=26.12 DOUYIN_VERSION_CODE=1169 sh build.sh
```

如需按上游 Media3 / API 23 构建：

```shell
EXO_DIR=libs/media3 EXO_FETCHER=FetchMedia3 MIN_API=23 sh build.sh
```

首次构建时若 `libs/media3/jars` 不存在，脚本会自动运行 `tools/FetchMedia3.java` 拉取 Media3 依赖并预编译 DEX；`libs/exo2` 已预置，不需要联网。

---

## 项目结构

| 目录 | 说明 |
| --- | --- |
| `src/com/android/douyin/tv/` | 应用入口、主界面、扫码登录、作者主页、全屏播放与中转页面 |
| `src/com/android/douyin/tv/net/` | 抖音接口请求、登录态管理、请求签名与直播弹幕客户端 |
| `src/com/android/douyin/tv/model/` | 视频、直播间、用户与评论数据模型及清晰度选流策略 |
| `src/com/android/douyin/tv/ui/` | Android TV 大屏原生播放页、弹幕层、个人中心与弹窗组件 |
| `src/com/android/douyin/tv/update/` | 应用内自更新检查、下载、SHA-256 校验与安装流程 |
| `src/com/android/douyin/tv/util/` | 本地缓存、图片与二维码生成、主题与偏好存储 |
| `libs/` | 播放内核兼容层（`exo2` 预编译依赖）、zxing 二维码库 |
| `tools/` | 依赖自动拉取脚本（`FetchMedia3.java` / `FetchExo2.java`）与 adb 调试脚本 |
| `docs/` | 调试说明（`DEBUG.md`）与界面截图 |

---

## 使用声明

本项目仅供个人学习与研究使用，与抖音及其关联公司无关，未获其任何授权或背书。项目本身不提供、不存储、不分发任何视频或直播内容，所有媒体资源与内容版权归原权利人所有。登录凭证仅保存在使用者本地设备，可随时退出或清除。

## 与上游的关系

本项目是 [Amor5207/douyin-tv](https://github.com/Amor5207/douyin-tv) 的衍生版本，沿用 GPL-3.0 协议，大屏交互骨架、接口签名与播放内核设计来自上游。

本分支（`api19`）相对上游的主要差异：

- 兼容下探到 **Android 4.4（API 19）**，面向老电视盒子与老平板；
- 新增触摸版布局与手势（侧栏收缩/展开、卡片展开全屏、标签左右滑动、图文左右切图），并用 `hasTouch` 闸门与电视遥控版严格分路径，无触摸设备不加载这些逻辑；
- 播放页右侧栏增加收藏、评论分页与合集分页，合集/评论拉到最底自动续页；
- 个人中心增加本地历史与「上报已看记录给抖音」开关，改默认清晰度即时重选流并续播；
- 手机中转页升级为「遥控伴侣」：方向键、播放暂停、点赞、收藏、评论、切标签与一键投屏；
- 弹幕、评论、图文的请求做了合并、节流与去重，减少风控触发与无效流量。

上游仍在持续更新，新改动会择优合并，不做无差别覆盖。

---

## 开源协议

本项目采用 [GNU General Public License v3.0](LICENSE) 开源协议。修改、分发请遵循 GPL-3.0，并保留原项目版权与来源说明。
