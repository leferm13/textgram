#!/usr/bin/env python3
"""Crea la firma de la app a partir de una frase secreta.

Android solo deja instalar una versión nueva encima de la anterior (sin borrar tus notas ni tu sesión) si las dos llevan
la misma firma. Normalmente eso obliga a guardar un archivo; aquí la firma se calcula desde tu frase, así que con la misma
frase sale siempre la misma firma, en cualquier computadora.

    TEXTGRAM_FIRMA="tu frase" python3 herramientas/firma.py <archivo.keystore> <contraseña del archivo>
"""
import datetime
import hashlib
import os
import sys
import unicodedata

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

MINIMO = 20
ORDEN_P256 = 0xFFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551


def crear(frase):
    # La clave pública va en el APK, así que alguien podría probar frases: scrypt hace que cada intento cueste mucho
    # Los nombres de aquí y de más abajo son los del principio del proyecto. No se cambian: con otros saldría otra firma
    semilla = hashlib.scrypt(frase.encode("utf-8"), salt=b"mx.textgram.messenger firma v1", n=2 ** 18, r=8, p=1, maxmem=2 ** 29, dklen=64)
    clave = ec.derive_private_key(int.from_bytes(semilla, "big") % (ORDEN_P256 - 1) + 1, ec.SECP256R1())
    # Android compara el certificado byte por byte: fechas, número de serie y firma tienen que salir siempre iguales
    nombre = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "TextGram")])
    certificado = (
        x509.CertificateBuilder()
        .subject_name(nombre).issuer_name(nombre).public_key(clave.public_key())
        .serial_number(int.from_bytes(hashlib.sha256(semilla).digest()[:8], "big") | 1)
        .not_valid_before(datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc))
        .not_valid_after(datetime.datetime(2076, 1, 1, tzinfo=datetime.timezone.utc))
        .sign(clave, hashes.SHA256(), ecdsa_deterministic=True)
    )
    return clave, certificado


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    # algunos teclados escriben «á» como una letra y otros como dos: se unifica para que dé la misma firma
    frase = unicodedata.normalize("NFC", os.environ.get("TEXTGRAM_FIRMA", "")).strip()
    if len(frase) < MINIMO:
        sys.exit(f"La frase de TEXTGRAM_FIRMA debe tener al menos {MINIMO} caracteres.")
    clave, certificado = crear(frase)
    with open(sys.argv[1], "wb") as f:
        f.write(pkcs12.serialize_key_and_certificates(b"textgram", clave, certificado, None, serialization.BestAvailableEncryption(sys.argv[2].encode())))
    print("Huella de la firma:", certificado.fingerprint(hashes.SHA256()).hex(":"))


if __name__ == "__main__":
    main()
