"""Un Google Drive de mentira para probar la copia y la sincronización sin una cuenta de verdad.

    python3 drive.py [puerto]        (por omisión: 8099)

Imita solo lo que usa FERAGA: la carpeta appDataFolder de cada cuenta. La cuenta es lo que sigue a «cuenta-» en el permiso. Lo que se
guarda está en la memoria: se pierde al cerrarlo.

    GET  /prueba/archivos?cuenta=a                       qué hay en la carpeta
    GET  /prueba/fallas?de=0.2&semilla=7                 responde mal una de cada cinco veces, igual que Google cuando está ocupado
    GET  /prueba/negar?motivo=storageQuotaExceeded       responde 403 a todo lo que se quiera subir; sin motivo, deja de hacerlo
    GET  /prueba/pagina?de=2                             entrega la lista de dos en dos
    GET  /prueba/reloj?dias=8                            adelanta el reloj
    GET  /prueba/vaciar?cuenta=a
"""
import hashlib
import json
import random
import sys
import threading
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

CARPETA = "appDataFolder"
candado = threading.RLock()
cuentas = {}
subidas = {}
estado = {"de": 0.0, "azar": random.Random(1), "negar": "", "numero": 0, "pedidos": 0, "dias": 0}


def numero():
    estado["numero"] += 1
    return estado["numero"]


class Fuera(Exception):
    def __init__(self, codigo, motivo):
        super().__init__(motivo)
        self.codigo, self.motivo = codigo, motivo


