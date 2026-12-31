#!/usr/bin/env python3
"""Recorre la app en un teléfono virtual y guarda una captura de cada paso.

    python3 pruebas/recorrido.py <carpeta de salida> [parte...]

Necesita la versión de prueba ya instalada (pruebas/README.md) y un teléfono virtual abierto. Si algo no aparece donde se
espera lo anota y sigue con lo demás; al final falla si la app se cerró sola o si faltó algún paso.
"""
import io
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile

APP = os.environ.get("APP", "mx.feraga.app")
AQUI = os.path.dirname(os.path.abspath(__file__))
SALIDA = sys.argv[1]
os.makedirs(SALIDA, exist_ok=True)
notas, numero, parte, cuadro = [], 0, "", 0


class SeApago(Exception):
    """El teléfono virtual dejó de responder."""


def adb(*args, binario=False, limite=60):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, timeout=limite)
    except subprocess.TimeoutExpired:
        if args[0] != "get-state" and not encendido():
            raise SeApago(" ".join(args)[:80])
        return b"" if binario else ""
    if r.returncode and args[0] != "get-state" and re.search(rb"no devices|offline|not found|closed", r.stderr) and not encendido():
        raise SeApago(" ".join(args)[:80])
    return r.stdout if binario else r.stdout.decode(errors="replace")


def encendido():
    for _ in range(3):
        if adb("get-state", limite=15).strip() == "device":
            return True
        time.sleep(4)
    return False


def sh(orden, **k):
    return adb("shell", orden, **k)


def anotar(texto):
    print(texto, flush=True)
    notas.append(texto)


def revivir():
    """Anota por qué se apagó, en lo posible, y lo vuelve a encender."""
    for orden in ("adb devices", "pgrep -af 'emulator.*-avd' | cut -c 1-160", "sudo dmesg | tail -n 8", "free -m | head -n 2", "tail -n 4 emulador.txt"):
        r = subprocess.run(orden, shell=True, capture_output=True, text=True)
        anotar(f"  $ {orden}\n    " + (r.stdout + r.stderr).strip().replace("\n", "\n    ")[:1500])
    subprocess.run(["bash", os.path.join(AQUI, "telefono.sh")], check=True, timeout=700)
    preparar_telefono()


plazo = time.time() + 180
while not re.search(r"\d+x\d+", sh("wm size")):  # los Android viejos se reinician al cambiarles el idioma
    if time.time() > plazo:
        raise SystemExit("el teléfono no contesta")
    time.sleep(4)
ANCHO, ALTO = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
DPI = int(re.findall(r"(\d+)", sh("wm density"))[-1])
API = int(sh("getprop ro.build.version.sdk").strip())


def dp(v):
    return round(v * DPI / 160)


def captura(nombre):
    global numero
    numero += 1
    datos = adb("exec-out", "screencap", "-p", binario=True)
    if datos.startswith(b"\x89PNG"):  # el Android 17 de pruebas automáticas no deja sacar capturas
        with open(f"{SALIDA}/{parte}-{numero:02d}-{nombre}.png", "wb") as f:
            f.write(datos)


