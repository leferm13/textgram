#!/usr/bin/env bash
# Enciende el teléfono virtual «prueba» y espera a que termine de arrancar. Lo usan el flujo de GitHub y el recorrido, que lo
# vuelve a encender si se apaga a la mitad. Lo que diga el emulador queda en emulador.txt.
set -u
adb="$ANDROID_HOME/platform-tools/adb"
pkill -9 -f 'emulator.*-avd prueba' && sleep 5
echo "=== $(date +%T) encendiendo ${*:-}" >> emulador.txt
# con swiftshader_indirect, los Android 14 y 15 se apagan solos a cada rato
nohup "$ANDROID_HOME/emulator/emulator" -avd prueba -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swangle_indirect -memory 4096 -cores 4 "$@" >> emulador.txt 2>&1 &
timeout 600 "$adb" wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done' || { tail -n 40 emulador.txt; exit 1; }
sleep 20
