@echo off
chcp 65001 >nul
set JAVA_HOME=C:\Android\jdk17
set ANDROID_SDK_ROOT=C:\Android\sdk
set ANDROID_HOME=C:\Android\sdk
"D:\Android\git\bin\bash.exe" -lc "cd /d/douyin-tv && sh build.sh"
echo.
echo 构建结束，APK 在 build\DouyinTV-26.12.apk
pause
