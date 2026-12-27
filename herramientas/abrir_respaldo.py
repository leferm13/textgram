#!/usr/bin/env python3
"""Abre en una computadora un respaldo de notas hecho por la app, sin la app.

    pip install cryptography
    python3 herramientas/abrir_respaldo.py "Notas 2026-12-27 10.15.00.feraga"

Pide la contraseña y deja junto al respaldo un .zip normal: Notas.txt para leerlas y los PDF en la carpeta escaneos.
Ese .zip ya no está protegido. Cómo es el archivo por dentro se explica en BackupCrypto.java.
"""
import getpass
import hashlib
import os
import sys
import unicodedata

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

MARCA = b"notesbk\x01"
BLOQUE = 64 * 1024 + 16


class NoSeAbre(Exception):
    pass


def abrir(datos, contrasena):
    """Devuelve el .zip que hay dentro del respaldo."""
    if len(datos) < 60 or not datos.startswith(MARCA):
        raise NoSeAbre("Ese archivo no es un respaldo con contraseña.")
    cabeza, comprobacion, resto = datos[:28], datos[28:44], datos[44:]
    vueltas, sal = int.from_bytes(cabeza[8:12], "big"), cabeza[12:]
    # igual que la app: «á» siempre como una sola letra y sin espacios en los extremos
    limpia = unicodedata.normalize("NFC", contrasena).strip("".join(map(chr, range(33))))
    caja = AESGCM(hashlib.pbkdf2_hmac("sha512", limpia.encode(), sal, vueltas, 32))

    def nonce(numero, tipo):
        return numero.to_bytes(11, "big") + bytes([tipo])

    try:
        caja.decrypt(nonce(0, 2), comprobacion, cabeza)
    except InvalidTag:
        raise NoSeAbre("La contraseña no es la de este respaldo.") from None
    bloques = [resto[i:i + BLOQUE] for i in range(0, len(resto), BLOQUE)]
    try:
        return b"".join(caja.decrypt(nonce(i, 1 if i == len(bloques) - 1 else 0), b, None) for i, b in enumerate(bloques))
    except InvalidTag:
        raise NoSeAbre("El respaldo está dañado o incompleto.") from None


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    ruta = sys.argv[1]
    salida = os.path.splitext(ruta)[0] + ".zip"
    if os.path.exists(salida):
        sys.exit(f"Ya existe {salida}. Muévelo o bórralo y vuelve a intentarlo.")
    try:
        with open(ruta, "rb") as f:
            contenido = abrir(f.read(), getpass.getpass("Contraseña del respaldo: "))
    except (OSError, NoSeAbre) as e:
        sys.exit(str(e))
    with open(salida, "wb") as f:
        f.write(contenido)
    print("Listo:", salida)


if __name__ == "__main__":
    main()
