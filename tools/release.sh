#!/bin/zsh
# 发版：构建签名的 Release 包 → 算 SHA-256 → 生成 latest.json →（确认后）打 tag、上传 GitHub Releases。
# 签名密钥一直留在本机（Gradle 属性 bbcast.keystore，见 README“签名密钥”），不上传。
# 用法：tools/release.sh <更新说明.json>，说明文件形如 {"en": "...", "zh-CN": "...", "zh-TW": "...", "ja": "...", "ko": "..."}
# 环境变量：BB_RELEASE_REPO 仓库（默认 imbbbbb/bb-cast）；BB_RELEASE_BASE 安装包下载地址的目录（默认该仓库这个 tag 的 Releases 附件，本地测试时指向测试服务器）
set -eu
cd "${0:A:h}/.."
NOTES=${1:?用法：tools/release.sh <更新说明.json>}
REPO=${BB_RELEASE_REPO:-imbbbbb/bb-cast}
NAME=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
CODE=$(sed -n 's/.*versionCode = \([0-9]*\)/\1/p' app/build.gradle.kts)
BASE=${BB_RELEASE_BASE:-https://github.com/$REPO/releases/download/v$NAME}
APK=bb-cast-$NAME.apk
DIST=build/release/$NAME

./gradlew assembleRelease -q
BT=$(ls -d $ANDROID_HOME/build-tools/* | tail -1)
# 没配签名密钥时 Gradle 只出未签名的包，这里直接失败
$BT/apksigner verify app/build/outputs/apk/release/app-release.apk

rm -rf $DIST && mkdir -p $DIST
cp app/build/outputs/apk/release/app-release.apk $DIST/$APK
SHA=$(shasum -a 256 $DIST/$APK | cut -d' ' -f1)
SIZE=$(stat -f%z $DIST/$APK)
BODY=$(python3 - "$NOTES" "$DIST/latest.json" <<EOF
import json, sys
notes = json.load(open(sys.argv[1], encoding='utf-8'))
json.dump({"versionCode": $CODE, "versionName": "$NAME", "url": "$BASE/$APK", "size": $SIZE, "sha256": "$SHA", "notes": notes},
          open(sys.argv[2], 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
parts = [notes[k] for k in ('zh-CN', 'en') if notes.get(k)] or list(notes.values())
print('\n\n'.join(parts))
EOF
)

echo "版本：$NAME（versionCode $CODE）"
echo "文件：$DIST/$APK（$SIZE 字节，SHA-256 $SHA）"
echo "更新说明："; cat "$NOTES"; echo
echo "latest.json 已生成：$DIST/latest.json"
printf "上传到 GitHub Releases（仓库 $REPO，tag v$NAME）？输入 yes 继续，其他任何输入只保留本地文件："
read answer
[ "$answer" = yes ] || { echo "没有上传"; exit 0; }

if git remote get-url origin 2>/dev/null | grep -q "$REPO"; then
  git tag -f "v$NAME"
  git push origin "v$NAME"
fi
gh release create "v$NAME" "$DIST/$APK" "$DIST/latest.json" --repo "$REPO" --title "BB Cast $NAME" --notes "$BODY"
gh workflow run pages.yml --repo "$REPO" --ref main 2>/dev/null || true
echo "已发布：https://github.com/$REPO/releases/tag/v$NAME"
