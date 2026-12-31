"""[temporal] La versión 22 de verdad (arm64, traducida en este teléfono virtual), con la cuenta inventada que arma la app de pruebas: lee un documento y lo enseña.

Nunca hay internet: a nadie se le manda nada."""
import os, re, subprocess, sys, time
sys.argv = ["recorrido.py", "capturas"]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import recorrido as r
r.parte = "real"
APP = r.APP
DATOS = f"/data/data/{APP}"


def instalar(apk):
    for _ in range(5):
        x = subprocess.run(["adb", "install", "-r", "-g", apk], capture_output=True, text=True, timeout=600)
        if "Success" in x.stdout:
            return "bien"
        time.sleep(15)
    return (x.stdout + x.stderr)[-200:]


r.anotar(f"Android {r.API}")
r.con_permisos_de_raiz()
r.sin_conexion()
r.anotar("la de pruebas: " + instalar("prueba.apk"))
r.reiniciar(conservar=False)
r.reiniciar()
r.paso("con-la-de-pruebas", lambda: r.a_las_notas())
r.sh(f"am force-stop {APP}")
time.sleep(2)
r.sh(f"rm -f {DATOS}/files/tgnet.dat*; cd {DATOS} && tar -cf /data/local/tmp/datos.tar shared_prefs databases files")
r.anotar("quitar la de pruebas: " + r.adb("uninstall", APP).strip()[-40:])
r.anotar("la 22: " + instalar("nueva.apk"))
r.en_espanol()
r.abrir(15)
r.captura("sin-cuenta")
r.sh(f"am force-stop {APP}")
time.sleep(2)
r.sh(f"cd {DATOS} && rm -rf shared_prefs databases files && tar -xf /data/local/tmp/datos.tar && rm -f files/tgnet.dat* && chown -R $(stat -c %u:%g {DATOS}) shared_prefs databases files && restorecon -R {DATOS}")
r.nota_con_pdf("Luz", "Escaneo 2026-12-01.pdf", ["Comisión Federal de Electricidad", "Recibo de energía eléctrica", "Total a pagar: 1,250.00 pesos", "Fecha límite: 15 de enero"], ["Consumo de los últimos meses", "Noviembre 310 kWh"])
r.sh(f"rm -f {DATOS}/files/tgnet.dat*")
r.adb("logcat", "-c")
r.abrir(12)
r.captura("con-la-cuenta-inventada")
r.paso("documentos", lambda: r.a_las_notas(r.DOCUMENTOS), lambda: r.busca("Escaneo 2026-12-01.pdf"))
inicio = time.time()
estado = r.espera_a(lambda: r.base_de_notas("SELECT name || ':' || state || ':' || pages FROM documents"), 420)
texto = r.base_de_notas("SELECT text FROM documents")
r.comprobar(f"leyó el documento en {time.time() - inicio:.0f} s o menos: {estado}", ":1:2" in estado, estado)
r.comprobar("entendió los acentos y los números", all(x in texto for x in ("Comisión Federal de Electricidad", "energía eléctrica", "1,250.00 pesos", "límite", "Noviembre 310 kWh")), repr(texto))
r.anotar("leyó: " + repr(texto))
r.paso("documentos-leidos")
r.paso("el-texto", lambda: r.toca("Escaneo 2026-12-01.pdf", largo=True, pausa=2))
r.atras(1)
r.sh(f"am force-stop {APP}")
r.sh(f"rm -f {DATOS}/files/tgnet.dat*")
r.abrir(12)
r.paso("la-nota", lambda: r.a_las_notas(), lambda: r.toca("Luz", exacto=True, pausa=3))
r.comprobar("sin conexión, la nota conserva su título", bool([n for n in r.nodos() if n["texto"] in ("Nota", "Note")]) and not [n for n in r.nodos() if "network" in n["texto"]], " | ".join(n["texto"] for n in r.nodos() if n["texto"])[:200])
r.paso("texto-del-documento", lambda: r.toca(("Ver el texto", "See the text", "View text"), exacto=True, pausa=3), lambda: r.busca("Comisión Federal"))
r.comprobar("y el texto del documento, el nombre del archivo", bool([n for n in r.nodos() if n["texto"] == "Escaneo 2026-12-01.pdf"]) and not [n for n in r.nodos() if "network" in n["texto"]], " | ".join(n["texto"] for n in r.nodos() if n["texto"])[:200])
r.atras(1.5)
r.anotar("la nota dice: " + " | ".join(n["texto"] for n in r.nodos() if n["texto"])[:600])

