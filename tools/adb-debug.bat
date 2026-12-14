@echo off
setlocal
rem 抖音TV 诊断日志采集（Windows）
rem 用法：tools\adb-debug.bat [输出目录]
set PKG=com.android.douyin.tv
set OUT=%~1
if "%OUT%"=="" set OUT=dytv-debug
set LOG=/sdcard/Android/data/%PKG%/files/logs/dytv.log

where adb >nul 2>nul
if errorlevel 1 (
    echo 未找到 adb，请先安装 Android SDK Platform-Tools 并加入 PATH
    exit /b 1
)

if not exist "%OUT%" mkdir "%OUT%"
echo 输出目录: %OUT%

adb shell getprop > "%OUT%\device.txt" 2>&1
adb shell dumpsys package %PKG% > "%OUT%\package.txt" 2>&1
adb shell dumpsys display > "%OUT%\display.txt" 2>&1
adb shell dumpsys media.codec > "%OUT%\media-codec.txt" 2>&1
adb shell dumpsys media.player > "%OUT%\media-player.txt" 2>&1
adb shell ip addr > "%OUT%\network.txt" 2>&1
adb shell ip route >> "%OUT%\network.txt" 2>&1

adb pull "%LOG%" "%OUT%\dytv.log" >nul 2>&1
if errorlevel 1 adb shell cat %LOG% > "%OUT%\dytv.log" 2>nul

adb logcat -d -v threadtime -s dytv-player dytv-feed dytv-crash dytv-login AndroidRuntime > "%OUT%\logcat.txt" 2>&1

powershell -NoProfile -Command "Compress-Archive -Path '%OUT%' -DestinationPath '%OUT%.zip' -Force" >nul 2>&1
echo 完成。请把整个目录或 %OUT%.zip 发给开发者。
endlocal
