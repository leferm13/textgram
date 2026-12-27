#!/usr/bin/env python3
"""Recorre la app en un teléfono virtual y guarda una captura de cada paso.

    python3 pruebas/recorrido.py <carpeta de salida>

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

APP = "mx.textgram.messenger"
SALIDA = sys.argv[1]
os.makedirs(SALIDA, exist_ok=True)
notas, numero = [], 0


def adb(*args, binario=False, limite=60, revisar=False):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, timeout=limite)
    except subprocess.TimeoutExpired:
        return b"" if binario else ""
    if revisar and r.returncode:
        raise RuntimeError(r.stderr.decode(errors="replace")[:300])
    return r.stdout if binario else r.stdout.decode(errors="replace")


def sh(orden, **k):
    return adb("shell", orden, **k)


def anotar(texto):
    print(texto, flush=True)
    notas.append(texto)


ANCHO, ALTO = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
DPI = int(re.findall(r"(\d+)", sh("wm density"))[-1])
API = int(sh("getprop ro.build.version.sdk").strip())


def dp(v):
    return round(v * DPI / 160)


def captura(nombre):
    global numero
    numero += 1
    ruta = f"{SALIDA}/{numero:02d}-{nombre}.png"
    with open(ruta, "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binario=True))
    return ruta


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
            lista.append(dict(texto=n.get("text") or "", desc=n.get("content-desc") or "", clase=(n.get("class") or "").split(".")[-1], app=n.get("package"), caja=(x0, y0, x1, y1), larga=n.get("long-clickable") == "true"))
        return lista
    return []


# sin conexión, casi todos los textos de Telegram salen en inglés: las traducciones las baja de su servidor
ADJUNTAR, ARCHIVO, MAS, CHATS = ("Adjuntar", "Attach media"), ("Archivo", "File"), ("Más opciones", "More options"), ("Chats",)


def busca(que, clase=None, exacto=False, abajo=False, espera=6):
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
                if n["caja"][2] > n["caja"][0] and n["caja"][3] > n["caja"][1]:
                    r.append(n)
        if r:
            return r[-1] if abajo else r[0]
        if time.time() > fin:
            raise LookupError(f"no encontré «{que or clase}»; había: " + ", ".join(sorted({x for n in nodos() for x in (n["texto"], n["desc"]) if x})[:40])[:600])
        time.sleep(0.6)


def centro(n):
    x0, y0, x1, y1 = n["caja"]
    return (x0 + x1) // 2, (y0 + y1) // 2


def toca(x, y=None, largo=False, pausa=1.3, **k):
    if not isinstance(x, (int, float)):
        x, y = centro(busca(x, **k))
    sh(f"input swipe {x} {y} {x} {y} 900" if largo else f"input tap {x} {y}")
    time.sleep(pausa)


def arrastra(x0, y0, x1, y1, ms=250, pausa=1.2):
    sh(f"input swipe {round(x0)} {round(y0)} {round(x1)} {round(y1)} {ms}")
    time.sleep(pausa)


def atras(pausa=1.3):
    sh("input keyevent 4")
    time.sleep(pausa)


def viva():
    return bool(sh(f"pidof {APP}").strip())


def paso(nombre, *acciones):
    """Hace las acciones y captura el resultado, salga como salga."""
    try:
        for a in acciones:
            a()
        bien = True
    except Exception as e:
        anotar(f"FALTÓ {nombre}: {type(e).__name__}: {e}")
        bien = False
    captura(nombre)
    if not viva():
        anotar(f"SE CERRÓ LA APP en {nombre}")
        abrir()
    return bien


def abrir(pausa=5):
    sh(f"monkey -p {APP} -c android.intent.category.LAUNCHER 1")
    time.sleep(pausa)


def reiniciar(historias=False, clase="", conservar=False):
    sh(f"am force-stop {APP}")
    if not conservar:
        sh(f"pm clear {APP}")
        permisos()
    sh(f"setprop debug.ferraga.historias {'si' if historias else 'no'}")
    sh(f"setprop debug.ferraga.clase {clase or 'normal'}")
    abrir(9)


def permisos():
    for p in ("POST_NOTIFICATIONS", "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "CAMERA", "RECORD_AUDIO", "READ_PHONE_STATE", "CALL_PHONE", "READ_CALL_LOG", "ACCESS_FINE_LOCATION"):
        sh(f"pm grant {APP} android.permission.{p}")


def video(nombre, *acciones, segundos=4):
    p = subprocess.Popen(["adb", "shell", f"screenrecord --bit-rate 16000000 --time-limit {segundos} /sdcard/v.mp4"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(1.2)
    try:
        for a in acciones:
            a()
    except Exception as e:
        anotar(f"FALTÓ {nombre}: {e}")
    p.wait(timeout=30)
    time.sleep(0.5)
    adb("pull", "/sdcard/v.mp4", f"{SALIDA}/{nombre}.mp4")


def carpetas():
    """Las pestañas de carpetas que se ven, de izquierda a derecha."""
    nombres = ("Todo", "All Chats", "Familia", "Trabajo", "Grupos", "Canales", "No leídos")
    return sorted((n for n in nodos() if any(n["texto"].startswith(x) or n["desc"].startswith(x) for x in nombres) and n["caja"][3] - n["caja"][1] < dp(60) and n["caja"][1] > ALTO * 0.6), key=lambda n: n["caja"][0])


def cajon(nombre):
    """El ícono en la lista de apps del teléfono."""
    sh("input keyevent 3")
    time.sleep(1.5)
    arrastra(ANCHO / 2, ALTO * 0.85, ANCHO / 2, ALTO * 0.25, 200, 2.5)
    captura(nombre)
    try:
        n = busca("Ferraga", exacto=True, espera=8)
        anotar(f"{nombre}: ícono en {n['caja']}")
    except LookupError as e:
        anotar(f"FALTÓ {nombre}: {e}")


def lista(prefijo):
    """La lista de chats con la búsqueda y las carpetas abajo."""
    paso(f"{prefijo}-lista")
    n = nodos()
    with open(f"{SALIDA}/{prefijo}-lista.json", "w", encoding="utf-8") as f:
        json.dump(n, f, ensure_ascii=False, indent=0)
    campo = [x for x in n if x["clase"] == "EditText"]
    if campo:
        y = campo[0]["caja"]
        anotar(f"{prefijo}: búsqueda en {y}, {(ALTO - y[3]) * 160 // DPI} dp sobre el borde inferior")
    else:
        anotar(f"FALTÓ {prefijo}: la búsqueda no está en la pantalla")
    anotar(f"{prefijo}: carpetas {[(c['texto'] or c['desc'], c['caja']) for c in carpetas()]}")
    paso(f"{prefijo}-lista-deslizada", lambda: arrastra(ANCHO / 2, ALTO * 0.6, ANCHO / 2, ALTO * 0.25, 300))
    paso(f"{prefijo}-lista-final", lambda: [arrastra(ANCHO / 2, ALTO * 0.6, ANCHO / 2, ALTO * 0.12, 120, 0.7) for _ in range(5)])
    paso(f"{prefijo}-lista-arriba", lambda: [arrastra(ANCHO / 2, ALTO * 0.3, ANCHO / 2, ALTO * 0.68, 120, 0.7) for _ in range(6)])


def buscar(prefijo):
    def abre():
        toca(None, clase="EditText", pausa=2)
    video(f"{prefijo}-abrir-busqueda", abre)
    paso(f"{prefijo}-busqueda-abierta")
    paso(f"{prefijo}-busqueda-escrita", lambda: sh("input text Ana"), lambda: time.sleep(2))
    video(f"{prefijo}-cerrar-busqueda", lambda: atras(0.8), lambda: atras(0.8) if busca(None, clase="EditText")["caja"][1] < ALTO / 2 else None)
    paso(f"{prefijo}-busqueda-cerrada", lambda: time.sleep(1))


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


def elegir_archivo():
    """En el selector de archivos de Android."""
    time.sleep(2.5)
    captura("selector-del-sistema")
    try:
        toca("keep-de-prueba", pausa=3, espera=4)
    except LookupError:
        for boton in ("Mostrar raíces", "Show roots"):
            try:
                toca(boton, espera=2, pausa=1.5)
                break
            except LookupError:
                pass
        for raiz in ("Descargas", "Downloads"):
            try:
                toca(raiz, espera=2, pausa=2, abajo=True)
                break
            except LookupError:
                pass
        toca("keep-de-prueba", pausa=3)


def main():
    anotar(f"Android {API}, {ANCHO}x{ALTO}, {DPI} ppp")
    sh("svc wifi disable; svc data disable; cmd connectivity airplane-mode enable")
    sh("cmd uimode night no; settings put system accelerometer_rotation 0; settings put system user_rotation 0; settings put system screen_off_timeout 1800000; settings put global animator_duration_scale 1")
    time.sleep(2)
    adb("logcat", "-c")
    zip_keep()
    clase = "alta" if API >= 33 else ""

    reiniciar(clase=clase)
    lista("claro")
    paso("menu-de-carpeta", lambda: toca(*centro(carpetas()[1]), largo=True))
    atras()
    paso("otra-carpeta", lambda: toca(*centro(carpetas()[2]), pausa=2))
    paso("carpeta-con-el-dedo", lambda: arrastra(ANCHO * 0.85, ALTO * 0.4, ANCHO * 0.15, ALTO * 0.4, 200, 2))
    paso("carpeta-inicial", lambda: toca(*centro(carpetas()[0]), pausa=2))
    buscar("claro")
    paso("chats-marcados", lambda: toca(ANCHO * 6 // 10, ALTO * 3 // 10, largo=True, pausa=2))
    atras()
    paso("aviso", lambda: toca(CHATS, exacto=True, abajo=True))

    paso("chat", lambda: toca("Ana Torres", pausa=3))
    paso("adjuntar", lambda: toca(ADJUNTAR, pausa=2.5))
    paso("adjuntar-archivo", lambda: toca(ARCHIVO, exacto=True, abajo=True, pausa=2.5))
    anotar("Drive y Keep en el teléfono: " + (sh("pm list packages | grep -E 'apps.docs|android.keep'").replace("\n", " ").strip() or "no están"))
    anotar("Quién abre GET_CONTENT: " + sh("cmd package query-activities --brief -a android.intent.action.GET_CONTENT -c android.intent.category.OPENABLE -t '*/*'").replace("\n", " | "))
    paso("adjuntar-drive", lambda: toca("Google Drive", pausa=3))
    atras()
    reiniciar(clase=clase, conservar=True)

    paso("notas", lambda: toca("Notas", exacto=True, abajo=True, pausa=2))
    paso("notas-menu", lambda: toca(MAS, exacto=True))
    paso("notas-keep-pasos", lambda: toca("Importar de Google Keep"))
    paso("notas-keep-archivo", lambda: toca("Elegir el archivo", pausa=1), elegir_archivo)
    paso("notas-keep-listas", lambda: toca("Importar", exacto=True, abajo=True, pausa=3))
    paso("nota-abierta", lambda: toca("Recibo de la luz", pausa=2))
    paso("nota-menu", lambda: toca(MAS, exacto=True))
    atras()
    atras()
    paso("nota-compartida", lambda: sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT 'Desde otra app' --es android.intent.extra.TEXT 'Texto\\ que\\ llega' -n {APP}/mx.textgram.SaveToNotes"), lambda: time.sleep(3), lambda: busca("Desde otra app"))
    atras()

    paso("ajustes-iconos", lambda: sh(f"am start -a android.intent.action.VIEW -d tg://settings/themes {APP}"), lambda: time.sleep(4), lambda: [arrastra(ANCHO / 2, ALTO * 0.75, ANCHO / 2, ALTO * 0.35, 300, 0.8) for _ in range(3)])
    for _ in range(4):
        if any("Automático" in n["texto"] for n in nodos()):
            break
        arrastra(ANCHO / 2, ALTO * 0.7, ANCHO / 2, ALTO * 0.45, 300, 0.8)
    captura("iconos-para-elegir")
    cajon("cajon-claro")
    sh("cmd uimode night yes")
    time.sleep(4)
    cajon("cajon-oscuro")
    abrir(6)
    paso("elegir-morado", lambda: toca("Morado", pausa=3))
    cajon("cajon-morado")
    abrir(5)
    paso("elegir-automatico", lambda: toca("Automático", pausa=3))
    sh("cmd uimode night no")
    time.sleep(3)
    cajon("cajon-de-dia-otra-vez")

    sh("cmd uimode night yes")
    reiniciar(historias=True, clase=clase, conservar=True)
    lista("oscuro-historias")
    buscar("oscuro-historias")
    sh("settings put system user_rotation 1")
    time.sleep(4)
    paso("acostado")
    sh("settings put system user_rotation 0")
    time.sleep(3)
    paso("de-pie-otra-vez")
    sh("cmd uimode night no")
    if clase:
        reiniciar(historias=False, clase="", conservar=True)
        lista("sin-efectos")

    with open(f"{SALIDA}/registro.txt", "w", encoding="utf-8") as f:
        f.write(adb("logcat", "-d", "-v", "time", limite=120))
    fallas = adb("logcat", "-d", "-b", "crash", limite=60)
    with open(f"{SALIDA}/cierres.txt", "w", encoding="utf-8") as f:
        f.write(fallas)
    if APP in fallas:
        anotar("LA APP SE CERRÓ SOLA. Detalle en cierres.txt")
    with open(f"{SALIDA}/notas.txt", "w", encoding="utf-8") as f:
        f.write("\n".join(notas) + "\n")
    if any(n.startswith(("FALTÓ", "SE CERRÓ", "LA APP")) for n in notas):
        sys.exit("\nHubo pasos con problemas:\n" + "\n".join(n for n in notas if n.startswith(("FALTÓ", "SE CERRÓ", "LA APP"))))


if __name__ == "__main__":
    main()
