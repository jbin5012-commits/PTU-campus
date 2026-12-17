@echo off
setlocal
cd /d "%~dp0"
call gradlew.bat :app:assembleDebug --console=plain || exit /b 1
echo BUILD OK: app\build\outputs\apk\debug\app-debug.apk
if "%~1"=="--install" (
  adb install -r app\build\outputs\apk\debug\app-debug.apk || exit /b 1
  adb shell am start -n com.ptu.campus/.MainActivity
)
endlocal
