@echo off
chcp 65001 >nul
set JAVA_HOME=C:\Android\jdk17
set ANDROID_SDK_ROOT=C:\Android\sdk
set ANDROID_HOME=C:\Android\sdk
echo 构建 Android 4.4.4 (API 19) 兼容包...
"C:\Program Files\Git\bin\bash.exe" -lc "cd /c/Users/Administrator/DoubaoWork/chats/2026-12-07/new-chat/douyin-tv && EXO_DIR=$PWD/libs/exo2 EXO_FETCHER=FetchExo2 MIN_API=19 JAVAC_PLATFORM=/c/Android/sdk/platforms/android-19/android.jar JAVAC_BIN=/c/Android/jdk8/jdk8u514-b01/bin/javac.exe JAVAC_BOOT=/c/Android/boot19.jar DOUYIN_VERSION_NAME=1.0.8-api19 DOUYIN_VERSION_CODE=1008 sh build.sh"
echo.
echo 产物: douyin-tv\build\DouyinTV-1.0.8-api19.apk
pause
