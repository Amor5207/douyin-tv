#!/bin/sh
# 抖音TV 诊断日志采集：设备信息 + 应用日志 + logcat，打包成一个目录/压缩包。
# 用法：
#   sh tools/adb-debug.sh                 # 输出到 dytv-debug-时间戳/
#   sh tools/adb-debug.sh /tmp/dytv-log   # 指定输出目录
set -u

PKG="com.android.douyin.tv"
OUT="${1:-dytv-debug-$(date +%Y%m%d-%H%M%S)}"
LOG="/sdcard/Android/data/$PKG/files/logs/dytv.log"

if ! command -v adb >/dev/null 2>&1; then
    echo "未找到 adb，请先安装 Android SDK Platform-Tools 并加入 PATH" >&2
    exit 1
fi

mkdir -p "$OUT"
echo "输出目录: $OUT"

adb shell getprop > "$OUT/device.txt" 2>&1 || true
adb shell dumpsys package "$PKG" > "$OUT/package.txt" 2>&1 || true
adb shell dumpsys display > "$OUT/display.txt" 2>&1 || true
adb shell dumpsys media.codec > "$OUT/media-codec.txt" 2>&1 || true
adb shell dumpsys media.player > "$OUT/media-player.txt" 2>&1 || true
adb shell ip addr > "$OUT/network.txt" 2>&1 || true
adb shell ip route >> "$OUT/network.txt" 2>&1 || true

# 1.0.5+ 会写应用外部文件目录；优先直接 pull，失败再尝试 run-as。
if adb shell "[ -f $LOG ]" >/dev/null 2>&1; then
    adb pull "$LOG" "$OUT/dytv.log" >/dev/null 2>&1 || adb shell cat "$LOG" > "$OUT/dytv.log" 2>/dev/null || true
else
    adb shell run-as "$PKG" cat files/logs/dytv.log > "$OUT/dytv.log" 2>/dev/null || true
fi

adb logcat -d -v threadtime -s dytv-player dytv-feed dytv-crash dytv-login AndroidRuntime > "$OUT/logcat.txt" 2>&1 || true

if command -v tar >/dev/null 2>&1; then
    tar -czf "$OUT.tar.gz" "$OUT" 2>/dev/null || true
    echo "已打包: $OUT.tar.gz"
fi
echo "完成。请把整个目录或压缩包发给开发者。"
