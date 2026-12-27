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

for intento in range(5):
    r = adb("install", "-g", "anterior.apk", t=300)
    if "Success" in r: break
    time.sleep(20)
anotar("anterior: " + r.strip().split("\n")[-1])
abrir(); foto("1-anterior"); anotar("versión " + version())
anotar("nueva encima: " + adb("install", "-r", "-g", "nueva.apk", t=300).strip().split("\n")[-1])
anotar("versión " + version())
adb("root"); time.sleep(4); adb("wait-for-device")
adb("logcat", "-c")
largo = None
for intento in range(8):
    abrir()
    largo = permiso()
    anotar(f"intento {intento + 1}: " + (f"Firebase dio el permiso ({largo} letras)" if largo else "todavía sin permiso"))
    if largo: break
    sh(f"am force-stop {APP}"); time.sleep(15)
foto("2-nueva")
estado = sh(f"cat /data/data/{APP}/files/PersistedInstallation*.json")
anotar("registro en Firebase: " + str(re.findall(r'"Status":\s*(\d)', estado)))
# lo que hace Android cuando llega un aviso con la app cerrada: la despierta. El contenido es de mentira, así que no debe mostrar nada ni cerrarse sola
sh("input keyevent 3"); time.sleep(3); sh(f"am kill {APP}"); time.sleep(4)
if sh(f"pidof {APP}").strip(): sh(f"kill -9 $(pidof {APP})"); time.sleep(3)
anotar("cerrada: " + ("sí" if not sh(f"pidof {APP}").strip() else "no"))
r = sh(f"am broadcast -f 0x10000020 -a com.google.android.c2dm.intent.RECEIVE -n {APP}/com.google.firebase.iid.FirebaseInstanceIdReceiver --es from {EMISOR} --es google.message_id prueba1 --es p AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
time.sleep(12)
anotar("aviso de mentira: " + r.strip().split("\n")[-1] + " → " + ("la app despertó" if sh(f"pidof {APP}").strip() else "la app no despertó"))
registro = adb("logcat", "-d", "-v", "brief")
open("capturas/firebase.txt", "w").write("\n".join(tapar(l) for l in registro.split("\n") if re.search(r"irebase|FirebaseMessaging|GCM|c2dm|appid", l) and ("mx.feraga" in l or "irebase" in l))[-9000:])
cierres = adb("logcat", "-d", "-b", "crash"); open("capturas/cierres.txt", "w").write(tapar(cierres))
anotar("cierres: " + ("sí" if APP in cierres else "ninguno"))
raise SystemExit(0 if largo and APP not in cierres else 1)
