"""Otro teléfono que sincroniza con la misma cuenta, para probar la copia en Google Drive sin tener dos.

Está escrito aparte de la app: si los dos programas se entienden, los archivos son como dice Vault.java. Habla con drive.py.
"""
import gzip
import hashlib
import hmac
import json
import os
import time
import unicodedata
import urllib.request

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

MARCA = b"fercopy\x01"
BLOQUE = 64 * 1024


def nonce(numero, tipo):
    return numero.to_bytes(11, "big") + bytes([tipo])


def cerrar(clave, junto, datos):
    caja = AESGCM(clave)
    bloques = [datos[i:i + BLOQUE] for i in range(0, len(datos), BLOQUE)] or [b""]
    return caja.encrypt(nonce(0, 2), b"", junto) + b"".join(caja.encrypt(nonce(i, 1 if i == len(bloques) - 1 else 0), b, None) for i, b in enumerate(bloques))


def abrir(clave, junto, datos):
    caja = AESGCM(clave)
    caja.decrypt(nonce(0, 2), datos[:16], junto)
    resto = datos[16:]
    bloques = [resto[i:i + BLOQUE + 16] for i in range(0, len(resto), BLOQUE + 16)]
    return b"".join(caja.decrypt(nonce(i, 1 if i == len(bloques) - 1 else 0), b, None) for i, b in enumerate(bloques))


class Otro:
    def __init__(self, cuenta, contrasena, servidor="http://127.0.0.1:8099", telefono="0ab1c2d3", nombre="Tablet de Ana"):
        self.cuenta, self.servidor, self.telefono, self.nombre = cuenta, servidor, telefono, nombre
        caja = json.loads(self.baja("llave"))
        limpia = unicodedata.normalize("NFC", contrasena).strip("".join(map(chr, range(33))))
        sal = bytes.fromhex(caja["salt"])
        self.clave = abrir(hashlib.pbkdf2_hmac("sha512", limpia.encode(), sal, caja["rounds"], 32), sal, bytes.fromhex(caja["key"]))

    def pide(self, metodo, ruta, cuerpo=None, **cabezas):
        pedido = urllib.request.Request(ruta if ruta.startswith("http") else self.servidor + ruta, data=cuerpo, method=metodo, headers={"Authorization": "Bearer cuenta-" + self.cuenta, **cabezas})
        with urllib.request.build_opener(urllib.request.ProxyHandler({})).open(pedido) as r:
            return r.read(), r.headers

    def archivos(self):
        return json.loads(self.pide("GET", "/drive/v3/files?spaces=appDataFolder&pageSize=1000")[0])["files"]

    def nombres(self, empieza=""):
        return [a["name"] for a in self.archivos() if a["name"].startswith(empieza)]

    def baja(self, nombre):
        cual = [a["id"] for a in self.archivos() if a["name"] == nombre]
        if not cual:
            raise LookupError(f"en Drive no está {nombre}")
        return self.pide("GET", f"/drive/v3/files/{cual[-1]}?alt=media")[0]

    def sube(self, nombre, datos):
        cual = [a["id"] for a in self.archivos() if a["name"] == nombre]
        cabezas = {"Content-Type": "application/json", "X-Upload-Content-Length": str(len(datos)), **({"X-HTTP-Method-Override": "PATCH"} if cual else {})}
        sobre = {} if cual else {"name": nombre, "parents": ["appDataFolder"]}
        lugar = self.pide("POST", "/upload/drive/v3/files" + ("/" + cual[-1] if cual else "") + "?uploadType=resumable", json.dumps(sobre).encode(), **cabezas)[1]["Location"]
        self.pide("PUT", lugar, datos)

    def _de(self, uso, datos):
        return hmac.new(self.clave, uso + datos, hashlib.sha256).digest()

    def lee(self, nombre):
        """Lo que hay dentro de un archivo cerrado."""
        datos = self.baja(nombre)
        cabeza, resto = datos[:24], datos[24:]
        if not cabeza.startswith(MARCA):
            raise ValueError(f"{nombre} no es de la copia de FERAGA")
        return abrir(self._de(b"archivo", cabeza), cabeza + nombre.encode(), resto)

    def guarda(self, nombre, datos):
        cabeza = MARCA + os.urandom(16)
        self.sube(nombre, cabeza + cerrar(self._de(b"archivo", cabeza), cabeza + nombre.encode(), datos))

    def nombre_de_documento(self, huella):
        return "doc-" + self._de(b"documento", huella.encode()).hex()[:40]

    def estado(self, nombre):
        """El encabezado y los renglones de un estado o de una copia."""
        renglones = [json.loads(x) for x in gzip.decompress(self.lee(nombre)).decode().splitlines()]
        assert renglones[0]["format"] == "feraga-copy" and renglones[0]["lines"] == len(renglones) - 1, renglones[0]
        return renglones[0], renglones[1:]

    def publica(self, renglones):
        ahora = round(time.time() * 1000)
        cabeza = {"format": "feraga-copy", "version": 1, "device": self.telefono, "name": self.nombre, "time": ahora, "lines": len(renglones)}
        self.guarda("estado-" + self.telefono, gzip.compress("".join(json.dumps(x, ensure_ascii=False) + "\n" for x in [cabeza, *renglones]).encode()))

    def cambia(self, cosa, **datos):
        """Cambia una nota o una tarea y le agrega un cambio de este teléfono."""
        ahora = round(time.time() * 1000)
        partes = dict(p.split(":") for p in cosa.get("version", "").split() if ":" in p)
        partes[self.telefono] = int(partes.get(self.telefono, 0)) + 1
        cosa.update(datos, updated=ahora, version=" ".join(f"{k}:{v}" for k, v in sorted(partes.items())) + f" @{ahora}")
        return cosa

    def nota(self, titulo, texto, **datos):
        ahora = round(time.time() * 1000)
        return {"k": "n", "v": self.cambia({"id": ahora, "title": titulo, "body": texto, "pinned": False, "created": ahora, **datos})}


__all__ = ["Otro", "InvalidTag"]
