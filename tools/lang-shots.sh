#!/bin/zsh
# 按语言截图电视端各界面，人工核对文字和排版。截图存到 /tmp/bb-lang/<语言>/。
# 前提同 run-all.sh：一台安卓 TV 模拟器（安卓 13 及以上），装好 BB Cast，已走过首次引导，BB Cast 是默认输入法。
# 用法：tools/lang-shots.sh [语言…]，默认 zh-CN zh-TW zh-HK en ja ko fr（fr 应显示英文）
set -eu
if (( $# )); then langs=("$@"); else langs=(zh-CN zh-TW zh-HK en ja ko fr); fi
key() { for k in "$@"; do adb shell input keyevent $k; sleep 0.4; done; }
shot() { sleep 1.5; adb exec-out screencap -p > $OUT/$1.png; }
adb shell ime set com.bbcast.tv/.BbIme >/dev/null
# 无障碍没开时主界面是整屏提示，后面的按键导航会全部错位
adb shell settings put secure enabled_accessibility_services com.bbcast.tv/.BbAccessibilityService
for lang in $langs; do
  OUT=/tmp/bb-lang/$lang
  mkdir -p $OUT
  # 不强制结束：那样系统会关掉无障碍，BB Cast 用 ADB 恢复时会弹调试授权框挡住画面；切换应用语言时系统会自己重建界面
  adb shell cmd locale set-app-locales com.bbcast.tv --locales $lang
  adb shell am start --activity-clear-top -n com.bbcast.tv/.MainActivity >/dev/null
  shot 1-main
  key DPAD_LEFT DPAD_LEFT DPAD_CENTER; shot 2-help; key BACK
  # 主界面底部按钮：打不开、设置、自检
  key DPAD_RIGHT DPAD_CENTER; shot 3-settings-remote
  key DPAD_DOWN DPAD_CENTER; shot 4-settings-ime
  key DPAD_DOWN DPAD_CENTER; shot 5-settings-devices
  key DPAD_DOWN DPAD_CENTER; shot 6-check; key BACK
  # 重新引导：各步都已设好时焦点在“继续”，按四次到第 5 步“遥控方式”
  key DPAD_DOWN DPAD_CENTER; shot 7-guide-1
  key DPAD_CENTER DPAD_CENTER DPAD_CENTER DPAD_CENTER; shot 8-guide-5
  key BACK BACK
  # 电视键盘：系统“设备名称 → 输入自定义名称”的输入框（同 ime-test）
  adb shell am start -a android.settings.DEVICE_NAME >/dev/null
  sleep 2; key DPAD_CENTER; sleep 1
  for i in {1..8}; do adb shell input keyevent DPAD_DOWN; done
  key DPAD_CENTER; shot 9-keyboard
  key BACK BACK BACK
  adb shell am force-stop com.android.tv.settings
  echo "$lang → $OUT"
done
adb shell cmd locale set-app-locales com.bbcast.tv --locales zh-CN
