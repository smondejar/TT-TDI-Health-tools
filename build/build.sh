#!/bin/bash
# Build out/tt-diagnostics-<version>.apk inside the tt-android image.
#   bash build/build.sh      (Linux or WSL, with Docker; output in out/)
set -euo pipefail
O=$(cd "$(dirname "$0")/.." && pwd)
docker image inspect tt-android >/dev/null 2>&1 || docker build -t tt-android "$O/build"
mkdir -p "$O/out"
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$O/app/AndroidManifest.xml")
[ -n "$VERSION" ]
docker run --rm -e APK="/obd/out/tt-diagnostics-$VERSION.apk" -v "$O":/obd tt-android bash -euc '
  BT=$SDK/build-tools/35.0.0
  JAR=$SDK/platforms/android-35/android.jar
  W=/tmp/w; mkdir -p $W/gen $W/classes $W/dex $W/test
  # parser tests on the replies recorded from the car
  javac -nowarn -d $W/test /obd/app/src/uk/ttdiag/Obd.java /obd/app/src/uk/ttdiag/Tiles.java /obd/app/src/uk/ttdiag/Sample.java /obd/app/src/uk/ttdiag/Dtc.java /obd/app/src/uk/ttdiag/Record.java /obd/app/src/uk/ttdiag/RegenHistory.java /obd/app/src/uk/ttdiag/EgrStats.java /obd/app/src/uk/ttdiag/Health.java /obd/app/src/uk/ttdiag/RegenWatch.java /obd/app/src/uk/ttdiag/Overview.java /obd/app/src/uk/ttdiag/Engine.java /obd/app/src/uk/ttdiag/Breath.java /obd/app/src/uk/ttdiag/DriveStats.java /obd/test/ObdTest.java /obd/test/CoreTest.java
  java -cp $W/test ObdTest
  java -cp $W/test CoreTest
  $BT/aapt2 compile --dir /obd/app/res -o $W/res.zip
  $BT/aapt2 link -o $W/app.apk -I $JAR --manifest /obd/app/AndroidManifest.xml --java $W/gen $W/res.zip
  javac -nowarn -source 17 -target 17 -classpath $JAR -d $W/classes $(find /obd/app/src $W/gen -name "*.java")
  $BT/d8 --min-api 31 --lib $JAR --output $W/dex $(find $W/classes -name "*.class")
  (cd $W/dex && zip -q $W/app.apk classes.dex)
  $BT/zipalign -f 4 $W/app.apk $W/aligned.apk
  # our own signing key, kept so that updates install over the old version
  [ -f /obd/signing.keystore ] || keytool -genkeypair -keystore /obd/signing.keystore -storepass android \
      -keypass android -alias tt -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TT Diagnostics" >/dev/null 2>&1
  $BT/apksigner sign --ks /obd/signing.keystore --ks-pass pass:android --out "$APK" $W/aligned.apk
  $BT/apksigner verify "$APK" && echo BUILD_OK
'
ls -l "$O/out"