# las notas desde un chat, con la app final
r.sh(f"am force-stop {APP}")
r.sh(f"rm -f {DATOS}/files/tgnet.dat*")
r.abrir(12)
r.paso("menu-del-chat", lambda: r.abrir_chat(0), lambda: r.toca(r.MAS, exacto=True, pausa=1.5), lambda: r.busca(r.NOTAS, exacto=True))
r.paso("notas-del-chat", lambda: r.toca(r.NOTAS, exacto=True, pausa=3), lambda: r.busca("Chat: ", espera=10))
r.paso("opciones", lambda: r.toca("Luz", exacto=True, pausa=2), lambda: r.busca(r.EN_EL_MENSAJE, exacto=True), lambda: r.busca(r.ENVIAR_DOCUMENTO, exacto=True))
r.paso("en-el-mensaje", lambda: r.toca(r.EN_EL_MENSAJE, exacto=True, pausa=3), lambda: r.busca("Luz", clase="EditText"))

# los enlaces y el regreso, con la app final
r.sh(f"am force-stop {APP}")
r.sh(f"rm -f {DATOS}/files/tgnet.dat*")
r.encender_sitio()
r.con_chrome()
abrir_de_siempre = r.abrir


def abrir_sin_llaves(pausa=5):
    """La cuenta es inventada: la app final la cerraría al volver a empezar si encontrara el archivo de llaves de la vez anterior."""
    r.sh(f"rm -f {DATOS}/files/tgnet.dat*")
    abrir_de_siempre(pausa)


r.abrir = abrir_sin_llaves
r.abrir(12)
en_la_charla = lambda: (r.busca("Carlos Méndez", exacto=True, espera=15), r.busca(None, clase="EditText"))
r.paso("enlace-tocado", r.charla, lambda: r.en_el_enlace(r.PLAIN, pausa=9), r.en_chrome)
r.paso("de-regreso-al-chat", r.de_chrome, en_la_charla)
r.paso("enlace-presionado", lambda: r.en_el_enlace(r.PLAIN, largo=True, pausa=2), lambda: r.toca(r.ABRIR_EN_EL_NUESTRO, exacto=True, pausa=7), lambda: r.busca("Es la segunda"))
r.paso("detenida-con-la-pagina", lambda: r.cerrada_por_el_telefono("detenida", 15), lambda: r.busca("Es la segunda", espera=15))
r.paso("debajo-esta-el-chat", lambda: r.atras(3), en_la_charla)
r.paso("detenida-en-el-chat", lambda: r.cerrada_por_el_telefono("detenida", 15), en_la_charla)
chico, r.DPI = r.DPI, r.ANCHO * 160 // 800
r.sh(f"wm density {r.DPI}")
r.paso("desdoblado", lambda: time.sleep(12), en_la_charla, lambda: r.comprobar("el chat quedó a la derecha", [n for n in r.nodos() if n["clase"] == "EditText" and n["caja"][0] > r.ANCHO * 0.4]))
r.paso("pagina-a-la-izquierda", lambda: r.al_navegador(6), lambda: r.busca("Es la segunda"), en_la_charla)
r.DPI = chico
r.sh("wm density reset")
r.paso("doblado-otra-vez", lambda: time.sleep(10), en_la_charla)
r.enlace("tg://settings/ask-question", 6)
r.paso("se-cierra-sola", lambda: r.toca(*r.hasta(("FERAGA se cierra sola", "FERAGA closes by itself")), pausa=3), lambda: r.busca(("Abrir ajustes", "Open settings"), exacto=True), lambda: r.busca(("la detuvo el teléfono", "the phone stopped it")))
r.atras(2)


