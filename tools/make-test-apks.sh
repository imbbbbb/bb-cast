#!/bin/zsh
# 生成推送测试用的小 APK：只有清单、没有代码，几 KB。
#   launcher-v2.apk     com.bbcast.testapp v2，有电视桌面入口（测“打开”）
#   launcher-v1.apk     同一个包 v1（先装 v2 再推它，测“版本比已安装的旧”）
#   launcher-other.apk  同一个包 v3，用另一把密钥签名（测“签名冲突”）
#   nolauncher.apk      com.bbcast.testlib，没有桌面入口（测“打开”置灰）
# 用法：tools/make-test-apks.sh <输出目录>
set -e
OUT=${1:?输出目录}
BT=$ANDROID_HOME/build-tools/36.0.0
JAR=$ANDROID_HOME/platforms/android-36/android.jar
mkdir -p $OUT && cd $OUT

# 用框架自带的 android.app.Activity 作为入口，不需要编译代码
manifest() { # 包名 版本号 是否有桌面入口
  local entry=''
  [[ $3 == yes ]] && entry='<activity android:name="android.app.Activity" android:exported="true" android:label="BB 测试应用">
      <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LEANBACK_LAUNCHER"/></intent-filter>
    </activity>'
  cat > AndroidManifest.xml <<EOF
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$1" android:versionCode="$2" android:versionName="$2.0">
  <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="34"/>
  <uses-feature android:name="android.software.leanback" android:required="false"/>
  <application android:hasCode="false" android:label="BB 测试">$entry</application>
</manifest>
EOF
}

key() { # 密钥文件名
  [[ -f $1 ]] || keytool -genkeypair -keystore $1 -storepass testtest -keypass testtest -alias k -keyalg RSA -validity 3650 -dname CN=$1 >/dev/null 2>&1
}

build() { # 输出文件 包名 版本号 桌面入口 密钥 [可选附加的 lib/<abi>/libstub.so]
  manifest $2 $3 $4
  $BT/aapt2 link -o raw.apk -I $JAR --manifest AndroidManifest.xml
  if [[ -n ${6:-} ]]; then
    mkdir -p $(dirname $6)
    printf '\x7fELFstub' > $6
    zip -q raw.apk $6
    rm -rf lib
  fi
  $BT/zipalign -f 4 raw.apk aligned.apk
  key $5
  $BT/apksigner sign --ks $5 --ks-pass pass:testtest --out $1 aligned.apk
  rm raw.apk aligned.apk AndroidManifest.xml
}

build launcher-v2.apk com.bbcast.testapp 2 yes a.jks
build launcher-v1.apk com.bbcast.testapp 1 yes a.jks
build launcher-other.apk com.bbcast.testapp 3 yes b.jks
build nolauncher.apk com.bbcast.testlib 1 no a.jks
build only-32bit.apk com.bbcast.test32 1 no a.jks lib/armeabi-v7a/libstub.so
build only-64bit.apk com.bbcast.test64 1 no a.jks lib/arm64-v8a/libstub.so
build only-x86.apk com.bbcast.testx86 1 no a.jks lib/x86_64/libstub.so
rm -f *.idsig
ls -l *.apk