def nodos():
    """Lo que hay en la pantalla, según los servicios de accesibilidad."""
    for _ in range(4):
        sh("rm -f /sdcard/v.xml; uiautomator dump /sdcard/v.xml", limite=40)
        xml = adb("exec-out", "cat", "/sdcard/v.xml")
        try:
            raiz = ET.fromstring(xml[xml.index("<?xml"):])
        except (ValueError, ET.ParseError):
            time.sleep(1)
            continue
        lista = []
        for n in raiz.iter("node"):
            x0, y0, x1, y1 = map(int, re.findall(r"-?\d+", n.get("bounds")))
            if x1 > x0 and y1 > y0:  # lo que quedó fuera de la pantalla viene con la caja al revés
                lista.append(dict(texto=n.get("text") or "", desc=n.get("content-desc") or "", clase=(n.get("class") or "").split(".")[-1], app=n.get("package"), caja=(x0, y0, x1, y1), foco=n.get("focused") == "true"))
        ajeno = next((x for x in lista if x["app"] == "android" and re.search("no responde|isn't responding", x["texto"]) and "FERAGA" not in x["texto"]), None)
        if ajeno:  # en un teléfono lento, a veces se traba la pantalla de inicio de Android y su aviso tapa la app
            anotar(f"{parte}: se quitó el aviso «{ajeno['texto']}»")
            boton = next((x for x in lista if x["texto"] in ("Esperar", "Wait")), None)
            if boton:
                sh("input tap %d %d" % ((boton["caja"][0] + boton["caja"][2]) // 2, (boton["caja"][1] + boton["caja"][3]) // 2))
                time.sleep(2)
                continue
        return lista
    return []


# sin conexión, casi todos los textos de Telegram salen en inglés: las traducciones las baja de su servidor
ADJUNTAR, ARCHIVO, MAS, CHATS = ("Adjuntar", "Attach media"), ("Archivo", "File"), ("Más opciones", "More options"), ("Chats",)
NOTAS, IMPORTAR_KEEP, ELEGIR, IMPORTAR = ("Notas", "Notes"), ("Importar de Google Keep", "Import from Google Keep"), ("Elegir el archivo", "Choose the file", "Choose file"), ("Importar", "Import")
AUTOMATICO, AZUL, MORADO = ("Automático", "Automatic"), ("Azul", "Blue"), ("Morado", "Purple")
CREAR_RESPALDO, RESTAURAR_RESPALDO, RESTAURAR = ("Crear respaldo", "Create backup"), ("Restaurar respaldo", "Restore backup"), ("Restaurar", "Restore")
A_NOTAS, AL_CHAT = ("Guardar en Notas", "Save to Notes"), ("Abrir el mensaje en el chat", "Open the message in the chat")
AJUSTES, AYUDA, SIN_COMPRAS = ("Ajustes", "Settings"), ("Ayuda de FERAGA", "FERAGA Help"), ("No disponible en FERAGA", "Not available in FERAGA")
ACERCA, POLITICA = ("Acerca de FERAGA", "About FERAGA"), ("Política de privacidad", "Privacy Policy")
CERRAR, ACEPTAR, CANCELAR = ("Cerrar", "Close"), ("OK", "Aceptar"), ("Cancelar", "Cancel")
PERFIL, OTRA_CUENTA, CERRAR_SESION = ("Perfil", "Profile"), ("Añadir cuenta", "Add Account"), ("Cerrar sesión", "Log Out", "Log out")
FIJAR, NO_LEIDOS, TODOS_OTRA_VEZ = ("Fijar", "Pin"), ("Show Unread", "Mostrar no leídos"), ("Show All Chats", "Mostrar todos los chats")
NAVEGADOR, DIRECCION, WHATSAPP, PAGINAS, PREMIUM = ("Navegador", "Browser"), ("Busca o escribe una dirección", "Search or type an address"), "WhatsApp Web", ("Páginas abiertas", "Open pages"), "FERAGA Premium"
LIMITE_DE_CUENTAS, LIMITE_DE_FIJADOS = ("Llegaste al límite de cuentas", "You reached the account limit"), ("Llegaste al límite de chats fijados", "You reached the pinned chat limit")
ENVIAR_ESTADISTICAS, PEDIR_QUE_SE_BORRE = ("Enviar estadísticas de uso", "Send usage statistics"), ("Pedir que se borren", "Ask to erase them")
BUSCAR = ("Buscar notas", "Search notes", "Buscar tareas", "Search tasks", "Buscar en los documentos", "Search in documents") # la lupa de cada lista
GRACIAS = "Gracias, me sirvió mucho 😊"
TAREAS, DOCUMENTOS, CREAR_TAREA, TAREA_NUEVA, HECHA = ("Tareas", "Tasks"), ("Documentos", "Documents"), ("Crear tarea", "Create task"), ("Tarea nueva", "New task"), ("Hecha", "Done")
ETIQUETAS, ETIQUETA_NUEVA, CREAR, ARCHIVAR, ARCHIVADAS, TODAS, LISTO = ("Etiquetas", "Labels"), ("Etiqueta nueva", "New label"), ("Crear", "Create"), ("Archivar", "Archive"), ("Archivadas", "Archived"), ("Todas", "All"), ("Listo", "OK", "Done")
COPIA, CONECTAR, AL_DIA, RECUPERAR_DE_DRIVE = ("Copia y sincronización", "Backup and sync"), ("Conectar mi Google Drive", "Connect my Google Drive"), ("Al día", "Up to date"), ("Recuperar de Google Drive", "Recover from Google Drive")
ATRAS_ = ("Go back", "Atrás", "Volver", "Regresar")
EN_EL_TELEFONO, EN_GUARDADOS, ABRIR = ("Guardar en el teléfono o en Drive", "Save to your phone or Drive"), ("Enviar a Mensajes guardados", "Send to Saved Messages"), ("Abrir", "Open")


def busca(que, clase=None, exacto=False, abajo=False, espera=10):
    """El primer elemento con ese texto (o con cualquiera, si son varios); con abajo=True, el último."""
    fin = time.time() + espera
    opciones = [que] if que is None or isinstance(que, str) else que
    while True:
        r = []
        for n in nodos():
            t = (n["texto"], n["desc"])
            if clase and n["clase"] != clase:
                continue
            if que is None or any(q in t if exacto else any(q.lower() in x.lower() for x in t) for q in opciones):
                r.append(n)
        if r:
            return r[-1] if abajo else r[0]
        if time.time() > fin:
            raise LookupError(f"no encontré «{que or clase}»; había: " + ", ".join(sorted({x.replace("\n", " ") for n in nodos() for x in (n["texto"], n["desc"]) if x})[:40])[:500])
        time.sleep(0.6)


def centro(n):
    x0, y0, x1, y1 = n["caja"]
    return (x0 + x1) // 2, (y0 + y1) // 2


def toca(x, y=None, largo=False, pausa=1.3, **k):
    if not isinstance(x, (int, float)):
        x, y = centro(busca(x, **k))
    sh(f"input swipe {round(x)} {round(y)} {round(x)} {round(y)} 1500" if largo else f"input tap {round(x)} {round(y)}")
    time.sleep(pausa)


def hasta_el_fondo():
    """Baja por la lista de chats hasta el renglón que hay después del último. En algunos teléfonos avanza de cinco en cinco."""
    for _ in range(80):
        arrastra(ANCHO / 2, ALTO * 0.6, ANCHO / 2, ALTO * 0.12, 250, 0.7)
        vistos = [n["texto"] for n in nodos()]
        if any("start a new chat" in x or "nuevo chat" in x for x in vistos):
            return
        if vistos and not any(x in CHATS for x in vistos):  # en un teléfono lento, a veces cuenta como un toque y abre un chat
            atras(2)
    raise LookupError("no se llegó al final de la lista")


def fila(i):
    """Dónde está el chat número i de la lista (desde 0): las filas no dicen su texto a los servicios de accesibilidad."""
    return ANCHO // 2, centro(busca(MAS, exacto=True))[1] + dp(63 + 70.5 * i)


def arrastra(x0, y0, x1, y1, ms=250, pausa=1.2):
    sh(f"input swipe {round(x0)} {round(y0)} {round(x1)} {round(y1)} {ms}")
    time.sleep(pausa)


def pagina(x0, x1, y):
    """Pasa de página con el dedo. Con «input swipe», en un teléfono lento el último movimiento queda a la mitad y la página se regresa."""
    if API < 31:
        return arrastra(x0, y, x1, y, 400, 1.5)
    xs = [round(x0 + (x1 - x0) * i / 5) for i in range(6)]
    sh("; ".join(f"input motionevent {que} {x} {round(y)}" for que, x in [("DOWN", xs[0]), *(("MOVE", x) for x in xs[1:]), ("UP", xs[-1])]))
    time.sleep(1.5)


def atras(pausa=1.3):
    sh("input keyevent 4")
    time.sleep(pausa)


def paso(nombre, *acciones):
    """Hace las acciones y captura el resultado, salga como salga."""
    try:
        for a in acciones:
            a()
        bien = True
    except SeApago:
        raise
    except Exception as e:
        anotar(f"FALTÓ {parte} {nombre}: {type(e).__name__}: {e}")
        bien = False
    captura(nombre)
    if not any(sh(f"pidof {APP}").strip() or time.sleep(2) for _ in range(3)):  # en Android 8, a veces no contesta a la primera
        anotar(f"SE CERRÓ LA APP en {parte} {nombre}")
        abrir()
    return bien


def abrir(pausa=5):
    sh(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1")
    time.sleep(pausa)


def en_espanol():
    if API >= 33:
        sh(f"cmd locale set-app-locales {APP} --locales es-MX")


def reiniciar(historias=False, clase="", conservar=True):
    if conservar and APP not in al_frente():
        abrir(2.5)  # si estaba en otra app, al empezar de nuevo regresaría a donde se quedó
    sh(f"am force-stop {APP}")
    if not conservar:
        sh(f"pm clear {APP}")
        for p in ("POST_NOTIFICATIONS", "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "CAMERA", "RECORD_AUDIO", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "ACCESS_FINE_LOCATION"):
            sh(f"pm grant {APP} android.permission.{p}")
        en_espanol()
    sh(f"setprop debug.feraga.historias {'si' if historias else 'no'}")
    sh(f"setprop debug.feraga.clase {clase or 'normal'}")
    abrir(9)
    if not conservar and sh("getprop debug.feraga.vacia").strip() != "si":  # que acabe de escribir los datos inventados
        for _ in range(15):
            if any(n["texto"].startswith("Trabajo") or n["desc"].startswith("Trabajo") for n in nodos()):  # una de las carpetas
                break
            time.sleep(3)


def video(nombre, *acciones, segundos=4):
    if API > 30:  # en los Android nuevos grabar la pantalla apaga el teléfono virtual
        for a in acciones:
            a()
        return
    p = subprocess.Popen(["adb", "shell", f"screenrecord --bit-rate 16000000 --time-limit {segundos} /sdcard/v.mp4"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(1.2)
    try:
        for a in acciones:
            a()
    except SeApago:
        raise
    except Exception as e:
        anotar(f"FALTÓ {parte} {nombre}: {e}")
    p.wait(timeout=60)
    time.sleep(0.5)
    adb("pull", "/sdcard/v.mp4", f"{SALIDA}/{parte}-{nombre}.mp4")


def carpetas():
    """Las pestañas de carpetas que se ven, de izquierda a derecha."""
    nombres = ("Todo", "All Chats", "Familia", "Trabajo", "Grupos", "Canales", "No leídos")
    return sorted((n for n in nodos() if any(n["texto"].startswith(x) or n["desc"].startswith(x) for x in nombres) and n["caja"][3] - n["caja"][1] < dp(60) and n["caja"][1] > ALTO * 0.6), key=lambda n: n["caja"][0])


def cajon(nombre):
    """El ícono en la lista de apps del teléfono."""
    for _ in range(4):
        sh("input keyevent 3")
        time.sleep(2)
        arrastra(ANCHO / 2, ALTO * 0.8, ANCHO / 2, ALTO * 0.2, 250, 3)
        if any(n["texto"] in ("Calendario", "Calendar") for n in nodos()):
            break
    captura(nombre)
    try:
        n = busca("FERAGA", exacto=True, espera=8)
        anotar(f"{nombre}: ícono en {n['caja']}")
    except LookupError as e:
        anotar(f"FALTÓ {nombre}: {e}")


def girar(cuanto):
    sh(f"settings put system accelerometer_rotation 0; settings put system user_rotation {cuanto}")
    sh(f"cmd window {'user-rotation' if API >= 33 else 'set-user-rotation'} lock {cuanto}")
    time.sleep(4)
    anotar(f"giro {cuanto}: " + " ".join(sorted(set(re.findall(r"mCurrentRotation=\S+|mRotation=\S+|SurfaceOrientation: \d", sh("dumpsys window displays; dumpsys input"))))))


def al_frente():
    return " ".join(re.findall(r"(?:mResumedActivity|topResumedActivity|ResumedActivity)[:=] *ActivityRecord\{\S+ \S+ (\S+)", sh("dumpsys activity activities")))


# ---------- Las partes del recorrido. Cada una abre la app de nuevo, así puede repetirse sola ----------

def lista(volver=True):
    paso("lista")
    n = nodos()
    with open(f"{SALIDA}/{parte}-lista.json", "w", encoding="utf-8") as f:
        json.dump(n, f, ensure_ascii=False, indent=0)
    campo = [x for x in n if x["clase"] == "EditText"]
    if campo:
        y = campo[0]["caja"]
        anotar(f"{parte}: búsqueda en {y}, {(ALTO - y[3]) * 160 // DPI} dp sobre el borde inferior")
    else:
        anotar(f"FALTÓ {parte}: la búsqueda no está en la pantalla")
    anotar(f"{parte}: carpetas " + ", ".join(f"{(c['texto'] or c['desc'])!r} {c['caja']}" for c in carpetas()))
    paso("lista-deslizada", lambda: arrastra(ANCHO / 2, ALTO * 0.6, ANCHO / 2, ALTO * 0.25, 300))
    paso("lista-final", lambda: [arrastra(ANCHO / 2, ALTO * 0.6, ANCHO / 2, ALTO * 0.12, 120, 0.7) for _ in range(5)])
    if volver:
        paso("lista-arriba", lambda: [arrastra(ANCHO / 2, ALTO * 0.3, ANCHO / 2, ALTO * 0.68, 120, 0.7) for _ in range(6)])


def buscar():
    video("abrir-busqueda", lambda: toca(None, clase="EditText", pausa=2))
    paso("busqueda-abierta")
    paso("busqueda-escrita", lambda: sh("input text Ana"), lambda: time.sleep(2))
    atras(1.5)  # el primero esconde el teclado
    video("cerrar-busqueda", lambda: atras(1))
    paso("busqueda-cerrada")
    if busca(None, clase="EditText")["caja"][1] < ALTO / 2:
        anotar(f"FALTÓ {parte}: la búsqueda no se cerró con «atrás»")


def parte_claro(clase="alta" if API >= 33 else ""):
    reiniciar(conservar=False)  # la primera vez escribe los datos inventados
    reiniciar(clase=clase)
    lista()


def parte_carpetas():
    reiniciar()
    paso("menu-de-carpeta", lambda: toca(*centro(carpetas()[1]), largo=True))
    atras()
    paso("otra-carpeta", lambda: toca(*centro(carpetas()[2]), pausa=2))
    paso("con-el-dedo", lambda: arrastra(ANCHO * 0.85, ALTO * 0.4, ANCHO * 0.15, ALTO * 0.4, 200, 2))
    paso("carpeta-inicial", lambda: toca(*centro(carpetas()[0]), pausa=2))
    paso("solo-no-leidos", lambda: toca(*centro(carpetas()[2]), pausa=2), lambda: toca(*centro(carpetas()[2]), largo=True), lambda: toca(NO_LEIDOS, pausa=2.5))


def parte_busqueda():
    reiniciar()
    buscar()


def parte_marcar():
    reiniciar()
    paso("chat-marcado", lambda: toca(*fila(2), largo=True, pausa=2))
    paso("sin-marcar", atras)
    estado("fijar", -8003)
    paso("grupo-con-temas", lambda: toca(*fila(0), pausa=3))
    paso("de-vuelta-de-los-temas", lambda: atras(2.5))
    estado("quitar", -8003)  # las partes que siguen esperan los chats en su orden
    paso("escoger-un-chat", lambda: sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT Hola -n {APP}/org.telegram.ui.LaunchActivity"), lambda: time.sleep(4))


def parte_adjuntar():
    reiniciar()
    paso("chat", lambda: toca(*fila(0), pausa=3))
    paso("adjuntar", lambda: toca(ADJUNTAR, pausa=2.5))
    paso("archivo", lambda: toca(ARCHIVO, exacto=True, abajo=True, pausa=2.5))
    anotar("Drive y Keep en el teléfono: " + (sh("pm list packages | grep -E 'apps.docs|android.keep'").replace("\n", " ").strip() or "no están"))
    if paso("drive", lambda: toca("Google Drive", pausa=5)):
        anotar("Al tocar Google Drive se abrió: " + (al_frente() or "?"))
    sh("am force-stop com.google.android.apps.docs")
    sh("pm disable-user --user 0 com.google.android.apps.docs")
    reiniciar()
    paso("sin-drive", lambda: toca(*fila(0), pausa=3), lambda: toca(ADJUNTAR, pausa=2.5), lambda: toca(ARCHIVO, exacto=True, abajo=True, pausa=2.5), lambda: toca("Google Drive", pausa=4))
    sh("pm enable com.google.android.apps.docs")


def zip_keep():
    """Un archivo como el que entrega Google Takeout."""
    from base64 import b64decode
    punto = b64decode("iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGP8z8DAwMDAxMDAwMDAAAANHQEDasKb6QAAAABJRU5ErkJggg==")
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w") as z:
        for i, (t, extra) in enumerate((("Lista del súper", {"listContent": [{"text": "Tortillas", "isChecked": False}, {"text": "Aguacate", "isChecked": True}], "labels": [{"name": "Casa"}], "isPinned": True}),
                                        ("Ideas para el libro", {"textContent": "Un zorro que colecciona nubes.\nPrimera página: la tormenta."}),
                                        ("Recibo de la luz", {"textContent": "Vence el 15", "attachments": [{"filePath": "foto.png", "mimetype": "image/png"}]}))):
            z.writestr(f"Takeout/Keep/{t}.json", json.dumps({"isTrashed": False, "isPinned": False, "isArchived": False, "title": t, "textContent": "", "userEditedTimestampUsec": 1766000000000000 + i * 10 ** 9, "createdTimestampUsec": 1765000000000000 + i * 10 ** 9, **extra}))
        z.writestr("Takeout/Keep/foto.png", punto)
    with open("/tmp/keep-de-prueba.zip", "wb") as f:
        f.write(b.getvalue())
    adb("push", "/tmp/keep-de-prueba.zip", "/sdcard/Download/keep-de-prueba.zip")
    sh("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/keep-de-prueba.zip")
    sh("content call --method scan_volume --uri content://media --arg external_primary")


def en_el_selector():
    return any("documentsui" in (n["app"] or "") for n in nodos())


def elegir_archivo(nombre="keep-de-prueba"):
    """En el selector de archivos de Android."""
    time.sleep(3)
    captura("selector-del-sistema")

    def renglon():
        return next((centro(n) for n in nodos() if n["texto"].startswith(nombre)), None)
    for raiz in (None, ("Mostrar raíces", "Show roots"), ("Descargas", "Downloads")):
        if raiz:
            toca(raiz, espera=3, pausa=2, abajo=True)
        lugar = renglon()
        if lugar is None:
            continue
        x, y = lugar
        toca(x, y, pausa=3)
        if not en_el_selector():
            return
        for _ in range(12):  # hasta Android 11 el selector no hace caso a los toques simulados, pero sí al teclado
            sh("input keyevent 20")
            if any(n["foco"] and n["caja"][0] <= x <= n["caja"][2] and n["caja"][1] <= y <= n["caja"][3] and n["caja"][3] - n["caja"][1] < dp(260) for n in nodos()):
                sh("input keyevent 66")
                time.sleep(3)
                break
        if not en_el_selector():
            return
    raise LookupError("no se pudo elegir el archivo")


def importar_de_keep():
    zip_keep()
    reiniciar()
    paso("notas", lambda: toca(NOTAS, exacto=True, abajo=True, pausa=2))
    paso("menu", lambda: toca(MAS, exacto=True))
    paso("keep-pasos", lambda: toca(IMPORTAR_KEEP))
    paso("keep-archivo", lambda: toca(ELEGIR, pausa=1), elegir_archivo)
    paso("keep-listas", lambda: toca(IMPORTAR, exacto=True, abajo=True, pausa=3))


def parte_notas():
    importar_de_keep()
    paso("nota-abierta", lambda: toca("Recibo de la luz", pausa=2))
    paso("nota-menu", lambda: toca(MAS, exacto=True))
    paso("sin-keep", lambda: toca(("Enviar a Google Keep", "Send to Google Keep"), pausa=2))
    atras()
    atras()
    paso("nota-compartida", lambda: sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT 'Desde otra app' --es android.intent.extra.TEXT 'Texto que llega' -n {APP}/mx.textgram.SaveToNotes"), lambda: time.sleep(3), lambda: busca("Desde otra app"))


CLAVE = "Luna-llena-27"


def escribir(texto, campo=0):
    """Cambia lo que haya en uno de los campos de la pantalla. Si el teléfono va lento se pierden letras: entonces lo repite, más despacio."""
    for letras in (5, 5, 2, 1, 1):
        toca(*centro([n for n in nodos() if n["clase"] == "EditText"][campo]), pausa=0.8)
        sh("input keyevent 123" + " 67" * 24)
        for i in range(0, len(texto), letras):
            sh("input text '" + texto[i:i + letras].replace(" ", "%s") + "'")
        time.sleep(1)
        if len([n for n in nodos() if n["clase"] == "EditText"][campo]["texto"]) == len(texto):
            return


def guardar_archivo():
    """En el selector de Android, donde lo proponga. Devuelve dónde quedó."""
    time.sleep(3)
    captura("selector-para-guardar")
    toca(("GUARDAR", "Guardar", "SAVE", "Save"), exacto=True, abajo=True, pausa=3)
    if en_el_selector():
        raise LookupError("no se pudo guardar el archivo")


def en_descargas(origen, nombre):
    """Deja en Descargas una copia, con otro nombre, para encontrarla en el selector."""
    adb("push", origen, f"/sdcard/Download/{nombre}")
    sh("content call --method scan_volume --uri content://media --arg external_primary")


def revisar_respaldo(ruta):
    """Abre con herramientas/abrir_respaldo.py el archivo que hizo la app: son dos programas distintos y deben coincidir."""
    import importlib.util
    origen = importlib.util.spec_from_file_location("abrir_respaldo", os.path.join(AQUI, "..", "herramientas", "abrir_respaldo.py"))
    modulo = importlib.util.module_from_spec(origen)
    origen.loader.exec_module(modulo)
    with open(ruta, "rb") as f:
        datos = f.read()
    for legible in (b"PK\x03\x04", b"notas.jsonl", "Lista del súper".encode(), b"%PDF"):
        if legible in datos:
            anotar(f"FALTÓ {parte}: en el respaldo se puede leer {legible}")
    try:
        modulo.abrir(datos, "otra contraseña")
        anotar(f"FALTÓ {parte}: el respaldo se abre con otra contraseña")
    except modulo.NoSeAbre:
        pass
    with zipfile.ZipFile(io.BytesIO(modulo.abrir(datos, CLAVE))) as z:
        renglones = [json.loads(x) for x in z.read("notas.jsonl").decode().splitlines()]
        anotar(f"{parte}: el respaldo pesa {len(datos)} bytes, no se puede leer sin la contraseña y con ella trae {', '.join(z.namelist())}: " + ", ".join(repr(x["title"]) for x in renglones[1:]))


def con_permisos_de_raiz():
    adb("root")
    time.sleep(3)
    adb("wait-for-device")


def recibidos(**archivos):
    """Los archivos que «llegaron» al chat de Luis. El contrato y la foto van siempre."""
    carpeta = f"/data/data/{APP}/files/recibidos"
    sh(f"mkdir -p {carpeta}")
    for nombre, origen in {"Contrato firmado.pdf": pdf_de_prueba(), "fachada.jpg": os.path.join(AQUI, "foto.jpg"), **archivos}.items():
        adb("push", origen, f"{carpeta}/{nombre}")
    sh(f"chown -R $(stat -c %u:%g /data/data/{APP}/files) {carpeta}; restorecon -R {carpeta}")


def restaurar(clave=CLAVE):
    """Desde el cuadro de la contraseña hasta que las notas quedan en la lista."""
    paso("clave-equivocada", lambda: escribir("no-es-esta"), lambda: toca(ABRIR, exacto=True, abajo=True, pausa=4))
    paso("confirmar", lambda: escribir(clave), lambda: toca(ABRIR, exacto=True, abajo=True, pausa=5), lambda: busca(RESTAURAR, exacto=True))


def toca_archivo(nombre, desde_abajo):
    """Un archivo del chat. Si los mensajes no dicen su texto a los servicios de accesibilidad, por el lugar que ocupa."""
    try:
        toca(nombre, espera=3, pausa=3)
    except LookupError:
        toca(ANCHO * 0.7, busca(None, clase="EditText")["caja"][1] - dp(10 + 72 * desde_abajo), pausa=3)


def respaldo_anterior(ruta):
    """Uno sin contraseña, como los que hacían las primeras versiones."""
    with zipfile.ZipFile(ruta, "w") as z:
        z.writestr("Notas.txt", "Nota de antes")
        z.writestr("notas.jsonl", json.dumps({"format": "notes-backup", "version": 1, "created": 1766700000000, "notes": 1}) + "\n" + json.dumps({"id": 1766600000000, "title": "Nota de la app anterior", "body": "Llegó en un .zip sin contraseña", "pinned": False, "created": 1766600000000, "updated": 1766600000000, "scans": []}) + "\n")


def parte_respaldo():
    sh("rm -f /sdcard/Download/*.feraga /sdcard/Documents/*.feraga")
    reiniciar(conservar=False)
    importar_de_keep()
    paso("respaldo-menu", lambda: toca(MAS, exacto=True), lambda: toca(CREAR_RESPALDO, exacto=True, pausa=2.5))
    paso("respaldo-clave", lambda: toca(EN_EL_TELEFONO, exacto=True, pausa=2.5))
    paso("respaldo-corta", lambda: escribir("corta"), lambda: toca(CREAR_RESPALDO, exacto=True, abajo=True))
    paso("respaldo-distinta", lambda: escribir(CLAVE), lambda: escribir("Luna-llena-28", 1), lambda: toca(CREAR_RESPALDO, exacto=True, abajo=True))
    paso("respaldo-a-la-vista", lambda: toca(("Mostrar contraseña", "Show password")), lambda: escribir(CLAVE, 1))
    paso("respaldo-guardado", lambda: toca(CREAR_RESPALDO, exacto=True, abajo=True, pausa=1), guardar_archivo)
    hecho = sh("find /sdcard/Download /sdcard/Documents -name '*.feraga'").strip().split("\n")[0]
    anotar(f"{parte}: quedó en {hecho or '?'}")
    propio, viejo = f"{SALIDA}/respaldo.feraga", f"{SALIDA}/anterior.zip"
    adb("pull", hecho, propio)
    paso("respaldo-revisado", lambda: revisar_respaldo(propio))
    respaldo_anterior(viejo)
    en_descargas(propio, "mi respaldo.feraga")

    reiniciar(conservar=False)  # como un teléfono nuevo
    paso("sin-notas", lambda: toca(NOTAS, exacto=True, abajo=True, pausa=2))
    paso("pide-la-clave", lambda: toca(MAS, exacto=True), lambda: toca(RESTAURAR_RESPALDO, exacto=True, pausa=1), lambda: elegir_archivo("mi respaldo"), lambda: time.sleep(2))
    restaurar()
    paso("restauradas", lambda: toca(RESTAURAR, exacto=True, abajo=True, pausa=3), lambda: busca("Lista del súper"), lambda: busca("Recibo de la luz"))
    paso("nota-con-su-pdf", lambda: toca("Recibo de la luz", pausa=2))

    # los mismos archivos, recibidos en un chat
    con_permisos_de_raiz()
    recibidos(**{"Notas.feraga": propio, "Notas viejas.zip": viejo})
    reiniciar()
    paso("en-un-chat", lambda: toca(*fila(2), pausa=3))
    paso("chat-pide-la-clave", lambda: toca_archivo("Notas.feraga", 1), lambda: busca(ABRIR, exacto=True))
    restaurar()
    paso("ya-estaban", lambda: toca(RESTAURAR, exacto=True, abajo=True, pausa=1.5))
    paso("chat-anterior", lambda: toca_archivo("Notas viejas.zip", 2), lambda: busca(RESTAURAR, exacto=True))
    paso("anterior-restaurada", lambda: toca(RESTAURAR, exacto=True, abajo=True, pausa=1.5))
    atras(2)
    paso("con-la-anterior", lambda: toca(NOTAS, exacto=True, abajo=True, pausa=2), lambda: busca("Nota de la app anterior"))
    sobras = sh(f"ls /data/data/{APP}/cache/respaldos_abiertos; ls /sdcard/Android/data/{APP}/cache | grep -i respaldo").strip()
    anotar(f"FALTÓ {parte}: quedaron copias abiertas: {sobras}" if sobras else f"{parte}: no quedó ninguna copia abierta del respaldo")

    paso("a-guardados", lambda: toca(MAS, exacto=True), lambda: toca(CREAR_RESPALDO, exacto=True, pausa=2.5), lambda: toca(EN_GUARDADOS, exacto=True, pausa=2.5), lambda: escribir(CLAVE), lambda: escribir(CLAVE, 1), lambda: toca(CREAR_RESPALDO, exacto=True, abajo=True, pausa=3))
    paso("en-guardados", lambda: toca(CHATS, exacto=True, abajo=True, pausa=2), lambda: toca(*fila(2), pausa=3), lambda: busca(".feraga"))


def base_de_notas(orden):
    """Lo que la app guardó de verdad, directo de su base de datos."""
    return sh(f'sqlite3 /data/data/{APP}/databases/textgram_notas.db "{orden}"').strip()


def notas_de_antes():
    """La base de datos como la dejaba la versión que no guardaba de qué mensaje salió cada nota."""
    import sqlite3
    ruta = "/tmp/textgram_notas.db"
    if os.path.exists(ruta):
        os.remove(ruta)
    c = sqlite3.connect(ruta)
    c.execute("CREATE TABLE notes(id INTEGER PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, scans TEXT NOT NULL DEFAULT '', pinned INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, updated INTEGER NOT NULL)")
    c.execute("INSERT INTO notes VALUES(1766600000000, 'Nota de la versión anterior', 'Tiene que seguir aquí', '', 1, 1766600000000, 1766600000000)")
    c.execute("PRAGMA user_version = 1")
    c.commit()
    c.close()
    sh(f"am force-stop {APP}; mkdir -p /data/data/{APP}/databases; rm -f /data/data/{APP}/databases/textgram_notas.db*")
    adb("push", ruta, f"/data/data/{APP}/databases/textgram_notas.db")
    sh(f"chown -R $(stat -c %u:%g /data/data/{APP}/files) /data/data/{APP}/databases; restorecon -R /data/data/{APP}/databases")


def pdf_de_prueba():
    objetos = [b"<</Type/Catalog/Pages 2 0 R>>", b"<</Type/Pages/Count 1/Kids[3 0 R]>>", b"<</Type/Page/Parent 2 0 R/MediaBox[0 0 300 200]/Contents 4 0 R/Resources<</Font<</F <</Type/Font/Subtype/Type1/BaseFont/Helvetica>>>>>>>>", b"<</Length 47>>\nstream\nBT /F 18 Tf 40 100 Td (Contrato firmado) Tj ET\nendstream"]
    datos, lugares = b"%PDF-1.4\n", []
    for n, o in enumerate(objetos, 1):
        lugares.append(len(datos))
        datos += b"%d 0 obj\n%s\nendobj\n" % (n, o)
    fin = len(datos)
    datos += b"xref\n0 5\n0000000000 65535 f \n" + b"".join(b"%010d 00000 n \n" % x for x in lugares) + b"trailer\n<</Size 5/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF\n" % fin
    with open("/tmp/contrato.pdf", "wb") as f:
        f.write(datos)
    return "/tmp/contrato.pdf"


def mensaje(texto, mio=False, **k):
    """Toca un mensaje del chat del lado de quien lo escribió, donde no hay enlaces."""
    toca(ANCHO * (0.8 if mio else 0.2), centro(busca(texto, abajo=True))[1], **k)


def campo(i):
    """Lo escrito en el título (0) o en el texto (1) de la nota abierta."""
    campos = [n for n in nodos() if n["clase"] == "EditText"]
    return campos[i]["texto"] if i < len(campos) else "(no hay una nota abierta)"


def abrir_chat(i):
    global cuadro
    toca(*fila(i), pausa=3)
    cuadro = busca(None, clase="EditText")["caja"][1]


def a_notas(nombre):
    """Toca «Guardar en Notas» y abre la nota desde el aviso que sale.

    El aviso se va en cinco segundos, y a veces la lista de lo que hay en la pantalla tarda más en llegar: «Abrir» se toca por
    su lugar, arriba del cuadro para escribir."""
    toca(A_NOTAS, pausa=1.5)
    captura(f"{nombre}-guardado")
    toca(ANCHO * 0.875, cuadro - dp(36), pausa=2.5)
    busca(AL_CHAT)


def comprobar(que, bien, detalle=""):
    anotar(f"{parte}: {que}" if bien else f"FALTÓ {parte}: {que}. {detalle}")


def parte_mensajes():
    """De un mensaje a una nota, y de la nota al mensaje."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    notas_de_antes()
    recibidos()
    reiniciar()
    paso("nota-de-antes", lambda: toca(NOTAS, exacto=True, abajo=True, pausa=2), lambda: busca("Nota de la versión anterior"))
    toca(CHATS, exacto=True, abajo=True, pausa=2)

    # uno solo, desde su menú
    paso("chat", lambda: abrir_chat(4))
    paso("menu-del-mensaje", lambda: mensaje("Gracias, me sirvió", pausa=2), lambda: busca(A_NOTAS))
    paso("nota-del-mensaje", lambda: a_notas("mensaje"))
    comprobar("la nota lleva el texto del mensaje", campo(1) == "Gracias, me sirvió mucho 😊", repr(campo(1)))
    paso("de-vuelta-al-mensaje", lambda: toca(AL_CHAT, pausa=3), lambda: busca("Gracias, me sirvió mucho"), lambda: busca(None, clase="EditText"))
    atras(2)
    paso("otra-vez-la-nota", lambda: busca(AL_CHAT))

    # varios de un grupo, marcándolos
    reiniciar()
    paso("grupo", lambda: abrir_chat(5))
    paso("marcados", lambda: mensaje("¿Quién visita", largo=True, pausa=1.5), lambda: mensaje("Yo voy el martes", mio=True), lambda: mensaje("Va. Le mando"), lambda: mensaje("La dirección está"), lambda: busca(A_NOTAS))
    paso("nota-del-grupo", lambda: a_notas("grupo"))
    comprobar("el título es el grupo", campo(0) == "Ventas Bajío", repr(campo(0)))
    texto = campo(1)
    comprobar("dice quién escribió cada cosa, en orden, y la dirección del enlace", re.sub(r"\s+", " ", texto) == "Diego Luna: ¿Quién visita al cliente de León? Persona De Prueba: Yo voy el martes Luis Herrera: Va. Le mando la cotización hoy Valeria Peña: La dirección está aquí (https://maps.example/leon)", repr(texto))
    paso("de-vuelta-al-grupo", lambda: toca(AL_CHAT, pausa=1.5), lambda: busca("Yo voy el martes"), lambda: busca(None, clase="EditText"))

    # un PDF y una foto que ya se descargaron
    reiniciar()
    paso("archivos", lambda: abrir_chat(2))
    paso("archivos-marcados", lambda: mensaje("Contrato firmado.pdf", largo=True, pausa=1.5), lambda: mensaje(("Foto\n", "Photo\n")), lambda: busca(A_NOTAS))
    paso("nota-con-archivos", lambda: a_notas("archivos"), lambda: busca("Contrato firmado.pdf"), lambda: busca(("Fotos 20", "Photos 20")))
    comprobar("el texto es el que acompañaba al contrato", campo(1) == "Aquí va el contrato", repr(campo(1)))

    reiniciar()
    paso("lista-de-notas", lambda: toca(NOTAS, exacto=True, abajo=True, pausa=2))
    guardadas = base_de_notas("SELECT title, replace(scans, char(9), ' '), replace(origin, char(9), '|') FROM notes ORDER BY id")
    anotar(f"{parte}: en la base de datos quedó:\n    " + guardadas.replace("\n", "\n    "))
    comprobar("la nota anterior sigue, y las tres nuevas dicen de qué mensaje salieron", [x for x in ("9000|9003|0|", "9000|-8002|0|40|", "9000|9002|0|56|") if x not in guardadas] == [] and "Nota de la versión anterior" in guardadas, guardadas)
    pdf = sh(f"ls -la '/sdcard/Android/data/{APP}/files/escaneos/'")
    anotar(f"{parte}: archivos de las notas:\n    " + pdf.strip().replace("\n", "\n    "))
    try:
        busca(("2 documentos", "2 documents"), espera=2)  # del contrato no se sabe cuántas páginas tiene
    except LookupError as e:
        anotar(f"FALTÓ {parte}: la lista no dice cuántos documentos tiene la nota: {e}")
    toca(CHATS, exacto=True, abajo=True, pausa=2)

    # uno protegido: la captura sale negra, porque Telegram tampoco deja capturar esos chats
    paso("mensaje-protegido", lambda: abrir_chat(6), lambda: mensaje("Sale, lo reviso", mio=True, pausa=2), lambda: busca(("Eliminar", "Delete")))
    try:
        busca(A_NOTAS, espera=1)
        anotar(f"FALTÓ {parte}: un mensaje protegido se puede guardar")
    except LookupError:
        anotar(f"{parte}: un mensaje protegido no se puede guardar")

    sh("cmd uimode night yes")
    reiniciar()
    paso("lista-oscura", lambda: toca(NOTAS, exacto=True, abajo=True, pausa=2))
    paso("nota-oscura", lambda: toca("Ventas Bajío", abajo=True, pausa=2), lambda: busca(AL_CHAT))
    sh("cmd uimode night no")


def enlace(direccion, pausa=3.5):
    """Lo abre como si se hubiera tocado en otra app."""
    sh(f"am start -a android.intent.action.VIEW -d '{direccion}' {APP}")
    time.sleep(pausa)


def textos_de_la_pagina(vueltas=14):
    """Todo lo que dice una pantalla larga, de arriba abajo."""
    vistos, sin_cambio = [], 0
    for _ in range(vueltas):
        nuevos = [t for n in nodos() for t in (n["texto"], n["desc"]) if t and t not in vistos]
        vistos += nuevos
        sin_cambio = 0 if nuevos else sin_cambio + 1
        if sin_cambio == 2:
            break
        arrastra(ANCHO / 2, ALTO * 0.65, ANCHO / 2, ALTO * 0.35, 350, 0.8)
    return vistos


def hasta_arriba(que):
    """Sube hasta que ese texto quede a la vista. Devuelve dónde tocarlo."""
    for _ in range(12):
        n = [x for x in nodos() if x["texto"] in que and x["caja"][1] > ALTO * 0.12]
        if n:
            return centro(n[0])
        arrastra(ANCHO / 2, ALTO * 0.4, ANCHO / 2, ALTO * 0.65, 350, 0.8)
    raise LookupError(f"no apareció {que}")


def hasta(que, limite=0.85, inicio=False):
    """Baja hasta que ese texto quede a la vista. Devuelve dónde tocarlo: a la mitad o, con inicio=True, en sus primeras letras."""
    for _ in range(12):
        n = [x for x in nodos() if x["texto"] in que and x["caja"][3] < ALTO * limite]
        if n:
            return (n[0]["caja"][0] + dp(30), n[0]["caja"][1] + dp(10)) if inicio else centro(n[0])
        arrastra(ANCHO / 2, ALTO * 0.65, ANCHO / 2, ALTO * 0.4, 350, 0.8)
    raise LookupError(f"no apareció {que}")


DE_PAGO = re.compile(r"premium|estrellas|\bstars\b|regal|\bgifts?\b|cartera|wallet|\bTON\b|\bgrams?\b|business|empresa", re.I)


def parte_compras():
    """FERAGA no vende nada: no debe quedar a la vista, y si se llega por un enlace debe decirlo."""
    reiniciar(conservar=False)
    reiniciar()
    paso("ajustes", lambda: toca(AJUSTES, exacto=True, abajo=True, pausa=2.5))
    vistos = textos_de_la_pagina()
    captura("ajustes-final")
    anotar(f"{parte}: los Ajustes dicen: " + " · ".join(x.replace("\n", " / ") for x in vistos)[:1500])
    de_pago = [x for x in vistos if DE_PAGO.search(x) and not x.startswith(PREMIUM)]  # esa pantalla solo informa (ver parte_premium)
    comprobar("en los Ajustes no hay nada para comprar", vistos and not de_pago, repr(de_pago))

    for nombre, direccion in (("premium", "tg://premium_offer"), ("estrellas", "tg://stars"), ("mas-estrellas", "tg://stars_topup?balance=500&purpose=subs"), ("regalar-estrellas", "tg://settings/stars/gift"), ("cartera", "tg://ton"),
                              ("negocios", "tg://settings/business"), ("regalo-a-alguien", "tg://send_gift?to=9001"), ("regalo", "tg://settings/send-gift")):
        reiniciar()
        paso(nombre, lambda: enlace(direccion), lambda: busca(SIN_COMPRAS, exacto=True))
        paso(f"{nombre}-despues", lambda: toca(ACEPTAR, exacto=True, abajo=True), lambda: busca(CHATS, exacto=True))

    reiniciar()
    paso("cobra-por-mensaje", lambda: enlace("tg://openmessage?chat_id=8005"), lambda: toca(*centro(busca(None, clase="EditText")), pausa=1.5), lambda: sh("input text hola"), lambda: time.sleep(1))
    paso("no-se-paga", lambda: toca(*en_el_boton_de_mandar(), pausa=2), lambda: busca(SIN_COMPRAS, exacto=True))
    paso("sigue-escrito", lambda: toca(ACEPTAR, exacto=True, abajo=True), lambda: comprobar("el mensaje sigue en el cuadro, sin mandarse", "hola" in busca(None, clase="EditText")["texto"], busca(None, clase="EditText")["texto"]))

    reiniciar()
    paso("perfil", lambda: toca(*fila(0), pausa=3), lambda: toca("Ana Torres", pausa=3))
    vistos = textos_de_la_pagina(3)
    de_pago = [x for x in vistos if DE_PAGO.search(x)]
    comprobar("en el perfil de un contacto no se ofrece regalar", "Ana Torres" in " ".join(vistos) and not de_pago, repr(de_pago or vistos))


def en_el_boton_de_mandar():
    """A la derecha del cuadro para escribir."""
    n = busca(None, clase="EditText")
    return ANCHO - dp(30), centro(n)[1]


def parte_ayuda():
    """La ayuda propia, a la que se llega desde Ajustes, y la forma de borrar la cuenta."""
    reiniciar(conservar=False)
    reiniciar()
    toca(AJUSTES, exacto=True, abajo=True, pausa=2.5)
    paso("en-los-ajustes", lambda: hasta(AYUDA))
    paso("ayuda", lambda: toca(*hasta(AYUDA), pausa=2.5), lambda: busca(("Tus notas", "Your notes")))
    version = [n["texto"] for n in nodos() if re.fullmatch(r"(Versión|Version) \d+\.\d+\.\d+ \(\d+\)", n["texto"])]
    comprobar(f"dice qué versión es: {version}", len(version) == 1)
    temas = (("respaldo", ("Guardar un respaldo", "Save a backup"), CREAR_RESPALDO), ("recuperar", ("Recuperar mis notas", "Get my notes back"), RESTAURAR_RESPALDO), ("telefono", ("Cambiar de teléfono", "Switch phones"), CREAR_RESPALDO), ("olvido", ("Olvidé la contraseña", "I forgot the password"), CREAR_RESPALDO), ("donde", ("Dónde se guardan", "Where they are stored"), CREAR_RESPALDO))
    for nombre, tema, boton in temas:
        paso(nombre, lambda: toca(*hasta(tema), pausa=1.5), lambda: busca(boton, exacto=True))
        toca(CERRAR, exacto=True, abajo=True)
    paso("respaldo-sin-notas", lambda: toca(*hasta(temas[0][1]), pausa=1.5), lambda: toca(CREAR_RESPALDO, exacto=True, abajo=True, pausa=0.5))  # el aviso dura poco: se ve en la captura
    paso("elegir-respaldo", lambda: toca(*hasta(temas[1][1]), pausa=1.5), lambda: toca(RESTAURAR_RESPALDO, exacto=True, abajo=True, pausa=4))
    comprobar("«Restaurar respaldo» abre el selector de archivos", API >= 37 or en_el_selector(), al_frente())
    reiniciar()
    enlace("tg://settings/ask-question")
    paso("desde-un-enlace", lambda: busca(("Tus notas", "Your notes")))
    paso("final", lambda: arrastra(ANCHO / 2, ALTO * 0.7, ANCHO / 2, ALTO * 0.3, 300), lambda: hasta(ACERCA, 0.95), lambda: hasta(POLITICA, 0.99))
    paso("correo", lambda: toca(*hasta(("Escribirnos", "Write to us")), pausa=2.5))
    anotar(f"{parte}: al tocar «Escribirnos»: " + (al_frente() or "?"))

    reiniciar()
    enlace("tg://settings/ask-question")
    paso("eliminar-cuenta", lambda: toca(*hasta(("Eliminar mi cuenta de Telegram", "Delete my Telegram account")), pausa=1.5), lambda: busca(("Ir a la página", "Go to the website"), exacto=True))
    paso("se-puede-cancelar", lambda: toca(CANCELAR, exacto=True, abajo=True), lambda: busca(("Tus notas", "Your notes", "Tu cuenta", "Your account")))
    reiniciar()
    enlace("tg://settings/privacy")
    ahora = ("Eliminar mi cuenta ahora", "Delete my account now")
    paso("en-privacidad", lambda: hasta(ahora))
    paso("eliminar-desde-privacidad", lambda: toca(*hasta(ahora), pausa=1.5), lambda: busca(("Ir a la página", "Go to the website"), exacto=True))
    adb("logcat", "-c")
    paso("pagina-de-telegram", lambda: toca(("Ir a la página", "Go to the website"), exacto=True, pausa=4))
    abierto = sorted(set(re.findall(r"dat=(https://\S+)", adb("logcat", "-d", "-s", "ActivityTaskManager:I", "ActivityManager:I"))))
    comprobar(f"se abre fuera de la app: {al_frente()} {abierto}", APP not in al_frente() or API >= 37, str(abierto))

    sh("cmd uimode night yes")
    reiniciar()
    enlace("tg://settings/ask-question")
    paso("oscura", lambda: busca(("Tus notas", "Your notes")))
    sh("cmd uimode night no")


def nota_nueva(titulo):
    """Como si se compartiera desde otra app."""
    sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT '{titulo}' --es android.intent.extra.TEXT 'texto secreto' -n {APP}/mx.textgram.SaveToNotes")
    time.sleep(5)


def con_conexion():
    sh("cmd connectivity airplane-mode disable; svc wifi enable; svc data enable")  # en algunos solo se conecta uno de los dos


def sin_conexion():
    sh("svc wifi disable; svc data disable; cmd connectivity airplane-mode enable")


def servicios_viejos():
    """Los Servicios de Google Play de antes de septiembre de 2020 no saben guardar estadísticas sin publicidad, y con ellos no se apunta nada."""
    m = re.search(r"versionName=(\d+)\.(\d+)", sh("dumpsys package com.google.android.gms"))
    return bool(m) and (int(m[1]), int(m[2])) < (20, 36)


def dice_firebase():
    """Lo que la pieza de Firebase deja en el registro del teléfono."""
    return adb("logcat", "-d", "-v", "tag", "-s", "FA:V", "FA-SVC:V")


def apuntados():
    """Los eventos que apuntó Firebase, con todo lo que llevan."""
    return sorted(set(re.sub(r"\d{6,}", "N", x) for x in re.findall(r"Logging event[^:]*: (.*)", dice_firebase())))


def numero_de_instalacion():
    """El que Firebase guarda en el teléfono."""
    m = re.search(r'name="app_instance_id">([^<]+)<', sh(f"cat /data/data/{APP}/shared_prefs/com.google.android.gms.measurement.prefs.xml"))
    return m[1] if m else None


def parte_medir():
    """Las estadísticas de uso: qué apunta Firebase y qué no, y que al apagarlas se apagan de verdad. Sin conexión no se manda nada."""
    con_permisos_de_raiz()
    sh("setprop log.tag.FA VERBOSE; setprop log.tag.FA-SVC VERBOSE")
    reiniciar(conservar=False)
    reiniciar()
    nota_nueva("Sin Firebase")
    enlace("tg://settings/ask-question")
    vistos = textos_de_la_pagina()
    comprobar("sin un proyecto de Firebase no hay interruptor ni se apunta nada", vistos and not [x for x in vistos if x in ENVIAR_ESTADISTICAS] and not apuntados(), f"{vistos} {apuntados()}")
    anotar(f"{parte}: apagada, " + al_abrir())

    sh("setprop debug.feraga.medir si")
    reiniciar(conservar=False)
    adb("logcat", "-c")
    reiniciar()
    nota_nueva("Con Firebase")
    eventos = apuntados()
    for e in eventos:
        anotar(f"{parte}: apuntó {e}")
    nombres = {(re.search(r"name=(\w+)", e) or re.match(r"(\w+)", e))[1] for e in eventos}
    if servicios_viejos():
        comprobar("con unos Servicios de Google viejos no se apunta nada", not nombres, str(nombres))
    else:
        comprobar("apunta que se abrió la app y que se creó una nota", {"app_open", "note_created"} <= nombres, str(nombres))
    comprobar("no apunta en qué pantalla está ni nada de lo escrito", "screen_view" not in nombres and "secreto" not in dice_firebase() and "Con Firebase" not in dice_firebase(), str(nombres))
    anotar(f"{parte}: encendida, " + al_abrir())
    enlace("tg://settings/ask-question")
    paso("encendidas", lambda: hasta(PEDIR_QUE_SE_BORRE, 0.7))
    primero = numero_de_instalacion()
    comprobar(f"hay un número de instalación: {primero}", primero)
    paso("pedir-que-se-borre", lambda: toca(*hasta(PEDIR_QUE_SE_BORRE), pausa=4))
    anotar(f"{parte}: al pedirlo queda al frente {al_frente() or '?'}")

    reiniciar()
    enlace("tg://settings/ask-question")
    paso("apagadas", lambda: toca(*hasta(ENVIAR_ESTADISTICAS), pausa=3), lambda: comprobar("al apagarlas ya no ofrece pedir que se borre", not [n for n in nodos() if n["texto"] in PEDIR_QUE_SE_BORRE]))
    comprobar("al apagarlas se borra el número de la instalación", numero_de_instalacion() != primero, str(numero_de_instalacion()))
    adb("logcat", "-c")
    nota_nueva("Apagadas")
    reiniciar()
    nota_nueva("Apagadas y la app abierta otra vez")
    comprobar("apagadas no se apunta nada, ni al volver a abrir", not apuntados() and "NOTE_CREATED" in medido(), str(apuntados()))
    enlace("tg://settings/ask-question")
    paso("encendidas-otra-vez", lambda: toca(*hasta(ENVIAR_ESTADISTICAS), pausa=3), lambda: hasta(PEDIR_QUE_SE_BORRE, 0.7))
    nota_nueva("Encendidas otra vez")
    segundo = numero_de_instalacion()
    comprobar("al encenderlas otra vez se apunta con un número nuevo", ("note_created" in " ".join(apuntados()) or servicios_viejos()) and segundo and segundo != primero, f"{segundo} {apuntados()}")
    sh("cmd uimode night yes")
    reiniciar()
    enlace("tg://settings/ask-question")
    paso("oscura", lambda: hasta(PEDIR_QUE_SE_BORRE, 0.7))
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    enlace("tg://settings/ask-question")
    paso("angosta", lambda: hasta(PEDIR_QUE_SE_BORRE, 0.7))
    sh("wm density reset")


def parte_documentos():
    """«Acerca de», la licencia y la política de privacidad: se leen dentro de la app y sin internet."""
    def bajar():
        arrastra(ANCHO / 2, ALTO * 0.8, ANCHO / 2, ALTO * 0.2, 150, 1)

    def al_final(que):
        for _ in range(25):
            bajar()
            if any(que in n["texto"] for n in nodos()):
                return
        raise LookupError(f"no llegó a «{que}»")
    reiniciar(conservar=False)
    reiniciar()
    enlace("tg://settings/ask-question")
    paso("acerca", lambda: toca(*hasta(ACERCA, 0.95), pausa=2.5), lambda: busca(("Telegram no la hace ni la respalda", "Telegram doesn't make it")))
    vistos = " ".join(textos_de_la_pagina()).replace("\u2060", "")  # la marca que mantiene entero el correo (Document.java)
    captura("acerca-final")
    correo = re.search(r"[\w.]+@[\w.]+", vistos)
    anotar(f"{parte}: «Acerca de» dice: {vistos}"[:1800])
    faltan = min(([x for x in lo_que_debe_decir if x not in vistos] for lo_que_debe_decir in (
        ("(GPL)", "sin garantía", "código fuente completo", "tres años", "Nikolai Kudashov", "ML Kit"), ("(GPL)", "no warranty", "complete source code", "three years", "Nikolai Kudashov", "ML Kit"))), key=len)
    comprobar("dice la licencia, cómo pedir el código, a qué correo y los créditos", correo and not faltan, repr(faltan))
    comprobar("no lleva a GitHub ni quedó algo sin llenar", "github" not in vistos.lower() and "{" not in vistos, vistos)

    paso("licencia", lambda: arrastra(ANCHO / 2, ALTO * 0.3, ANCHO / 2, ALTO * 0.6, 350), lambda: toca(*hasta(("Leer la licencia", "Read the license"), inicio=True), pausa=2.5), lambda: busca("Everyone is permitted to copy"))
    paso("licencia-final", lambda: al_final("Lesser General Public License instead of this License"))
    paso("regresa", atras, lambda: busca(ACERCA), atras, lambda: busca(AYUDA))

    reiniciar()
    toca(AJUSTES, exacto=True, abajo=True, pausa=2.5)
    paso("politica", lambda: toca(*hasta(POLITICA), pausa=2.5), lambda: busca("Texto de prueba"))
    for i in range(4):
        bajar()
        captura(f"politica-{i + 1}")
    paso("fila-de-dos-columnas", lambda: busca("Mandar notas de voz y hacer llamadas", exacto=True))

    reiniciar()
    paso("politica-desde-un-enlace", lambda: enlace("tg://settings/privacy-policy"), lambda: busca("Texto de prueba"))
    paso("enlace-de-la-cuenta", lambda: toca(*hasta(("Eliminar mi cuenta",), inicio=True), pausa=1.5), lambda: busca(("Ir a la página", "Go to the website"), exacto=True))
    toca(CANCELAR, exacto=True, abajo=True)
    paso("enlace-del-correo", lambda: toca(*hasta(("Escribir un correo",), inicio=True), pausa=2.5))
    anotar(f"{parte}: al tocar el correo: " + (al_frente() or "?"))

    sh("setprop debug.feraga.sinpolitica si")
    reiniciar()
    paso("politica-en-revision", lambda: enlace("tg://settings/privacy-policy"), lambda: busca(("está en revisión", "is under review")))
    sh("setprop debug.feraga.sinpolitica no")

    sh("cmd uimode night yes")
    reiniciar()
    paso("politica-oscura", lambda: enlace("tg://settings/privacy-policy"), lambda: busca("Texto de prueba"))
    bajar()
    captura("politica-oscura-tabla")
    paso("acerca-oscura", atras, lambda: enlace("tg://settings/ask-question"), lambda: toca(*hasta(ACERCA, 0.95), pausa=2.5), lambda: busca("GNU"))
    if API < 37:  # el de pruebas automáticas no gira
        paso("acerca-acostada", lambda: girar(1), lambda: busca(("Telegram no la hace ni la respalda", "Telegram doesn't make it")))
        girar(0)
    sh("cmd uimode night no")
    if API >= 33:
        sh(f"cmd locale set-app-locales {APP} --locales en-US")
        reiniciar()
        paso("en-ingles", lambda: enlace("tg://settings/ask-question"), lambda: toca(*hasta(ACERCA, 0.95), pausa=2.5), lambda: busca("It isn't an official app"))
        en_espanol()


vuelta = 0


def estado(que="nada", *chats):
    """Le pide algo a la versión de prueba (Fijados.java) y devuelve cómo quedaron los chats fijados y las cuentas."""
    global vuelta
    vuelta += 1
    sh(f"am broadcast -n {APP}/mx.textgram.pruebas.Fijados --ei vuelta {vuelta} --es que {que}" + (f" --es chats {','.join(map(str, chats))}" if chats else ""))
    for _ in range(12):
        time.sleep(0.8)
        dicho = lo_anotado(f"vuelta {vuelta}")
        if dicho:
            return dicho
    raise LookupError(f"la versión de prueba no contestó a «{que}»")


def lo_anotado(cual):
    """Lo último que la versión de prueba dejó en el registro con ese nombre."""
    dicho = re.findall(rf" {cual} (.*)", adb("logcat", "-d", "-s", "FERAGA:I"))
    if not dicho:
        return None
    r = json.loads(dicho[-1])
    r["fijados"], r["guardados"] = [x[0] for x in r["lista"]], [x[0] for x in r["base"]]
    return r


def medido():
    """Los eventos que la app habría contado hasta ahora, en orden. En la versión de verdad no se guardan ni se mandan."""
    return re.findall(r"FERAGA-medir\S*: (\w+)", adb("logcat", "-d", "-s", "FERAGA-medir:I"))


def parte_premium():
    """La pantalla que explica qué es gratis y qué lleva Premium. No vende nada."""
    def abrir_premium():
        toca(AJUSTES, exacto=True, abajo=True, pausa=2.5)
        toca(*hasta((PREMIUM,)), pausa=2.5)
        busca(("Todo abierto mientras se prueba", "Everything open while it is being tested"), exacto=True)
    reiniciar(conservar=False)
    reiniciar()
    paso("en-ajustes", lambda: toca(AJUSTES, exacto=True, abajo=True, pausa=2.5), lambda: busca(("Todo abierto mientras se prueba", "Everything open while it is being tested")))
    paso("pantalla", lambda: toca(*hasta((PREMIUM,)), pausa=2.5), lambda: busca(("Lo que lleva Premium", "What Premium includes")))
    dice = textos_de_la_pagina()
    captura("pantalla-abajo")
    anotar(f"{parte}: la pantalla dice: " + " · ".join(dice))
    comprobar("al final está el modo de prueba, apagado", [x for x in dice if x in COMO_SI], repr(dice))
    dice = dice[:next((i for i, x in enumerate(dice) if x in ("Modo de prueba", "Test mode")), len(dice))]
    comprobar("no hay precios ni con qué comprar", not [x for x in dice if re.search(r"\$|MXN|compr|suscr|subscri|\bbuy\b|purchase", x, re.I)], repr(dice))
    comprobar("dice qué será siempre gratis", [x for x in dice if "nunca se va a cobrar" in x or "will never be charged" in x], repr(dice))
    # cada renglón de Premium abre su función
    def desde_premium(renglon, *senal, pausa=3):
        reiniciar()
        abrir_premium()
        toca(*hasta(renglon), pausa=pausa)
        busca(senal, exacto=True, espera=15)
    paso("abre-el-navegador", lambda: desde_premium(NAVEGADOR, *DIRECCION))
    paso("abre-las-tareas", lambda: desde_premium(TAREAS, *TAREA_NUEVA))
    paso("abre-las-etiquetas", lambda: desde_premium(("Etiquetas y archivo", "Labels and archive"), *ETIQUETA_NUEVA))
    paso("abre-los-documentos", lambda: desde_premium(("Buscar dentro de los documentos", "Search inside documents"), "Aún no hay documentos", "No documents yet"))
    paso("y-regresa-a-los-chats", lambda: toca(CHATS, exacto=True, abajo=True, pausa=2), lambda: fila(0))
    paso("notas-en-un-chat", lambda: desde_premium(("Notas en cualquier chat", "Notes in any chat"), "Abre un chat, toca ⋮ y elige «Notas».", "Open a chat, tap ⋮ and choose “Notes”.", pausa=0.7), lambda: fila(0))
    paso("abre-la-copia", lambda: desde_premium(("Copia automática y sincronización", "Automatic backup and sync"), *CONECTAR))
    con_permisos_de_raiz()
    hoja("Texto desde Premium")
    paso("abre-el-ocr", lambda: desde_premium(ESCANEAR_TEXTO, "Texto desde Premium"))
    reiniciar()
    abrir_premium()
    paso("se-cierra", lambda: atras(2), lambda: busca((PREMIUM,), exacto=True))
    comprobar("se anotan las aperturas, las visitas a Premium y la nota que se creó al escanear, y nada más", sorted(set(medido())) == ["APP_OPEN", "NOTE_CREATED", "PREMIUM_OFFER_VIEWED"], str(medido()))
    sh("cmd uimode night yes")
    reiniciar()
    paso("oscura", abrir_premium)
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    paso("angosta", abrir_premium)
    sh("wm density reset")
    if API >= 33:
        sh(f"cmd locale set-app-locales {APP} --locales en-US")
        reiniciar()
        paso("en-ingles", abrir_premium, lambda: busca("What Premium includes"))
        en_espanol()


sitio = None


def encender_sitio():
    """El sitio inventado de sitio.py, en http://localhost:8123 también para el teléfono."""
    global sitio
    if sitio is None or sitio.poll() is not None:
        sitio = subprocess.Popen([sys.executable, os.path.join(AQUI, "sitio.py")], stdout=open(f"{SALIDA}/sitio.txt", "a", encoding="utf-8"), stderr=subprocess.DEVNULL)
    adb("reverse", "tcp:8123", "tcp:8123")
    sh("settings put secure show_ime_with_hard_keyboard 1; settings put secure immersive_mode_confirmations confirmed")
    return version_de_webview()


def version_de_webview():
    m = re.search(r"Current WebView package[^:]*: \(([^)]*)\)", sh("dumpsys webviewupdate"))
    anotar(f"{parte}: WebView {m[1] if m else '?'}")
    return int(re.search(r", (\d+)\.", m[1])[1]) if m else 0


def visitas(ruta="/"):
    """Lo que la app le contó al sitio cada vez que pidió esa dirección."""
    with open(f"{SALIDA}/sitio.txt", encoding="utf-8") as f:
        return [x for x in map(json.loads, f) if x["ruta"] == ruta]


def al_navegador(pausa=2.5):
    toca(NAVEGADOR, exacto=True, abajo=True, pausa=pausa)


def ir_a(direccion, pausa=5):
    toca(DIRECCION, exacto=True, pausa=1.5)
    escribir(direccion)
    sh("input keyevent 66")
    time.sleep(pausa)


def al_inicio():
    """Atrás, hasta salir de la página."""
    for _ in range(6):
        if any(x in DIRECCION for n in nodos() for x in (n["texto"], n["desc"])):
            return
        atras(2)
    raise LookupError("no se llegó al inicio del navegador")


def datos():
    """Lo que la página sabe del teléfono y lo que guardó en él."""
    toca("Ver datos", exacto=True, pausa=1.2)
    return busca("ancho ")["texto"]


def dicho(que, espera=8):
    """Espera a que la página conteste eso."""
    fin = time.time() + espera
    while True:
        textos = [n["texto"] or n["desc"] for n in nodos()]
        if any(que in x for x in textos):
            return True
        if time.time() > fin:
            raise LookupError(f"la página no dijo «{que}»; decía: " + " | ".join(x for x in textos if x)[:400])


def menu_de_la_pagina(opcion, pausa=2):
    toca(MAS, exacto=True, pausa=1.2)
    toca(opcion, exacto=True, pausa=pausa)


def edad(d):
    return int(re.search(r"hace (\d+) s", d)[1])


def parte_navegador():
    """La pestaña del navegador: abre páginas, las conserva mientras la persona anda en otro lado y guarda lo que descargan."""
    webview = encender_sitio()
    con_permisos_de_raiz()
    adb("reverse", "tcp:8123", "tcp:8123")
    sh("rm -rf /sdcard/Download/*")
    sh("setprop debug.feraga.cuentas 2")
    reiniciar(conservar=False)
    reiniciar()
    paso("barra", lambda: busca(NAVEGADOR, exacto=True))
    orden = [n["texto"] or n["desc"] for n in sorted((n for n in nodos() if n["caja"][1] > ALTO * 0.85 and (n["texto"] or n["desc"])), key=lambda n: n["caja"][0])]
    anotar(f"{parte}: la barra dice {orden}")
    paso("inicio", al_navegador, lambda: busca(DIRECCION, exacto=True), lambda: busca(WHATSAPP, exacto=True))
    paso("sitio", lambda: ir_a("http://localhost:8123/"), lambda: busca("Sitio de prueba"))
    d = datos()
    v = (visitas() or [{}])[-1]
    comprobar("se presenta como un Chrome de teléfono", " teléfono " in d and "wv" not in (v.get("agente") or "wv") and "Mobile Safari" in v["agente"] and v["movil"] in ("?1", None), f"{d} {v}")
    anotar(f"{parte}: el sitio ve {v}")
    comprobar("empieza sin nada guardado y de color claro", "claro" in d and "cookie no" in d and "local no" in d and "base no" in d, d)
    paso("sesion", lambda: toca("Iniciar sesión", exacto=True, pausa=2), lambda: dicho("sesión iniciada"), lambda: dicho("cookie sí · local sí · base sí"))

    def pie():
        return next(n for n in nodos() if n["clase"] == "EditText" and n["caja"][1] > ALTO * 0.3)
    paso("escribir-abajo", lambda: toca(*centro(pie()), pausa=4), lambda: dicho("escribiendo"))
    comprobar("el teclado no tapa el renglón de abajo", centro(pie())[1] < ALTO * 0.72, f"{pie()['caja']} de {ALTO}")
    sh("input text 'hola'")
    time.sleep(1)
    captura("escrito")
    sh("input keyevent 111")  # esconde el teclado
    time.sleep(1.5)
    paso("tres-sin-leer", lambda: toca("Tres sin leer", exacto=True, pausa=1.5), lambda: dicho("tres"))
    antes = edad(datos())
    paso("en-los-chats", lambda: toca(CHATS, exacto=True, abajo=True, pausa=6))
    paso("de-regreso", al_navegador, lambda: busca("Sitio de prueba"))
    d = datos()
    comprobar("al volver de los chats la página sigue como estaba", edad(d) >= antes + 5 and any(n["texto"] == "hola" for n in nodos()), d)

    for boton, nombre, revisar in (("Descargar armado", "Contrato armado.pdf", lambda x: x == bytes(i * 7 % 251 for i in range(2000001))), ("Descargar suelto", "suelto.txt", lambda x: x == b"hola"), ("Descargar del worker", "del worker.txt", lambda x: x == "esto lo dio el worker".encode())):
        paso("descarga-" + nombre.split(".")[0].replace(" ", "-"), lambda: toca(boton, exacto=True, pausa=5))
        copia = "/tmp/descargado"
        if os.path.exists(copia):
            os.remove(copia)
        adb("pull", f"/sdcard/Download/{nombre}", copia)
        contenido = open(copia, "rb").read() if os.path.exists(copia) else b""
        comprobar(f"«{nombre}» llega entero a Descargas", revisar(contenido), f"{len(contenido)} bytes; hay " + sh("ls -la /sdcard/Download").replace("\n", " | "))
    paso("descarga-repetida", lambda: toca("Descargar suelto", exacto=True, pausa=4))
    comprobar("si ya había uno con ese nombre, no lo encima", "suelto (1).txt" in sh("ls /sdcard/Download"), sh("ls /sdcard/Download"))
    propietario = sh(f"stat -c %u /data/data/{APP}").strip()
    # con internet, porque el administrador de descargas de Android no trabaja sin él. La app sigue sin salir: solo llega a este sitio
    for tabla in ("iptables", "ip6tables"):
        sh(f"{tabla} -I OUTPUT -m owner --uid-owner {propietario} ! -o lo -j REJECT")
    con_conexion()
    time.sleep(15)
    paso("descarga-del-servidor", lambda: toca("Descargar del servidor", exacto=True, pausa=9))
    comprobar("lo que manda el servidor se baja con la sesión iniciada", "recibo de prueba" in sh("cat '/sdcard/Download/Recibo 7.pdf'"), sh("ls /sdcard/Download") + str(visitas("/recibo.pdf")))
    sin_conexion()
    for tabla in ("iptables", "ip6tables"):
        sh(f"{tabla} -D OUTPUT -m owner --uid-owner {propietario} ! -o lo -j REJECT")
    sh("rm -rf /sdcard/Download/*")
    for boton, revisar in (("Recibo aparte", "recibo de prueba"), ("Armado aparte", "aparte")):
        paso(boton.replace(" ", "-").lower(), lambda: toca(boton, exacto=True, pausa=6), lambda: busca("Ver datos", exacto=True))
        comprobar(f"«{boton}»: lo que se descarga en otra ventana también llega, y la ventana se cierra", revisar in sh("cat /sdcard/Download/*.pdf"), sh("ls -la /sdcard/Download"))
        sh("rm -rf /sdcard/Download/*")
    paso("ya-en-los-chats", lambda: toca("Armado con calma", exacto=True, pausa=1), lambda: toca(CHATS, exacto=True, abajo=True, pausa=14))
    comprobar("si la página tarda en preparar el archivo, llega aunque la persona ya esté en sus chats", sh("cat '/sdcard/Download/con calma.txt'") == "con calma", sh("ls -la /sdcard/Download"))
    paso("de-los-chats", al_navegador, lambda: busca("Ver datos", exacto=True))

    paso("menu", lambda: toca(MAS, exacto=True))
    atras()
    paso("de-computadora", lambda: menu_de_la_pagina(("Vista de computadora", "Desktop site"), 5), lambda: busca("Sitio de prueba"))
    d, v = datos(), visitas()[-1]
    comprobar("la vista de computadora es ancha y así se presenta", " computadora " in d and int(re.search(r"ancho (\d+)", d)[1]) >= 980 and "X11; Linux" in v["agente"] and "Mobile" not in v["agente"] and v["movil"] in ("?0", None), f"{d} {v}")
    paso("de-telefono", lambda: menu_de_la_pagina(("Vista de teléfono", "Mobile site"), 5), lambda: busca("Sitio de prueba"))
    comprobar("y se regresa a la de teléfono", " teléfono " in datos(), datos())
    paso("completa", lambda: menu_de_la_pagina(("Pantalla completa", "Full screen"), 4))
    comprobar("en pantalla completa no hay barra ni encabezado", not [n for n in nodos() if n["texto"] in NAVEGADOR + CHATS or n["desc"] in MAS], str([n["texto"] or n["desc"] for n in nodos()]))
    paso("ya-no-completa", lambda: atras(2), lambda: busca(MAS, exacto=True), lambda: busca(CHATS, exacto=True))
    paso("agregar-acceso", lambda: menu_de_la_pagina(("Agregar a accesos", "Add to shortcuts")))
    paso("a-notas", lambda: time.sleep(3), lambda: menu_de_la_pagina(A_NOTAS))
    paso("segunda-pagina", lambda: toca("Segunda página", exacto=True, pausa=3), lambda: busca("Es la segunda"))
    paso("atras-en-la-pagina", lambda: atras(3), lambda: busca("Ver datos", exacto=True))
    paso("inicio-con-paginas", lambda: atras(2), lambda: busca(PAGINAS, exacto=True), lambda: busca("localhost:8123"))
    paso("la-nota", lambda: toca(NOTAS, exacto=True, abajo=True, pausa=2.5), lambda: busca("localhost:8123"))

    paso("otra-cuenta", lambda: toca(PERFIL, exacto=True, abajo=True, largo=True, pausa=2), lambda: toca("Cuenta 2", pausa=6), al_navegador, lambda: toca(*centro([n for n in nodos() if "localhost:8123" in n["texto"]][0]), pausa=3), lambda: busca("Ver datos", exacto=True))
    d = datos()
    comprobar("con otra cuenta de Telegram la página sigue abierta", edad(d) > 5 and "cookie sí" in d, d)
    sh("cmd uimode night yes")
    time.sleep(4)
    paso("oscura", lambda: datos())
    if webview >= 105:  # los anteriores no siguen el tema de la app
        comprobar("de noche el sitio se ve oscuro", " oscuro " in datos(), datos())
    paso("menu-oscuro", lambda: toca(MAS, exacto=True))
    atras()
    paso("inicio-oscuro", lambda: al_navegador(2), lambda: busca(PAGINAS, exacto=True))
    sh("cmd uimode night no")

    reiniciar()
    paso("al-volver-a-abrir", al_navegador, lambda: busca(PAGINAS, exacto=True), lambda: toca(*centro([n for n in nodos() if "localhost:8123" in n["texto"]][0]), pausa=6), lambda: busca("Ver datos", exacto=True))
    d = datos()
    comprobar("al abrir la app otra vez la sesión sigue iniciada", "cookie sí · local sí · base sí" in d, d)
    reiniciar()
    paso("la-ultima-que-se-vio", lambda: al_navegador(7), lambda: busca("Ver datos", exacto=True))
    atras(2)
    paso("por-borrar", lambda: toca(MAS, exacto=True), lambda: toca(("Borrar datos del navegador", "Clear browser data"), exacto=True, pausa=2))
    paso("borrado", lambda: toca(("Eliminar", "Borrar", "Delete"), exacto=True, abajo=True, pausa=5), lambda: busca(DIRECCION, exacto=True))
    comprobar("al borrar se cierran las páginas y quedan los accesos", not [n for n in nodos() if n["texto"] in PAGINAS] and [n for n in nodos() if n["texto"] == WHATSAPP], str([n["texto"] for n in nodos()]))
    paso("despues-de-borrar", lambda: ir_a("http://localhost:8123/"), lambda: busca("Ver datos", exacto=True, espera=20))
    d = datos()
    comprobar("y ya no queda nada de la sesión", "cookie no · local no · base no" in d, d)
    for _ in range(4):
        atras(1.5)
        ir_a("http://localhost:8123/", 3)
    for _ in range(3):  # cuenta también las que ya se soltaron, hasta que se limpia la memoria
        sh(f"kill -10 $(pidof {APP})")
        time.sleep(3)
    n = re.search(r"WebViews: +(\d+)", sh(f"dumpsys meminfo {APP}", limite=90))
    comprobar("no se quedan cargadas más de tres páginas a la vez", n and int(n[1]) <= 3, str(n and n[1]))
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    paso("angosto", lambda: al_navegador(6))
    paso("inicio-angosto", al_inicio)
    sh("wm density reset")
    if API < 37:  # el de pruebas automáticas no gira
        reiniciar()
        paso("acostado", lambda: al_navegador(6), lambda: girar(1))
        girar(0)
    if API >= 33:
        sh(f"cmd locale set-app-locales {APP} --locales en-US")
        reiniciar()
        paso("en-ingles", lambda: al_navegador(5), al_inicio, lambda: busca("Search or type an address", exacto=True))
        en_espanol()


def parte_sitios():
    """Lo que una página le puede pedir a la persona, y lo que no se le deja hacer."""
    webview = encender_sitio()
    reiniciar(conservar=False)
    reiniciar()
    al_navegador()
    ir_a("http://localhost:8123/")
    paso("aviso", lambda: toca("Avisar", exacto=True, pausa=1.5), lambda: busca("Aviso de prueba"))
    paso("avisado", lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: dicho("avisó"))
    paso("confirmar", lambda: toca("Confirmar", exacto=True, pausa=1.5), lambda: busca("¿Seguro?"))
    paso("dijo-que-no", lambda: toca(CANCELAR, exacto=True, pausa=1.5), lambda: dicho("confirmó false"))
    paso("dijo-que-si", lambda: toca("Confirmar", exacto=True, pausa=1.5), lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: dicho("confirmó true"))
    paso("pregunta", lambda: toca("Preguntar", exacto=True, pausa=2), lambda: busca("¿Cómo te llamas?"), lambda: sh("input text Luisa"))
    paso("respuesta", lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: dicho("contestó AnaLuisa"))
    paso("sin-respuesta", lambda: toca("Preguntar", exacto=True, pausa=2), lambda: atras(1), lambda: [atras(1.5) for n in nodos() if n["texto"] == "¿Cómo te llamas?"][:1], lambda: dicho("contestó null"))

    paso("microfono", lambda: toca("Usar micrófono", exacto=True, pausa=2.5), lambda: busca("localhost"))
    paso("microfono-no", lambda: toca(("No permitir", "Don't Allow", "Don’t Allow"), exacto=True, pausa=2.5), lambda: dicho("micrófono no: NotAllowedError"))
    paso("microfono-si", lambda: toca("Usar micrófono", exacto=True, pausa=2.5), lambda: toca(("Permitir", "Allow"), exacto=True, pausa=3))
    anotar(f"{parte}: " + next((n["texto"] for n in nodos() if n["texto"].startswith("micrófono")), "?"))
    paso("microfono-recordado", lambda: toca("Usar micrófono", exacto=True, pausa=3), lambda: comprobar("ya con permiso no vuelve a preguntar", not [n for n in nodos() if n["texto"] in ("Permitir", "Allow")]))
    paso("ubicacion", lambda: toca("Dónde estoy", exacto=True, pausa=2), lambda: dicho("ubicación no: 1"))

    antes = len(visitas("/segunda"))
    paso("otra-ventana", lambda: toca("Otra ventana", exacto=True, pausa=4), lambda: busca("Es la segunda"))
    pedidas = visitas("/segunda")[antes:]
    comprobar("una ventana nueva se presenta igual que las demás", len(pedidas) == 1 and "; wv" not in pedidas[0]["agente"], str(pedidas))
    paso("ventana-cerrada", lambda: atras(2.5), lambda: dicho("ubicación no"))
    paso("ventana-hija", lambda: toca("Ventana hija", exacto=True, pausa=4), lambda: dicho("· la abrió otra"))
    paso("se-cierra-sola", lambda: toca("Cerrarme", exacto=True, pausa=2.5), lambda: dicho("ubicación no"))
    paso("ventana-sin-permiso", lambda: toca("Ventana sin permiso", exacto=True, pausa=9), lambda: dicho("no se abrió sola"))
    paso("sin-esa-app", lambda: toca("Abrir su app", exacto=True, pausa=4), lambda: busca("de=intent"))
    atras(3)
    toca("Llamar", exacto=True, pausa=4)
    comprobar("un teléfono se abre en la app de llamadas", APP not in al_frente() and al_frente(), al_frente())
    captura("llamar")
    sh("input keyevent 3")
    abrir(4)
    paso("en-grande", lambda: toca("Verlo en grande", exacto=True, pausa=3))
    if webview >= 105:  # los anteriores no dicen bien dónde está: hay que ver la captura
        comprobar("en grande ocupa toda la pantalla", any(n["texto"] == "caja" and n["caja"][0] == n["caja"][1] == 0 and n["caja"][2] >= ANCHO and n["caja"][3] >= ALTO * 0.97 for n in nodos()), str([n["caja"] for n in nodos() if n["texto"] == "caja"]))
    paso("ya-no-en-grande", lambda: atras(2.5), lambda: dicho("ya no está en grande"), lambda: busca(CHATS, exacto=True))
    paso("texto-escogido", lambda: toca("ancho ", largo=True, pausa=2))
    # el menú para copiar es otra ventana, y los servicios de accesibilidad solo dicen lo que hay en la principal
    comprobar("al dejar el dedo sobre un texto sale el menú para copiarlo", re.search(r"PopupWindow|floating.?toolbar", sh("dumpsys window windows"), re.I), "")
    toca("caja", exacto=True, pausa=1)
    paso("dedo-en-un-enlace", lambda: toca("Segunda página", exacto=True, largo=True, pausa=2), lambda: busca(("Copiar enlace", "Copiar Enlace", "Copy Link"), exacto=True))
    paso("en-otra-pagina", lambda: toca(("Abrir en otra página", "Open in a new page"), exacto=True, pausa=4), lambda: busca("Es la segunda"))
    atras(2)

    sh("rm -rf /sdcard/Download/*")
    en_descargas(pdf_de_prueba(), "adjunto.pdf")
    if API < 37:  # el de pruebas automáticas no trae el selector de archivos
        paso("sitio-otra-vez", lambda: toca(*centro([n for n in nodos() if n["texto"] == "Sitio de prueba"][0]), pausa=3), lambda: busca("Ver datos", exacto=True))
        paso("sin-escoger", lambda: toca("Escoger archivos", pausa=3), lambda: comprobar("abre el selector de archivos", en_el_selector()), lambda: atras(2.5), lambda: busca("Ver datos", exacto=True))
        paso("escoger", lambda: toca("Escoger archivos", pausa=1), lambda: elegir_archivo("adjunto"), lambda: dicho("llegaron 1: adjunto.pdf"))
        atras(2)

    paso("no-hay-nadie", lambda: ir_a("http://localhost:9/", 4), lambda: busca(("No se pudo abrir la página", "The page couldn’t be opened"), exacto=True))
    paso("reintentar", lambda: toca(("Reintentar", "Try again"), exacto=True, pausa=3), lambda: busca(("No se pudo abrir la página", "The page couldn’t be opened"), exacto=True))
    paso("otra-direccion", lambda: toca("http://localhost:9", pausa=1.5), lambda: escribir("http://localhost:8123/segunda"), lambda: sh("input keyevent 66"), lambda: time.sleep(4), lambda: busca("Es la segunda"))
    paso("busqueda", al_inicio, lambda: ir_a("clima en morelia", 5), lambda: busca("google.com"))
    comprobar("nada de esto se anota", [x for x in medido() if x != "APP_OPEN"] == [], str(medido()))


def parte_teclado():
    """Buscar en el navegador justo después de dejar una página, con las teclas de la pantalla: lo escrito debe llegar al campo."""
    encender_sitio()
    reiniciar(conservar=False)
    reiniciar()
    toca(NAVEGADOR, exacto=True, abajo=True, pausa=3)
    bien = 0
    for vuelta in range(1, 5):
        ir_a("http://localhost:8123/", 3)
        if vuelta % 2:  # con el campo de la página, el teclado se queda con otro acomodo
            toca("http://localhost:8123", pausa=1.5)
            escribir("http://localhost:8123/segunda")
            sh("input keyevent 66")
            time.sleep(3)
        al_inicio()
        toca(DIRECCION, exacto=True, pausa=1)
        espera_a(lambda: "mInputShown=true" in sh("dumpsys input_method"), 15, 1)  # en un teléfono lento tarda en salir
        time.sleep(1)
        for _ in range(3):
            toca(ANCHO * 0.055, ALTO * 0.777, pausa=0.4)  # la «a»
        time.sleep(1)
        texto = busca(None, clase="EditText")["texto"]
        captura(f"escrito-{vuelta}")
        toca(ANCHO * 0.92, ALTO * 0.907, pausa=4)  # la tecla de buscar
        busco = a_la_vista("google.com", 4)
        anotar(f"{parte}: vuelta {vuelta}: en el campo quedó {texto!r}; {'buscó' if busco else 'NO buscó'}")
        captura(f"despues-{vuelta}")
        bien += texto.lower() == "aaa" and busco
        al_inicio()
    comprobar("siempre llega lo escrito y siempre busca", bien == 4, f"{bien} de 4")


REDES_DE_WHATSAPP = "31.13.0.0/16 45.64.40.0/22 57.128.0.0/10 66.220.144.0/20 69.63.176.0/20 69.171.224.0/19 74.119.76.0/22 102.132.96.0/20 102.221.188.0/22 103.4.96.0/22 129.134.0.0/16 157.240.0.0/16 163.70.128.0/17 163.77.128.0/17 173.252.64.0/18 179.60.192.0/22 185.60.216.0/22 185.89.216.0/22".split()


def parte_whatsapp():
    """La página verdadera de WhatsApp Web, con internet y hasta la entrada: no se escribe ningún número ni se escanea nada."""
    con_permisos_de_raiz()
    propietario = sh(f"stat -c %u /data/data/{APP}").strip()
    reiniciar(conservar=False)
    # la app solo llega a los servidores de WhatsApp: su cuenta de Telegram es inventada y no debe salir de aquí
    for tabla in ("iptables", "ip6tables"):
        sh(f"{tabla} -I OUTPUT -m owner --uid-owner {propietario} ! -o lo -j REJECT")
    for red in REDES_DE_WHATSAPP:
        sh(f"iptables -I OUTPUT -m owner --uid-owner {propietario} -d {red} -j ACCEPT")
    con_conexion()
    time.sleep(20)
    version_de_webview()
    reiniciar()
    al_navegador()
    paso("ayuda", lambda: toca(WHATSAPP, exacto=True, pausa=3), lambda: busca(("Cómo entrar a WhatsApp Web", "How to sign in to WhatsApp Web"), exacto=True))
    paso("pagina", lambda: toca(ACEPTAR, exacto=True, pausa=30))
    anotar(f"{parte}: la página dice: " + " · ".join(textos_de_la_pagina(2))[:1500])
    captura("pagina-despues")
    paso("completa", lambda: menu_de_la_pagina(("Pantalla completa", "Full screen"), 6))
    paso("acostada", lambda: girar(1))
    girar(0)
    atras(2)
    sin_conexion()


REDES_DE_GOOGLE = "64.233.160.0/19 66.102.0.0/20 66.249.64.0/19 72.14.192.0/18 74.125.0.0/16 108.177.0.0/17 142.250.0.0/15 172.217.0.0/16 172.253.0.0/16 173.194.0.0/16 192.178.0.0/15 209.85.128.0/17 216.58.192.0/19 216.239.32.0/19".split()


def parte_envio():
    """Todo lo que Firebase manda de verdad, para compararlo con la política de privacidad. El proyecto es inventado: Google lo descarta. Al final quita la app."""
    con_permisos_de_raiz()
    propietario = sh(f"stat -c %u /data/data/{APP}").strip()
    for tabla in ("iptables", "ip6tables"):  # la app solo llega a Google: su cuenta de Telegram es inventada
        sh(f"{tabla} -I OUTPUT -m owner --uid-owner {propietario} ! -o lo -j REJECT")
    for red in REDES_DE_GOOGLE:
        sh(f"iptables -I OUTPUT -m owner --uid-owner {propietario} -d {red} -j ACCEPT")
    sh(f"setprop debug.feraga.medir si; setprop log.tag.FA VERBOSE; setprop log.tag.FA-SVC VERBOSE; setprop debug.firebase.analytics.app {APP}")
    con_conexion()
    time.sleep(25)
    adb("logcat", "-G", "8M")
    adb("logcat", "-c")
    reiniciar(conservar=False)
    nota_nueva("Para mandar")
    reiniciar()
    nota_nueva("Otra para mandar")
    time.sleep(90)
    dicho_por_firebase = dice_firebase()
    with open(f"{SALIDA}/firebase.txt", "w", encoding="utf-8") as f:
        f.write(dicho_por_firebase)
    campos = sorted(set(re.findall(r"^\S+\s*:\s+(\w+): ", dicho_por_firebase, re.M)))
    anotar(f"{parte}: manda los campos {campos}")
    comprobar("se ve lo que manda", "batch {" in dicho_por_firebase or servicios_viejos(), dicho_por_firebase[-1500:])
    comprobar("no va nada de lo escrito", "secreto" not in dicho_por_firebase and "para mandar" not in dicho_por_firebase.lower())

    # se apagan cuando todavía hay algo por mandar, que se apuntó sin conexión
    sin_conexion()
    nota_nueva("Sin conexión")
    enlace("tg://settings/ask-question")
    paso("apagadas", lambda: toca(*hasta(ENVIAR_ESTADISTICAS), pausa=3))
    adb("logcat", "-c")
    con_conexion()
    time.sleep(25)
    nota_nueva("Apagadas")
    reiniciar()
    nota_nueva("Apagadas y la app abierta otra vez")
    sh("input keyevent 3")
    time.sleep(90)
    dicho_por_firebase = dice_firebase()
    with open(f"{SALIDA}/firebase-apagada.txt", "w", encoding="utf-8") as f:
        f.write(dicho_por_firebase)
    comprobar("apagadas ya no se manda nada, ni lo que estaba pendiente", "batch {" not in dicho_por_firebase and "note_created" not in dicho_por_firebase, dicho_por_firebase[-1500:])
    adb("logcat", "-c")
    adb("uninstall", APP)
    time.sleep(60)
    comprobar("ni al quitar la app", "batch {" not in dice_firebase(), dice_firebase()[-1500:])
    sh("setprop debug.firebase.analytics.app .none.")
    sin_conexion()


def abrir_cuentas():
    toca(PERFIL, exacto=True, abajo=True, largo=True, pausa=2)


def lugares():
    """Los lugares de cuenta que la app ha abierto. El primero usa la carpeta principal y cada uno de los demás, la suya."""
    return [0] + sorted(int(x[7:]) for x in sh(f"ls /data/data/{APP}/files").split() if re.fullmatch(r"account\d", x))


def al_abrir():
    """Cuánto tarda en abrir, cuánta memoria ocupa y cuántos hilos usa."""
    sh(f"am force-stop {APP}")
    tarda = re.search(r"TotalTime: (\d+)", sh(f"am start -W -n {APP}/org.telegram.ui.LaunchActivity"))
    time.sleep(12)
    memoria = re.search(r"TOTAL(?: PSS)?:? +(\d+)", sh(f"dumpsys meminfo {APP}"))
    return f"abre en {tarda[1] if tarda else '?'} ms, ocupa {int(memoria[1]) // 1024 if memoria else '?'} MB, {len(sh(f'ls /proc/$(pidof {APP})/task').split())} hilos"


def parte_cuentas():
    """Más de cuatro cuentas. Son inventadas, así que el inicio de sesión solo se abre: no se escribe ningún número."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    comprobar("con una sola cuenta no se abren los lugares de más", lugares() == [0, 1, 2, 3], str(lugares()))
    anotar(f"{parte}: con una cuenta, " + al_abrir())
    sh("setprop debug.feraga.cuentas 3")
    reiniciar()
    paso("en-los-ajustes-de-la-cuenta", lambda: toca(AJUSTES, exacto=True, abajo=True, pausa=2.5), lambda: toca(*hasta(("Cuenta", "Account")), pausa=2.5), lambda: hasta_que_diga(("Puedes tener hasta 10 cuentas", "You can have up to 10 accounts")))
    reiniciar()
    paso("cuarta", abrir_cuentas, lambda: toca(OTRA_CUENTA, exacto=True, pausa=3), lambda: busca(None, clase="EditText"))

    sh("setprop debug.feraga.cuentas 4")
    reiniciar()
    paso("quinta", abrir_cuentas, lambda: toca(OTRA_CUENTA, exacto=True, pausa=3), lambda: busca(None, clase="EditText"))
    comprobar("al agregar la quinta se abre su lugar, y ningún otro", lugares() == [0, 1, 2, 3, 4], str(lugares()))
    paso("quinta-cancelada", lambda: atras(2), lambda: busca(CHATS, exacto=True))

    sh("setprop debug.feraga.cuentas 10")
    reiniciar()
    time.sleep(8)  # la primera vez escribe los datos de las que faltan
    anotar(f"{parte}: con diez cuentas, " + al_abrir())
    e = estado()
    comprobar("caben diez", e["cuentas"] == list(range(10)) and e["cuentas_max"] == 10 and lugares() == list(range(10)), f"{e} {lugares()}")
    paso("diez", abrir_cuentas, lambda: busca("Cuenta 10"))
    try:
        busca(OTRA_CUENTA, exacto=True, espera=1)
        anotar(f"FALTÓ {parte}: con diez cuentas todavía deja agregar otra")
    except LookupError:
        anotar(f"{parte}: con diez cuentas ya no ofrece agregar otra")
    paso("en-la-ultima", lambda: toca("Cuenta 10", pausa=5))
    comprobar("se puede pasar a la última", estado()["cuenta"] == 9, str(estado()["cuenta"]))
    reiniciar()
    comprobar("y al volver a abrir la app sigue ahí", estado()["cuenta"] == 9, str(estado()["cuenta"]))

    sh("input keyevent 3")
    time.sleep(2)
    for cuenta in (0, 3, 4, 5, 9):  # los avisos de unas no deben quitar los de otras
        for chat in (10004 + cuenta * 100, 10008 + cuenta * 100) if cuenta else (9001, -8001):
            sh(f"am broadcast -n {APP}/mx.textgram.pruebas.MensajeNuevo --ei cuenta {cuenta} --el chat {chat} --es texto 'Para la cuenta {cuenta + 1}'")
            time.sleep(2)
    hay = set(re.findall(rf"NotificationRecord\(\S+ pkg={APP} \S+ id=(-?\d+)", sh("dumpsys notification --noredact", limite=60)))
    esperados = {"1", "103", "104", "105", "109"} | {str(10000 + c * 100 + i) for c in (3, 4, 5, 9) for i in (4, 8)}
    comprobar("los avisos de cinco cuentas están a la vez", esperados <= hay, f"faltan {sorted(esperados - hay)}, hay {sorted(hay)}")
    sh("cmd statusbar expand-notifications")
    time.sleep(2)
    captura("avisos")
    sh("cmd statusbar collapse")

    reiniciar()

    def cerrar_sesion(pausa):
        """En el renglón o el botón que esté más abajo: la pantalla y el aviso llevan el mismo título."""
        toca(*centro(max((n for n in nodos() if n["texto"] in CERRAR_SESION), key=lambda n: n["caja"][1])), pausa=pausa)
    paso("cerrar-sesion", lambda: toca(AJUSTES, exacto=True, abajo=True, pausa=2.5), lambda: toca(MAS, exacto=True, pausa=1.5), lambda: toca(CERRAR_SESION, pausa=2.5))
    paso("cerrar-sesion-segunda-vez", lambda: cerrar_sesion(2))
    paso("sesion-cerrada", lambda: cerrar_sesion(6), lambda: busca(CHATS, exacto=True))
    e = estado()
    comprobar("al cerrar la sesión de la última quedan nueve y se abre otra", e["cuentas"] == list(range(9)) and e["cuenta"] == 0, str(e))
    paso("lugar-libre", abrir_cuentas, lambda: toca(OTRA_CUENTA, exacto=True, pausa=3), lambda: busca(None, clase="EditText"))


def hasta_que_diga(que):
    """Baja hasta que aparezca un texto que contenga eso."""
    for _ in range(12):
        n = [x for x in nodos() if any(q in x["texto"] for q in que) and x["caja"][3] < ALTO * 0.95]
        if n:
            return centro(n[0])
        arrastra(ANCHO / 2, ALTO * 0.65, ANCHO / 2, ALTO * 0.4, 350, 0.8)
    raise LookupError(f"no apareció {que}")


def mover(desde, hacia):
    """Deja el dedo sobre un chat, lo arrastra y lo suelta."""
    (x, y0), (_, y1) = fila(desde), fila(hacia)
    y1 += dp(20) * (1 if y1 > y0 else -1)
    pasos = [round(y0 + (y1 - y0) * i / 12) for i in range(1, 13)]
    sh(f"input motionevent DOWN {x} {round(y0)}; sleep 1.2; " + "; ".join(f"input motionevent MOVE {x} {y}" for y in pasos) + f"; sleep 0.5; input motionevent UP {x} {pasos[-1]}")
    time.sleep(1.5)


def parte_fijados():
    """Hasta 20 chats fijados: los que acepta Telegram en su servidor y el resto en el teléfono."""
    def quedan(que, esperados, en_telegram, e=None, mandado=False):
        """esperados: todos los fijados, en orden. Los primeros en_telegram son los de Telegram."""
        e = e or estado()
        de_telegram, de_aqui = esperados[:en_telegram], esperados[en_telegram:]
        numeros = [x[1] for x in e["lista"]]
        bien = e["fijados"] == esperados and e["guardados"] == de_telegram and e["aqui"] == ",".join(map(str, de_aqui)) and all(n > 0 for n in numeros[:en_telegram]) and all(n < 0 for n in numeros[en_telegram:]) and sorted(set(numeros), reverse=True) == numeros
        comprobar(que, bien and (not mandado or e["servidor"] == de_telegram), f"{e}, se esperaban {de_telegram} y {de_aqui}")
        return e

    def marcar(*filas):
        for n, i in enumerate(filas):
            toca(*fila(i), largo=n == 0, pausa=1.5 if n == 0 else 0.8)

    def fijar():
        """Con las carpetas a la vista, la opción está en el menú."""
        toca(MAS, exacto=True, pausa=1.5)
        toca(FIJAR, exacto=True, pausa=2.5)
    reiniciar(conservar=False)
    reiniciar()
    quedan("al empezar hay dos", [9001, -8001], 2)
    paso("cinco", lambda: marcar(2, 3, 4), fijar)
    cinco = [9003, -7001, 9002, 9001, -8001]
    quedan("los primeros cinco se fijan en Telegram, como siempre", cinco, 5, mandado=True)

    paso("sexto", lambda: marcar(5), fijar)
    quedan("el sexto se queda en el teléfono", cinco + [-8002], 5, mandado=True)
    mas = [9004, 9005, -8003, -7002, 9006, -8004, 9007] + list(range(9101, 9108))
    veinte = cinco + mas[::-1] + [-8002]
    quedan("caben veinte", veinte, 5, estado("fijar", *mas), mandado=True)
    paso("veinte", lambda: time.sleep(1))
    paso("limite", lambda: hasta_el_fondo(), lambda: toca(ANCHO // 2, ALTO * 0.55, largo=True, pausa=2), fijar, lambda: busca(LIMITE_DE_FIJADOS, exacto=True), lambda: busca(("hasta 20 chats", "up to 20 chats")))
    reiniciar()
    paso("al-volver-a-abrir", lambda: time.sleep(0.5))
    quedan("al volver a abrir la app siguen los veinte, en el mismo orden", veinte, 5)

    paso("para-mover", lambda: marcar(0))
    paso("movido", lambda: mover(6, 3))
    veinte = veinte[:3] + [veinte[6]] + veinte[3:6] + veinte[7:]
    paso("orden-nuevo", lambda: atras(2))
    quedan("al subir uno de los del teléfono, el último de Telegram baja a los del teléfono", veinte, 5, mandado=True)
    reiniciar()
    quedan("el orden nuevo se conserva", veinte, 5)

    otro = veinte[8]
    veinte = [otro] + [x for x in veinte if x != otro]
    quedan("si uno del teléfono se fija desde otro aparato, pasa a los de Telegram", veinte, 6, estado("otro-aparato-fija", otro))
    quitados = veinte[1:3]
    veinte = [x for x in veinte if x not in quitados]
    quedan("si desde otro aparato se quitan dos de Telegram, los del teléfono siguen", veinte, 4, estado("otro-aparato-quita", *quitados))
    quitado = veinte.pop(1)
    quedan("al quitar uno de Telegram, los primeros del teléfono ocupan los lugares libres", veinte, 5, estado("quitar", quitado), mandado=True)
    nuevos = [9110, veinte[7], 9111]
    veinte = nuevos + [x for x in veinte[5:] if x not in nuevos]
    quedan("cuando llega la lista de Telegram, los del teléfono siguen", veinte, 3, estado("llega-lista", *nuevos))
    borrado, archivado = veinte.pop(5), veinte[6]
    quedan("uno que se borra deja de estar fijado", veinte, 3, estado("borrar", borrado))
    e = estado("archivar", archivado)
    comprobar("uno archivado no sale entre los fijados", e["fijados"] == [x for x in veinte if x != archivado], str(e))
    estado("desarchivar", archivado)
    quedan("y al sacarlo del archivo vuelve a su lugar", veinte, 3)

    sh("setprop debug.feraga.muchos si")  # más chats de los que se leen de una vez al abrir
    reiniciar(conservar=False)
    reiniciar()
    hasta_el_fondo()
    estado("fijar", 9002, 9003, 9004, 9005, 9006)
    antes = quedan("se fija uno muy viejo", [9004, 9003, 9002, 9001, -8001, 9450, 9006, 9005], 5, estado("fijar", 9450))
    reiniciar()
    quedan("al volver a abrir la app sigue en su lugar", [9004, 9003, 9002, 9001, -8001, 9450, 9006, 9005], 5)
    e = lo_anotado("primera")
    comprobar(f"desde el principio, cuando solo se han leído {e['chats']} de {antes['chats']} chats", e["chats"] < antes["chats"] and e["fijados"] == antes["fijados"], str(e))
    hasta_el_fondo()
    e = quedan("al bajar hasta el final siguen igual", [9004, 9003, 9002, 9001, -8001, 9450, 9006, 9005], 5)
    comprobar("y no falta ningún chat", e["chats"] == antes["chats"], f"{e['chats']} de {antes['chats']}")
    paso("lista-final", lambda: time.sleep(0.5))
    sh("setprop debug.feraga.muchos no; setprop debug.feraga.premium si")

    reiniciar(conservar=False)
    reiniciar()
    e = estado("fijar", 9002, 9003, 9004, 9005, 9006, 9007, 9101, 9102)
    quedan("con Telegram Premium caben diez en Telegram", [9102, 9101, 9007, 9006, 9005, 9004, 9003, 9002, 9001, -8001], 10, e, mandado=True)
    quedan("el once se queda en el teléfono", [9102, 9101, 9007, 9006, 9005, 9004, 9003, 9002, 9001, -8001, 9103], 10, estado("fijar", 9103), mandado=True)


def a_la_vista(que, espera=1):
    """true si ese texto está en la pantalla."""
    try:
        busca(que, exacto=True, espera=espera)
        return True
    except LookupError:
        return False


def a_las_notas(seccion=None):
    toca(NOTAS, exacto=True, abajo=True, pausa=2)
    if seccion:
        toca(seccion, exacto=True, pausa=1.5)


def en_reposo():
    """Cierra la app sin que Android la dé por detenida: así la deja quien la quita de las recientes, y los avisos siguen."""
    sh("input keyevent 3")
    time.sleep(2)
    sh(f"am kill {APP}")
    time.sleep(1)


def espera_a(que, cuanto, cada=3):
    """Pregunta hasta que la respuesta sirva. Devuelve la última."""
    fin = time.time() + cuanto
    while True:
        r = que()
        if r or time.time() > fin:
            return r
        time.sleep(cada)


def del_aviso(boton, accion, titulo):
    """Toca un botón del aviso de una tarea. El Android 17 de pruebas automáticas no tiene cortina: ahí se manda lo que manda el botón."""
    if API < 37:
        toca(boton, exacto=True, pausa=3)
    else:
        quien = base_de_notas(f"SELECT id FROM tasks WHERE title LIKE '{titulo}%'")
        sh(f"am start -a mx.textgram.tasks.OPEN --el task {quien} -n {APP}/org.telegram.ui.LaunchActivity" if accion == "OPEN" else f"am broadcast -a mx.textgram.tasks.{accion} --el task {quien} -n {APP}/mx.textgram.tasks.TaskReminders")
        time.sleep(3)


def parte_tareas():
    """De un mensaje a una tarea, la lista, los avisos a su hora y las que se repiten."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    paso("chat", lambda: abrir_chat(4))
    paso("menu-del-mensaje", lambda: mensaje("Gracias, me sirvió", pausa=2), lambda: busca(CREAR_TAREA))
    paso("para-cuando", lambda: toca(CREAR_TAREA, pausa=2), lambda: busca(("¿Para cuándo?", "When?")))
    toca(("Mañana, ", "Tomorrow, "), pausa=1.5)
    if API >= 34:
        paso("hora-exacta", lambda: busca(("Avisos a la hora exacta", "Reminders right on time")))
        toca(("Así está bien", "It’s fine as it is"), pausa=1)
    captura("tarea-creada")
    comprobar("la tarea lleva el texto y de qué mensaje salió", base_de_notas("SELECT title || '|' || (origin LIKE '9000%') || '|' || (due > 0) FROM tasks") == GRACIAS + "|1|1", base_de_notas("SELECT title, origin, due FROM tasks"))

    reiniciar()
    paso("lista-vacia-de-documentos", lambda: a_las_notas(DOCUMENTOS))
    paso("lista", lambda: toca(TAREAS, exacto=True, pausa=1.5), lambda: busca(("Mañana", "Tomorrow"), exacto=True), lambda: busca("Gracias, me sirvió"))
    paso("tarea-abierta", lambda: toca(GRACIAS, exacto=True, pausa=2), lambda: busca(AL_CHAT))
    paso("cada-semana", lambda: toca(("No se repite", "Does not repeat"), pausa=1.5), lambda: toca(("Cada semana", "Every week"), pausa=1.5), lambda: busca(("Cada semana", "Every week")))
    antes = int(base_de_notas("SELECT due FROM tasks") or 0)
    paso("hecha-y-la-siguiente", lambda: toca(("Marcar como hecha", "Mark as done"), exacto=True, pausa=1))
    despues = int(base_de_notas("SELECT due FROM tasks WHERE done = 0") or 0)
    comprobar("si se repite, al marcarla pasa a la otra semana y sigue pendiente", abs(despues - antes - 7 * 86400000) <= 3600000, f"{antes} → {despues}")
    paso("de-vuelta-al-mensaje", lambda: toca(AL_CHAT, pausa=3), lambda: busca("Gracias, me sirvió mucho"))

    # una a mano
    reiniciar()
    a_las_notas(TAREAS)
    paso("nueva", lambda: toca(TAREA_NUEVA, exacto=True, pausa=2.5), lambda: sh("input text 'Pagar%sla%sluz'"), lambda: time.sleep(1.5))
    paso("fecha-a-mano", lambda: toca(("Agregar fecha y aviso", "Add date and reminder"), pausa=1.5), lambda: toca(("Elegir fecha y hora", "Choose date and time"), pausa=2.5))
    paso("fecha-puesta", lambda: toca(("Poner fecha", "Set date"), exacto=True, abajo=True, pausa=1.5))
    comprobar("la nueva se guardó con su fecha", base_de_notas("SELECT title || (due > 0) FROM tasks ORDER BY id DESC LIMIT 1") == "Pagar la luz1", base_de_notas("SELECT * FROM tasks"))
    atras(1)
    atras(2)

    # el aviso, con la app cerrada
    sh(f"am force-stop {APP}")
    base_de_notas("UPDATE tasks SET due = (strftime('%s','now') + 75) * 1000, body = 'Antes del cinco' WHERE title = 'Pagar la luz'")
    if API >= 31:
        sh(f"appops set {APP} SCHEDULE_EXACT_ALARM allow")
    abrir(9)
    en_reposo()
    alarma = re.search(r"mx\.textgram\.tasks\.NOTICE", sh("dumpsys alarm", limite=60))
    comprobar("Android tiene anotada la hora del aviso", alarma, "no está en dumpsys alarm")
    llego = espera_a(lambda: [a for a in avisos_a_la_vista() if "Pagar la luz" in a], 150)
    comprobar("con la app cerrada, llegó el aviso a su hora", llego, str(avisos_a_la_vista()))
    anotar(f"{parte}: {llego}")
    sh("cmd statusbar expand-notifications")
    time.sleep(2.5)
    captura("aviso")
    paso("aviso-en-una-hora", lambda: del_aviso(("En 1 hora", "In 1 hour"), "LATER", "Pagar"))
    comprobar("al posponerlo se quita y queda para dentro de una hora", not [a for a in avisos_a_la_vista() if "Pagar la luz" in a] and base_de_notas("SELECT later > strftime('%s','now') * 1000 + 3000000 FROM tasks WHERE title = 'Pagar la luz'") == "1", base_de_notas("SELECT later, noticed, due FROM tasks"))
    sh("cmd statusbar collapse")
    sh(f"am force-stop {APP}")
    base_de_notas("UPDATE tasks SET later = (strftime('%s','now') + 45) * 1000 WHERE title = 'Pagar la luz'")
    abrir(9)
    en_reposo()
    comprobar("avisa otra vez", espera_a(lambda: [a for a in avisos_a_la_vista() if "Pagar la luz" in a], 120), str(avisos_a_la_vista()))
    sh("cmd statusbar expand-notifications")
    time.sleep(2.5)
    paso("aviso-hecha", lambda: del_aviso(HECHA, "DONE", "Pagar"))
    comprobar("desde el aviso se marca como hecha", base_de_notas("SELECT done > 0 FROM tasks WHERE title = 'Pagar la luz'") == "1" and not [a for a in avisos_a_la_vista() if "Pagar la luz" in a], base_de_notas("SELECT title, done FROM tasks"))
    sh("cmd statusbar collapse")

    # al tocarlo se abre la tarea; y con otra que ya venció
    sh(f"am force-stop {APP}")
    base_de_notas("UPDATE tasks SET due = (strftime('%s','now') - 120) * 1000, repeat = 0, noticed = 0 WHERE title LIKE 'Gracias%'")
    abrir(9)
    paso("atrasada", lambda: a_las_notas(TAREAS), lambda: busca(("Atrasadas", "Overdue"), exacto=True))
    sh("cmd statusbar expand-notifications")
    time.sleep(2.5)
    paso("abierta-desde-el-aviso", lambda: del_aviso(GRACIAS, "OPEN", "Gracias"), lambda: busca(AL_CHAT))
    atras(2)
    paso("hecha", lambda: toca(("Marcar como hecha: Gracias", "Mark as done: Gracias"), pausa=1))
    comprobar("se marca desde la lista", base_de_notas("SELECT done > 0 FROM tasks WHERE title LIKE 'Gracias%'") == "1")
    time.sleep(6)
    toca(("Mostrar las hechas", "Show done"), pausa=1.5)
    toca(("Regresar a pendientes: Gracias", "Mark as not done: Gracias"), pausa=1.5)
    comprobar("y se regresa a pendientes", base_de_notas("SELECT done FROM tasks WHERE title LIKE 'Gracias%'") == "0")
    # el letrero dura cinco segundos, y preguntar qué hay en la pantalla a veces tarda más: «Deshacer» se toca por su lugar, arriba de las pestañas
    abajo = centro(busca(NOTAS, exacto=True, abajo=True))[1] - dp(73)
    paso("deshacer", lambda: toca(("Marcar como hecha: Gracias", "Mark as done: Gracias"), pausa=1), lambda: toca(ANCHO * 0.84, abajo, pausa=1.5))
    comprobar("deshacer la regresa a pendientes", base_de_notas("SELECT done FROM tasks WHERE title LIKE 'Gracias%'") == "0")
    paso("las-hechas", lambda: busca("Pagar la luz"))
    paso("menu-de-la-tarea", lambda: toca(GRACIAS, exacto=True, largo=True, pausa=1.5), lambda: busca(("Cambiar fecha", "Change date")))
    atras(1.5)
    paso("borrar-las-hechas", lambda: toca(("Borrar las hechas", "Delete done tasks"), exacto=True, pausa=1.5), lambda: toca(("Eliminar", "Delete", "ELIMINAR", "DELETE"), exacto=True, abajo=True, pausa=2))
    comprobar("se borran solo las hechas", base_de_notas("SELECT count(*) || '/' || sum(done > 0) FROM tasks") == "1/0", base_de_notas("SELECT title, done FROM tasks"))
    paso("buscar", lambda: toca(BUSCAR, exacto=True, pausa=1.5), lambda: sh("input text sirvio"), lambda: time.sleep(1.5), lambda: busca("Gracias, me sirvió"))
    atras(1)
    atras(1.5)

    # protegido
    toca(CHATS, exacto=True, abajo=True, pausa=2)
    paso("mensaje-protegido", lambda: abrir_chat(6), lambda: mensaje("Sale, lo reviso", mio=True, pausa=2), lambda: busca(("Eliminar", "Delete")))
    comprobar("de un mensaje protegido no se hace una tarea", not a_la_vista(CREAR_TAREA))

    sh("cmd uimode night yes")
    reiniciar()
    paso("lista-oscura", lambda: a_las_notas(TAREAS))
    paso("tarea-oscura", lambda: toca(GRACIAS, exacto=True, pausa=2))
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    paso("lista-angosta", lambda: a_las_notas(TAREAS))
    paso("tarea-angosta", lambda: toca(GRACIAS, exacto=True, pausa=2))
    sh("wm density reset")


def etiquetar(titulo):
    toca(titulo, largo=True, pausa=1.5)
    toca(ETIQUETAS, exacto=True, pausa=2)


def parte_etiquetas():
    """Etiquetas, archivo y orden de las notas."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    for titulo in ("Zapatos", "Banco", "Azulejos"):
        nota_nueva(titulo)
        atras(1.5)
    a_las_notas()
    paso("sin-etiquetas")
    paso("primera-etiqueta", lambda: etiquetar("Azulejos"), lambda: busca(ETIQUETA_NUEVA, exacto=True), lambda: sh("input text Casa"), lambda: time.sleep(1))
    paso("con-una", lambda: toca(CREAR, exacto=True, abajo=True, pausa=2), lambda: busca("Casa"))
    paso("elegir", lambda: etiquetar("Banco"), lambda: toca("Casa, ", pausa=1))
    paso("segunda", lambda: toca(ETIQUETA_NUEVA, exacto=True, pausa=2), lambda: sh("input text Trabajo"), lambda: time.sleep(1), lambda: toca(CREAR, exacto=True, abajo=True, pausa=2))
    comprobar("cada nota tiene las suyas", base_de_notas("SELECT title || ':' || replace(labels, char(10), '+') FROM notes ORDER BY title") == "Azulejos:Casa\nBanco:Casa+Trabajo\nZapatos:", base_de_notas("SELECT title, labels FROM notes"))
    paso("solo-trabajo", lambda: toca("Trabajo", exacto=True, pausa=1.5), lambda: busca("Banco", exacto=True))
    comprobar("al elegir una etiqueta se ven solo sus notas", not a_la_vista("Azulejos") and not a_la_vista("Zapatos"))
    paso("nota-con-etiquetas", lambda: toca("Banco", exacto=True, pausa=2))
    atras(2)
    toca(TODAS, exacto=True, pausa=1.5)
    paso("archivar", lambda: toca("Zapatos", exacto=True, largo=True, pausa=1.5), lambda: toca(ARCHIVAR, exacto=True, pausa=1.5))
    comprobar("la archivada sale de la lista", not a_la_vista("Zapatos"))
    paso("archivadas", lambda: toca(ARCHIVADAS, exacto=True, pausa=1.5), lambda: busca("Zapatos", exacto=True))
    paso("regresarla", lambda: toca("Zapatos", exacto=True, largo=True, pausa=1.5), lambda: toca(("Regresar a Notas", "Move back to Notes"), exacto=True, pausa=1.5), lambda: busca("Azulejos", exacto=True))

    def orden():
        return [n["texto"] for n in nodos() if n["texto"] in ("Zapatos", "Banco", "Azulejos")]
    anotar(f"{parte}: por último cambio: {orden()}")
    paso("ordenar", lambda: toca(MAS, exacto=True), lambda: toca(("Ordenar", "Sort"), exacto=True, pausa=1.5))
    paso("por-titulo", lambda: toca(("Por título", "By title"), pausa=1.5))
    comprobar("ordena por título", orden() == ["Azulejos", "Banco", "Zapatos"], str(orden()))

    paso("pantalla", lambda: toca(MAS, exacto=True), lambda: toca(ETIQUETAS, exacto=True, pausa=2), lambda: busca(("2 notas", "2 notes")))
    paso("cambiar", lambda: toca("Casa", exacto=True, pausa=1.5), lambda: toca(("Editar", "Edit"), exacto=True, pausa=2), lambda: escribir("Hogar"))
    paso("cambiada", lambda: toca(("Guardar", "Save", "GUARDAR", "SAVE"), exacto=True, abajo=True, pausa=2), lambda: busca("Hogar"))
    paso("borrar", lambda: toca("Trabajo", exacto=True, pausa=1.5), lambda: toca(("Eliminar", "Delete"), exacto=True, pausa=2))
    paso("borrada", lambda: toca(("Eliminar", "Delete", "ELIMINAR", "DELETE"), exacto=True, abajo=True, pausa=2))
    comprobar("cambiar y borrar una etiqueta cambia sus notas", base_de_notas("SELECT title || ':' || labels FROM notes ORDER BY title") == "Azulejos:Hogar\nBanco:Hogar\nZapatos:", base_de_notas("SELECT title, labels FROM notes"))
    atras(2)
    paso("buscar-por-etiqueta", lambda: toca(BUSCAR, exacto=True, pausa=1.5), lambda: sh("input text hogar"), lambda: time.sleep(1.5), lambda: busca("Banco"))
    comprobar("se busca también por etiqueta", not a_la_vista("Zapatos"))
    sh("cmd uimode night yes")
    reiniciar()
    paso("oscura", lambda: a_las_notas())
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    paso("angosta", lambda: a_las_notas())
    sh("wm density reset")


def pdf_con_texto(ruta, *paginas):
    """Un PDF como los que hacen las tiendas y los bancos: letra negra en hoja blanca."""
    objetos = [b"<</Type/Catalog/Pages 2 0 R>>", b"<</Type/Pages/Count %d/Kids[%s]>>" % (len(paginas), b" ".join(b"%d 0 R" % (4 + 2 * i) for i in range(len(paginas)))), b"<</Type/Font/Subtype/Type1/BaseFont/Helvetica/Encoding/WinAnsiEncoding>>"]
    for i, renglones in enumerate(paginas):
        texto = b"BT /F 15 Tf 60 720 Td 26 TL " + b" ".join(b"(%s) Tj T*" % r.replace("(", "\\(").replace(")", "\\)").encode("cp1252") for r in renglones) + b" ET"
        objetos += [b"<</Type/Page/Parent 2 0 R/MediaBox[0 0 612 792]/Contents %d 0 R/Resources<</Font<</F 3 0 R>>>>>>" % (5 + 2 * i), b"<</Length %d>>\nstream\n%s\nendstream" % (len(texto), texto)]
    datos, lugares = b"%PDF-1.4\n", []
    for n, o in enumerate(objetos, 1):
        lugares.append(len(datos))
        datos += b"%d 0 obj\n%s\nendobj\n" % (n, o)
    fin = len(datos)
    datos += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objetos) + 1) + b"".join(b"%010d 00000 n \n" % x for x in lugares) + b"trailer\n<</Size %d/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF\n" % (len(objetos) + 1, fin)
    with open(ruta, "wb") as f:
        f.write(datos)
    return ruta


ESCANEOS = f"/sdcard/Android/data/{APP}/files/escaneos"


def nota_con_pdf(titulo, archivo, *paginas):
    """Una nota con su documento, como quedan después de escanear."""
    sh(f"am force-stop {APP}")
    ruta = pdf_con_texto("/tmp/documento.pdf", *paginas)
    sh(f"mkdir -p {ESCANEOS}")
    adb("push", ruta, "/data/local/tmp/documento.pdf")
    sh(f"cat /data/local/tmp/documento.pdf > '{ESCANEOS}/{archivo}'")  # lo que adb deja ahí directo, en Android 11 la app no lo ve
    if API > 30:  # antes lo pone Android solo
        sh(f"chown -R $(stat -c %u /data/data/{APP}/files):1078 /data/media/0/Android/data/{APP}/files; chmod -R u+rwX,g+rwX /data/media/0/Android/data/{APP}/files")  # 1078: ext_data_rw
    ahora = round(time.time() * 1000)
    base_de_notas(f"INSERT INTO notes(id, title, body, scans, created, updated) VALUES({ahora}, '{titulo}', '', '{len(paginas)}' || char(9) || '{archivo}', {ahora}, {ahora})")
    time.sleep(1)


def parte_lectura():
    """Lee los documentos dentro del teléfono, y se busca por lo que dicen."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    nota_con_pdf("Luz", "Escaneo 2026-12-01.pdf", ["Comisión Federal de Electricidad", "Recibo de energía eléctrica", "Total a pagar: 1,250.00 pesos", "Fecha límite: 15 de enero"], ["Consumo de los últimos meses", "Noviembre 310 kWh"])
    nota_con_pdf("Hoja en blanco", "Blanco.pdf", [" "])
    sh(f"echo no-es-un-pdf > {ESCANEOS}/Roto.pdf")
    base_de_notas("INSERT INTO notes(id, title, body, scans, created, updated) VALUES(1766600000001, 'Archivo roto', '', '0' || char(9) || 'Roto.pdf', 1766600000001, 1766600000001)")
    reiniciar()
    paso("documentos", lambda: a_las_notas(DOCUMENTOS), lambda: busca("Escaneo 2026-12-01.pdf"))
    leidos = espera_a(lambda: base_de_notas("SELECT count(*) FROM documents WHERE state > 0") == "3", 90)
    estados = base_de_notas("SELECT name || ':' || state || ':' || pages FROM documents ORDER BY name")
    comprobar("leyó los tres: uno con texto, uno vacío y uno dañado", leidos and estados == "Blanco.pdf:2:1\nEscaneo 2026-12-01.pdf:1:2\nRoto.pdf:3:0", estados)
    texto = base_de_notas("SELECT text FROM documents WHERE name LIKE 'Escaneo%'")
    anotar(f"{parte}: leyó: {texto!r}")
    comprobar("entendió los acentos y los números", all(x in texto for x in ("energía", "1,250.00", "Consumo")), repr(texto))
    paso("documentos-leidos")
    paso("buscar", lambda: toca(BUSCAR, exacto=True, pausa=1.5), lambda: sh("input text 'energia%selectrica'"), lambda: time.sleep(2), lambda: busca("Escaneo 2026-12-01.pdf"))
    comprobar("los demás no salen", not a_la_vista("Blanco.pdf"))
    paso("texto-con-lo-que-se-busco", lambda: toca("Escaneo 2026-12-01.pdf", pausa=2), lambda: busca(("Página 2", "Page 2")))
    paso("agregar-a-la-nota", lambda: toca(MAS, exacto=True), lambda: toca(("Agregar el texto a la nota", "Add text to the note"), pausa=1.5))
    comprobar("el texto quedó en la nota", "energía" in base_de_notas("SELECT body FROM notes WHERE title = 'Luz'"), base_de_notas("SELECT title, body FROM notes"))
    reiniciar()
    paso("buscar-en-notas", lambda: a_las_notas(), lambda: toca(BUSCAR, exacto=True, pausa=1.5), lambda: sh("input text noviembre"), lambda: time.sleep(2), lambda: busca("Luz", exacto=True))
    atras(1)
    atras(1.5)
    paso("cambiar-nombre", lambda: toca(DOCUMENTOS, exacto=True, pausa=1.5), lambda: toca("Escaneo 2026-12-01.pdf", largo=True, pausa=1.5), lambda: toca(("Cambiar nombre", "Rename"), exacto=True, pausa=2), lambda: escribir("Recibo de diciembre"))
    paso("nombre-cambiado", lambda: toca(("Guardar", "Save", "GUARDAR", "SAVE"), exacto=True, abajo=True, pausa=2), lambda: busca("Recibo de diciembre.pdf"))
    comprobar("cambió el archivo y la nota, y no lo volvió a leer", "Recibo de diciembre.pdf" in sh(f"ls {ESCANEOS}") and "Recibo de diciembre.pdf" in base_de_notas("SELECT scans FROM notes WHERE title = 'Luz'") and base_de_notas("SELECT state FROM documents WHERE name = 'Recibo de diciembre.pdf'") == "1", sh(f"ls {ESCANEOS}") + base_de_notas("SELECT name, state FROM documents"))
    paso("sin-texto", lambda: toca("Blanco.pdf", largo=True, pausa=1.5), lambda: toca(("Ver el texto", "View text"), exacto=True, pausa=2), lambda: busca(("No se encontró texto", "No text was found")))
    atras(2)
    paso("ir-a-la-nota", lambda: toca("Recibo de diciembre.pdf", largo=True, pausa=1.5), lambda: toca(("Ir a la nota", "Go to the note"), exacto=True, pausa=2), lambda: busca("Luz", exacto=True))
    paso("menu-del-documento", lambda: toca("Recibo de diciembre.pdf", largo=True, pausa=1.5), lambda: busca(("Ver el texto", "View text"), exacto=True))
    paso("borrar-documento", lambda: toca(("Eliminar", "Delete"), exacto=True, pausa=2), lambda: toca(("Eliminar", "Delete", "ELIMINAR", "DELETE"), exacto=True, abajo=True, pausa=2))
    comprobar("se borró el archivo y lo que se leyó en él; la nota sigue con su texto", "diciembre" not in sh(f"ls {ESCANEOS}") and base_de_notas("SELECT count(*) FROM documents") == "2" and "energía" in base_de_notas("SELECT body FROM notes WHERE title = 'Luz' AND scans = ''"), sh(f"ls {ESCANEOS}") + base_de_notas("SELECT title, scans FROM notes"))


ESCANEAR, ESCANEAR_TEXTO, VER_TEXTO = ("Escanear documento", "Scan document"), ("Escanear texto (OCR)", "Scan text (OCR)"), ("Ver el texto", "View text")


def hoja(*renglones):
    """Lo que tiene enfrente la cámara: el siguiente escaneo entrega esta hoja (ver gancho.patch)."""
    adb("push", pdf_con_texto("/tmp/hoja.pdf", renglones), "/data/local/tmp/hoja.pdf")
    archivos = f"/sdcard/Android/data/{APP}/files"
    sh(f"mkdir -p {archivos}; cat /data/local/tmp/hoja.pdf > {archivos}/hoja.pdf")
    if API > 30:
        sh(f"chown -R $(stat -c %u /data/data/{APP}/files):1078 /data/media/0/Android/data/{APP}/files; chmod -R u+rwX,g+rwX /data/media/0/Android/data/{APP}/files")
    sh("setprop debug.feraga.escaneo hoja.pdf")


def elegir_modo(modo):
    """En el menú que sale del botón del escáner. El botón y la primera opción se llaman igual: la opción es la que tiene letras."""
    fin = time.time() + 6
    while time.time() < fin:
        for n in nodos():
            if n["texto"] in modo:
                toca(*centro(n), pausa=4)
                return
        time.sleep(0.6)
    raise LookupError(f"no salió el menú con «{modo[0]}»")


def en_la_nota(i=0):
    """Los documentos y el texto de la nota más nueva."""
    return base_de_notas(f"SELECT replace(scans, char(9), ' '), body FROM notes ORDER BY id DESC LIMIT 1 OFFSET {i}")


def parte_texto():
    """El otro modo del escáner: saca el texto de la hoja en cuanto se escanea, en Notas y en un chat."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    hoja("Contrato de renta", "Depósito: 4,500.00 pesos", "Firma: 3 de enero")
    paso("modos", lambda: toca(ESCANEAR, exacto=True, pausa=1.5), lambda: busca(ESCANEAR_TEXTO, exacto=True))
    paso("texto-en-la-nota", lambda: elegir_modo(ESCANEAR_TEXTO), lambda: busca("Contrato de renta", espera=20))
    comprobar("el texto quedó escrito, para corregirlo", campo(1) == "Contrato de renta\nDepósito: 4,500.00 pesos\nFirma: 3 de enero", repr(campo(1)))
    comprobar("y se guardó junto con el PDF", ".pdf" in en_la_nota() and "Depósito" in en_la_nota(), en_la_nota())
    comprobar("no se ofrece otra vez lo que ya está escrito", not a_la_vista(VER_TEXTO))

    # en la nota abierta se agrega al final
    hoja("Segunda hoja", "Aval: Ana Torres")
    paso("otra-hoja-en-la-misma-nota", lambda: toca(ESCANEAR, exacto=True, pausa=1.5), lambda: elegir_modo(ESCANEAR_TEXTO), lambda: busca("Segunda hoja", espera=20))
    comprobar("se agregó después de lo que había", campo(1).endswith("Firma: 3 de enero\n\nSegunda hoja\nAval: Ana Torres"), repr(campo(1)))
    comprobar("la nota lleva los dos documentos", en_la_nota().count(".pdf") == 2, en_la_nota())
    atras(1.5)

    # el modo de siempre: el PDF, con su texto a un toque
    hoja("Recibo de agua", "Total: 310.00 pesos")
    paso("pdf-en-la-nota", lambda: toca(ESCANEAR, exacto=True, pausa=1.5), lambda: elegir_modo(ESCANEAR), lambda: busca(VER_TEXTO, exacto=True, espera=20))
    comprobar("no escribió nada en la nota", campo(1) in ("", "Escribe aquí…", "Write here…") or "Recibo" not in campo(1), repr(campo(1)))
    paso("su-texto", lambda: toca(VER_TEXTO, exacto=True, pausa=2), lambda: busca("Total: 310.00 pesos"))
    atras(1.5)
    atras(1.5)
    paso("documentos", lambda: toca(DOCUMENTOS, exacto=True, pausa=1.5), lambda: busca(VER_TEXTO, exacto=True))
    paso("texto-desde-la-lista", lambda: toca(VER_TEXTO, exacto=True, pausa=2), lambda: busca("Total: 310.00 pesos"))
    atras(1.5)

    hoja(" ")
    paso("hoja-sin-texto", lambda: toca(ESCANEAR, exacto=True, pausa=1.5), lambda: elegir_modo(ESCANEAR_TEXTO), lambda: busca(("No se encontró texto", "No text found"), exacto=True, espera=20))
    paso("queda-el-pdf", lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: busca(".pdf"))
    anotar(f"{parte}: tardó en leer cada hoja, en milisegundos: {lecturas()}")
    comprobar("cada hoja se leyó una sola vez", base_de_notas("SELECT group_concat(state) FROM (SELECT state FROM documents ORDER BY name)") == "1,1,1,2" and len(lecturas()) == 4, base_de_notas("SELECT name, state FROM documents") + f" {lecturas()}")

    # en un chat: el texto queda en el mensaje, sin mandarse
    reiniciar()
    notas_antes, archivos_antes = base_de_notas("SELECT count(*) FROM notes"), sh(f"ls {ESCANEOS}")
    def adjuntar():
        toca(ADJUNTAR, pausa=2.5)
        toca(ARCHIVO, exacto=True, abajo=True, pausa=2.5)
    hoja("Cotización 118", "Vigencia: 15 días")
    paso("chat", lambda: abrir_chat(4), adjuntar, lambda: busca(ESCANEAR_TEXTO))
    paso("texto-en-el-mensaje", lambda: toca(ESCANEAR_TEXTO, pausa=5), lambda: busca("Cotización 118", clase="EditText", espera=20))
    comprobar("está en el campo, listo para corregirlo", campo(0) == "Cotización 118\nVigencia: 15 días", repr(campo(0)))
    comprobar("no dejó el PDF ni una nota", base_de_notas("SELECT count(*) FROM notes") == notas_antes and sh(f"ls {ESCANEOS}") == archivos_antes, sh(f"ls {ESCANEOS}"))
    reiniciar()
    hoja(" ")
    paso("chat-sin-texto", lambda: abrir_chat(5), adjuntar, lambda: toca(ESCANEAR_TEXTO, pausa=5), lambda: busca(("No se encontró texto", "No text found"), exacto=True, espera=20))
    paso("queda-el-pdf-para-mandarlo", lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: busca("Escaneo"))
    reiniciar()
    paso("pdf-en-el-chat", lambda: abrir_chat(5), adjuntar, lambda: toca(ESCANEAR, exacto=True, pausa=4), lambda: busca("Escaneo"))
    sh("cmd uimode night yes")
    reiniciar()
    paso("lista-oscura", lambda: a_las_notas(DOCUMENTOS), lambda: busca(VER_TEXTO, exacto=True))
    paso("nota-oscura", lambda: toca(NOTAS, exacto=True, pausa=1.5), lambda: toca("Contrato de renta", pausa=2), lambda: busca(".pdf"))
    paso("modos-oscuros", lambda: toca(ESCANEAR, exacto=True, pausa=1.5), lambda: busca(ESCANEAR_TEXTO, exacto=True))
    sh("cmd uimode night no")


NOTA_NUEVA = ("Nota nueva", "New note")
EN_EL_MENSAJE, ENVIAR_DOCUMENTO, SU_TEXTO = ("Poner en el mensaje", "Put in the message"), ("Enviar documento", "Send document"), ("Poner su texto en el mensaje", "Put its text in the message")


def parte_enchat():
    """Las notas desde un chat: verlas, poner su texto en el mensaje y mandar sus documentos."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    nota_con_pdf("Cotización", "Cotización 118.pdf", ["Cotización 118", "Vigencia: 15 días"])
    origen = "'9000' || char(9) || '%s' || char(9) || '0' || char(9) || '50' || char(9) || '1766600000' || char(9) || '%s'"
    for i, (titulo, texto, de) in enumerate((("Datos del banco", "Banco Azul, a nombre de Ana", origen % (9001, "Ana Torres")), ("Reglas del grupo", "Avisar antes de las 6", origen % (-8002, "Ventas Bajío")), ("Lista del súper", "Leche y pan", "''"))):
        base_de_notas(f"INSERT INTO notes(id, title, body, scans, created, updated, origin) VALUES({1766600000100 + i}, '{titulo}', '{texto}', '', {1766600000100 + i}, {1766600000100 + i}, {de})")
    reiniciar()
    espera_a(lambda: base_de_notas("SELECT count(*) FROM notes WHERE version != ''") in ("0", "4"), 5)

    def notas_del_chat():
        toca(MAS, exacto=True, pausa=1.5)
        toca(NOTAS, exacto=True, pausa=2.5)
    def en_el_chat():
        """El mensaje a medio escribir, ya de vuelta en el chat."""
        n = busca(None, clase="EditText", espera=8)
        return n["texto"]
    def altura(que):
        return busca(que, exacto=True)["caja"][1]

    paso("menu-del-chat", lambda: abrir_chat(0), lambda: toca(MAS, exacto=True, pausa=1.5), lambda: busca(NOTAS, exacto=True))
    paso("notas-desde-el-chat", lambda: toca(NOTAS, exacto=True, pausa=2.5), lambda: busca("Chat: Ana Torres", exacto=True), lambda: busca(("De este chat", "From this chat"), exacto=True))
    comprobar("las de este chat van primero, y las demás después", altura(("De este chat", "From this chat")) < altura("Datos del banco") < altura(("Las demás", "All others")) < min(altura("Reglas del grupo"), altura("Lista del súper"), altura("Cotización")))
    comprobar("no están los respaldos, que van en la pestaña", not [x for x in (CREAR_RESPALDO,) if a_la_vista(x)])
    arriba = altura(TAREAS)
    paso("opciones", lambda: toca("Datos del banco", exacto=True, pausa=1.5), lambda: busca(EN_EL_MENSAJE, exacto=True), lambda: busca(ABRIR, exacto=True))
    comprobar("sin documentos, no ofrece enviarlos", not a_la_vista(ENVIAR_DOCUMENTO))
    paso("en-el-mensaje", lambda: toca(EN_EL_MENSAJE, exacto=True, pausa=3), lambda: busca("Banco Azul", clase="EditText"))
    comprobar("el texto quedó en el mensaje, sin enviarse", en_el_chat() == "Datos del banco\n\nBanco Azul, a nombre de Ana", repr(en_el_chat()))
    paso("otra-nota-despues", notas_del_chat, lambda: toca("Lista del súper", exacto=True, pausa=1.5), lambda: toca(EN_EL_MENSAJE, exacto=True, pausa=3), lambda: busca("Leche y pan", clase="EditText"))
    comprobar("se agregó después de lo que había", en_el_chat() == "Datos del banco\n\nBanco Azul, a nombre de Ana\n\nLista del súper\n\nLeche y pan", repr(en_el_chat()))

    # leerla completa, y de ahí al mensaje
    reiniciar()
    paso("nota-abierta", lambda: abrir_chat(2), notas_del_chat, lambda: toca("Lista del súper", exacto=True, pausa=1.5), lambda: toca(ABRIR, exacto=True, pausa=2.5), lambda: busca("Leche y pan", clase="EditText"))
    paso("menu-de-la-nota", lambda: toca(MAS, exacto=True, pausa=1.5), lambda: busca(EN_EL_MENSAJE, exacto=True))
    paso("de-la-nota-al-mensaje", lambda: toca(EN_EL_MENSAJE, exacto=True, pausa=3), lambda: busca("Lista del súper\n\nLeche y pan", clase="EditText"))
    comprobar("se cerraron la nota y la lista", len([n for n in nodos() if n["clase"] == "EditText"]) == 1 and not a_la_vista(("Chat: Luis Herrera",)))
    paso("atras-sale-a-los-chats", lambda: atras(1), lambda: a_la_vista(CHATS) or atras(1.5), lambda: fila(0))

    # sus documentos
    reiniciar()
    paso("documento", lambda: abrir_chat(4), notas_del_chat, lambda: toca("Cotización", exacto=True, pausa=1.5), lambda: busca(ENVIAR_DOCUMENTO, exacto=True))
    paso("pregunta-antes", lambda: toca(ENVIAR_DOCUMENTO, exacto=True, pausa=1.5), lambda: busca("Sofía Ruiz"), lambda: busca("Cotización 118.pdf"))
    paso("cancelar", lambda: toca(CANCELAR, exacto=True, pausa=1.5), lambda: busca("Chat: Sofía Ruiz", exacto=True))
    paso("enviado", lambda: toca("Cotización", exacto=True, pausa=1.5), lambda: toca(ENVIAR_DOCUMENTO, exacto=True, pausa=1.5), lambda: toca(("Enviar", "Send"), exacto=True, pausa=4), lambda: busca("Cotización 118.pdf", espera=10), lambda: busca(None, clase="EditText"))
    comprobar("salió una sola vez", len([n for n in nodos() if "Cotización 118.pdf" in n["texto"] + n["desc"]]) == 1, str([n["texto"] + n["desc"] for n in nodos() if "Cotización" in n["texto"] + n["desc"]]))
    comprobar("la nota conserva su documento", "Cotización 118.pdf" in sh(f"ls {ESCANEOS}"), sh(f"ls {ESCANEOS}"))
    espera_a(lambda: base_de_notas("SELECT count(*) FROM documents WHERE state = 1") == "1", 60)
    paso("texto-del-documento", notas_del_chat, lambda: toca(DOCUMENTOS, exacto=True, pausa=1.5), lambda: toca("Cotización 118.pdf", exacto=True, pausa=1.5), lambda: busca(SU_TEXTO, exacto=True))
    paso("su-texto-en-el-mensaje", lambda: toca(SU_TEXTO, exacto=True, pausa=3), lambda: busca("Vigencia", clase="EditText"))
    comprobar("es el del documento", en_el_chat() == "Cotización 118\nVigencia: 15 días", repr(en_el_chat()))

    # con un borrador en Mensajes guardados, que al regresar se vuelve a poner en su lugar
    reiniciar()
    def guardados():
        enlace("tg://openmessage?user_id=9000", pausa=4)
        busca(None, clase="EditText")
    paso("mensajes-guardados", guardados, lambda: escribir("hola"), notas_del_chat, lambda: toca("Lista del súper", exacto=True, pausa=1.5), lambda: toca(EN_EL_MENSAJE, exacto=True, pausa=3), lambda: busca("Leche y pan", clase="EditText"))
    comprobar("no se perdió lo que ya estaba escrito", en_el_chat() == "hola\n\nLista del súper\n\nLeche y pan", repr(en_el_chat()))

    # donde no se puede escribir
    reiniciar()
    def abrir_canal():
        """Según cuáles se movieron con lo que se mandó, está un lugar más arriba o más abajo."""
        for i in (4, 3, 5):
            toca(*fila(i), pausa=3)
            if any("Noticias de Morelia" in x for n in nodos() for x in (n["texto"], n["desc"])):
                return
            atras(2)
        raise LookupError("no se encontró el canal")
    paso("canal", abrir_canal, notas_del_chat, lambda: busca("Chat: Noticias de Morelia", exacto=True),  # con lo que se le mandó, Sofía ya pasó arriba de él
          lambda: toca("Lista del súper", exacto=True, pausa=2.5), lambda: busca("Leche y pan", clase="EditText"))
    comprobar("se abre la nota sin ofrecer lo que no se puede", not a_la_vista(EN_EL_MENSAJE))

    # desde Adjuntar, y una nota nueva
    reiniciar()
    paso("desde-adjuntar", lambda: abrir_chat(1), lambda: toca(ADJUNTAR, pausa=2.5), lambda: toca(ARCHIVO, exacto=True, abajo=True, pausa=2.5, espera=12), lambda: busca(("El texto de una nota o sus documentos", "The text of a note or its documents"), espera=12))
    paso("notas-desde-adjuntar", lambda: toca(("El texto de una nota o sus documentos", "The text of a note or its documents"), pausa=3), lambda: busca("Chat: Familia Torres", exacto=True))
    comprobar("la barra no tapa lo primero de la lista", altura(TAREAS) == arriba, f"{altura(TAREAS)} en vez de {arriba}")
    paso("nota-nueva", lambda: toca(NOTA_NUEVA, exacto=True, pausa=2.5), lambda: escribir("Traer hielo", 1), lambda: atras(1), lambda: a_la_vista("Chat: Familia Torres") or atras(1.5), lambda: busca("Traer hielo"))
    paso("de-vuelta-al-chat", lambda: atras(2), lambda: busca(None, clase="EditText"), lambda: busca("Familia Torres"))
    paso("buscar", notas_del_chat, lambda: toca(BUSCAR, exacto=True, pausa=1.5), lambda: sh("input text hielo"), lambda: time.sleep(2), lambda: busca("Traer hielo"))
    comprobar("las demás no salen", not a_la_vista("Lista del súper"))

    sh("cmd uimode night yes")
    reiniciar()
    paso("oscuras", lambda: abrir_chat(0), notas_del_chat, lambda: busca("Chat: Ana Torres", exacto=True))
    paso("opciones-oscuras", lambda: toca("Cotización", exacto=True, pausa=1.5), lambda: busca(ENVIAR_DOCUMENTO, exacto=True))
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    paso("angostas", lambda: abrir_chat(0), notas_del_chat, lambda: busca("Chat: Ana Torres"))
    sh("wm density reset")


def parte_tableta():
    """En una tableta la app se parte en dos: los chats a la izquierda, y lo que se abre a la derecha."""
    global DPI, ANCHO, ALTO
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    nota_con_pdf("Cotización", "Cotización 118.pdf", ["Cotización 118", "Vigencia: 15 días"])
    nota_nueva("Lista del súper")
    de_antes, DPI = DPI, ANCHO * 160 // 800
    sh(f"wm density {DPI}")
    def chat(i):
        toca(ANCHO * 0.15, fila(i)[1], pausa=3)
    def a_la_derecha(que, pausa=2.5):
        n = [x for x in nodos() if (x["texto"] in que or x["desc"] in que) and centro(x)[0] > ANCHO * 0.42]
        if not n:
            raise LookupError(f"no está a la derecha {que}")
        toca(*centro(n[0]), pausa=pausa)
    def en_ajustes(que, *senal):
        reiniciar()
        toca(AJUSTES, exacto=True, abajo=True, pausa=2.5)
        toca(*hasta(que), pausa=2.5)
        busca(senal, exacto=True)
    def en_notas(seccion=None):
        reiniciar()
        a_las_notas(seccion)
    try:
        for cual in ("", "-acostada"):
            if cual:
                ANCHO, ALTO = ALTO, ANCHO
                sh(f"wm size {ANCHO}x{ALTO}")
                time.sleep(4)
            paso("chats" + cual, reiniciar)
            paso("notas" + cual, en_notas, lambda: busca("Cotización", exacto=True))
            paso("nota" + cual, lambda: toca("Cotización", exacto=True, pausa=2.5), lambda: busca(None, clase="EditText"))
            paso("documento" + cual, lambda: toca("Cotización 118.pdf", pausa=4))
            paso("tareas" + cual, lambda: en_notas(TAREAS), lambda: toca(TAREA_NUEVA, exacto=True, pausa=2.5))
            paso("documentos" + cual, lambda: en_notas(DOCUMENTOS), lambda: busca("Cotización 118.pdf"))
            paso("navegador" + cual, reiniciar, lambda: toca(NAVEGADOR, exacto=True, abajo=True, pausa=3), lambda: busca(DIRECCION))
            paso("premium" + cual, lambda: en_ajustes((PREMIUM,), "Lo que lleva Premium", "What Premium includes"))
            paso("chat" + cual, reiniciar, lambda: chat(0), lambda: busca(None, clase="EditText"))
            paso("adjuntar" + cual, lambda: toca(ADJUNTAR, pausa=2.5), lambda: toca(ARCHIVO, exacto=True, abajo=True, pausa=3))
            reiniciar()
            paso("notas-en-el-chat" + cual, lambda: chat(0), lambda: a_la_derecha(MAS, 1.5), lambda: a_la_derecha(NOTAS), lambda: busca("Chat: Ana Torres", exacto=True))
            paso("opciones" + cual, lambda: toca("Lista del súper", exacto=True, abajo=True, pausa=1.5), lambda: busca(EN_EL_MENSAJE, exacto=True))
            paso("en-el-mensaje" + cual, lambda: toca(EN_EL_MENSAJE, exacto=True, pausa=3), lambda: busca("texto secreto", clase="EditText"))
        sh("wm size reset")
        ANCHO, ALTO = min(ANCHO, ALTO), max(ANCHO, ALTO)
        time.sleep(4)
        paso("ayuda", lambda: en_ajustes(AYUDA, *AYUDA))
        paso("copia", en_notas, a_la_copia, lambda: busca(CONECTAR))
        paso("sin-cuenta", lambda: sh(f"am force-stop {APP}; pm clear {APP}"), en_espanol, lambda: sh("setprop debug.feraga.vacia si"), lambda: abrir(9))
        sh("setprop debug.feraga.vacia no")
    finally:
        sh("wm size reset; wm density reset")
        DPI, ANCHO, ALTO = de_antes, min(ANCHO, ALTO), max(ANCHO, ALTO)


def parte_ubicacion():
    """Mandar dónde está uno. Sin la clave de Google Maps, el mapa sale en blanco."""
    con_permisos_de_raiz()
    con_conexion()
    sh("cmd location set-location-enabled true; settings put secure location_mode 3")
    subprocess.run(["adb", "emu", "geo", "fix", "-101.1949", "19.7026"], capture_output=True, timeout=30)
    time.sleep(6)
    reiniciar(conservar=False)
    reiniciar()
    adb("logcat", "-c")
    paso("mapa", lambda: abrir_chat(1), lambda: toca(ADJUNTAR, pausa=2.5), lambda: toca(("Ubicación", "Location"), exacto=True, abajo=True, pausa=15))
    anotar(f"{parte}: dice: " + " · ".join(x for n in nodos() for x in (n["texto"], n["desc"]) if x)[:600])
    anotar(f"{parte}: Google Maps: " + " | ".join(sorted(set(x[:200] for x in re.findall(r"Google (?:Android )?Maps[^\n]*|Authorization failure[^\n]*|API_KEY[^\n]*", adb("logcat", "-d", limite=60))))[:6]))
    sin_conexion()


def parte_formato():
    """Los títulos y las tablas en un mensaje piden el Premium de Telegram: se ofrece quitarlos, pero no comprarlo."""
    reiniciar(conservar=False)
    reiniciar()
    paso("campo", lambda: abrir_chat(1), lambda: toca(None, clase="EditText"), lambda: sh("input text Aviso"), lambda: [sh("input keyevent 66") for _ in range(3)], lambda: sh("input text renglon"), lambda: time.sleep(2))
    paso("editor", lambda: toca("Rich Editor", exacto=True, pausa=3))
    anotar(f"{parte}: en el editor: " + " · ".join(x for n in nodos() for x in (n["texto"], n["desc"]) if x)[:600])
    # lo que dicen esos menús no lo ven los servicios de accesibilidad: se tocan por su lugar, arriba del botón
    x, y = centro(busca("Text style", exacto=True))
    paso("tipos-de-texto", lambda: toca(x, y, pausa=2))
    paso("titulos", lambda: toca(x - dp(40), y - dp(290), pausa=2))
    paso("titulo", lambda: toca(x - dp(40), y - dp(200), pausa=2))
    paso("no-se-manda-asi", lambda: toca(("Enviar", "Send"), exacto=True, abajo=True, pausa=2.5), lambda: busca("Remove Formatting", exacto=True))
    comprobar("no ofrece comprar nada", not a_la_vista(("Subscribe to Premium",)))
    paso("sin-formato", lambda: toca("Remove Formatting", exacto=True, abajo=True, pausa=2.5))
    comprobar("se quitó el formato y se quedó el texto", any(n["texto"].startswith("Av") for n in nodos()) and not a_la_vista("Remove Formatting"))


def con_chrome():
    """Que el navegador del teléfono virtual abra las páginas sin su bienvenida."""
    sh("echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line; am set-debug-app --persistent com.android.chrome; am force-stop com.android.chrome")


def de_chrome():
    """Atrás, hasta la app. La primera vez, Chrome enseña una ayuda y el primer «atrás» la quita."""
    for _ in range(3):
        atras(2.5)
        if APP in al_frente():
            return
    raise LookupError(f"no se regresó a la app: {al_frente()}")


def charla(quien=9006, pausa=4):
    enlace(f"tg:openmessage?user_id={quien}", pausa)


def en_el_enlace(que, largo=False, pausa=3, mas=0):
    """Toca un enlace de la charla, por su lugar en el renglón: aparte del mensaje no todos los teléfonos lo dicen."""
    n = [x for x in nodos() if que in x["texto"] and x["caja"][2] - x["caja"][0] > dp(200)]
    if not n:
        raise LookupError(f"no está el mensaje con «{que}»: " + " | ".join(x["texto"] for x in nodos() if x["texto"])[:300])
    toca(n[-1]["caja"][0] + dp({PLAIN: 175, AQUI_: 166, CORREO_: 159}[que] + mas), centro(n[-1])[1], largo=largo, pausa=pausa)


def escoger_como_se_abren(como):
    """En Ajustes → Chats, qué pasa al tocar un enlace."""
    enlace("tg://settings/chat/browser", 3)
    toca(*hasta(AL_TOCAR), pausa=1.5)
    captura("escoger")
    toca(como, exacto=True, abajo=True, pausa=1.5)
    busca(como, exacto=True)


def en_chrome(pestana=True):
    """Lo que está delante es el navegador del teléfono, encima de la app o aparte."""
    delante = al_frente()
    comprobar("se abrió con el navegador del teléfono" + (", encima del chat" if pestana else ", como otra app"), "chrome" in delante and ("CustomTab" in delante) == pestana or API >= 37 and "Resolver" in delante, delante)  # el de pruebas automáticas no trae navegador


def esconder_teclado():
    for _ in range(3):
        fuera = sh("dumpsys input_method | grep -m1 -o 'mInputShown=true'").strip()
        anotar(f"{parte}: teclado {'fuera' if fuera else 'escondido'}")
        if not fuera:
            return
        atras(2)


PLAIN, AQUI_, CORREO_ = "http://localhost:8123/segunda", "aquí", "carlos@ejemplo.mx"
AL_TOCAR = ("Al tocar un enlace", "When you tap a link")
ENCIMA_, EN_EL_NUESTRO, APARTE = ("Encima del chat", "Over the chat"), ("En el Navegador de FERAGA", "In FERAGA’s Browser"), ("En la app de tu navegador", "In your browser app")
ABRIR_EN_EL_NUESTRO, ABRIR_APARTE = ("Abrir en el Navegador", "Open in the Browser tab"), ("Abrir en la app de tu navegador", "Open in your browser app")


def parte_enlaces():
    """Los enlaces de los mensajes: con qué se abren al tocarlos y al dejarlos presionados, con Premium y sin él."""
    global DPI
    encender_sitio()
    con_chrome()
    reiniciar(conservar=False)
    reiniciar()
    en_la_charla = lambda: (busca("Carlos Méndez", exacto=True), busca(None, clase="EditText"))
    paso("charla", charla, en_la_charla)
    paso("al-tocar", lambda: en_el_enlace(PLAIN, pausa=7), en_chrome)
    paso("de-regreso-al-chat", de_chrome, en_la_charla)

    paso("al-dejarlo-presionado", lambda: en_el_enlace(PLAIN, largo=True, pausa=1.5), lambda: busca(ABRIR_EN_EL_NUESTRO, exacto=True))
    comprobar("ya no se ofrece el navegador de Telegram", not a_la_vista(("Open In-App", "Abrir en la app", "Open in Browser")), str([n["texto"] for n in nodos()]))
    paso("encima-del-chat", lambda: toca(ABRIR_EN_EL_NUESTRO, exacto=True, pausa=5), lambda: busca("Es la segunda"))
    comprobar("ocupa el lugar de la barra de pestañas", not a_la_vista(CHATS), "")
    paso("menu-encima", lambda: toca(MAS, exacto=True, pausa=1.5), lambda: busca(("Agregar a accesos", "Add to shortcuts")))
    atras(1.2)
    paso("completa-encima", lambda: menu_de_la_pagina(("Pantalla completa", "Full screen"), 3))
    paso("ya-no-completa", lambda: atras(2), lambda: busca(MAS, exacto=True))
    paso("otra-direccion", lambda: toca("localhost:8123", pausa=1.5), lambda: escribir("http://localhost:8123/"), lambda: sh("input keyevent 66"), lambda: time.sleep(4), lambda: busca("Ver datos", exacto=True))
    pie = lambda: next(n for n in nodos() if n["clase"] == "EditText" and n["caja"][1] > ALTO * 0.3)
    paso("escribir-abajo", lambda: toca(*centro(pie()), pausa=4), lambda: dicho("escribiendo"))
    comprobar("el teclado no tapa el renglón de abajo", centro(pie())[1] < ALTO * 0.72, f"{pie()['caja']} de {ALTO}")
    esconder_teclado()
    paso("atras-en-la-pagina", lambda: atras(3), lambda: busca("Es la segunda"))
    paso("atras-al-chat", lambda: atras(2.5), en_la_charla)
    paso("escondido", lambda: en_el_enlace(AQUI_, largo=True, pausa=1.5), lambda: toca(ABRIR_EN_EL_NUESTRO, exacto=True, pausa=5), lambda: busca("llegó con ?de=aqui"))
    paso("con-la-flecha", lambda: toca(ATRAS_, exacto=True, pausa=2.5), en_la_charla)
    paso("correo", lambda: en_el_enlace(CORREO_, largo=True, pausa=1.5), lambda: busca(ABRIR, exacto=True))
    comprobar("un correo no se abre en el navegador", not a_la_vista(ABRIR_EN_EL_NUESTRO))
    atras(1.5)
    atras(2.5)
    paso("se-quedan-en-la-pestana", lambda: al_navegador(5), lambda: busca("llegó con ?de=aqui"))
    paso("las-dos-abiertas", al_inicio, lambda: busca(PAGINAS, exacto=True), lambda: busca("localhost:8123"), lambda: busca("127.0.0.1:8123"))
    paso("tambien-se-escoge-aqui", lambda: menu_de_la_pagina(AL_TOCAR, 1.5), lambda: busca(EN_EL_NUESTRO, exacto=True))
    atras(1.5)

    # una página de los accesos no se suelta por abrir enlaces de otros sitios
    ir_a("http://localhost:8123/", 5)
    menu_de_la_pagina(("Agregar a accesos", "Add to shortcuts"))
    nacio = time.time() - edad(datos())
    for vez in range(4):
        charla()
        en_el_enlace(AQUI_, largo=True, pausa=1.5)
        toca(ABRIR_EN_EL_NUESTRO, exacto=True, pausa=4)
        toca("127.0.0.1:8123", pausa=1.5)
        escribir(f"http://127.0.0.1:8123/segunda?vez={vez}")
        sh("input keyevent 66")
        time.sleep(3)
    reabrir = lambda: [atras(1.5) for _ in range(6) if not a_la_vista(CHATS)]
    paso("de-los-accesos", reabrir, al_navegador, al_inicio, lambda: toca(*centro([n for n in nodos() if n["texto"] == "Sitio de prueba"][0]), pausa=3), lambda: busca("Ver datos", exacto=True))
    d = datos()
    comprobar("la página de los accesos siguió cargada", abs(time.time() - edad(d) - nacio) < 20, d)

    # siempre en el nuestro
    paso("escoger-el-nuestro", lambda: escoger_como_se_abren(EN_EL_NUESTRO))
    paso("tocar-abre-el-nuestro", charla, lambda: en_el_enlace(PLAIN, pausa=5), lambda: busca("Es la segunda"), lambda: comprobar("sin salir de la app", APP in al_frente(), al_frente()))
    atras(2.5)
    paso("la-otra-forma", lambda: en_el_enlace(PLAIN, largo=True, pausa=1.5), lambda: toca(ABRIR_APARTE, exacto=True, pausa=6), lambda: en_chrome(False))
    abrir(3)
    if API < 37:  # el de pruebas automáticas no gira
        paso("acostado", lambda: en_el_enlace(PLAIN, pausa=4), lambda: girar(1), lambda: busca("Es la segunda"))
        girar(0)
        atras(2)
    # con el plan gratis
    sh("setprop debug.feraga.venta si")
    reiniciar()
    paso("gratis-al-tocar", charla, lambda: en_el_enlace(PLAIN, pausa=7), en_chrome)
    paso("gratis-de-regreso", de_chrome, en_la_charla)
    paso("gratis-presionado", lambda: en_el_enlace(PLAIN, largo=True, pausa=1.5), lambda: busca(("Copiar enlace", "Copiar Enlace", "Copy Link"), exacto=True))
    comprobar("sin Premium no se ofrece nuestro navegador", not a_la_vista(ABRIR_EN_EL_NUESTRO) and not a_la_vista(ABRIR_APARTE))
    atras(1.5)
    paso("gratis-ajuste", lambda: enlace("tg://settings/chat/browser", 3), lambda: toca(*hasta(AL_TOCAR), pausa=1.5), lambda: busca(APARTE, exacto=True))
    comprobar("ni se puede escoger", not a_la_vista(EN_EL_NUESTRO))
    paso("gratis-aparte", lambda: toca(APARTE, exacto=True, pausa=1.5), charla, lambda: en_el_enlace(PLAIN, pausa=6), lambda: en_chrome(False))
    sh("setprop debug.feraga.venta no")

    # en una pantalla grande, la página a la izquierda y el chat a la derecha
    reiniciar()
    escoger_como_se_abren(ENCIMA_)
    de_antes, DPI = DPI, ANCHO * 160 // 800
    en_su_lado = lambda que, izquierda: busca(que) and [n for n in nodos() if que in n["texto"] and (centro(n)[0] < ANCHO * 0.42) == izquierda] or anotar(f"FALTÓ {parte}: «{que}» no está del lado que debe")
    try:
        paso("encima-antes-de-desdoblar", charla, lambda: en_el_enlace(PLAIN, largo=True, pausa=1.5), lambda: toca(ABRIR_EN_EL_NUESTRO, exacto=True, pausa=4), lambda: busca("Es la segunda"))
        sh(f"wm density {DPI}")
        time.sleep(7)
        paso("al-desdoblar", lambda: en_su_lado("Es la segunda", True), lambda: en_su_lado("Carlos Méndez", False))
        paso("a-los-chats", lambda: a_la_vista(CHATS) or time.sleep(3), lambda: toca(CHATS, exacto=True, abajo=True, pausa=2))
        paso("a-un-lado", lambda: en_el_enlace(AQUI_, largo=True, pausa=1.5, mas=10), lambda: toca(ABRIR_EN_EL_NUESTRO, exacto=True, pausa=4), lambda: en_su_lado("llegó con ?de=aqui", True), lambda: en_su_lado("Carlos Méndez", False))
        paso("desde-un-perfil", lambda: enlace("tg://settings/chat/browser", 3), lambda: comprobar("los ajustes salen encima", a_la_vista(AL_TOCAR)))
        paso("tocar-en-grande", lambda: atras(2), lambda: en_el_enlace(PLAIN, pausa=7), en_chrome)
        paso("de-regreso-en-grande", de_chrome, lambda: en_su_lado("Carlos Méndez", False))
    finally:
        sh("wm density reset")
        DPI = de_antes
    time.sleep(6)
    paso("al-doblar", en_la_charla)


def cerrada_por_el_telefono(como, pausa=7):
    """La persona se va a otra app, el teléfono cierra FERAGA de esa manera, y ella regresa."""
    sh("input keyevent 3")
    time.sleep(6)
    antes = sh(f"pidof {APP}").strip()
    if como == "memoria":
        for _ in range(5):  # mientras Android no acaba de esconderla, no la cierra
            sh(f"am kill {APP}")
            time.sleep(2)
            if sh(f"pidof {APP}").strip() != antes:
                break
    elif como == "detenida":
        sh(f"am force-stop {APP}")
    elif como == "quitada":  # de la lista de apps recientes
        tarea = re.search(r"taskId=(\d+): " + re.escape(APP), sh("am stack list"))
        sh(f"am stack remove {tarea[1]}")
    elif como == "tamaño":
        sh(f"wm density {DPI + 24}")
    time.sleep(3)
    ahora = sh(f"pidof {APP}").strip()
    anotar(f"{parte}: cerrada ({como}): el proceso era {antes or '-'} y quedó {ahora or '-'}")
    abrir(pausa)


def memoria(cuando):
    """Lo que ocupa la app con todos sus procesos, y las páginas que dibuja por ella Android System WebView."""
    r = re.findall(r"^\s+([\d,]+)K: (\S*(?:feraga|sandboxed)\S*)", sh("dumpsys meminfo", limite=120).split("Total PSS by OOM adjustment")[0], re.M)
    anotar(f"{parte}: memoria {cuando}: " + ", ".join(f"{q.split('.')[-1][:40] if 'feraga' in q else 'páginas'} {int(m.replace(',', '')) // 1024} MB" for m, q in r))


def parte_regreso():
    """El teléfono cierra la app mientras la persona usa otra. Al volver, todo debe estar donde lo dejó."""
    global DPI
    encender_sitio()
    con_permisos_de_raiz()
    adb("reverse", "tcp:8123", "tcp:8123")
    reiniciar(conservar=False)
    reiniciar()
    time.sleep(5)
    memoria("en los chats")
    en_el_chat = lambda: (busca("Ana Torres", exacto=True, espera=15), busca(None, clase="EditText"))
    maneras = ("memoria", "detenida", "tamaño")
    for como in maneras:
        reiniciar()
        paso(f"chat-antes-{como}", lambda: abrir_chat(0), en_el_chat)
        paso(f"chat-{como}", lambda: cerrada_por_el_telefono(como), en_el_chat, lambda: comprobar("y sin sacar el teclado", busca(None, clase="EditText")["caja"][1] > ALTO * 0.75))
        sh("wm density reset")
    paso("se-puede-salir", reiniciar, lambda: abrir_chat(0), lambda: cerrada_por_el_telefono("detenida"), en_el_chat, lambda: atras(2), lambda: busca(CHATS, exacto=True))
    for como in maneras:
        reiniciar()
        paso(f"navegador-antes-{como}", al_navegador, al_inicio, lambda: ir_a("http://localhost:8123/"), lambda: busca("Ver datos", exacto=True))
        if como == "memoria":
            memoria("con una página")
        paso(f"navegador-{como}", lambda: cerrada_por_el_telefono(como), lambda: busca("Ver datos", exacto=True))
        sh("wm density reset")
    reiniciar()
    paso("nota-antes", a_las_notas, lambda: nota_nueva("Lista del súper"), lambda: time.sleep(2))
    for como in ("memoria", "detenida"):
        reiniciar()
        paso(f"nota-{como}", a_las_notas, lambda: toca("Lista del súper", exacto=True, pausa=2), lambda: cerrada_por_el_telefono(como), lambda: busca("Lista del súper", clase="EditText"))
        paso(f"de-la-nota-a-la-lista-{como}", lambda: atras(1), lambda: a_la_vista(NOTA_NUEVA, 2) or atras(1.5), lambda: busca(NOTA_NUEVA, exacto=True))
    reiniciar()
    paso("pagina-encima-antes", charla, lambda: en_el_enlace(PLAIN, largo=True, pausa=1.5), lambda: toca(ABRIR_EN_EL_NUESTRO, exacto=True, pausa=4), lambda: busca("Es la segunda"))
    paso("pagina-encima", lambda: cerrada_por_el_telefono("detenida"), lambda: busca("Es la segunda"))
    paso("debajo-esta-el-chat", lambda: atras(2.5), lambda: busca("Carlos Méndez", exacto=True))

    # si cambia el modo oscuro, y con él el ícono automático, la app ni se entera
    reiniciar()
    abrir_chat(0)
    era = sh(f"pidof {APP}").strip()
    sh("input keyevent 3")
    time.sleep(3)
    sh("cmd uimode night yes")
    time.sleep(8)
    paso("se-hizo-de-noche", lambda: abrir(4), en_el_chat, lambda: comprobar("no se cerró por cambiar el ícono", sh(f"pidof {APP}").strip() == era, era))
    sh("cmd uimode night no")
    time.sleep(3)

    # cuando no hay que regresar
    reiniciar()
    abrir_chat(0)
    if API >= 30:  # antes, Android no dice por qué se cerró
        paso("quitada", lambda: cerrada_por_el_telefono("quitada"), lambda: busca(None, clase="EditText"), lambda: comprobar("si la persona la quitó de las recientes, empieza en los chats", not a_la_vista(("Ana Torres",))))
    reiniciar()
    abrir_chat(0)
    sh("input keyevent 3")
    time.sleep(3)
    sh(f"am force-stop {APP}")
    guardado = f"/data/data/{APP}/shared_prefs/textgram.xml"
    comprobar("queda anotado el chat", "lastPlace" in sh(f"cat {guardado}"), sh(f"cat {guardado}"))
    sh(f"sed 's/&quot;time&quot;:[0-9]*/\\&quot;time\\&quot;:1766600000000/' {guardado} > /data/local/tmp/lugar; cat /data/local/tmp/lugar > {guardado}")  # así el archivo sigue siendo de la app
    anotar(f"{parte}: " + " ".join(re.findall(r'name="lastPlace">[^<]*', sh(f"cat {guardado}"))))
    paso("al-dia-siguiente", lambda: abrir(8), lambda: comprobar("horas después empieza en los chats", not a_la_vista(("Ana Torres",)) and a_la_vista(CHATS)))
    comprobar("se usa una sola vez", "lastPlace" not in sh(f"cat {guardado}"), sh(f"cat {guardado}"))
    abrir_chat(0)
    sh("input keyevent 3")
    time.sleep(3)
    sh(f"am force-stop {APP}")
    paso("por-un-enlace", charla, lambda: time.sleep(4), lambda: busca("Carlos Méndez", exacto=True), lambda: atras(2), lambda: a_la_vista(CHATS) or atras(2), lambda: comprobar("no quedó debajo el otro chat", a_la_vista(CHATS)))  # el primero puede esconder el teclado

    # en una pantalla grande, los dos lados
    de_antes, DPI = DPI, ANCHO * 160 // 800
    sh(f"wm density {DPI}")
    try:
        for como in maneras:
            reiniciar()
            paso(f"dos-antes-{como}", lambda: toca(ANCHO * 0.15, fila(0)[1], pausa=3), en_el_chat, al_navegador, lambda: busca("Es la segunda"))
            paso(f"dos-{como}", lambda: cerrada_por_el_telefono(como), en_el_chat, lambda: busca("Es la segunda"))
            sh(f"wm density {DPI}")
    finally:
        DPI = de_antes
        sh("wm density reset")
    time.sleep(6)

    # mientras no se ve ocupa menos, y las páginas son lo primero que Android puede cerrar
    reiniciar()
    al_navegador(6)
    toca(CHATS, exacto=True, abajo=True, pausa=2)
    sh("input keyevent 3")
    time.sleep(6)
    memoria("recién salida, con una página")
    dibuja = [(x.split()[0], x.split()[1]) for x in sh("ps -A -o PID,NAME").splitlines() if "sandboxed_process" in x]
    anotar(f"{parte}: prioridad para no cerrarse (más es peor): la app {sh(f'cat /proc/$(pidof {APP})/oom_score_adj').strip()}, las páginas " + ", ".join(sh(f"cat /proc/{p}/oom_score_adj").strip() for p, _ in dibuja))
    for p, _ in dibuja:
        sh(f"kill -9 {p}")
    time.sleep(2)
    comprobar("si se cierran las páginas, la app sigue", bool(sh(f"pidof {APP}").strip()))
    sh(f"am send-trim-memory {APP} BACKGROUND")
    time.sleep(3)
    memoria("después de soltar lo que puede")
    paso("vuelve-a-cargar-la-pagina", lambda: abrir(4), lambda: al_navegador(6), lambda: busca("Es la segunda"))

    # la ayuda dice por qué se cerró
    enlace("tg://settings/ask-question")
    paso("se-cierra-sola", lambda: toca(*hasta(("FERAGA se cierra sola", "FERAGA closes by itself")), pausa=2), lambda: busca(("Abrir ajustes", "Open settings"), exacto=True))
    if API >= 30:
        dice = " ".join(n["texto"] for n in nodos())
        comprobar("dice las últimas veces y por qué", re.search("la detuvo el teléfono|the phone stopped it|el teléfono liberó memoria|the phone freed up memory", dice), dice)
        anotar(f"{parte}: Android lo anotó así:\n    " + "\n    ".join(re.findall(r"timestamp=.*|.*reason=.*", sh(f"dumpsys activity exit-info {APP}"))[:16]))
    paso("abre-los-ajustes", lambda: toca(("Abrir ajustes", "Open settings"), exacto=True, pausa=3), lambda: comprobar("abre la información de la app en Android", "settings" in al_frente() or API >= 37, al_frente()))


def parte_desdoblar():
    """Un teléfono que se desdobla con un chat abierto: cambia el tamaño y también la densidad, y Android vuelve a crear la pantalla."""
    global DPI
    reiniciar(conservar=False)
    reiniciar()
    en_el_chat = lambda: (busca("Ana Torres", exacto=True), busca(None, clase="EditText"))
    chico, grande = DPI, ANCHO * 160 // 800
    a_la_derecha = lambda: comprobar("el chat quedó a la derecha", [n for n in nodos() if n["clase"] == "EditText" and n["caja"][0] > ANCHO * 0.4], str([(n["texto"][:20], n["caja"]) for n in nodos()])[:300])
    try:
        paso("doblado", lambda: abrir_chat(0), en_el_chat)
        DPI = grande
        sh(f"wm density {DPI}")
        paso("desdoblado", lambda: time.sleep(7), en_el_chat, a_la_derecha)
        DPI = chico
        sh("wm density reset")
        paso("doblado-otra-vez", lambda: time.sleep(7), en_el_chat)
        sh("input keyevent 3")
        time.sleep(3)
        DPI = grande
        sh(f"wm density {DPI}")
        paso("desdoblado-en-otra-app", lambda: time.sleep(4), lambda: abrir(7), en_el_chat, a_la_derecha)
        sh("input keyevent 3")
        time.sleep(3)
        DPI = chico
        sh("wm density reset")
        paso("doblado-en-otra-app", lambda: time.sleep(4), lambda: abrir(7), en_el_chat)
    finally:
        DPI = chico
        sh("wm density reset")


def parte_guardado():
    """Con el teléfono lleno se avisa y no se pierde lo escrito. Y una nota enorme no impide abrir las demás."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    base_de_notas("INSERT INTO notes(id, title, body, scans, created, updated) VALUES(1766600000100, 'Pendientes', 'Llamar', '', 1766600000100, 1766600000100)")
    reiniciar()
    AVISO, escrito = ("No se pudo guardar", "Couldn’t save"), []
    cuerpo = lambda: base_de_notas("SELECT body FROM notes WHERE id = 1766600000100")
    paso("nota-abierta", a_las_notas, lambda: toca("Pendientes", exacto=True, pausa=2.5), lambda: busca("Llamar", clase="EditText"))
    sh("setprop debug.feraga.lleno si")
    paso("avisa-que-no-se-guardo", lambda: toca("Llamar", clase="EditText", pausa=1), lambda: sh("input keyevent 123; input text '%sa%sAna'"), lambda: busca(AVISO, exacto=True, espera=10))
    paso("se-puede-seguir", lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: escrito.append(busca("Llamar a", clase="EditText")["texto"]))
    comprobar("todavía no está guardada", cuerpo() == "Llamar" and escrito, repr(cuerpo()))
    sh("setprop debug.feraga.lleno no")
    paso("sigue-en-la-lista", lambda: atras(1), lambda: a_la_vista(NOTA_NUEVA, 2) or atras(1.5), lambda: busca(NOTA_NUEVA, exacto=True), lambda: busca(escrito[0]))
    comprobar("al haber espacio se guarda sola", espera_a(lambda: cuerpo() in escrito, 10, 1), repr(cuerpo()))

    # más de 3 MB en un renglón: Android no lo puede leer de una vez
    enorme = "replace(hex(zeroblob(400000)), '00', 'añ😀z')"
    sh(f"am force-stop {APP}")
    base_de_notas(f"INSERT INTO notes(id, title, body, scans, created, updated) VALUES(1766600000200, 'Enorme', {enorme}, '', 1766600000200, 1766600000200)")
    abrir(9)
    paso("con-una-enorme", a_las_notas, lambda: busca("Pendientes", exacto=True, espera=20), lambda: busca("Enorme", exacto=True))
    espera_a(lambda: base_de_notas("SELECT count(*) FROM notes WHERE version != ''") == "2", 30)
    comprobar("se leyó y se volvió a guardar completa", base_de_notas(f"SELECT version != '' AND body = {enorme} FROM notes WHERE id = 1766600000200") == "1", base_de_notas("SELECT id, length(CAST(body AS BLOB)), version FROM notes"))
    paso("se-abre-otra", lambda: toca("Pendientes", exacto=True, pausa=2.5), lambda: busca("Llamar a", clase="EditText"))


def parte_caida():
    """Un archivo que cierra la app al leerlo: después de dos veces se deja sin leer, y lo demás sigue."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    nota_con_pdf("Bueno", "Bueno.pdf", ["Recibo que se puede leer"])
    time.sleep(1)
    nota_con_pdf("Malo", "Malo.pdf", ["Primera hoja"], ["Segunda hoja"])
    sh("setprop debug.feraga.caida Malo.pdf")
    caidas = lambda: adb("logcat", "-d", "-s", "FERAGA-caida:I", limite=60).count("Malo.pdf")
    for vez in range(1, 6):
        antes = caidas()
        abrir(9)  # siempre: después de un cierre, Android la enciende solo por dentro, sin su pantalla
        try:
            a_las_notas()
        except LookupError:
            pass  # se cerró mientras se buscaba la pestaña
        espera_a(lambda: caidas() > antes or base_de_notas("SELECT count(*) FROM documents WHERE state > 0") == "2", 60)
        time.sleep(3)
        if caidas() == antes:
            break
    comprobar(f"la app se cerró {caidas()} veces y ya no más", caidas() == 2 and bool(sh(f"pidof {APP}").strip()))
    estados = base_de_notas("SELECT name || ':' || state FROM documents ORDER BY name")
    comprobar("el dañado quedó sin leer y el otro se leyó", estados == "Bueno.pdf:1\nMalo.pdf:3", estados)
    comprobar("no quedó nada anotado", "documentPlace" not in sh(f"cat /data/data/{APP}/shared_prefs/textgram.xml"))
    reiniciar()
    paso("documentos", lambda: a_las_notas(DOCUMENTOS), lambda: busca("Malo.pdf"), lambda: time.sleep(5), lambda: busca("Bueno.pdf"))
    comprobar("al abrirla otra vez no se cierra", caidas() == 2)
    sh("setprop debug.feraga.caida ''")


def parte_bienvenida():
    """Lo que ve quien abre la app por primera vez, sin cuenta."""
    sh("setprop debug.feraga.vacia si")
    reiniciar(conservar=False)
    titulos = [("FERAGA",), ("Tus chats de siempre", "Your usual chats"), ("Tus notas", "Your notes"), ("Escáner", "Scanner"), ("Respaldo", "Backup")]
    siguiente = lambda: pagina(ANCHO * 0.9, ANCHO * 0.1, ALTO * 0.6)  # más cerca de la orilla sería «atrás»
    for i, titulo in enumerate(titulos, 1):
        paso(f"pagina-{i}", lambda t=titulo: busca(t, exacto=True))
        siguiente()
    comprobar("después de la última no hay más", a_la_vista(titulos[-1]))
    pagina(ANCHO * 0.1, ANCHO * 0.9, ALTO * 0.6)
    comprobar("también se puede regresar", a_la_vista(titulos[-2]))
    arrastra(ANCHO * 0.55, ALTO * 0.5, ANCHO * 0.75, ALTO * 0.5, 1500, 0)
    captura("entre-dos")
    dice = " ".join(n["texto"] for n in nodos())
    comprobar("no quedó nada de la presentación de Telegram", not re.search(r"delivers messages|free forever|no limits|hacker|cloud-based|entrega los mensajes|gratis para siempre|basado en la nube", dice, re.I), dice)
    sh("cmd uimode night yes")
    reiniciar()
    for i in range(5):
        captura(f"oscura-{i + 1}")
        siguiente()
    paso("entrar", lambda: toca(("Empezar a chatear", "Start Messaging"), exacto=True, pausa=4), lambda: busca(("Tu número de teléfono", "Your phone number", "Número de teléfono", "Phone number")))
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    for i in range(5):
        captura(f"angosta-{i + 1}")
        siguiente()
    sh("wm density reset; setprop debug.feraga.vacia no")


def lecturas():
    """Cuántos milisegundos tardó en leer cada documento."""
    return [int(x) for x in re.findall(r"FERAGA-leer\S*: \d+ paginas en (\d+) ms", adb("logcat", "-d", "-s", "FERAGA-leer:I", limite=60))]


drive = None


def encender_drive():
    """El Google Drive de mentira de drive.py, en http://localhost:8099 también para el teléfono."""
    global drive
    if drive is None or drive.poll() is not None:
        drive = subprocess.Popen([sys.executable, os.path.join(AQUI, "drive.py")], stdout=subprocess.DEVNULL, stderr=open(f"{SALIDA}/drive.txt", "a", encoding="utf-8"))
        time.sleep(1.5)
    adb("reverse", "tcp:8099", "tcp:8099")


def pide_a_drive(que):
    import urllib.request
    with urllib.request.build_opener(urllib.request.ProxyHandler({})).open("http://127.0.0.1:8099/prueba/" + que, timeout=20) as r:
        return json.loads(r.read())


def en_drive(empieza=""):
    return [a[0] for a in pide_a_drive("archivos?cuenta=ana")["archivos"] if a[0].startswith(empieza)]


def a_la_copia():
    toca(MAS, exacto=True)
    toca(COPIA, exacto=True, pausa=2)


COPIAR_AHORA, ESPERAR_WIFI = ("Copiar ahora", "Copy now"), ("Esperar al Wi-Fi", "Wait for Wi-Fi")


def conectar(nueva=True):
    """Desde la pantalla de la copia, hasta que diga que está al día."""
    toca(CONECTAR, exacto=True, pausa=4)
    if nueva:
        escribir(CLAVE)
        escribir(CLAVE, 1)
        toca(("Empezar", "Start"), exacto=True, abajo=True, pausa=6)
    else:
        escribir(CLAVE)
        toca(ABRIR, exacto=True, abajo=True, pausa=6)
    al_dia()


def al_dia():
    """Espera a que la copia esté al día. Hay teléfonos que solo se conectan con la red del celular: ahí pregunta por los documentos."""
    if busca((*AL_DIA, *COPIAR_AHORA), espera=40)["texto"] in COPIAR_AHORA:
        toca(COPIAR_AHORA, exacto=True, pausa=6)
        busca(AL_DIA, espera=40)


def parte_copia():
    """La copia y la sincronización en Google Drive, con un Drive de mentira y otro teléfono que es un programa aparte."""
    sys.path.insert(0, AQUI)
    from otro import Otro
    con_permisos_de_raiz()
    encender_drive()
    sh("setprop debug.feraga.cuenta ana")
    pide_a_drive("fallas?de=0")
    pide_a_drive("negar")
    pide_a_drive("vaciar?cuenta=ana")
    con_conexion()
    time.sleep(6)
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    paso("teléfono-sin-notas", lambda: busca(RECUPERAR_DE_DRIVE))
    nota_nueva("Mi secreto")
    atras(1.5)
    nota_con_pdf("Recibo", "Recibo de luz.pdf", ["Recibo de energía"])
    base_de_notas("INSERT INTO tasks(id, title, body, due, created, updated) VALUES(1766600000005, 'Pagar', 'antes del cinco', (strftime('%s','now') + 864000) * 1000, 1766600000005, 1766600000005)")
    reiniciar()
    a_las_notas()
    paso("pantalla", a_la_copia, lambda: busca(CONECTAR))
    paso("contrasena", lambda: toca(CONECTAR, exacto=True, pausa=4), lambda: escribir("corta"), lambda: toca(("Empezar", "Start"), exacto=True, abajo=True, pausa=1.5))
    atras(1)
    atras(1.5)
    if a_la_vista(CANCELAR):
        toca(CANCELAR, exacto=True)
    paso("conectada", conectar)
    otro = Otro("ana", CLAVE)
    anotar(f"{parte}: en Drive quedó: {', '.join(en_drive())}")
    comprobar("subió la llave, el documento, cómo está este teléfono y la primera copia", [len(en_drive(x)) for x in ("llave", "doc-", "estado-", "copia-")] == [1, 1, 1, 1], str(en_drive()))
    crudo = b"".join(otro.baja(n) for n in en_drive())
    comprobar("nada de eso se puede leer sin la contraseña", not [x for x in (b"secreto", b"%PDF", b"Recibo", b"Pagar") if x in crudo])
    cabeza, renglones = otro.estado(en_drive("estado-")[0])
    cosas = {x["v"].get("title"): x["v"] for x in renglones if x["k"] in "nt"}
    comprobar("con ella, otro programa lee las notas, la tarea y el documento", {"Mi secreto", "Recibo", "Pagar"} <= set(cosas) and otro.lee(otro.nombre_de_documento(cosas["Recibo"]["scans"][0]["hash"])).startswith(b"%PDF"), str(cosas))
    anotar(f"{parte}: este teléfono se llama «{cabeza['name']}»")

    # el otro teléfono cambia una nota, borra otra y agrega una con su documento
    ruta = pdf_con_texto("/tmp/otro.pdf", ["Contrato de renta", "Vigencia 2027"])
    with open(ruta, "rb") as f:
        pdf = f.read()
    import hashlib
    huella = hashlib.sha256(pdf).hexdigest()
    otro.guarda(otro.nombre_de_documento(huella), pdf)
    otro.cambia(cosas["Mi secreto"], body="cambiado en la tablet")
    otro.cambia(cosas["Pagar"], done=round(time.time() * 1000))
    otro.publica([*renglones, otro.nota("Desde la tablet", "hola", scans=[{"file": "Contrato.pdf", "pages": 1, "hash": huella, "size": len(pdf)}], labels=["Casa"]), {"k": "l", "v": {"name": "Casa", "color": 3, "place": 0, "version": "0ab1c2d3:1 @5"}}])
    atras(2)
    paso("llego-lo-del-otro", lambda: busca("Desde la tablet", espera=100))
    comprobar("se juntó lo que cambió el otro teléfono", base_de_notas("SELECT body FROM notes WHERE title = 'Mi secreto'") == "cambiado en la tablet" and base_de_notas("SELECT done > 0 FROM tasks") == "1" and base_de_notas("SELECT color FROM labels WHERE name = 'Casa'") == "3", base_de_notas("SELECT title, body, labels FROM notes"))
    if not espera_a(lambda: "Contrato.pdf" in sh(f"ls {ESCANEOS}"), 30):  # en algunos teléfonos solo se conecta la red del celular
        a_la_copia()
        paso("espera-wifi", lambda: hasta(("1 documento espera a que haya Wi-Fi.", "1 document is waiting for Wi-Fi."), 1))
        toca(("Documentos solo con Wi-Fi", "Documents only over Wi-Fi"), exacto=True, pausa=4)
        atras(1.5)
    comprobar("y bajó su documento", espera_a(lambda: "Contrato.pdf" in sh(f"ls {ESCANEOS}"), 40), sh(f"ls {ESCANEOS}"))

    # se escribe aquí y allá al mismo tiempo
    paso("escribir-aqui", lambda: toca("Mi secreto", exacto=True, pausa=2), lambda: toca(*centro([n for n in nodos() if n["clase"] == "EditText"][1])), lambda: sh("input keyevent 123"), lambda: sh("input text '%saqui'"), lambda: time.sleep(2))
    sin_conexion()
    cosas = {x["v"].get("title"): x["v"] for x in otro.estado("estado-0ab1c2d3")[1] if x["k"] in "nt"}
    con_conexion()
    todo = otro.estado("estado-0ab1c2d3")[1]
    otro.cambia(next(x["v"] for x in todo if x["v"].get("title") == "Mi secreto"), body="escrito alla")
    otro.publica(todo)
    atras(2)
    juntas = espera_a(lambda: "otra versi" in base_de_notas("SELECT group_concat(title) FROM notes") or "other version" in base_de_notas("SELECT group_concat(title) FROM notes"), 110)
    escrito = base_de_notas("SELECT group_concat(body) FROM notes")
    comprobar("si se escribió en los dos, quedan las dos versiones", juntas and "escrito alla" in escrito and "aqui" in escrito, base_de_notas("SELECT title, body FROM notes"))
    paso("las-dos-versiones")

    # lo que se hace aquí llega allá, con la app cerrada enseguida
    nota_nueva("Escrita en el teléfono")
    en_reposo()
    comprobar("lo de aquí sube aunque se cierre la app", espera_a(lambda: any(x["v"].get("title") == "Escrita en el teléfono" for x in otro.estado(en_drive("estado-")[0] if en_drive("estado-")[0] != "estado-0ab1c2d3" else en_drive("estado-")[1])[1]), 100, 8))
    abrir(6)
    if not a_la_vista(NOTAS):  # Android no la había cerrado: sigue abierta la nota
        atras(2)
    a_las_notas()
    paso("telefonos", a_la_copia, lambda: busca("Tablet de Ana"))
    paso("copiar-ahora", lambda: toca(("Hacer una copia ahora", "Back up now"), exacto=True, pausa=5))
    comprobar("la copia a mano se guarda aunque ya hubiera una de hoy", len(en_drive("copia-")) == 2, str(en_drive("copia-")))

    # con los datos del teléfono, los documentos no se suben sin preguntar
    if "false" in re.findall(r'name="wifiOnly" value="(\w+)"', sh(f"cat /data/data/{APP}/shared_prefs/feraga_copia.xml")):
        hasta_arriba(("Hacer una copia ahora", "Back up now"))  # se apagó arriba, si este teléfono solo se conecta con la red del celular
        toca(*hasta(("Documentos solo con Wi-Fi", "Documents only over Wi-Fi"), 1), pausa=4)
    subidos = len(en_drive("doc-"))
    nota_con_pdf("Pesada", "Pesada.pdf", ["Una hoja que espera"])
    sh("svc wifi disable; svc data enable")
    time.sleep(12)
    abrir(9)
    a_las_notas()
    a_la_copia()
    paso("pregunta-por-los-datos", lambda: toca(*hasta_arriba(("Hacer una copia ahora", "Back up now")), pausa=7), lambda: busca(COPIAR_AHORA, exacto=True, espera=15), lambda: busca(ESPERAR_WIFI, exacto=True))
    paso("espera", lambda: toca(ESPERAR_WIFI, exacto=True, pausa=2), lambda: hasta(("1 documento espera a que haya Wi-Fi.", "1 document is waiting for Wi-Fi."), 1))
    comprobar("el documento no se subió", len(en_drive("doc-")) == subidos, str(en_drive("doc-")))
    paso("con-los-datos", lambda: toca(*hasta_arriba(("Hacer una copia ahora", "Back up now")), pausa=7), lambda: toca(COPIAR_AHORA, exacto=True, espera=15, pausa=6))
    comprobar("al aceptar, sí se subió", bool(espera_a(lambda: len(en_drive("doc-")) == subidos + 1, 30)), str(en_drive("doc-")))
    con_conexion()
    time.sleep(8)

    # problemas
    sh("setprop debug.feraga.cuenta no")
    paso("sin-permiso", lambda: toca(("Hacer una copia ahora", "Back up now"), exacto=True, pausa=5), lambda: busca(("Dar permiso otra vez", "Allow access again")))
    sh("setprop debug.feraga.cuenta ana")
    paso("con-permiso", lambda: toca(("Dar permiso otra vez", "Allow access again"), pausa=6), lambda: busca(AL_DIA, espera=20))
    pide_a_drive("negar?motivo=storageQuotaExceeded")
    paso("drive-lleno", lambda: toca(("Hacer una copia ahora", "Back up now"), exacto=True, pausa=5), lambda: busca(("Tu Google Drive está lleno", "Your Google Drive is full")))
    pide_a_drive("negar")
    paso("abajo", lambda: hasta(("Borrar lo que hay en Drive", "Erase what is in Drive"), 1))

    # un teléfono nuevo con la misma cuenta
    reiniciar(conservar=False)
    reiniciar()
    paso("nuevo", lambda: a_las_notas(), lambda: toca(RECUPERAR_DE_DRIVE, exacto=True, pausa=2))
    paso("pide-la-contrasena", lambda: toca(CONECTAR, exacto=True, pausa=4), lambda: escribir("no-es-esta"), lambda: toca(ABRIR, exacto=True, abajo=True, pausa=4), lambda: busca(ABRIR, exacto=True))
    paso("todo-de-vuelta", lambda: escribir(CLAVE), lambda: toca(ABRIR, exacto=True, abajo=True, pausa=8), al_dia)
    titulos = base_de_notas("SELECT group_concat(title) FROM notes")
    comprobar("regresaron las notas, la tarea y los documentos", all(x in titulos for x in ("Recibo", "Desde la tablet", "Escrita en el teléfono")) and base_de_notas("SELECT count(*) FROM tasks") == "1" and espera_a(lambda: "Contrato.pdf" in sh(f"ls {ESCANEOS}") and "Recibo de luz.pdf" in sh(f"ls {ESCANEOS}"), 40), titulos + " " + sh(f"ls {ESCANEOS}"))

    # recuperar de una copia: se borra una nota y regresa
    atras(2)
    paso("borrar-una", lambda: toca("Recibo", exacto=True, largo=True, pausa=1.5), lambda: toca(("Eliminar", "Delete"), exacto=True, pausa=1.5), lambda: toca(("Eliminar", "Delete", "ELIMINAR", "DELETE"), exacto=True, abajo=True, pausa=2))
    comprobar("se borró", "Recibo de luz.pdf" not in sh(f"ls {ESCANEOS}"), sh(f"ls {ESCANEOS}"))
    paso("copias", a_la_copia, lambda: toca(("Recuperar de una copia", "Restore from a backup"), exacto=True, pausa=4))
    paso("que-trae", lambda: toca(("Hoy", "Today", "hoy", "today"), abajo=True, pausa=4), lambda: busca(("Recuperar", "Restore"), exacto=True))
    paso("recuperada", lambda: toca(("Recuperar", "Restore"), exacto=True, abajo=True, pausa=5))
    comprobar("regresó con su documento", "Recibo" in base_de_notas("SELECT group_concat(title, '|') FROM notes").split("|") and espera_a(lambda: "Recibo de luz.pdf" in sh(f"ls {ESCANEOS}"), 40), base_de_notas("SELECT title, scans FROM notes") + sh(f"ls {ESCANEOS}"))

    # lo que hace Android con la app cerrada
    anotar(f"{parte}: trabajos pendientes: " + " · ".join(sorted(set(re.findall(rf"JOB #\S+: \S+ {APP}/mx\.textgram\.cloud\.CloudJob", sh("dumpsys jobscheduler", limite=60))))))
    en_reposo()
    antes = pide_a_drive("nada")["pedidos"]
    sh(f"cmd jobscheduler run -f {APP} 74131")
    comprobar("Android puede hacer la copia con la app cerrada", espera_a(lambda: pide_a_drive("nada")["pedidos"] > antes + 1, 40), sh(f"cmd jobscheduler get-job-state {APP} 74131"))

    # borrar todo desde el otro teléfono
    abrir(6)
    for a in otro.archivos():
        otro.pide("DELETE", f"/drive/v3/files/{a['id']}")
    a_las_notas()
    paso("se-borro-en-otro", a_la_copia, lambda: toca(("Hacer una copia ahora", "Back up now"), exacto=True, pausa=5), lambda: busca(("Se borró la copia", "The backup was erased")))
    comprobar("no se volvió a subir nada", not en_drive(), str(en_drive()))
    paso("otra-vez-sin-conectar", lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: busca(CONECTAR))
    comprobar("las notas siguen aquí", "Recibo" in base_de_notas("SELECT group_concat(title) FROM notes"))

    # sin conexión y con fallas
    reiniciar()
    a_las_notas()
    a_la_copia()
    pide_a_drive("fallas?de=0.3&semilla=5")
    paso("con-fallas", conectar)
    pide_a_drive("fallas?de=0")
    drive.kill()
    drive.wait()
    paso("sin-drive", lambda: toca(("Hacer una copia ahora", "Back up now"), exacto=True, pausa=16), lambda: busca(("Sin conexión a internet", "No internet connection"), espera=40))
    encender_drive()
    sh("cmd uimode night yes")
    reiniciar()
    a_las_notas()
    paso("oscura", a_la_copia)
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    a_las_notas()
    paso("angosta", a_la_copia)
    sh("wm density reset")
    sin_conexion()


def parte_recuperar():
    """Sin Premium, lo que se copió cuando lo había se recupera, y en Drive no cambia nada."""
    con_permisos_de_raiz()
    encender_drive()
    sh("setprop debug.feraga.cuenta ana")
    pide_a_drive("fallas?de=0")
    pide_a_drive("negar")
    for cuenta in ("ana", "beto"):
        pide_a_drive("vaciar?cuenta=" + cuenta)
    con_conexion()
    time.sleep(6)
    reiniciar(conservar=False)
    reiniciar()
    nota_nueva("Mi secreto")
    atras(1.5)
    nota_con_pdf("Recibo", "Recibo de luz.pdf", ["Recibo de energía"])
    base_de_notas("INSERT INTO tasks(id, title, body, due, created, updated) VALUES(1766600000005, 'Pagar', 'antes del cinco', (strftime('%s','now') + 864000) * 1000, 1766600000005, 1766600000005)")
    reiniciar()
    a_las_notas()
    a_la_copia()
    paso("con-premium", conectar)
    antes = sorted(pide_a_drive("archivos?cuenta=ana")["archivos"])

    # un teléfono nuevo, ya sin Premium
    sh("setprop debug.feraga.venta si")
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    paso("desde-el-menu", lambda: toca(MAS, exacto=True), lambda: toca(RECUPERAR_DE_DRIVE, exacto=True, pausa=2.5), lambda: busca(("Si tienes copias en tu Google Drive", "If you have copies in your Google Drive")))
    sh("setprop debug.feraga.cuenta beto")
    paso("cuenta-sin-copias", lambda: toca(CONECTAR, exacto=True, pausa=5), lambda: busca(("Todavía no hay ninguna copia", "There are no backups")))
    toca(ACEPTAR, exacto=True, pausa=1.5)
    comprobar("en esa cuenta no se dejó nada", not pide_a_drive("archivos?cuenta=beto")["archivos"], str(pide_a_drive("archivos?cuenta=beto")))
    sh("setprop debug.feraga.cuenta ana")
    paso("ofrece-la-copia", lambda: toca(CONECTAR, exacto=True, pausa=5), lambda: escribir(CLAVE), lambda: toca(ABRIR, exacto=True, abajo=True, pausa=10), lambda: busca(("Recuperar", "Restore"), exacto=True, espera=30))
    paso("recuperada", lambda: toca(("Recuperar", "Restore"), exacto=True, abajo=True, pausa=6))
    comprobar("regresaron las notas y la tarea", set(base_de_notas("SELECT group_concat(title, '|') FROM notes").split("|")) == {"Mi secreto", "Recibo"} and base_de_notas("SELECT title FROM tasks") == "Pagar", base_de_notas("SELECT title FROM notes"))
    paso("conectada-sin-premium", lambda: a_la_vista(COPIA) or (a_las_notas(), toca(MAS, exacto=True), toca(RECUPERAR_DE_DRIVE, exacto=True, pausa=2.5)), lambda: busca(("Tus copias están en pausa", "Your copies are paused")))
    if not espera_a(lambda: "Recibo de luz.pdf" in sh(f"ls {ESCANEOS}"), 40):  # en algunos teléfonos solo se conecta la red del celular
        paso("documentos-con-los-datos", lambda: toca(*hasta(("Documentos solo con Wi-Fi", "Documents only over Wi-Fi"), 1), pausa=4))
    comprobar("y su documento", espera_a(lambda: "Recibo de luz.pdf" in sh(f"ls {ESCANEOS}"), 40), sh(f"ls {ESCANEOS}"))
    paso("ver-premium", lambda: toca(*hasta_arriba(VER_PREMIUM), pausa=3), lambda: busca(PLAN_GRATIS, exacto=True))
    atras(2)
    atras(2)
    paso("la-tarea-se-ve", lambda: toca(TAREAS, exacto=True, pausa=2), lambda: busca("Pagar", exacto=True))
    nota_nueva("Escrita sin Premium")
    en_reposo()
    time.sleep(25)
    comprobar("lo que se escribe después no se sube, y en Drive no cambió nada", sorted(pide_a_drive("archivos?cuenta=ana")["archivos"]) == antes, str(pide_a_drive("archivos?cuenta=ana")))

    # vuelve a pagar: sigue donde se quedó
    sh("setprop debug.feraga.venta no")
    reiniciar()
    a_las_notas()
    paso("otra-vez-con-premium", a_la_copia, lambda: toca(("Hacer una copia ahora", "Back up now"), exacto=True, pausa=6), al_dia)
    comprobar("al volver a pagar se sube lo que faltaba", len(en_drive("estado-")) == 2 and len(en_drive("copia-")) == 3, str(en_drive()))  # la del otro, la del día y la que se pidió
    sin_conexion()


def parte_google():
    """El permiso de Drive con Google de verdad. En estos teléfonos no hay ninguna cuenta: solo se ve que la app lo pide y que sigue ahí al regresar."""
    con_permisos_de_raiz()
    sh("setprop debug.feraga.cuenta google")
    con_conexion()
    time.sleep(8)
    reiniciar(conservar=False)
    reiniciar()
    a_las_notas()
    paso("antes", a_la_copia, lambda: busca(CONECTAR))
    paso("pedir-permiso", lambda: toca(CONECTAR, exacto=True, pausa=15))
    delante = re.findall(r"(?:topResumedActivity|mResumedActivity)[^\n]*? (\S+/\S+)", sh("dumpsys activity activities", limite=60))
    anotar(f"{parte}: quedó delante {delante[:1]}; dice: " + " · ".join(x for n in nodos() for x in (n["texto"], n["desc"]) if x)[:400])
    for _ in range(4):
        if a_la_vista(CONECTAR):
            break
        if a_la_vista(ACEPTAR):
            toca(ACEPTAR, exacto=True, pausa=2)
        else:
            atras(3)
    paso("de-regreso", lambda: busca(CONECTAR))
    comprobar("la app no se cerró", APP not in adb("logcat", "-d", "-b", "crash"))
    sh("setprop debug.feraga.cuenta ana")
    sin_conexion()


def parte_gratis():
    """Premium ya se vende y la persona no lo tiene: lo de Premium no aparece y lo demás sigue igual. Google Play no contesta."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    nota_nueva("Con Premium")
    atras(1.5)
    a_las_notas()
    etiquetar("Con Premium")
    sh("input text Casa")
    time.sleep(1)
    toca(CREAR, exacto=True, abajo=True, pausa=2)
    sh("setprop debug.feraga.venta si")
    reiniciar()
    paso("sin-navegador", lambda: comprobar("no está la pestaña del navegador", not a_la_vista(NAVEGADOR)))
    paso("notas", lambda: a_las_notas(), lambda: busca("Con Premium"))
    comprobar("no están las tareas ni los documentos", not [x for x in (TAREAS, DOCUMENTOS) if a_la_vista(x)])
    comprobar("la etiqueta que ya tenía sigue a la vista", a_la_vista(("Casa",)))
    paso("menu", lambda: toca(MAS, exacto=True, pausa=1.5), lambda: busca(CREAR_RESPALDO, exacto=True))
    comprobar("el menú solo ofrece lo gratis", not [x for x in (COPIA, ETIQUETAS, ("Ordenar", "Sort")) if a_la_vista(x)] and a_la_vista(RECUPERAR_DE_DRIVE))
    atras(1)
    paso("menu-de-la-nota", lambda: toca("Con Premium", largo=True, pausa=1.5))
    comprobar("no ofrece etiquetar ni archivar", not [x for x in (ETIQUETAS, ARCHIVAR) if a_la_vista(x)])
    atras(1)
    toca(CHATS, exacto=True, abajo=True, pausa=2)
    paso("menu-del-mensaje", lambda: abrir_chat(4), lambda: mensaje("Gracias, me sirvió", pausa=2), lambda: busca(A_NOTAS))
    comprobar("se puede guardar en Notas, pero no crear una tarea", not a_la_vista(CREAR_TAREA))
    atras(1)
    paso("adjuntar", lambda: toca(ADJUNTAR, pausa=2.5), lambda: toca(ARCHIVO, exacto=True, abajo=True, pausa=2.5), lambda: busca(ESCANEAR))
    comprobar("se escanea a PDF, pero no a texto ni ofrece las notas", not a_la_vista(ESCANEAR_TEXTO) and not a_la_vista(("El texto de una nota o sus documentos", "The text of a note or its documents")))
    reiniciar()
    paso("menu-del-chat", lambda: abrir_chat(4), lambda: toca(MAS, exacto=True, pausa=1.5), lambda: busca(("Silenciar", "Mute")))
    comprobar("el chat no ofrece las notas", not a_la_vista(NOTAS))
    hoja("Sin leer")
    reiniciar()
    a_las_notas()
    paso("escanea-sin-preguntar", lambda: toca(ESCANEAR, exacto=True, pausa=5), lambda: busca(".pdf", espera=15))
    comprobar("no lee el documento ni ofrece su texto", not a_la_vista(VER_TEXTO, 3) and base_de_notas("SELECT count(*) FROM documents WHERE state > 0") == "0", base_de_notas("SELECT name, state FROM documents"))
    sh("setprop debug.feraga.venta no")
    reiniciar()
    paso("otra-vez-con-premium", lambda: a_las_notas(), lambda: busca("Casa", exacto=True), lambda: busca(TAREAS, exacto=True))


def avisos_a_la_vista():
    """Los avisos de la app que hay en el teléfono, con su canal, qué tan notorios son y cómo avisan."""
    r = []
    for bloque in sh("dumpsys notification --noredact", limite=60).split("NotificationRecord(")[1:]:
        if f"pkg={APP}" in bloque[:300]:
            titulo = re.search(r"android\.title=\w+ \((.*?)\)", bloque)
            r.append(f"«{titulo[1] if titulo else '?'}» " + " ".join(re.findall(r"(?:importance=\d|channel=\S+|flags=\S+|groupKey=\S+|mGroupAlertBehavior=\S+|groupAlertBehavior=\S+)", bloque[:1500])[:7]))
    return r


def parte_avisos():
    """Mensajes que llegan con la app cerrada a la vista. La segunda vez, como si el teléfono tuviera ColorOS 17."""
    for modo in ("normal", "coloros"):
        sh(f"setprop debug.feraga.coloros {'si' if modo == 'coloros' else 'no'}")
        sh("cmd notification set_dnd off")
        reiniciar(conservar=False)
        reiniciar()
        sh("input keyevent 3")
        time.sleep(3)
        for i, (chat, texto) in enumerate(((9001, "Primer mensaje"), (9003, "Segundo, de otro chat"), (-8001, "Tercero, de un grupo"), (9001, "Cuarto, otra vez del primero")), 1):
            sh(f"am broadcast -n {APP}/mx.textgram.pruebas.MensajeNuevo --el chat {chat} --es texto '{texto}'")
            time.sleep(1.8)
            captura(f"{modo}-{i}")
            time.sleep(7)  # que se esconda antes del siguiente
        for a in avisos_a_la_vista():
            anotar(f"{parte} {modo}: {a}")
        sh("cmd statusbar expand-notifications")
        time.sleep(2)
        captura(f"{modo}-cortina")
        sh("cmd statusbar collapse")
        time.sleep(1)
    sh("setprop debug.feraga.coloros no")


def abrir_iconos():
    """Ajustes → Chats, con el selector de íconos a la vista. Devuelve a qué altura están los íconos."""
    sh(f"am start -a android.intent.action.VIEW -d tg://settings/themes {APP}")
    time.sleep(4)
    for _ in range(12):
        n = [x for x in nodos() if x["texto"] in AZUL and x["caja"][3] < ALTO * 0.88]
        if n:
            return centro(n[0])[1] - dp(42)
        arrastra(ANCHO / 2, ALTO * 0.7, ANCHO / 2, ALTO * 0.45, 400, 0.8)
    raise LookupError("no apareció el selector de íconos")


def elegir_icono(nombre, hacia):
    y = abrir_iconos()
    for _ in range(3):
        if any(n["texto"] in nombre for n in nodos()):  # deslizar de más hacia la derecha regresa a la pantalla anterior
            break
        arrastra(ANCHO * (0.8 if hacia > 0 else 0.25), y, ANCHO * (0.25 if hacia > 0 else 0.8), y, 350)
    toca(nombre, exacto=True, pausa=1.5)


def parte_iconos():
    sh("cmd uimode night no")
    reiniciar()
    paso("para-elegir", abrir_iconos)
    cajon("cajon-claro")
    sh("cmd uimode night yes")
    time.sleep(8)
    cajon("cajon-oscuro")
    paso("morado", lambda: elegir_icono(MORADO, 1))
    cajon("cajon-morado")
    paso("automatico", lambda: elegir_icono(AUTOMATICO, -1))
    sh("cmd uimode night no")
    time.sleep(8)
    cajon("cajon-de-dia-otra-vez")


def parte_oscuro():
    sh("cmd uimode night yes")
    reiniciar(conservar=False)
    reiniciar(historias=True)
    lista(volver=False)  # con historias, jalar de más abre la primera
    reiniciar(historias=True)
    paso("historias", lambda: arrastra(ANCHO / 2, ALTO * 0.3, ANCHO / 2, ALTO * 0.42, 700, 2))
    buscar()
    reiniciar()
    paso("acostado", lambda: girar(1))
    paso("acostado-deslizado", lambda: arrastra(ALTO / 2, ANCHO * 0.6, ALTO / 2, ANCHO * 0.3, 300))
    paso("acostado-busqueda", lambda: toca(("Search Chats", "Buscar chats", "Search", "Buscar"), pausa=3))
    paso("de-pie-otra-vez", atras, atras, lambda: girar(0))
    sh("cmd uimode night no")


# ---------- Premium cuando ya se vende ----------

COMO_SI, ESTADO_DEL_PAGO = ("Como si Premium ya se vendiera", "As if Premium were on sale"), ("Estado del pago", "Payment status")
PLAN_GRATIS, TIENES_PREMIUM, PREMIUM_TERMINO, FALLO_EL_PAGO, CONFIRMANDO = ("Plan gratis", "Free plan"), ("Tienes Premium", "You have Premium"), ("Premium terminó", "Premium ended"), ("Hay un problema con tu pago", "There is a problem with your payment"), ("Confirmando tu compra", "Confirming your purchase")
ES_DE_PREMIUM, VER_PREMIUM, RESTAURAR_COMPRA, BORRAR_NAVEGADOR = ("Es de Premium", "Part of Premium"), ("Ver FERAGA Premium", "See FERAGA Premium"), ("Restaurar compra", "Restore purchase"), ("Borrar datos del navegador", "Clear browsing data")
MENSUAL, POR_MES, POR_ANO = ("Mensual", "Monthly"), ("Suscribirme por $1.00 al mes", "Subscribe for $1.00 per month"), ("Suscribirme por $10.00 al año", "Subscribe for $10.00 per year")
SIMULAR, AVISO_DEL_FINAL = ("Simular el pago", "Simulate the payment"), ("Premium terminó. Tus notas", "Premium ended. Your notes")


def en_premium():
    toca(AJUSTES, exacto=True, abajo=True, pausa=2.5)
    toca(*hasta((PREMIUM,)), pausa=3)


def otra_vez_premium():
    """Sale de la pantalla y vuelve a entrar: es cuando pregunta cómo va el pago."""
    atras(2)
    toca(*hasta((PREMIUM,)), pausa=4)


def hasta_el_principio():
    for _ in range(3):
        arrastra(ANCHO / 2, ALTO * 0.3, ANCHO / 2, ALTO * 0.85, 150, 0.6)
    time.sleep(1)


def estado_del_pago(*cual):
    toca(*hasta(ESTADO_DEL_PAGO, 0.97), pausa=2)
    toca(cual, exacto=True, abajo=True, pausa=3)
    hasta_el_principio()


def proceso():
    return sh(f"pidof {APP}").strip()


def parte_planes():
    """El modo de prueba: como si Premium ya se vendiera. Se compra de mentira, y las funciones aparecen y se quitan sin cerrar la app."""
    con_permisos_de_raiz()
    reiniciar(conservar=False)
    reiniciar()
    nota_nueva("Con etiqueta")
    atras(1.5)
    a_las_notas()
    etiquetar("Con etiqueta")
    sh("input text Casa")
    time.sleep(1)
    toca(CREAR, exacto=True, abajo=True, pausa=2)
    sh(f"am force-stop {APP}")
    base_de_notas("INSERT INTO tasks(id, title, body, due, created, updated) VALUES(1766600000005, 'Pagar la luz', '', (strftime('%s','now') + 200) * 1000, 1766600000005, 1766600000005)")
    reiniciar()
    al_empezar = proceso()
    paso("apagado", en_premium, lambda: hasta(COMO_SI, 0.97))
    paso("encendido", lambda: toca(*hasta(COMO_SI, 0.97), pausa=4), lambda: hasta(ESTADO_DEL_PAGO, 0.97))
    paso("plan-gratis", hasta_el_principio, lambda: busca(PLAN_GRATIS, exacto=True), lambda: busca(("Anual −16%", "Yearly −16%"), exacto=True), lambda: busca(POR_ANO))
    dice = textos_de_la_pagina()
    anotar(f"{parte}: la pantalla dice: " + " · ".join(dice))
    comprobar("antes de comprar dice cuánto, cada cuándo, que se renueva sola, cómo se cancela y que se puede usar gratis", [x for x in dice if all(y in x for y in ("$10.00", "cada año", "se renueva sola", "cancelarla cuando quieras", "gratis, sin suscribirte"))] or [x for x in dice if all(y in x for y in ("$10.00", "every year", "renews automatically", "cancel any time", "for free, without subscribing"))])
    hasta_el_principio()
    paso("mensual", lambda: toca(MENSUAL, exacto=True, pausa=1.5), lambda: busca(POR_MES), lambda: busca(("cada mes", "every month")))
    paso("sin-navegador", lambda: atras(2.5), lambda: busca(("Prueba: Plan gratis", "Test: Free plan"), exacto=True))
    comprobar("se quitó la pestaña del navegador", not a_la_vista(NAVEGADOR))
    paso("notas", lambda: a_las_notas(), lambda: busca("Con etiqueta", exacto=True), lambda: busca("Casa", exacto=True), lambda: busca(TAREAS, exacto=True))
    comprobar("no están los documentos", not a_la_vista(DOCUMENTOS))
    paso("filtra-por-etiqueta", lambda: toca("Casa", exacto=True, pausa=1.5), lambda: busca("Con etiqueta", exacto=True))
    toca("Casa", exacto=True, pausa=1.5)
    paso("etiqueta-cerrada", lambda: toca("Con etiqueta", exacto=True, abajo=True, pausa=2.5), lambda: toca("Casa", exacto=True, pausa=1.5), lambda: busca(ES_DE_PREMIUM, exacto=True))
    paso("ver-premium", lambda: toca(VER_PREMIUM, exacto=True, pausa=3), lambda: busca(PLAN_GRATIS, exacto=True))
    atras(2)
    atras(2)
    paso("tareas", lambda: toca(TAREAS, exacto=True, pausa=2), lambda: busca("Pagar la luz", exacto=True))
    paso("tarea-cerrada", lambda: toca(TAREA_NUEVA, exacto=True, pausa=1.5), lambda: busca(ES_DE_PREMIUM, exacto=True))
    toca(CERRAR, exacto=True, pausa=1.5)
    paso("sin-copia", lambda: toca(MAS, exacto=True), lambda: toca(RECUPERAR_DE_DRIVE, exacto=True, pausa=2.5), lambda: busca(CONECTAR, exacto=True), lambda: busca(VER_PREMIUM, exacto=True))
    atras(2)
    comprobar("el aviso de la tarea llega sin Premium", espera_a(lambda: "Pagar la luz" in sh("dumpsys notification --noredact"), 200, 8), sh(f"dumpsys notification --noredact | grep -c {APP}"))

    paso("compra", en_premium, lambda: toca(POR_ANO, pausa=2), lambda: busca(("Compra de prueba", "Test purchase"), exacto=True))
    paso("arrepentida", lambda: toca(CANCELAR, exacto=True, pausa=2), lambda: busca(PLAN_GRATIS, exacto=True))
    paso("comprada", lambda: toca(POR_ANO, pausa=2), lambda: toca(SIMULAR, exacto=True, pausa=2), lambda: busca(TIENES_PREMIUM, exacto=True), lambda: busca(("Plan anual. Se renueva el", "Yearly plan. It renews on")))
    paso("administrar", lambda: toca(("Administrar o cancelar", "Manage or cancel"), exacto=True, pausa=1.5), lambda: busca(("Aquí se abriría Google Play para cancelar", "Google Play would open here to cancel")))
    toca(ACEPTAR, exacto=True, pausa=1.5)
    paso("con-navegador", lambda: atras(2.5), lambda: busca(("Prueba: Premium anual", "Test: Yearly Premium"), exacto=True), lambda: busca(NAVEGADOR, exacto=True))
    paso("notas-con-premium", lambda: a_las_notas(), lambda: busca(DOCUMENTOS, exacto=True))
    comprobar("todo eso fue sin cerrar la app", al_empezar == proceso(), f"{al_empezar} {proceso()}")

    encender_sitio()
    paso("pagina", al_navegador, lambda: ir_a("http://localhost:8123/"), lambda: busca("Ver datos", exacto=True))
    al_inicio()
    paso("cancelada", en_premium, lambda: estado_del_pago("Cancelado, termina en 3 días", "Canceled, ends in 3 days"), lambda: busca(("Premium hasta el", "Premium until")))
    paso("fallo-el-cobro", lambda: estado_del_pago("Falló el cobro, quedan 3 días", "Payment failed, 3 days left"), lambda: busca(FALLO_EL_PAGO, exacto=True))
    paso("sigue-abierto", lambda: atras(2), lambda: busca(NAVEGADOR, exacto=True), lambda: busca(FALLO_EL_PAGO))
    paso("terminada", en_premium, lambda: estado_del_pago("Terminado", "Ended"), lambda: busca(PREMIUM_TERMINO, exacto=True))
    paso("datos-del-navegador", lambda: hasta(BORRAR_NAVEGADOR))
    paso("sin-navegador-otra-vez", lambda: atras(2), lambda: busca(("Prueba: Plan gratis. Premium terminó", "Test: Free plan. Premium ended"), exacto=True))
    comprobar("al terminarse se quitó el navegador", not a_la_vista(NAVEGADOR))
    paso("pagada-otra-vez", en_premium, lambda: estado_del_pago("Pagado", "Paid"), lambda: busca(TIENES_PREMIUM, exacto=True))
    paso("la-pagina-sigue-ahi", lambda: atras(2), al_navegador, lambda: busca(PAGINAS, exacto=True))

    # se termina con la app cerrada
    sh(f"am force-stop {APP}")
    sh(f"sed -i '/testCase/s/value=.[0-9]./value=\"4\"/' /data/data/{APP}/shared_prefs/feraga_premium.xml")
    paso("se-termino-con-la-app-cerrada", lambda: abrir(2), lambda: busca(AVISO_DEL_FINAL, espera=20))
    comprobar("se quitó el navegador al abrir la app", not a_la_vista(NAVEGADOR))
    time.sleep(3)
    sh("input keyevent 3")
    time.sleep(2)
    paso("lo-dice-una-vez", lambda: abrir(3), lambda: comprobar("el aviso no se repite", not [n for n in nodos() if n["texto"].startswith(AVISO_DEL_FINAL)]))

    sh("cmd uimode night yes")
    reiniciar()
    paso("oscura", en_premium, lambda: busca(PREMIUM_TERMINO, exacto=True))
    sh("cmd uimode night no")
    sh(f"wm density {ANCHO * 160 // 320}")
    reiniciar()
    paso("angosta", en_premium, lambda: busca(PREMIUM_TERMINO, exacto=True))
    sh("wm density reset")
    if API >= 33:
        sh(f"cmd locale set-app-locales {APP} --locales en-US")
        reiniciar()
        paso("en-ingles", en_premium, lambda: busca("Premium ended", exacto=True))
        en_espanol()
    reiniciar()
    paso("se-apaga", en_premium, lambda: toca(*hasta(COMO_SI, 0.97), pausa=4), hasta_el_principio, lambda: busca(("Todo abierto mientras se prueba", "Everything open while it is being tested"), exacto=True))
    paso("todo-como-antes", lambda: atras(2), lambda: busca(NAVEGADOR, exacto=True))


def parte_dosplanes():
    """Con la pantalla partida en dos, el plan cambia sin cerrar el chat del otro lado."""
    global DPI
    reiniciar(conservar=False)
    reiniciar()
    de_antes, DPI = DPI, ANCHO * 160 // 800
    sh(f"wm density {DPI}")
    def del_chat(que):
        return [n for n in nodos() if (n["texto"] in que or n["desc"] in que) and centro(n)[0] > ANCHO * 0.42]
    def en_el_chat():
        busca("Ana Torres", exacto=True)
        busca(None, clase="EditText")
    menu_del_chat = lambda: toca(*centro(del_chat(MAS)[0]), pausa=1.5)
    try:
        reiniciar()
        paso("con-todo", lambda: toca(ANCHO * 0.15, fila(0)[1], pausa=3), en_el_chat, menu_del_chat, lambda: comprobar("el chat ofrece las notas", del_chat(NOTAS)))
        atras(1)
        paso("plan-gratis", en_premium, lambda: toca(*hasta(COMO_SI, 0.97), pausa=4), hasta_el_principio, lambda: busca(PLAN_GRATIS, exacto=True))
        paso("sin-navegador", lambda: atras(2.5), en_el_chat)
        comprobar("se quitó la pestaña del navegador", not a_la_vista(NAVEGADOR))
        paso("el-chat-sin-notas", menu_del_chat, lambda: busca(("Silenciar", "Mute")))
        comprobar("el chat abierto dejó de ofrecer las notas", not del_chat(NOTAS))
        atras(1)
        paso("comprada", en_premium, lambda: toca(POR_ANO, pausa=2), lambda: toca(SIMULAR, exacto=True, pausa=2), lambda: busca(TIENES_PREMIUM, exacto=True))
        paso("con-navegador", lambda: atras(2.5), en_el_chat, lambda: busca(NAVEGADOR, exacto=True))
        paso("el-chat-con-notas", menu_del_chat, lambda: comprobar("el chat abierto volvió a ofrecer las notas", del_chat(NOTAS)))
        atras(1)
    finally:
        sh("wm density reset")
        DPI = de_antes


tienda = None


def encender_tienda():
    """El Google Play de mentira, con el servidor de licencias verdadero, en http://localhost:8098 también para el teléfono."""
    global tienda
    if tienda is None or tienda.poll() is not None:
        tienda = subprocess.Popen(["node", os.path.join(AQUI, "tienda.mjs"), "/tmp/llave.txt"], stdout=subprocess.DEVNULL, stderr=open(f"{SALIDA}/tienda.txt", "a", encoding="utf-8"))
        time.sleep(2.5)
    adb("reverse", "tcp:8098", "tcp:8098")


def pide_a_la_tienda(que="nada"):
    import urllib.request
    with urllib.request.build_opener(urllib.request.ProxyHandler({})).open("http://127.0.0.1:8098/prueba/" + que, timeout=20) as r:
        return json.loads(r.read())


def telefono_nuevo():
    """La app recién instalada, con la llave que comprueba las licencias. En la versión de verdad, la llave va dentro."""
    reiniciar(conservar=False)
    sh(f"am force-stop {APP}")
    adb("push", "/tmp/llave.txt", f"/data/data/{APP}/files/llave.txt")
    sh(f"chown $(stat -c %u:%g /data/data/{APP}/files) /data/data/{APP}/files/llave.txt; chmod 600 /data/data/{APP}/files/llave.txt; restorecon /data/data/{APP}/files/llave.txt")


def salir_y_volver(pausa=6):
    sh("input keyevent 3")
    time.sleep(2)
    abrir(pausa)


def parte_compra():
    """Comprar en Google Play, con una tienda de mentira y el servidor de licencias verdadero: lo que sale bien y lo que sale mal."""
    con_permisos_de_raiz()
    encender_tienda()
    pide_a_la_tienda("olvida")
    telefono_nuevo()
    sh("setprop debug.feraga.venta si")
    reiniciar()
    comprobar("sin pagar, no está el navegador", not a_la_vista(NAVEGADOR))
    paso("ofertas", en_premium, lambda: busca(PLAN_GRATIS, exacto=True), lambda: busca(POR_ANO))
    pide_a_la_tienda("pon?alcomprar=cancelar")
    paso("arrepentida", lambda: toca(POR_ANO, pausa=3), lambda: busca(PLAN_GRATIS, exacto=True), lambda: busca(POR_ANO))
    pide_a_la_tienda("pon?alcomprar=falla")
    paso("falla", lambda: toca(POR_ANO, pausa=3), lambda: busca(("No se hizo la compra", "The purchase was not made"), exacto=True))
    toca(ACEPTAR, exacto=True)
    pide_a_la_tienda("pon?alcomprar=pendiente")
    paso("pago-pendiente", lambda: toca(POR_ANO, pausa=3), lambda: busca(("Pago pendiente", "Payment pending"), exacto=True))
    toca(ACEPTAR, exacto=True)
    atras(2)
    paso("todavia-no", salir_y_volver, lambda: comprobar("mientras no se paga, sigue cerrado", not a_la_vista(NAVEGADOR)))
    pide_a_la_tienda("pon?pagada=si")
    paso("ya-se-pago", salir_y_volver, lambda: busca(NAVEGADOR, exacto=True))
    paso("activa", en_premium, lambda: busca(TIENES_PREMIUM, exacto=True), lambda: busca(("Plan anual. Se renueva el", "Yearly plan. It renews on")))
    comprobar("a Google se le avisó que la compra se recibió", pide_a_la_tienda()["compra"]["reconocida"], str(pide_a_la_tienda()))

    # nuestro servidor no contesta: quien pagó no se queda sin nada
    pide_a_la_tienda("olvida")
    telefono_nuevo()
    reiniciar()
    pide_a_la_tienda("pon?servidor=caido")
    paso("sin-servidor", en_premium, lambda: toca(MENSUAL, exacto=True), lambda: toca(POR_MES, pausa=4), lambda: toca(ACEPTAR, exacto=True, pausa=2), lambda: busca(CONFIRMANDO, exacto=True), lambda: busca(("Confirmar ahora", "Confirm now"), exacto=True))
    comprobar("todavía no se le avisa a Google", not pide_a_la_tienda()["compra"]["reconocida"])
    paso("sigue-sin-servidor", lambda: toca(("Confirmar ahora", "Confirm now"), exacto=True, pausa=4), lambda: toca(ACEPTAR, exacto=True, pausa=1.5), lambda: busca(CONFIRMANDO, exacto=True))
    paso("abierto-mientras", lambda: atras(2), lambda: busca(NAVEGADOR, exacto=True))
    pide_a_la_tienda("pon?servidor=bien")
    paso("confirmada", salir_y_volver, lambda: a_la_vista((PREMIUM,)) or en_premium(), lambda: a_la_vista(TIENES_PREMIUM) or toca(*hasta((PREMIUM,)), pausa=3), lambda: busca(TIENES_PREMIUM, exacto=True), lambda: busca(("Plan mensual. Se renueva el", "Monthly plan. It renews on")))

    # sin nada de internet, y con la licencia cambiada a mano
    pide_a_la_tienda("pon?servidor=caido&tienda=caida")
    reiniciar()
    paso("sin-internet", lambda: busca(NAVEGADOR, exacto=True), en_premium, lambda: busca(TIENES_PREMIUM, exacto=True))
    archivo = f"/data/data/{APP}/shared_prefs/feraga_premium.xml"
    guardada = re.search(r'name="license">([^<]+)<', sh(f"cat {archivo}"))
    comprobar("la licencia se guarda firmada", bool(guardada), sh(f"cat {archivo}"))
    if guardada:
        import base64
        contenido = guardada[1].split(".")[0]
        licencia = json.loads(base64.urlsafe_b64decode(contenido + "=" * (-len(contenido) % 4)))
        anotar(f"{parte}: la licencia dice {licencia}")
        licencia["until"] += 10 ** 12
        otra = base64.urlsafe_b64encode(json.dumps(licencia).encode()).decode().rstrip("=")
        sh(f"am force-stop {APP}; sed -i 's/{contenido}/{otra}/' {archivo}")
        paso("licencia-falsa", lambda: abrir(12), lambda: comprobar("una licencia cambiada a mano no vale", not a_la_vista(NAVEGADOR)))
        paso("no-se-pudo-preguntar", en_premium, lambda: busca(("No se pudo preguntar a Google Play.", "Could not ask Google Play."), espera=20))
        pide_a_la_tienda("pon?servidor=bien&tienda=bien")
        paso("restaurada", lambda: toca(*hasta(RESTAURAR_COMPRA), pausa=4), hasta_el_principio, lambda: busca(TIENES_PREMIUM, exacto=True))
    pide_a_la_tienda("pon?servidor=bien&tienda=bien")

    # lo que cambia con el tiempo
    pide_a_la_tienda("pon?estado=CANCELED&dias=5")
    paso("cancelada", otra_vez_premium, lambda: busca(("Premium hasta el", "Premium until")), lambda: busca(("Seguir con Premium", "Continue with Premium"), exacto=True))
    pide_a_la_tienda("pon?estado=IN_GRACE_PERIOD&dias=2")
    paso("fallo-el-cobro", otra_vez_premium, lambda: busca(FALLO_EL_PAGO, exacto=True), lambda: busca(("Arreglar el pago", "Fix the payment"), exacto=True))
    pide_a_la_tienda("pon?estado=ON_HOLD&dias=20")
    paso("en-pausa", otra_vez_premium, lambda: busca(FALLO_EL_PAGO, exacto=True), lambda: busca(("Premium está en pausa", "Premium is on hold")))
    paso("cerrada-en-pausa", lambda: atras(2), lambda: comprobar("si no se arregló el pago, se cierra", not a_la_vista(NAVEGADOR)))
    pide_a_la_tienda("pon?estado=ACTIVE&dias=30")
    paso("pago-arreglado", en_premium, lambda: busca(TIENES_PREMIUM, exacto=True, espera=15))
    pide_a_la_tienda("pon?oculta=si")
    paso("otra-cuenta-en-la-tienda", otra_vez_premium, lambda: busca(TIENES_PREMIUM, exacto=True))
    pide_a_la_tienda("pon?oculta=no&estado=ACTIVE&dias=-2")
    paso("falta-saber-si-se-renovo", otra_vez_premium, lambda: busca(TIENES_PREMIUM, exacto=True), lambda: busca(("Falta que Google Play lo confirme", "Google Play still has to confirm it")))
    pide_a_la_tienda("pon?estado=EXPIRED&dias=-3")
    paso("terminada", otra_vez_premium, lambda: busca(PREMIUM_TERMINO, exacto=True, espera=15), lambda: busca(POR_ANO))
    paso("cerrada", lambda: atras(2), lambda: comprobar("al terminarse, se quita el navegador", not a_la_vista(NAVEGADOR)))
    pide_a_la_tienda("pon?alcomprar=ok")
    paso("comprada-otra-vez", en_premium, lambda: toca(POR_ANO, pausa=4), lambda: busca(TIENES_PREMIUM, exacto=True))

    # venció con la app cerrada: primero pregunta si se renovó
    pide_a_la_tienda("pon?dias=-8")
    paso("vencio", otra_vez_premium, lambda: busca(PREMIUM_TERMINO, exacto=True, espera=15))
    pide_a_la_tienda("pon?dias=30")
    paso("si-se-renovo-se-abre", otra_vez_premium, lambda: busca(TIENES_PREMIUM, exacto=True, espera=15))

    # un teléfono nuevo con la misma cuenta de Google
    telefono_nuevo()
    paso("telefono-nuevo", reiniciar, lambda: busca(NAVEGADOR, exacto=True, espera=20))
    pide_a_la_tienda("olvida")
    telefono_nuevo()
    reiniciar()
    paso("nada-que-restaurar", en_premium, lambda: toca(*hasta(RESTAURAR_COMPRA), pausa=4), lambda: busca(("No hay una suscripción activa", "There is no active subscription")))
    sh("setprop debug.feraga.venta no")


PARTES = {"claro": parte_claro, "carpetas": parte_carpetas, "busqueda": parte_busqueda, "marcar": parte_marcar, "adjuntar": parte_adjuntar, "notas": parte_notas, "respaldo": parte_respaldo, "mensajes": parte_mensajes, "tareas": parte_tareas, "etiquetas": parte_etiquetas, "lectura": parte_lectura, "texto": parte_texto, "enchat": parte_enchat, "tableta": parte_tableta, "formato": parte_formato, "guardado": parte_guardado, "caida": parte_caida, "regreso": parte_regreso, "enlaces": parte_enlaces, "desdoblar": parte_desdoblar, "bienvenida": parte_bienvenida, "gratis": parte_gratis, "planes": parte_planes, "dosplanes": parte_dosplanes, "compra": parte_compra, "compras": parte_compras, "ayuda": parte_ayuda, "medir": parte_medir, "documentos": parte_documentos, "avisos": parte_avisos, "premium": parte_premium, "navegador": parte_navegador, "sitios": parte_sitios, "cuentas": parte_cuentas, "fijados": parte_fijados, "iconos": parte_iconos, "oscuro": parte_oscuro}
CON_INTERNET = {"copia": parte_copia, "recuperar": parte_recuperar, "google": parte_google, "whatsapp": parte_whatsapp, "envio": parte_envio, "ubicacion": parte_ubicacion, "teclado": parte_teclado}  # solo si se pide por su nombre


def con_su_carpeta():
    """A veces, el Android 16 virtual instala la app sin crearle su carpeta. Entonces no puede guardar nada y la lista de chats nunca carga."""
    con_permisos_de_raiz()
    for _ in range(3):
        if "No such file" not in sh(f"ls -d /data/data/{APP} 2>&1"):
            return
        anotar("Android no le hizo su carpeta a la app: se instala otra vez")
        adb("uninstall", APP)
        time.sleep(5)
        subprocess.run(["adb", "install", "-g", "prueba.apk"], capture_output=True, timeout=300)
        time.sleep(5)


def preparar_telefono():
    con_su_carpeta()
    sin_conexion()
    sh("cmd uimode night no; settings put system accelerometer_rotation 0; settings put system user_rotation 0; settings put system screen_off_timeout 1800000; settings put global animator_duration_scale 1; settings put global hide_error_dialogs 1")
    en_espanol()
    time.sleep(2)


def main():
    global parte
    anotar(f"Android {API}, {ANCHO}x{ALTO}, {DPI} ppp")
    preparar_telefono()
    adb("logcat", "-c")
    fallas = ""
    for parte in sys.argv[2:] or PARTES:
        for intento in (1, 2):
            try:
                inicio = time.time()
                sh("for p in cuentas muchos venta medir tresrenglones sinpolitica coloros vacia lleno; do setprop debug.feraga.$p no; done; setprop debug.feraga.escaneo ''; setprop debug.feraga.caida ''; wm size reset; wm density reset")  # por si la parte anterior no terminó
                (PARTES.get(parte) or CON_INTERNET[parte])()
                anotar(f"--- {parte}: {time.time() - inicio:.0f} s")
                break
            except SeApago as e:
                anotar(f"EL TELÉFONO SE APAGÓ en {parte}, después de la captura {numero}, con «{e}»")
                if intento == 2:
                    anotar(f"FALTÓ {parte}: el teléfono virtual se apagó dos veces")
                revivir()
            except Exception as e:
                anotar(f"FALTÓ {parte}: {type(e).__name__}: {e}")
                break
        try:
            fallas += adb("logcat", "-d", "-b", "crash", limite=60)
            with open(f"{SALIDA}/registro-{parte}.txt", "w", encoding="utf-8") as f:
                f.write(adb("logcat", "-d", "-v", "time", limite=120))
            adb("logcat", "-c")
            adb("logcat", "-b", "crash", "-c")
        except SeApago:
            revivir()

    with open(f"{SALIDA}/cierres.txt", "w", encoding="utf-8") as f:
        f.write(fallas)
    if APP in fallas:
        anotar("LA APP SE CERRÓ SOLA. Detalle en cierres.txt")
    with open(f"{SALIDA}/notas.txt", "w", encoding="utf-8") as f:
        f.write("\n".join(notas) + "\n")
    malas = [n for n in notas if n.startswith(("FALTÓ", "SE CERRÓ", "LA APP"))]
    if malas:
        sys.exit("\nHubo pasos con problemas:\n" + "\n".join(malas))


if __name__ == "__main__":
    main()
