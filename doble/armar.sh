#!/usr/bin/env bash
# Arma los dos dobles con las herramientas de Android.
set -euo pipefail
cd "$(dirname "$0")"
bt="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)"; jar="$(ls "$ANDROID_HOME"/platforms/android-3*/android.jar | sort -V | tail -n 1)"
[ -f llave.jks ] || keytool -genkeypair -keystore llave.jks -storepass android -keypass android -alias a -keyalg RSA -keysize 2048 -validity 100 -dname CN=prueba > /dev/null 2>&1
for app in drive keep; do
  rm -rf "$app/o"; mkdir -p "$app/o/c"
  "$bt/aapt2" link -I "$jar" --manifest "$app/AndroidManifest.xml" -o "$app/o/base.apk"
  javac -nowarn -source 11 -target 11 -cp "$jar" -d "$app/o/c" $(find "$app/src" -name '*.java')
  "$bt/d8" --min-api 24 --lib "$jar" --output "$app/o" $(find "$app/o/c" -name '*.class')
  (cd "$app/o" && zip -q base.apk classes.dex)
  "$bt/zipalign" -f 4 "$app/o/base.apk" "$app/o/lista.apk"
  "$bt/apksigner" sign --ks llave.jks --ks-pass pass:android --out "$app.apk" "$app/o/lista.apk"
done
ls -la ./*.apk
