"""[temporal] Por qué en un Android 11 no se apuntan los eventos, y por qué en un Android 15 no hay conexión."""
import os, re, subprocess, time
A = "mx.feraga.app"
os.makedirs("capturas", exist_ok=True)
sal = open("capturas/diag.txt", "w", encoding="utf-8")
def adb(*a, t=120):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=t, errors="replace").stdout
def sh(c, t=120):
    return adb("shell", c, t=t)
def w(titulo, texto=""):
    sal.write(f"\n=== {titulo}\n{texto}\n"); sal.flush()
adb("root"); time.sleep(6); adb("wait-for-device"); time.sleep(4)
api = int(sh("getprop ro.build.version.sdk").strip() or 0)
w("teléfono", sh("getprop | grep -iE 'harness|debuggable|build.version.(sdk|release)|monkey|test|build.type|build.tags'"))
w("servicios de Google", sh("dumpsys package com.google.android.gms | grep -E 'versionName|versionCode|enabled=' | head -6"))
sh("setprop log.tag.FA VERBOSE; setprop log.tag.FA-SVC VERBOSE; setprop debug.feraga.medir si; setprop debug.feraga.pruebas si")
uid = sh(f"stat -c %u /data/data/{A}").strip()
for tabla in ("iptables", "ip6tables"):
    sh(f"{tabla} -I OUTPUT -m owner --uid-owner {uid} ! -o lo -j REJECT")
def arranca(nombre, borrar):
    if borrar:
        sh(f"pm clear {A}")
    else:
        sh(f"am force-stop {A}")
    adb("logcat", "-c")
    sh(f"am start -W -n {A}/org.telegram.ui.LaunchActivity")
    time.sleep(14)
    pid = sh(f"pidof {A}").strip()
    todo = adb("logcat", "-d", "-v", "threadtime")
    w(f"{nombre}: pid {pid}", "\n".join(l for l in todo.splitlines() if re.search(rf"\s{pid}\s", l) or re.search(r"FA(-SVC)?\s*:|Dynamite|Measurement|Scion", l))[:60000])
    w(f"{nombre}: lo que guarda la pieza", sh(f"cat /data/data/{A}/shared_prefs/com.google.android.gms.measurement.prefs.xml; ls /data/data/{A}/shared_prefs /data/data/{A}/databases"))
if api < 34:
    arranca("primera vez", True)
    arranca("segunda vez", False)
    sh("setprop debug.feraga.medir no")
    arranca("apagada desde el principio", True)
    sh("setprop debug.feraga.medir si")
else:
    w("red antes", sh("dumpsys connectivity | head -40; ip addr; ip route; settings get global airplane_mode_on"))
    sh("cmd connectivity airplane-mode enable"); time.sleep(5)
    sh("cmd connectivity airplane-mode disable; svc wifi enable"); time.sleep(25)
    w("red como en la prueba", sh("dumpsys connectivity | head -40; ip addr; ip route; dumpsys wifi | grep -iE 'Wi-Fi is|mNetworkInfo|curState' | head; cmd wifi status"))
    sh("svc data enable"); time.sleep(15)
    w("red con datos", sh("dumpsys connectivity | head -40; ip addr; ip route; ping -c 2 -W 3 8.8.8.8"))
    sh("svc wifi disable"); time.sleep(3); sh("svc wifi enable"); time.sleep(25)
    w("red al reconectar", sh("dumpsys connectivity | head -40; ip route; cmd wifi status; cmd wifi list-networks; ping -c 2 -W 3 8.8.8.8"))
sal.close()
