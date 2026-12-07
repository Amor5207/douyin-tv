@echo off
chcp 65001 >nul
set JAVA_HOME=C:\Android\jdk17
set ANDROID_SDK_ROOT=C:\Android\sdk
set ANDROID_HOME=C:\Android\sdk
"C:\Program Files\Git\bin\bash.exe" -lc "cd /c/Users/Administrator/DoubaoWork/chats/2026-12-07/new-chat/douyin-tv && sh build.sh"
echo.
echo 构建结束，APK 在 douyin-tv\build\DouyinTV-1.0.8.apk
pause
