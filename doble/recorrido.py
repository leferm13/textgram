"""El regreso desde los selectores de Drive y Keep, con dobles de prueba en un Android sin las apps de Google."""
import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "pruebas"))
import recorrido as r

def abrir_chat():
    r.toca(*r.fila(0), pausa=4)

def panel():
    r.toca(r.ADJUNTAR, pausa=3)
    r.toca(r.ARCHIVO, exacto=True, abajo=True, pausa=3)
    r.toca("Google Drive", pausa=0.8)

r.parte = "doble"
r.anotar(f"Android {r.API}, {r.ANCHO}x{r.ALTO}")
r.preparar_telefono()
r.reiniciar(conservar=False)
r.reiniciar()
r.paso("chat", abrir_chat)
r.paso("un-archivo", panel)
time.sleep(1); r.captura("un-archivo-1s")
time.sleep(4); r.captura("un-archivo-5s")
time.sleep(5); r.captura("un-archivo-10s")
r.paso("lista-tras-un-archivo", lambda: r.atras(3))
r.paso("chat-otra-vez", abrir_chat)
r.paso("dos-archivos", panel)
time.sleep(3); r.captura("dos-archivos-3s")
time.sleep(8); r.captura("dos-archivos-11s")
r.paso("lista-tras-dos-archivos", lambda: r.atras(3))
r.reiniciar()
r.paso("lista-al-reabrir")
r.paso("chat-al-reabrir", abrir_chat)
time.sleep(5); r.captura("chat-al-reabrir-5s")
r.anotar("archivos en la app: " + r.sh("run-as " + r.APP + " ls 2>&1 | head -3; ls -la /sdcard/Android/data/" + r.APP + "/cache /sdcard/Android/data/" + r.APP + "/files 2>&1 | grep -v '^d' | head -20").replace("\n", " | "))
r.sh("am force-stop " + r.APP)
r.paso("nota", lambda: r.sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT 'Lista del viaje' --es android.intent.extra.TEXT 'Boletos, hotel y maleta' -n {r.APP}/mx.textgram.SaveToNotes"), lambda: time.sleep(12), lambda: r.busca("Lista del viaje"))
r.paso("nota-menu", lambda: r.toca(r.MAS, exacto=True))
r.paso("llego-a-keep", lambda: r.toca(("Enviar a Google Keep", "Send to Google Keep"), pausa=4))
r.anotar("al frente: " + r.al_frente())
r.anotar("textos: " + " | ".join(n["texto"] for n in r.nodos() if n["texto"]))
open(f"{r.SALIDA}/registro.txt", "w").write(r.adb("logcat", "-d", "-v", "time", limite=120))
c = r.adb("logcat", "-d", "-b", "crash"); open(f"{r.SALIDA}/cierres.txt", "w").write(c)
open(f"{r.SALIDA}/notas.txt", "w").write("\n".join(r.notas) + "\n")
sys.exit(1 if any(n.startswith(("FALTÓ", "SE CERRÓ")) for n in r.notas) or r.APP in c else 0)
