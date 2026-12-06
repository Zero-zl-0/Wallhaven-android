@echo off
chcp 65001 >nul
title 安装并打开 Wallhaven 壁纸

set "SDK=D:\Program Files (x86)\Android\SDK"
set "ADB=%SDK%\platform-tools\adb.exe"
set "ROOT=%~dp0.."
set "PKG=com.wallhaven.browser"

if not exist "%ADB%" (
  echo [错误] 找不到 adb：%ADB%
  pause
  exit /b 1
)

rem 取项目根目录下最新的 apk（避免中文文件名写死在脚本里）
for /f "delims=" %%f in ('dir /b /o-d "%ROOT%\*.apk" 2^>nul') do (
  set "APK=%ROOT%\%%f"
  goto :found
)
echo [错误] 项目根目录下没有找到 .apk，请先打包或把安装包放进去。
pause
exit /b 1

:found
echo 找到安装包：%APK%
rem 先复制成英文路径，避免中文文件名在命令行里出问题
copy /y "%APK%" "%TEMP%\wallhaven.apk" >nul
set "APK=%TEMP%\wallhaven.apk"
echo 等待模拟器就绪……
"%ADB%" wait-for-device
echo.

echo 正在安装……
"%ADB%" install -r "%APK%"
if errorlevel 1 (
  echo.
  echo [!] 安装失败，可能是模拟器里已经装了更高版本。
  set /p ANS=要卸载旧版本再安装吗？会清掉收藏/历史/登录状态 (y/N):
  if /i "%ANS%"=="y" (
    "%ADB%" uninstall %PKG%
    "%ADB%" install "%APK%"
  ) else (
    echo 已取消。
    pause
    exit /b 1
  )
)

echo.
echo 配置网络（需要本机 7890 端口有代理；没有代理会提示失败，可忽略）
"%ADB%" reverse tcp:7890 tcp:7890
"%ADB%" shell settings put global http_proxy 127.0.0.1:7890

echo.
echo 启动 App……
"%ADB%" shell am start -n %PKG%/.MainActivity
echo.
echo 完成。看一下模拟器窗口。
pause
