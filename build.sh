#!/bin/bash
# Bangun APK tanpa Gradle dan tanpa library luar. Hasil: build/jejak.apk
set -e
cd "$(dirname "$0")"
W="$(cygpath -m "$LOCALAPPDATA")"
BT="$W/Android/Sdk/build-tools/35.0.0"; AJ="$W/Android/Sdk/platforms/android-35/android.jar"
export JAVA_HOME="$W/Programs/jdk-17"; J="$JAVA_HOME/bin"; export PATH="$J:$PATH"
CODE=${CODE:-24}; NAME=${NAME:-1.9.9}

mkdir -p build/t
"$J/javac" -encoding UTF-8 -d build/t src/id/jejak/lari/{RunEngine,Fmt,Interval,Recap,Coach,Plan,Mission,Predict,Tempo,Route,MapTile,Sky,Taste,Latin,Heading,Climb}.java test/EngineTest.java
"$J/java" -cp build/t EngineTest > build/test.log 2>&1 || { grep -v "^OK" build/test.log; echo "tes gagal"; exit 1; }

rm -rf build/{gen,cls,dex,res.zip,raw.apk,al.apk}; mkdir -p build/{gen,cls,dex}
bash tools/gerak.sh build/gerak # animasi lirik widget
"$BT/aapt2.exe" compile --dir res -o build/res.zip & "$BT/aapt2.exe" compile --dir build/gerak -o build/gerak.zip; wait $!
"$BT/aapt2.exe" link -o build/raw.apk -I "$AJ" -A assets -0 bin --manifest AndroidManifest.xml --java build/gen \
  --min-sdk-version 33 --target-sdk-version 35 --version-code "$CODE" --version-name "$NAME" build/res.zip build/gerak.zip
"$J/javac" -encoding UTF-8 -Xlint:-options --release 17 -cp "$AJ" -d build/cls $(find src build/gen -name '*.java')
"$J/jar" cf build/cls.jar -C build/cls .
"$J/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 33 --lib "$AJ" --output build/dex build/cls.jar
"$J/jar" uf build/raw.apk -C build/dex classes.dex
"$BT/zipalign.exe" -f 4 build/raw.apk build/al.apk

# Kunci tanda tangan. Kalau hilang, update berikutnya tidak bisa dipasang di atas versi lama.
if [ ! -f keystore/jejak.jks ]; then
  mkdir -p keystore
  head -c 24 /dev/urandom | base64 | tr -d '/+=\n' > keystore/pass.txt
  "$J/keytool" -genkeypair -keystore keystore/jejak.jks -storepass:file keystore/pass.txt -alias jejak \
    -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Jejak"
fi
"$J/java" -jar "$BT/lib/apksigner.jar" sign --ks keystore/jejak.jks --ks-pass file:keystore/pass.txt --out build/jejak.apk build/al.apk
ls -l build/jejak.apk
