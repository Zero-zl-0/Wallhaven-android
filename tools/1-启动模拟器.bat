@echo off
chcp 65001 >nul
title 启动 Pixel_8a 模拟器

set "SDK=D:\Program Files (x86)\Android\SDK"
set "EMU=%SDK%\emulator\emulator.exe"

if not exist "%EMU%" (
  echo [错误] 找不到模拟器：%EMU%
  echo 请确认 Android SDK 装在这个路径，或修改本文件里的 SDK 变量。
  pause
  exit /b 1
)

echo 正在启动 Pixel_8a，第一次启动要等 1-2 分钟到桌面……
start "" "%EMU%" -avd Pixel_8a

echo.
echo 看到模拟器桌面后，再双击同目录的「2-安装并打开App.bat」
echo.
pause
