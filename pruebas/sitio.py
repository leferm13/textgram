#!/usr/bin/env python3
"""Un sitio inventado para probar el navegador de la app sin salir a internet.

    python3 pruebas/sitio.py [puerto]        (por omisión, 8123)

El teléfono virtual llega a él con «adb reverse tcp:8123 tcp:8123». Cada petición se escribe en la salida, en una línea de JSON, para
que el recorrido sepa qué le contó la app al sitio.
"""
import http.server
import json
import struct
import sys
import zlib

PRINCIPAL = """<!doctype html>
<html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Sitio de prueba</title><link rel="icon" type="image/png" href="/icono.png">
<style>
  :root { color-scheme: light dark }
  body { font: 15px sans-serif; margin: 0 14px 70px }
  h2 { margin: 10px 0 }
  p { margin: 6px 0 }
  button, a, label { display: inline-block; font: inherit; margin: 5px 6px 5px 0; padding: 7px 11px; border: 1px solid #8886; border-radius: 9px; color: inherit; text-decoration: none; background: #8882 }
  input[type=text] { font: inherit; width: 90%; padding: 8px }
  footer { position: fixed; bottom: 0; left: 0; right: 0; padding: 8px 14px; background: Canvas; border-top: 1px solid #8886 }
  #caja { width: 200px; height: 60px; background: #6d15e4; color: #fff }
</style></head><body>
<h2>Sitio de prueba</h2>
<p id="datos">sin datos</p><p id="dicho">nada todavía</p>
<button id="ver">Ver datos</button><button id="entrar">Iniciar sesión</button><button id="leer">Tres sin leer</button><br>
<button id="armar">Descargar armado</button><button id="armar2">Descargar suelto</button><a id="bajar" href="/recibo.pdf">Descargar del servidor</a><a href="/solo-worker.txt">Descargar del worker</a><a href="/recibo.pdf" target="_blank">Recibo aparte</a><button id="aparte">Armado aparte</button><button id="tarde">Armado con calma</button><br>
<a href="/segunda" target="_blank">Otra ventana</a><button id="hija">Ventana hija</button><button id="ventana">Ventana sin permiso</button><a href="/segunda">Segunda página</a><br>
<button id="avisar">Avisar</button><button id="confirmar">Confirmar</button><button id="preguntar">Preguntar</button><br>
<label>Escoger archivos<input type="file" id="archivos" accept=".pdf,image/*" multiple style="display:none"></label><button id="microfono">Usar micrófono</button><button id="ubicacion">Dónde estoy</button><br>
<a href="tel:5550001111">Llamar</a><a href="intent://nada#Intent;scheme=nadieabreesto;S.browser_fallback_url=http%3A%2F%2Flocalhost%3A8123%2Fsegunda%3Fde%3Dintent;end">Abrir su app</a><button id="grande">Verlo en grande</button>
<div id="caja">caja</div>
<footer><input type="text" id="abajo" placeholder="Escribe abajo"></footer>
<script>
const $ = id => document.getElementById(id), di = t => $('dicho').textContent = t, inicio = Date.now();
let hayBase = 'no';
const base = modo => new Promise(r => { const p = indexedDB.open('prueba', 1); p.onupgradeneeded = () => p.result.createObjectStore('c'); p.onerror = () => r('error'); p.onsuccess = () => { const t = p.result.transaction('c', 'readwrite').objectStore('c'); const q = modo ? t.put('sí', 'k') : t.get('k'); q.onsuccess = () => { r(modo ? 'sí' : q.result || 'no'); p.result.close(); }; }; });
async function ver() {
  hayBase = await base(false);
  $('datos').textContent = ['ancho ' + innerWidth, navigator.userAgent.includes('X11') ? 'computadora' : 'teléfono', matchMedia('(prefers-color-scheme: dark)').matches ? 'oscuro' : 'claro', 'cookie ' + (document.cookie.includes('sesion=1') ? 'sí' : 'no'), 'local ' + (localStorage.sesion || 'no'), 'base ' + hayBase, 'abierta hace ' + Math.round((Date.now() - inicio) / 1000) + ' s', document.visibilityState].join(' · ');
}
$('ver').onclick = ver;
$('entrar').onclick = async () => { document.cookie = 'sesion=1; max-age=99999; path=/'; localStorage.sesion = 'sí'; await base(true); await ver(); di('sesión iniciada'); };
$('leer').onclick = () => { document.title = '(3) Sitio de prueba'; di('tres'); };
const armado = n => new Blob([new Uint8Array(n).map((x, i) => i * 7 % 251)], {type: 'application/pdf'});
$('armar').onclick = () => { const a = document.createElement('a'); a.href = URL.createObjectURL(armado(2000001)); a.download = 'Contrato armado.pdf'; a.click(); URL.revokeObjectURL(a.href); di('armado'); }; // como los sitios que lo borran enseguida
$('armar2').onclick = () => { const a = document.createElement('a'); a.download = 'suelto'; a.href = URL.createObjectURL(new Blob(['hola'], {type: 'text/plain'})); a.dispatchEvent(new MouseEvent('click')); di('suelto'); };
$('hija').onclick = () => { open('/segunda?hija'); };
$('aparte').onclick = () => { open(URL.createObjectURL(new Blob(['aparte'], {type: 'application/pdf'}))); di('aparte'); };
$('tarde').onclick = () => { di('con calma'); setTimeout(() => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob(['con calma'], {type: 'text/plain'})); a.download = 'con calma.txt'; a.click(); }, 8000); };
$('ventana').onclick = () => setTimeout(() => di(open('/segunda?sola') ? 'se abrió sola' : 'no se abrió sola'), 7000);
$('avisar').onclick = () => { alert('Aviso de prueba'); di('avisó'); };
$('confirmar').onclick = () => di('confirmó ' + confirm('¿Seguro?'));
$('preguntar').onclick = () => di('contestó ' + prompt('¿Cómo te llamas?', 'Ana'));
$('archivos').onchange = async e => { let t = []; for (const f of e.target.files) t.push(f.name + ' de ' + (await f.arrayBuffer()).byteLength); di('llegaron ' + t.length + ': ' + t.join(', ')); };
$('microfono').onclick = () => navigator.mediaDevices.getUserMedia({audio: true}).then(m => { m.getTracks().forEach(t => t.stop()); di('micrófono sí'); }, e => di('micrófono no: ' + e.name));
$('ubicacion').onclick = () => navigator.geolocation.getCurrentPosition(() => di('ubicación sí'), e => di('ubicación no: ' + e.code));
$('grande').onclick = () => $('caja').requestFullscreen().then(() => {}, e => di('no se pudo: ' + e.name));
document.addEventListener('fullscreenchange', () => di(document.fullscreenElement ? 'en grande' : 'ya no está en grande'));
$('abajo').onfocus = () => setTimeout(() => di('escribiendo, alto ' + innerHeight), 1200);
addEventListener('load', () => setTimeout(ver, 300));
if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js');
</script></body></html>"""

