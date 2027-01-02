#!/bin/zsh
# 一键发版：构建签名 Release 包 → 校验签名与 SHA-256 → 生成 latest.json →（可选同步公开库并跑 OPSEC 强扫）→ 打 tag、发 GitHub Release、校验远端哈希。
# 用法：tools/release.sh <更新说明.json>
# 可选环境变量：
#   BB_RELEASE_REPO   目标公开仓库（默认 imbbbbb/bb-cast）
#   BB_PUBLIC_DIR     本地公开仓库目录（设置后自动按 git diff 同步并执行 OPSEC 强扫）
#   BB_ARCHIVE_DIR    本地归档目录（默认 ../../outputs/apk）
set -eu
cd "${0:A:h}/.."
NOTES=${1:?用法：tools/release.sh <更新说明.json>}
REPO=${BB_RELEASE_REPO:-imbbbbb/bb-cast}
NAME=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
CODE=$(sed -n 's/.*versionCode = \([0-9]*\)/\1/p' app/build.gradle.kts)
BASE=${BB_RELEASE_BASE:-https://github.com/$REPO/releases/download/v$NAME}
APK=bb-cast-$NAME.apk
DIST=build/release/$NAME
ARCHIVE=${BB_ARCHIVE_DIR:-../../outputs/apk}

./gradlew test lint assembleRelease -q
BT=$(ls -d $ANDROID_HOME/build-tools/* | sort -V | tail -1)
$BT/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk

rm -rf "$DIST" && mkdir -p "$DIST" "$ARCHIVE"
cp app/build/outputs/apk/release/app-release.apk "$DIST/$APK"
cp "$DIST/$APK" "$ARCHIVE/$APK"
SHA=$(shasum -a 256 "$DIST/$APK" | cut -d' ' -f1)
SIZE=$(stat -f%z "$DIST/$APK")

BODY=$(python3 - "$NOTES" "$DIST/latest.json" "$ARCHIVE/latest.json" <<EOF
import json, shutil, sys
notes = json.load(open(sys.argv[1], encoding='utf-8'))
manifest = {"versionCode": $CODE, "versionName": "$NAME", "url": "$BASE/$APK", "size": $SIZE, "sha256": "$SHA", "notes": notes}
json.dump(manifest, open(sys.argv[2], 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
shutil.copyfile(sys.argv[2], sys.argv[3])
parts = [notes[k] for k in ('zh-CN', 'en') if notes.get(k)] or list(notes.values())
print('\n\n'.join(parts))
EOF
)

if [ -n "${BB_PUBLIC_DIR:-}" ] && [ -d "$BB_PUBLIC_DIR/.git" ]; then
  echo "正在自动同步跟踪文件至公开仓库：$BB_PUBLIC_DIR"
  git ls-files -z -- . ':!CHANGELOG.md' ':!docs/design/*' | while IFS= read -r -d '' f; do
    mkdir -p "$BB_PUBLIC_DIR/$(dirname "$f")"
    cp "$f" "$BB_PUBLIC_DIR/$f"
  done
  if [ -x "$HOME/.claude/skills/public-repo-opsec/scripts/opsec-scan.sh" ]; then
    "$HOME/.claude/skills/public-repo-opsec/scripts/opsec-scan.sh" "$BB_PUBLIC_DIR" "$DIST/$APK" "$DIST/latest.json"
  fi
fi

echo "版本：$NAME（versionCode $CODE）"
echo "文件：$DIST/$APK（$SIZE 字节，SHA-256 $SHA）"
echo "latest.json 已生成：$DIST/latest.json"
printf "上传到 GitHub Releases（仓库 $REPO，tag v$NAME）？输入 yes 继续："
read answer
[ "$answer" = yes ] || { echo "已取消上传，仅保留本地产物"; exit 0; }

if git remote get-url origin 2>/dev/null | grep -q "$REPO"; then
  git tag -fa "v$NAME" -m "BB Cast v$NAME"
  git push origin "v$NAME"
fi
gh release create "v$NAME" "$DIST/$APK" "$DIST/latest.json" --repo "$REPO" --title "BB Cast $NAME" --notes "$BODY"
# github-pages 环境仅允许 main 分支部署，发版后显式触发 main 分支同步同源直链
gh workflow run pages.yml --repo "$REPO" --ref main
REMOTE_SHA=$(curl -fsSL "https://github.com/$REPO/releases/download/v$NAME/$APK" | shasum -a 256 | cut -d' ' -f1)
[ "$REMOTE_SHA" = "$SHA" ] || { echo "✗ 远端 Release APK 哈希不匹配：$REMOTE_SHA"; exit 1; }
echo "✓ 已发布并校验通过：https://github.com/$REPO/releases/tag/v$NAME"