class Drive(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    disable_nagle_algorithm = True
    wbufsize = 64 * 1024

    def log_message(self, *args):
        pass

    def responde(self, codigo, cuerpo=b"", tipo="application/json; charset=UTF-8", otros=()):
        if isinstance(cuerpo, dict):
            cuerpo = json.dumps(cuerpo).encode()
        self.send_response(codigo)
        for nombre, valor in otros:
            self.send_header(nombre, valor)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(cuerpo)))
        self.end_headers()
        self.wfile.write(cuerpo)
        self.wfile.flush()

    def corta(self, cuerpo=b""):
        """Se cae la conexión: a veces a la mitad de la respuesta."""
        if cuerpo:
            self.send_response(200)
            self.send_header("Content-Length", str(len(cuerpo)))
            self.end_headers()
            self.wfile.write(cuerpo[: len(cuerpo) // 2])
            self.wfile.flush()
        self.close_connection = True

    def atiende(self):
        largo = int(self.headers.get("Content-Length") or 0)
        cuerpo = self.rfile.read(largo) if largo else b""
        partes = urlsplit(self.path)
        datos = {k: v[0] for k, v in parse_qs(partes.query).items()}
        try:
            with candado:
                estado["pedidos"] += 1
                if partes.path.startswith("/prueba/"):
                    return self.prueba(partes.path[8:], datos)
                metodo = self.headers.get("X-HTTP-Method-Override") or self.command
                falla = estado["azar"].random() < estado["de"] and estado["azar"].choice(["500", "503", "429", "limite", "permiso", "corta", "mitad", "perdida"])
                if falla in ("500", "503", "429"):
                    raise Fuera(int(falla), "backendError" if falla != "429" else "rateLimitExceeded")
                if falla == "limite":
                    raise Fuera(403, "userRateLimitExceeded")
                if falla == "permiso":
                    raise Fuera(401, "authError")
                if falla == "corta":
                    return self.corta()
                respuesta = self.drive(metodo, partes.path, datos, cuerpo)
                if falla == "perdida" or falla == "mitad" and respuesta[0] == 204:
                    return self.corta()  # sí se hizo, pero el teléfono no se entera
                if falla == "mitad":
                    return self.corta(respuesta[1] if isinstance(respuesta[1], bytes) else json.dumps(respuesta[1]).encode())
            self.responde(*respuesta)
        except Fuera as e:
            self.responde(e.codigo, {"error": {"code": e.codigo, "message": e.motivo, "errors": [{"domain": "global", "reason": e.motivo}]}})

    do_GET = do_POST = do_PUT = do_PATCH = do_DELETE = atiende

    def cuenta(self):
        permiso = self.headers.get("Authorization") or ""
        if not permiso.startswith("Bearer cuenta-"):
            raise Fuera(401, "authError")
        return permiso[14:]

    def drive(self, metodo, ruta, datos, cuerpo):
        cuenta = self.cuenta()
        archivos = cuentas.setdefault(cuenta, {})
        if ruta == "/drive/v3/about" and metodo == "GET":
            return 200, {"user": {"emailAddress": cuenta + "@ejemplo.mx"}}
        if ruta == "/drive/v3/files" and metodo == "GET":
            if datos.get("spaces") != CARPETA:
                return 200, {"files": []}
            todos = sorted(archivos.values(), key=lambda a: a["createdTime"])
            desde, cuantos = int(datos.get("pageToken") or 0), min(int(datos.get("pageSize") or 100), estado.get("pagina", 1000))
            respuesta = {"files": [{k: v for k, v in a.items() if k != "datos"} for a in todos[desde: desde + cuantos]]}
            if desde + cuantos < len(todos):
                respuesta["nextPageToken"] = str(desde + cuantos)
            return 200, respuesta
        if ruta.startswith("/drive/v3/files/"):
            archivo = archivos.get(ruta.rsplit("/", 1)[1])
            if archivo is None:
                raise Fuera(404, "notFound")
            if metodo == "DELETE":
                del archivos[archivo["id"]]
                return 204, b""
            if metodo == "GET" and datos.get("alt") == "media":
                return 200, archivo["datos"], "application/octet-stream"
        if ruta.startswith("/upload/drive/v3/files") and datos.get("uploadType") == "resumable":
            if self.command == "PUT":
                subida = subidas.get(datos.get("upload_id"))
                if subida is None or subida["cuenta"] != cuenta:
                    raise Fuera(404, "notFound")
                if len(cuerpo) != subida["largo"]:
                    raise Fuera(400, "badRequest")
                return 200, self.guarda(archivos, subida, cuerpo)
            sobre = json.loads(cuerpo or b"{}")
            cual = ruta[len("/upload/drive/v3/files"):].strip("/")
            if estado["negar"]:
                raise Fuera(403, estado["negar"])
            if metodo == "PATCH" and cual not in archivos:
                raise Fuera(404, "notFound")
            if metodo == "POST" and sobre.get("parents") != [CARPETA]:
                raise Fuera(403, "insufficientFilePermissions")  # con drive.appdata no se puede escribir en otro lado
            subida = "s%d" % numero()
            subidas[subida] = {"cuenta": cuenta, "archivo": cual, "nombre": sobre.get("name"), "largo": int(self.headers["X-Upload-Content-Length"])}
            return 200, b"", "text/plain", [("Location", "http://%s/upload/drive/v3/files?uploadType=resumable&upload_id=%s" % (self.headers["Host"], subida))]
        raise Fuera(400, "badRequest")

    @staticmethod
    def guarda(archivos, subida, cuerpo):
        ahora = datetime.now(timezone.utc) + timedelta(days=estado["dias"])
        if subida["archivo"]:
            archivo = archivos.get(subida["archivo"])
            if archivo is None:
                raise Fuera(404, "notFound")
        else:
            archivo = {"id": "f%d" % numero(), "name": subida["nombre"], "createdTime": ahora.strftime("%Y-%m-%dT%H:%M:%S.") + "%06dZ" % numero()}
            archivos[archivo["id"]] = archivo
        archivo.update(datos=cuerpo, size=str(len(cuerpo)), md5Checksum=hashlib.md5(cuerpo).hexdigest())
        return {k: v for k, v in archivo.items() if k != "datos"}

    def prueba(self, que, datos):
        if que == "fallas":
            estado["de"], estado["azar"] = float(datos.get("de") or 0), random.Random(int(datos.get("semilla") or 1))
        elif que == "negar":
            estado["negar"] = datos.get("motivo") or ""
        elif que == "pagina":
            estado["pagina"] = int(datos["de"])
        elif que == "reloj":
            estado["dias"] = int(datos["dias"])
        elif que == "vaciar":
            cuentas.pop(datos.get("cuenta"), None)
        archivos = sorted(cuentas.get(datos.get("cuenta"), {}).values(), key=lambda a: a["createdTime"])
        self.responde(200, {"archivos": [[a["name"], int(a["size"]), a["createdTime"], a["md5Checksum"]] for a in archivos], "pedidos": estado["pedidos"]})


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 8099), Drive).serve_forever()
