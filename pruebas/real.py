"""[temporal] La versión 18 de verdad (arm64, traducida en este teléfono virtual) lee un documento. Sin internet y con las estadísticas apagadas."""
import os, re, sys, time
sys.argv = ["recorrido.py", "capturas"]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import recorrido as r
r.parte = "real"
APP = r.APP
r.anotar(f"Android {r.API}")
r.con_permisos_de_raiz()
r.sin_conexion()
import subprocess
r.anotar("instalar: " + subprocess.run(["adb", "install", "-r", "-g", "nueva.apk"], capture_output=True, text=True, timeout=400).stdout.strip()[-60:])
r.abrir(20)
r.sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT 'Una nota' --es android.intent.extra.TEXT 'hola' -n {APP}/mx.textgram.SaveToNotes")
time.sleep(8)
r.nota_con_pdf("Recibo", "Recibo.pdf", ["Recibo de energía eléctrica", "Total a pagar: 1,250.00 pesos"])
r.adb("logcat", "-c")
r.abrir(10)
r.sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT 'Otra' --es android.intent.extra.TEXT 'hola' -n {APP}/mx.textgram.SaveToNotes")
inicio = time.time()
for i in range(28):
    time.sleep(20)
    x = r.base_de_notas("SELECT state || ':' || text FROM documents")
    hilos = r.sh("top -H -b -n 1 -m 12 -o TID,%CPU,CMD,NAME | tail -13")
    r.anotar(f"{time.time() - inicio:.0f} s: documentos={x!r} · hilos: " + " / ".join(" ".join(l.split()) for l in hilos.splitlines() if "feraga" in l.lower())[:300])
    if x:
        break
l = r.adb("logcat", "-d", limite=120)
open("capturas/registro.txt", "w").write("\n".join(z for z in l.splitlines() if re.search(r"mlkit|tflite|ocr|native|berberis|ndk_translation|feraga|textgram|FATAL|SIG", z, re.I))[-200000:])
open("capturas/notas.txt", "w", encoding="utf-8").write("\n".join(r.notas) + "\n")
