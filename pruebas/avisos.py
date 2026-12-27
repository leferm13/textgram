"""[temporal] Instala la versión con avisos sobre la anterior y revisa que Firebase le dé su permiso. Nunca escribe el permiso, solo si existe."""
import os, re, subprocess, time
APP, EMISOR = "mx.feraga.app", "401127293340"
os.makedirs("capturas", exist_ok=True)
notas = []

def adb(*a, t=120):
    try:
        r = subprocess.run(["adb", *a], capture_output=True, timeout=t)
        return (r.stdout + r.stderr).decode(errors="replace")
    except subprocess.TimeoutExpired:
        return "(sin respuesta)"

def sh(c, t=120): return adb("shell", c, t=t)
def anotar(x): print(x, flush=True); notas.append(x); open("capturas/notas.txt", "w").write("\n".join(notas) + "\n")
def foto(n): open(f"capturas/{n}.png", "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def tapar(x): return re.sub(r"[A-Za-z0-9_:\-]{24,}", "(…)", x)
def abrir(): sh(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1"); time.sleep(25)
def version(): return re.search(r"versionCode=(\d+)", sh(f"dumpsys package {APP}"))[1] + ", instalada " + re.search(r"firstInstallTime=(.+)", sh(f"dumpsys package {APP}"))[1].strip()

def permiso():
    x = sh(f"cat /data/data/{APP}/shared_prefs/com.google.android.gms.appid.xml")
    m = re.search(r'name="([^"]*)\|T\|' + EMISOR + r'\|\*">(.*?)</string>', x)
    if not m: return None
    t = re.search(r'token&quot;:&quot;(.+?)&quot;', m[2]) or re.search(r"([A-Za-z0-9_\-]+:APA91[A-Za-z0-9_\-]+)", m[2])
    return len(t[1]) if t else 0

def cierres(nombre):
    x = adb("logcat", "-d", "-b", "crash"); open(f"capturas/cierres-{nombre}.txt", "w").write(tapar(x)[-6000:])
    quien = re.findall(r">>> (\S+) <<<", x) + re.findall(r"Process: (\S+?),", x)
    return ", ".join(f"{q} ×{quien.count(q)}" for q in dict.fromkeys(quien)) or "ninguno"

def cerrada_y_aviso():
    sh("input keyevent 3"); time.sleep(3); sh(f"am kill {APP}"); time.sleep(4)
    if sh(f"pidof {APP}").strip(): sh(f"kill -9 $(pidof {APP})"); time.sleep(3)
    sh(f"am broadcast -f 0x10000020 -a com.google.android.c2dm.intent.RECEIVE -n {APP}/com.google.firebase.iid.FirebaseInstanceIdReceiver --es from {EMISOR} --es google.message_id prueba1 --es p AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
    time.sleep(10)
    return "la app despertó" if sh(f"pidof {APP}").strip() else "la app no despertó"

adb("root"); time.sleep(4); adb("wait-for-device")
for apk in ("anterior", "nueva"):
    adb("uninstall", APP)
    for intento in range(5):
        r = adb("install", "-g", f"{apk}.apk", t=300)
        if "Success" in r: break
        time.sleep(20)
    adb("logcat", "-b", "all", "-c")
    vivos = []
    for vez in range(4):
        abrir(); time.sleep(20); vivos.append(sh(f"pidof {APP}").strip())
        if vez == 0: foto(apk)
        sh("input keyevent 3"); time.sleep(4)
    anotar(f"{apk}: 4 veces abierta, sigue el mismo proceso: {'sí' if len(set(vivos)) == 1 and vivos[0] else vivos}; permiso: {permiso()}; {cerrada_y_aviso()}; cierres: {cierres(apk)}")
