"""[temporal] Lee las mismas hojas con varios anchos y deja lo leído, para escoger con cuál se lee mejor."""
import os, sys, time
sys.argv = ["recorrido.py", "capturas"]
AQUI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, AQUI)
import recorrido as r
r.parte = "calidad"
APP = r.APP
r.anotar(f"Android {r.API}")
r.preparar_telefono()
r.con_permisos_de_raiz()
r.reiniciar(conservar=False)
r.reiniciar()
r.a_las_notas()
r.sh(f"am force-stop {APP}; mkdir -p {r.ESCANEOS}")
hojas = sorted(os.listdir(f"{AQUI}/hojas"))
for i, h in enumerate(hojas):
    r.adb("push", f"{AQUI}/hojas/{h}", "/data/local/tmp/h.pdf")
    r.sh(f"cat /data/local/tmp/h.pdf > {r.ESCANEOS}/{h}")
    r.base_de_notas(f"INSERT INTO notes(id, title, body, scans, created, updated) VALUES({1766600000000 + i}, '{h}', '', '1' || char(9) || '{h}', {1766600000000 + i}, {1766600000000 + i})")
if r.API > 30:
    r.sh(f"chown -R $(stat -c %u /data/data/{APP}/files):1078 /data/media/0/Android/data/{APP}/files; chmod -R u+rwX,g+rwX /data/media/0/Android/data/{APP}/files")
for ancho in (1000, 1200, 1400, 1550, 1700, 1850, 2000, 2300, 2600):
    r.sh(f"am force-stop {APP}")
    r.base_de_notas("DELETE FROM documents")
    r.adb("logcat", "-c")
    r.sh(f"setprop debug.feraga.ancho {ancho}")
    r.abrir(8)
    r.a_las_notas()
    listo = r.espera_a(lambda: r.base_de_notas("SELECT count(*) FROM documents WHERE state > 0") == str(len(hojas)), 300)
    r.anotar(f"ancho {ancho}: {'todas' if listo else 'FALTARON'}; ms por hoja: {r.lecturas()}")
r.captura("al-final")
r.adb("pull", f"/sdcard/Android/data/{APP}/files/lecturas.txt", "capturas/lecturas.txt")
open("capturas/notas.txt", "w", encoding="utf-8").write("\n".join(r.notas) + "\n")
