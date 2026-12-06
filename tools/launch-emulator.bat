@echo off
rem 直接前台运行模拟器：这样进程不会随父脚本退出而被回收
rem 给计划任务用（任务会一直保持 Running 状态，模拟器活着）
set "SDK=D:\Program Files (x86)\Android\SDK"
"%SDK%\emulator\emulator.exe" -avd Pixel_8a -no-snapshot-load -no-audio -gpu auto
