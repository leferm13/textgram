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


def sin_estadisticas():
    """Estos teléfonos usan internet y el proyecto de verdad: no deben contar en las estadísticas, con ninguna de las dos versiones."""
    r.sh(f"am force-stop {APP}")
    d = f"/data/data/{APP}/shared_prefs"
    hoja = f"{d}/textgram.xml"
    x = r.sh(f"cat {hoja} 2>/dev/null")
    x = x.replace("<map />", "<map></map>").replace("</map>", '<boolean name="usageStats" value="false" /></map>') if "<map" in x else "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name=\"usageStats\" value=\"false\" /></map>"
    open("/tmp/hoja.xml", "w").write(x)
    r.adb("push", "/tmp/hoja.xml", "/data/local/tmp/hoja.xml")
    r.sh(f"mkdir -p {d}; cat /data/local/tmp/hoja.xml > {hoja}; chown $(stat -c %u:%g /data/data/{APP}) {d} {hoja}; chmod 771 {d}; chmod 660 {hoja}; restorecon -R {d}")
    comprobar("las estadísticas quedaron apagadas antes de abrirla", 'name="usageStats" value="false"' in r.sh(f"cat {hoja}"), r.sh(f"ls -laZ {hoja}"))


r.anotar(f"Android {r.API}")
r.adb("logcat", "-c")
r.con_permisos_de_raiz()
r.sin_conexion()
r.anotar("la anterior: " + instalar("anterior.apk", "-g"))
sin_estadisticas()
r.con_conexion()
time.sleep(8)
r.abrir(20)
r.captura("anterior")
compartir("Una nota", "hecha en la versión anterior")
compartir("Otra más", "con acentos: ñandú y camión")
antes, p1 = notas(), paquete()
r.anotar("notas en la anterior: " + " / ".join(antes))
r.nota_con_pdf("Recibo viejo", "Recibo de antes.pdf", ["Recibo de energía eléctrica", "Total a pagar: 1,250.00 pesos"])
antes = notas()
comprobar("la anterior guardó dos notas y un documento", len(antes) == 3, str(antes))

r.sh("setprop log.tag.FA VERBOSE; setprop log.tag.FA-SVC VERBOSE")
r.adb("logcat", "-G", "8M")
r.anotar("la nueva encima: " + instalar("nueva.apk", "-g"))
sin_estadisticas()
p2 = paquete()
comprobar("se instaló sin quitar la anterior y con la misma firma", p1["primera"] == p2["primera"] and p1["firma"] == p2["firma"], f"{p1['primera']} {p2['primera']} {p1['firma']} {p2['firma']}")
r.anotar("permisos que ya no pide: " + (", ".join(sorted(set(p1["pedidos"]) - set(p2["pedidos"]))) or "ninguno") + "; que pide de más: " + (", ".join(sorted(set(p2["pedidos"]) - set(p1["pedidos"]))) or "ninguno"))
comprobar(f"el número de versión sube: {p1['version']} → {p2['version']}", int(p2["version"]) > int(p1["version"]), "")
r.abrir(20)
r.captura("nueva")
compartir("Con la nueva", "hecha después de actualizar")
despues = notas()
r.anotar("notas en la nueva: " + " / ".join(despues))
comprobar("las notas de antes siguen iguales y se agregó la otra", despues[:3] == antes and len(despues) == 4, str(despues))
comprobar("la base ya guarda etiquetas, archivo y versión de cada nota", {"labels", "archived", "version", "base"} <= set(columnas()), str(columnas()))
tablas = r.base_de_notas("SELECT name FROM sqlite_master WHERE type = 'table'").split("\n")
comprobar("y tareas, etiquetas, documentos y lo borrado", {"tasks", "labels", "documents", "gone"} <= set(tablas), str(tablas))
comprobar("el documento sigue en su lugar", "Recibo de antes.pdf" in r.sh(f"ls {r.ESCANEOS}"), r.sh(f"ls {r.ESCANEOS}"))
leido = r.espera_a(lambda: (lambda x: x if x.startswith("1:") else None)(r.base_de_notas("SELECT state || ':' || text FROM documents WHERE name = 'Recibo de antes.pdf'")), 120)
comprobar("el lector nuevo volvió a leer el documento de antes", bool(leido) and "Total a pagar: 1,250.00 pesos" in leido and 'name="documentReader" value="2"' in r.sh(f"cat /data/data/{APP}/shared_prefs/textgram.xml"), repr(leido) + r.base_de_notas("SELECT name, state FROM documents"))

largo = None
for intento in range(8):
    largo = permiso_de_firebase()
    if largo:
        break
    r.sh(f"am force-stop {APP}")
    time.sleep(12)
    r.abrir(25)
