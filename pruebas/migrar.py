"""[temporal] Pasa las notas de la app anterior a FERAGA, con las dos instaladas, como lo hará quien ya la usaba."""
import os, subprocess, sys, time
VIEJA, NUEVA = "mx.textgram.messenger", "mx.feraga.app"
os.environ["APP"] = VIEJA
sys.argv = ["recorrido.py", "capturas"]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import recorrido as r
r.parte = "paso"
r.anotar(f"Android {r.API}")
r.preparar_telefono()
r.adb("logcat", "-c")
r.sh("rm -f /sdcard/Download/*.zip /sdcard/Documents/*.zip")
# 1. la app anterior, con notas y su respaldo sin contraseña
r.reiniciar(conservar=False)
r.importar_de_keep()
r.paso("anterior-respaldo", lambda: r.toca(r.MAS, exacto=True), lambda: r.toca(r.CREAR_RESPALDO, exacto=True, pausa=2.5))
r.paso("anterior-guardado", lambda: r.toca(r.EN_EL_TELEFONO, exacto=True, pausa=2), r.guardar_archivo)
hecho = [x for x in r.sh("find /sdcard/Download /sdcard/Documents -name '*.zip'").strip().split("\n") if "keep-de-prueba" not in x]
r.anotar(f"respaldo de la anterior: {hecho}")
r.adb("pull", hecho[0], "capturas/de-la-anterior.zip")
r.en_descargas("capturas/de-la-anterior.zip", "respaldo anterior.zip")
# 2. la nueva, al lado
r.anotar("instalar FERAGA: " + subprocess.run(["adb", "install", "-g", "nueva.apk"], capture_output=True, text=True).stdout.strip().replace("\n", " "))
r.anotar("instaladas: " + r.sh("pm list packages | grep '^package:mx'").replace("\n", " "))
r.APP = NUEVA
r.reiniciar(conservar=False)
r.paso("nueva-lista")
r.paso("nueva-sin-notas", lambda: r.toca(r.NOTAS, exacto=True, abajo=True, pausa=2))
r.paso("nueva-restaurar", lambda: r.toca(r.MAS, exacto=True), lambda: r.toca(r.RESTAURAR_RESPALDO, exacto=True, pausa=1), lambda: r.elegir_archivo("respaldo anterior"), lambda: r.busca(r.RESTAURAR, exacto=True))
r.paso("nueva-con-notas", lambda: r.toca(r.RESTAURAR, exacto=True, abajo=True, pausa=3), lambda: r.busca("Lista del súper"), lambda: r.busca("Ideas para el libro"), lambda: r.busca("Recibo de la luz"))
r.paso("nueva-nota-con-pdf", lambda: r.toca("Recibo de la luz", pausa=2))
# 3. las dos en la lista de apps
for _ in range(4):
    r.sh("input keyevent 3"); time.sleep(2)
    r.arrastra(r.ANCHO / 2, r.ALTO * 0.8, r.ANCHO / 2, r.ALTO * 0.2, 250, 3)
    if any(n["texto"] in ("Calendario", "Calendar") for n in r.nodos()):
        break
r.paso("las-dos-apps", lambda: r.busca("Ferraga", exacto=True), lambda: r.busca("FERAGA", exacto=True))
# 4. la anterior sigue abriendo, con sus notas
r.APP = VIEJA
r.reiniciar()
r.paso("la-anterior-sigue", lambda: r.toca(r.NOTAS, exacto=True, abajo=True, pausa=2), lambda: r.busca("Lista del súper"))
cierres = r.adb("logcat", "-d", "-b", "crash")
open("capturas/cierres.txt", "w").write(cierres)
if VIEJA in cierres or NUEVA in cierres:
    r.anotar("LA APP SE CERRÓ SOLA")
open("capturas/notas.txt", "w").write("\n".join(r.notas) + "\n")
sys.exit("\n".join(n for n in r.notas if n.startswith(("FALTÓ", "SE CERRÓ", "LA APP"))) or 0)
