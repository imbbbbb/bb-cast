#!/bin/zsh
# 按顺序跑全部模拟器测试（guide-test 会清空数据，放最前面）。
# 前提：只开着一台安卓 TV 模拟器（安卓 13 及以上），已装好要测的 BB Cast，USB 调试打开；已在 tools/ 下执行 npm install 和 npx playwright install chromium webkit。
# 用法：tools/run-all.sh <已安装的 BB Cast APK>（push-test 用它测自我升级）；BROWSER=webkit 时网页测试用 Safari 内核
set -u
cd "${0:A:h}/.."
APK=${1:?用法：tools/run-all.sh <已安装的 BB Cast APK>}
tools/make-test-apks.sh /tmp/bb-apks >/dev/null || exit 1
tools/make-fake-tv.sh /tmp/bb-fake >/dev/null || exit 1
adb uninstall com.bbcast.faketv >/dev/null 2>&1
adb install -r /tmp/bb-fake/fake-tv.apk >/dev/null
# guide-test 第 1 步按“输入法已启用、未设为默认”断言；刚装好或卸载重装后输入法是未启用的
adb shell ime enable com.bbcast.tv/.BbIme >/dev/null
# 测试断言的是简体中文文字：BB Cast 按应用设成简体中文（安卓 13 起支持），浏览器在各脚本里设 zh-CN
adb shell cmd locale set-app-locales com.bbcast.tv --locales zh-CN
failed=()
for t in guide web push ime remote peers auth; do
  adb forward tcp:16688 tcp:6688 >/dev/null
  adb shell am start -n com.bbcast.tv/.MainActivity >/dev/null
  sleep 3
  echo "===== $t"
  if [ $t = push ]; then node tools/$t-test.mjs $APK; else node tools/$t-test.mjs; fi || failed+=$t
done
if [ -z "$failed" ]; then echo "===== 全部通过"; else echo "===== 失败：$failed"; exit 1; fi