def para_liberar_memoria():
    """Android la vuelve a encender enseguida por su cuenta, así que las llaves se quitan en ese mismo momento."""
    r.sh("input keyevent 3")
    time.sleep(6)
    antes = r.sh(f"pidof {APP}").strip()
    for _ in range(5):
        r.sh(f"rm -f {DATOS}/files/tgnet.dat*; am kill {APP}")
        time.sleep(2)
        if r.sh(f"pidof {APP}").strip() != antes:
            break
    time.sleep(3)
    r.anotar(f"real: cerrada (memoria): el proceso era {antes} y quedó {r.sh(f'pidof {APP}').strip() or '-'}")
    abrir_de_siempre(15)


# Premium con el modo de prueba, en la app final
r.sh(f"am force-stop {APP}")
r.abrir(12)
r.paso("premium", r.en_premium, lambda: r.busca(("Todo abierto mientras se prueba", "Everything open while it is being tested"), exacto=True))
r.paso("modo-de-prueba", lambda: r.toca(*r.hasta(r.COMO_SI, 0.97), pausa=5), r.hasta_el_principio, lambda: r.busca(r.PLAN_GRATIS, exacto=True), lambda: r.busca(r.POR_ANO))
r.paso("sin-premium", lambda: r.atras(3), lambda: r.comprobar("se quitó el navegador", not r.a_la_vista(r.NAVEGADOR)))
r.paso("compra-de-prueba", r.en_premium, lambda: r.toca(r.POR_ANO, pausa=3), lambda: r.toca(r.SIMULAR, exacto=True, pausa=4), lambda: r.busca(r.TIENES_PREMIUM, exacto=True))
r.paso("con-premium", lambda: r.atras(3), lambda: r.busca(r.NAVEGADOR, exacto=True))
r.paso("terminada", r.en_premium, lambda: r.estado_del_pago("Terminado", "Ended"), lambda: r.busca(r.PREMIUM_TERMINO, exacto=True))
r.sh(f"am force-stop {APP}")
r.paso("terminada-al-volver", lambda: r.abrir(15), lambda: r.comprobar("sigue sin el navegador", not r.a_la_vista(r.NAVEGADOR)))
r.paso("modo-apagado", r.en_premium, lambda: r.toca(*r.hasta(r.COMO_SI, 0.97), pausa=5), r.hasta_el_principio, lambda: r.busca(("Todo abierto mientras se prueba", "Everything open while it is being tested"), exacto=True))
r.paso("como-antes", lambda: r.atras(3), lambda: r.busca(r.NAVEGADOR, exacto=True))

r.paso("otra-vez-el-chat", r.charla, en_la_charla)
r.paso("memoria-en-el-chat", para_liberar_memoria, en_la_charla)
r.sh(f"am force-stop {APP}")
r.sh(f"cd {DATOS} && rm -rf shared_prefs databases files")
r.abrir(15)
r.paso("bienvenida", lambda: r.busca("FERAGA", exacto=True))
r.arrastra(r.ANCHO * 0.9, r.ALTO * 0.6, r.ANCHO * 0.1, r.ALTO * 0.6, 400, 2)
r.paso("bienvenida-2", lambda: r.busca(("Tus chats de siempre", "Your usual chats"), exacto=True))
l = r.adb("logcat", "-d", limite=120)
open("capturas/registro.txt", "w").write("\n".join(z for z in l.splitlines() if re.search(r"mlkit|tflite|ocr|feraga|textgram|FATAL|SIGSEGV|SIGILL|tombstone|libc  ", z, re.I))[-200000:])
r.anotar("cierres: " + (" / ".join(z for z in l.splitlines() if re.search(r"FATAL EXCEPTION|Fatal signal", z))[:600] or "ninguno"))
open("capturas/notas.txt", "w", encoding="utf-8").write("\n".join(r.notas) + "\n")
