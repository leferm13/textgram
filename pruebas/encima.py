"""[temporal] La versión nueva instalada sobre la anterior: las notas siguen, Firebase da su permiso y para entrar ya no pide el registro de llamadas.
La pantalla de entrada se prueba sin conexión y con un número de los que no son de nadie: nunca se pide un código."""
import os, re, subprocess, sys, time
sys.argv = ["recorrido.py", "capturas"]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import recorrido as r
r.parte = "encima"
APP, EMISOR = r.APP, "401127293340"
malas = []


def instalar(apk, *extra):
    s = None
    for _ in range(5):
        s = subprocess.run(["adb", "install", "-r", *extra, apk], capture_output=True, text=True, timeout=400)
        if "Success" in s.stdout:
            return "bien"
        time.sleep(20)
    malas.append(apk)
    return "NO SE INSTALÓ: " + (s.stdout + s.stderr).strip()[-300:]


def comprobar(que, bien, detalle=""):
    r.anotar(("bien: " if bien else "MAL: ") + que + ("" if bien else f". {detalle}"))
    if not bien:
        malas.append(que)


def compartir(titulo, texto):
    r.sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT '{titulo}' --es android.intent.extra.TEXT '{texto}' -n {APP}/mx.textgram.SaveToNotes")
    time.sleep(6)


def notas():
    return r.base_de_notas("SELECT id, title, body FROM notes ORDER BY id").split("\n")


def columnas():
    return [x.split("|")[1] for x in r.base_de_notas("PRAGMA table_info(notes)").split("\n") if "|" in x]


def paquete():
    d = r.sh(f"dumpsys package {APP}")
    return dict(version=re.search(r"versionCode=(\d+)", d)[1], primera=re.search(r"firstInstallTime=(.+)", d)[1].strip(), firma=re.search(r"signatures=PackageSignatures\{\S+ version:\d, signatures:\[(\w+)\]", d)[1] if re.search(r"signatures:\[(\w+)\]", d) else "?", pedidos=sorted(set(re.findall(r"android\.permission\.[A-Z_]+", d.split("requested permissions:")[1].split("install permissions:")[0]))))


def permiso_de_firebase():
    x = r.sh(f"cat /data/data/{APP}/shared_prefs/com.google.android.gms.appid.xml")
    m = re.search(r'name="([^"]*)\|T\|' + EMISOR + r'\|\*">(.*?)</string>', x)
    if not m:
        return None
    t = re.search(r"token&quot;:&quot;(.+?)&quot;", m[2]) or re.search(r"([A-Za-z0-9_\-]+:APA91[A-Za-z0-9_\-]+)", m[2])
    return len(t[1]) if t else 0


r.anotar(f"Android {r.API}")
r.adb("logcat", "-c")
r.anotar("la nueva: " + instalar("nueva.apk", "-g"))
r.con_permisos_de_raiz()

# la pantalla de entrada, sin conexión
r.parte = "entrar"
# con el modo avión no hay tarjeta SIM y la app no pide nada: se apagan las redes y además se corta la salida de la app
r.sh("cmd connectivity airplane-mode disable; svc wifi disable; svc data disable")
uid = re.search(r"userId=(\d+)", r.sh(f"dumpsys package {APP}"))[1]
for tabla in ("iptables", "ip6tables"):
    r.sh(f"{tabla} -I OUTPUT -m owner --uid-owner {uid} -j DROP")
cortada = all(re.search(rf"DROP.*(owner UID match {uid}|{uid})", r.sh(f"{t} -L OUTPUT -n -v")) for t in ("iptables", "ip6tables"))
time.sleep(8)
comprobar("la app no puede mandar nada", cortada, r.sh("iptables -L OUTPUT -n -v")[:400])
r.anotar("tarjeta SIM: " + r.sh("getprop gsm.sim.state").strip())
if not cortada:
    raise SystemExit("no se pudo cortar la salida de la app")
comprobar("sin conexión", "100%" in r.sh("ping -c 2 -W 2 8.8.8.8 2>&1") or "unreachable" in r.sh("ping -c 1 -W 2 8.8.8.8 2>&1"), r.sh("ping -c 1 -W 2 8.8.8.8 2>&1")[-200:])
if not malas or malas[-1] != "sin conexión":
    r.sh(f"am force-stop {APP}; pm clear {APP}")
    for p in ("READ_PHONE_STATE", "READ_PHONE_NUMBERS"):
        r.sh(f"pm revoke {APP} android.permission.{p}")
    r.sh(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")
    r.abrir(12)
    r.captura("bienvenida")
    r.paso("numero", lambda: r.toca(("Empezar a chatear", "Start Messaging"), pausa=5))

    def escribir_numero():
        campos = [n for n in r.nodos() if n["clase"] == "EditText"]
        r.anotar(f"campos: {[c['texto'] for c in campos]}")
        r.toca(*r.centro(campos[0]), pausa=1)
        r.sh("input keyevent 123; input keyevent 67 67 67 67")
        r.sh("input text 1")
        time.sleep(1)
        campos = [n for n in r.nodos() if n["clase"] == "EditText"]
        r.toca(*r.centro(campos[-1]), pausa=1)
        r.sh("input text 2025550143")
        time.sleep(2)
    r.paso("numero-escrito", escribir_numero)
    def textos():
        return " | ".join(x.replace("\n", " ") for n in r.nodos() for x in (n["texto"], n["desc"]) if x)

    r.paso("confirmar-el-numero", lambda: r.toca(("Listo", "Done"), exacto=True, pausa=3))
    r.anotar("confirmar dice: " + textos()[:400])
    r.paso("por-que-lo-pide", lambda: r.toca(("Continuar", "Continue", "Sí", "Yes"), exacto=True, abajo=True, pausa=4))
    t = textos()
    r.anotar("explica: " + t[:500])
    comprobar("explica para qué pide el teléfono y no menciona el registro de llamadas", bool(re.search(r"recibir llamadas|receive calls", t)) and not re.search(r"registro de llamadas|call log", t, re.I), t[:300])
    r.paso("dialogo-del-telefono", lambda: r.toca(("Continuar", "Continue"), exacto=True, abajo=True, pausa=3))
    for i in range(4):
        t = textos()
        n = [x for x in r.nodos() if x["texto"] in ("Permitir", "Allow")]
        if not n:
            break
        r.anotar(f"Android pregunta: {t[:300]}")
        comprobar("no pregunta por los registros de llamadas", not re.search(r"registros? de llamadas|call logs?", t, re.I), t[:200])
        r.toca(*r.centro(n[-1]), pausa=3)
        r.captura(f"despues-de-permitir-{i + 1}")
    time.sleep(6)
    r.captura("sin-red")
    r.anotar("al final dice: " + textos()[:300])
    comprobar("la app sigue abierta", bool(r.sh(f"pidof {APP}").strip()))
    comprobar("sigue sin conexión", "100%" in r.sh("ping -c 2 -W 2 8.8.8.8 2>&1") or "unreachable" in r.sh("ping -c 1 -W 2 8.8.8.8 2>&1"))
    r.sh(f"am force-stop {APP}; pm clear {APP}")  # que no quede nada por mandar cuando vuelva la conexión

cierres = r.adb("logcat", "-d", "-b", "crash")
open("capturas/cierres.txt", "w").write(re.sub(r"[A-Za-z0-9_:\-]{40,}", "(…)", cierres)[-20000:])
comprobar("la app no se cerró sola ni una vez", APP not in cierres)
open("capturas/notas.txt", "w", encoding="utf-8").write("\n".join(r.notas) + "\n")
sys.exit(("\nMAL: " + "; ".join(malas)) if malas else 0)