SEGUNDA = """<!doctype html><html lang="es"><head><meta charset="utf-8"><title>Segunda página</title></head>
<body style="font:20px sans-serif"><h2>Es la segunda</h2><p id="de"></p><button onclick="window.close()">Cerrarme</button><script>de.textContent='llegó con '+location.search+' · ancho '+innerWidth+(opener?' · la abrió otra':'')</script></body></html>"""

WORKER = """self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(clients.claim()));
self.addEventListener('fetch', e => { if (e.request.url.endsWith('/solo-worker.txt')) e.respondWith(new Response('esto lo dio el worker', {headers: {'Content-Type': 'text/plain', 'Content-Disposition': 'attachment; filename="del worker.txt"'}})); });"""


def icono():
    """Un cuadro morado de 64 por 64."""
    def trozo(tipo, datos):
        return struct.pack(">I", len(datos)) + tipo + datos + struct.pack(">I", zlib.crc32(tipo + datos))
    filas = b"".join(b"\0" + bytes((0x6D, 0x15, 0xE4)) * 64 for _ in range(64))
    return b"\x89PNG\r\n\x1a\n" + trozo(b"IHDR", struct.pack(">IIBBBBB", 64, 64, 8, 2, 0, 0, 0)) + trozo(b"IDAT", zlib.compress(filas)) + trozo(b"IEND", b"")


class Sitio(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        ruta = self.path.split("?")[0]
        print(json.dumps({"ruta": self.path, "agente": self.headers.get("User-Agent"), "movil": self.headers.get("Sec-CH-UA-Mobile"), "sistema": self.headers.get("Sec-CH-UA-Platform"), "app": self.headers.get("X-Requested-With"), "cookie": self.headers.get("Cookie")}, ensure_ascii=False), flush=True)
        if ruta == "/":
            self.contesta(200, "text/html; charset=utf-8", PRINCIPAL.encode(), {"Content-Security-Policy": "connect-src 'self'"})  # sin blob:, para el caso difícil
        elif ruta == "/segunda":
            self.contesta(200, "text/html; charset=utf-8", SEGUNDA.encode())
        elif ruta == "/sw.js":
            self.contesta(200, "text/javascript", WORKER.encode())
        elif ruta == "/icono.png":
            self.contesta(200, "image/png", icono())
        elif ruta == "/recibo.pdf":  # solo a quien inició sesión
            if "sesion=1" in (self.headers.get("Cookie") or ""):
                self.contesta(200, "application/pdf", b"%PDF-1.4 recibo de prueba", {"Content-Disposition": 'attachment; filename="Recibo 7.pdf"'})
            else:
                self.contesta(403, "text/plain", b"no")
        else:
            self.contesta(404, "text/plain", b"no hay nada aqu\xc3\xad")

    def contesta(self, codigo, tipo, datos, mas=None):
        self.send_response(codigo)
        for k, v in {"Content-Type": tipo, "Content-Length": str(len(datos)), "Cache-Control": "no-store", **(mas or {})}.items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(datos)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    http.server.ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 8123), Sitio).serve_forever()
