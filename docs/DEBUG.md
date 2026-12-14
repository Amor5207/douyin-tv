# 抖音TV 调试日志

从 **1.0.5** 开始，应用会自动写诊断日志，方便定位起播慢、卡住、闪退和登录问题。日志只记录播放器状态、CDN host、错误码、设备信息，不记录 Cookie、URL 参数或登录令牌。

## 日志位置

```
/sdcard/Android/data/com.android.douyin.tv/files/logs/dytv.log
```

日志超过 1MB 会自动轮转为 `dytv.log.1`。

## 最快方式：运行采集脚本

电脑安装 [Android SDK Platform-Tools](https://developer.android.com/studio/releases/platform-tools) 后，电视打开 ADB 调试并连上电脑。

Linux / macOS：

```bash
sh tools/adb-debug.sh
# 或指定输出目录
sh tools/adb-debug.sh /tmp/dytv-log
```

Windows：

```bat
tools\adb-debug.bat
```

脚本会收集：

- `dytv.log`：应用自身诊断日志
- `logcat.txt`：播放器 / 推荐流 / 登录 / 崩溃 logcat
- `device.txt`、`package.txt`、`display.txt`、`media-codec.txt`、`media-player.txt`、`network.txt`：设备、屏幕、解码器与网络信息

把生成的目录或压缩包发到 Issue 即可。

## 手动命令

1. 连接电视（网络调试）：

```bash
adb connect 电视IP:5555
adb devices
```

2. 清空旧日志并复现问题：

```bash
adb logcat -c
# 在电视上操作：切换视频、等待转圈、扫码登录等
```

3. 导出：

```bash
adb logcat -d -v threadtime -s dytv-player dytv-feed dytv-crash dytv-login AndroidRuntime > logcat.txt

adb pull /sdcard/Android/data/com.android.douyin.tv/files/logs/dytv.log

adb shell getprop > device.txt
adb shell dumpsys media.codec > media-codec.txt
adb shell dumpsys media.player > media-player.txt
```

如果 `adb pull` 提示权限不足，改用：

```bash
adb shell "cat /sdcard/Android/data/com.android.douyin.tv/files/logs/dytv.log" > dytv.log
```

4. 实时看日志（复现时用）：

```bash
adb logcat -v threadtime -s dytv-player dytv-feed dytv-crash dytv-login
```

## 重点日志

| 关键字 | 说明 |
| --- | --- |
| `open idx=... host=...` | 开始加载某个 CDN host 的第几个候选地址 |
| `state=buffering / state=ready` | 播放器缓冲、进入可播放状态 |
| `first-frame elapsed=...` | 从开始加载到真正出首帧的耗时 |
| `startup-watchdog` | 起播长时间无进展 |
| `rebuffer-watchdog` | 播放中重新缓冲长时间无进展 |
| `first-frame-watchdog` | READY 但迟迟没有画面 |
| `error=... host=...` | ExoPlayer 错误码和出问题的 host |
| `software-decoder` | 当前使用了软件解码 |

反馈时请附上：电视型号、系统版本、复现步骤、`dytv.log` 和 `logcat.txt`。