comprobar(f"Firebase dio el permiso para avisar ({largo} letras)", bool(largo))
r.sh("input keyevent 3")
time.sleep(3)
r.sh(f"kill -9 $(pidof {APP})")
time.sleep(4)
cerrada = not r.sh(f"pidof {APP}").strip()
r.sh(f"am broadcast -f 0x10000020 -a com.google.android.c2dm.intent.RECEIVE -n {APP}/com.google.firebase.iid.FirebaseInstanceIdReceiver --es from {EMISOR} --es google.message_id prueba1 --es p AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
time.sleep(12)
comprobar("un aviso despierta a la app cerrada", cerrada and bool(r.sh(f"pidof {APP}").strip()))

# la anterior ya no se puede poner encima, y el intento no toca nada
s = subprocess.run(["adb", "install", "-r", "anterior.apk"], capture_output=True, text=True, timeout=400)
comprobar("Android no deja regresar a la anterior", "VERSION_DOWNGRADE" in s.stdout + s.stderr, (s.stdout + s.stderr)[-300:])
r.anotar("la misma otra vez: " + instalar("nueva.apk", "-g"))
r.abrir(15)
comprobar("las notas siguen", notas() == despues, str(notas()))

dicho = r.dice_firebase()
comprobar("con las estadísticas apagadas no se mandó nada, con internet y el proyecto de verdad", not re.search(r"app_id: " + re.escape(APP), dicho) and "note_created" not in dicho and "app_open" not in dicho, "\n".join(l for l in dicho.splitlines() if APP in l or "Logging event" in l)[-1500:])

# la pantalla de entrada, sin conexión
r.parte = "entrar"
r.sh("svc wifi disable; svc data disable; cmd connectivity airplane-mode enable")
time.sleep(5)
comprobar("sin conexión", "100%" in r.sh("ping -c 2 -W 2 8.8.8.8 2>&1") or "unreachable" in r.sh("ping -c 1 -W 2 8.8.8.8 2>&1"), r.sh("ping -c 1 -W 2 8.8.8.8 2>&1")[-200:])
if not malas or malas[-1] != "sin conexión":
    r.adb("logcat", "-b", "main", "-c")  # el de los cierres no se toca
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
    dicho = r.dice_firebase()  # sin conexión y con los datos recién borrados: vuelven a estar encendidas, pero no salen de aquí
    apuntado = sorted(set(re.findall(r"Logging event[^:]*: \S*?name=(\w+)", dicho)))
    if r.servicios_viejos():
        comprobar("con unos Servicios de Google viejos no se apunta nada", not apuntado, str(apuntado))
    else:
        comprobar(f"con el proyecto de verdad, al abrirla de nueva se apunta: {apuntado}", {"app_open", "onboarding_completed"} <= set(apuntado) and "screen_view" not in apuntado, re.sub(r"\d{9,}", "N", dicho)[-1500:])
        guardado = r.sh(f"cat /data/data/{APP}/shared_prefs/com.google.android.gms.measurement.prefs.xml")
        comprobar("y con el proyecto de FERAGA", f'name="gmp_app_id">1:{EMISOR}:android:' in guardado and 'name="app_instance_id"' in guardado, re.sub(r"[0-9a-f]{16,}", "N", guardado)[-900:])
    r.paso("numero-escrito", escribir_numero)
    r.paso("confirmar", lambda: r.sh("input keyevent 66"), lambda: time.sleep(3))
    r.paso("por-que-lo-pide", lambda: r.toca(("Continuar", "Continue"), abajo=True, pausa=4))
    textos = " | ".join(x for n in r.nodos() for x in (n["texto"], n["desc"]) if x)
    r.anotar("dice: " + textos[:500])
    comprobar("no menciona el registro de llamadas", not re.search(r"registro de llamadas|call log", textos, re.I), textos[:300])
    for i in range(4):
        n = [x for x in r.nodos() if x["texto"] in ("Continuar", "Continue", "Permitir", "Allow") or "permission_allow" in (x["texto"] or "")]
        if not n:
            break
        r.anotar(f"diálogo {i + 1}: " + " | ".join(x["texto"] for x in r.nodos() if x["texto"])[:300])
        r.toca(*r.centro(n[-1]), pausa=3)
        r.captura(f"dialogo-{i + 1}")
    time.sleep(6)
    r.captura("sin-red")
    comprobar("la app sigue abierta", bool(r.sh(f"pidof {APP}").strip()))
    r.sh(f"am force-stop {APP}; pm clear {APP}")  # que no quede nada por mandar cuando vuelva la conexión

cierres = r.adb("logcat", "-d", "-b", "crash")
open("capturas/cierres.txt", "w").write(re.sub(r"[A-Za-z0-9_:\-]{40,}", "(…)", cierres)[-20000:])
comprobar("la app no se cerró sola ni una vez", APP not in cierres)
open("capturas/notas.txt", "w", encoding="utf-8").write("\n".join(r.notas) + "\n")
sys.exit(("\nMAL: " + "; ".join(malas)) if malas else 0)
