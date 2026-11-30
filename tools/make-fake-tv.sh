#!/bin/zsh
# 生成“假电视” APK：打开后用 NSD 注册一个 _bbcast._tcp 服务（端口 6689），在模拟器上冒充局域网里的另一台 BB Cast 电视。
# 名字用启动参数 name 指定：adb shell am start -n com.bbcast.faketv/.Main --es name 卧室电视；am force-stop 后服务消失。
# 用法：tools/make-fake-tv.sh <输出目录>，产物 <输出目录>/fake-tv.apk
set -e
OUT=${1:?输出目录}
BT=$ANDROID_HOME/build-tools/36.0.0
JAR=$ANDROID_HOME/platforms/android-36/android.jar
mkdir -p $OUT/faketv/src/com/bbcast/faketv && cd $OUT/faketv

cat > src/com/bbcast/faketv/Main.java <<'EOF'
package com.bbcast.faketv;

import android.app.Activity;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Bundle;

public class Main extends Activity {
    private NsdManager nsd;
    private final NsdManager.RegistrationListener listener = new NsdManager.RegistrationListener() {
        public void onServiceRegistered(NsdServiceInfo i) {}
        public void onRegistrationFailed(NsdServiceInfo i, int code) {}
        public void onServiceUnregistered(NsdServiceInfo i) {}
        public void onUnregistrationFailed(NsdServiceInfo i, int code) {}
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String name = getIntent().getStringExtra("name");
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(name == null ? "卧室电视" : name);
        info.setServiceType("_bbcast._tcp");
        info.setPort(6689);
        nsd = getSystemService(NsdManager.class);
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener);
    }

    @Override
    protected void onDestroy() {
        nsd.unregisterService(listener);
        super.onDestroy();
    }
}
EOF

cat > AndroidManifest.xml <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.bbcast.faketv" android:versionCode="1" android:versionName="1.0">
  <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="34"/>
  <uses-permission android:name="android.permission.INTERNET"/>
  <uses-feature android:name="android.software.leanback" android:required="false"/>
  <application android:label="假电视">
    <activity android:name=".Main" android:exported="true"/>
  </application>
</manifest>
EOF

rm -rf classes && mkdir classes
javac --release 11 -cp $JAR -d classes src/com/bbcast/faketv/Main.java
$BT/d8 --min-api 28 --lib $JAR --output . classes/com/bbcast/faketv/*.class
$BT/aapt2 link -o raw.apk -I $JAR --manifest AndroidManifest.xml
zip -q raw.apk classes.dex
$BT/zipalign -f 4 raw.apk aligned.apk
[[ -f fake.jks ]] || keytool -genkeypair -keystore fake.jks -storepass testtest -keypass testtest -alias k -keyalg RSA -validity 3650 -dname CN=fake >/dev/null 2>&1
$BT/apksigner sign --ks fake.jks --ks-pass pass:testtest --out ../fake-tv.apk aligned.apk
rm -f raw.apk aligned.apk ../fake-tv.apk.idsig
ls -l ../fake-tv.apk
