#!/usr/bin/env python3
"""Crea la firma de la app a partir de una frase secreta.

Android solo deja instalar una versión nueva encima de la anterior (sin borrar tus notas ni tu sesión) si las dos llevan
la misma firma. Normalmente eso obliga a guardar un archivo; aquí la firma se calcula desde tu frase, así que con la misma
frase sale siempre la misma firma, en cualquier computadora.

    TEXTGRAM_FIRMA="tu frase" python3 herramientas/firma.py <archivo.keystore> <contraseña del archivo> [tienda]

Con «tienda» sale la otra firma, la del paquete para Google Play. La tienda solo la usa para saber que quien sube la app
eres tú; la app que instala la gente la firma Google con una llave suya. Por eso la versión de la tienda no se puede
instalar encima del APK, ni al revés.
"""
import datetime
import hashlib
import os
import sys
import unicodedata

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

MINIMO = 20
ORDEN_P256 = 0xFFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551


def certificar(clave, semilla, nombre):
    # Android compara el certificado byte por byte: fechas, número de serie y firma tienen que salir siempre iguales
    nombre = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, nombre)])
    igual = {"ecdsa_deterministic": True} if isinstance(clave, ec.EllipticCurvePrivateKey) else {} # RSA ya firma siempre igual
    return (
        x509.CertificateBuilder()
        .subject_name(nombre).issuer_name(nombre).public_key(clave.public_key())
        .serial_number(int.from_bytes(hashlib.sha256(semilla).digest()[:8], "big") | 1)
        .not_valid_before(datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc))
        .not_valid_after(datetime.datetime(2076, 1, 1, tzinfo=datetime.timezone.utc))
        .sign(clave, hashes.SHA256(), **igual)
    )


def crear(frase):
    # La clave pública va en el APK, así que alguien podría probar frases: scrypt hace que cada intento cueste mucho
    # Los nombres de aquí y de más abajo son los del principio del proyecto. No se cambian: con otros saldría otra firma
    semilla = hashlib.scrypt(frase.encode("utf-8"), salt=b"mx.textgram.messenger firma v1", n=2 ** 18, r=8, p=1, maxmem=2 ** 29, dklen=64)
    clave = ec.derive_private_key(int.from_bytes(semilla, "big") % (ORDEN_P256 - 1) + 1, ec.SECP256R1())
    return clave, certificar(clave, semilla, "TextGram")


def es_primo(n, azar):
    """Miller-Rabin con 40 vueltas: la probabilidad de equivocarse es menor que una en 10 a la 24."""
    d, s = n - 1, 0
    while d % 2 == 0:
        d, s = d // 2, s + 1
    for _ in range(40):
        x = pow(int.from_bytes(azar(n.bit_length() // 8), "big") % (n - 3) + 2, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(s - 1):
            x = x * x % n
            if x == n - 1:
                break
        else:
            return False
    return True


def crear_para_la_tienda(frase):
    """Google Play pide RSA. Sus dos primos salen de la frase, buscados siempre en el mismo orden."""
    semilla = hashlib.scrypt(frase.encode("utf-8"), salt=b"mx.feraga.app tienda v1", n=2 ** 18, r=8, p=1, maxmem=2 ** 29, dklen=64)
    vez = 0

    def azar(bytes_):
        nonlocal vez
        vez += 1
        return hashlib.shake_256(semilla + vez.to_bytes(8, "big")).digest(bytes_)

    chicos = [n for n in range(3, 2000, 2) if all(n % d for d in range(3, int(n ** 0.5) + 1, 2))]
    e, bits, primos = 65537, 2048, []
    while len(primos) < 2:
        # los dos bits más altos en 1, para que el producto mida justo el doble
        n = int.from_bytes(azar(bits // 8), "big") | 3 << (bits - 2) | 1
        if (n - 1) % e and all(n % c for c in chicos) and es_primo(n, azar):
            primos.append(n)
    p, q = max(primos), min(primos)
    d = pow(e, -1, (p - 1) * (q - 1))
    clave = rsa.RSAPrivateNumbers(p, q, d, d % (p - 1), d % (q - 1), pow(q, -1, p), rsa.RSAPublicNumbers(e, p * q)).private_key()
    return clave, certificar(clave, semilla, "FERAGA")


def main():
    tienda = sys.argv[3:] == ["tienda"]
    if len(sys.argv) != 3 and not tienda:
        sys.exit(__doc__)
    # algunos teclados escriben «á» como una letra y otros como dos: se unifica para que dé la misma firma
    frase = unicodedata.normalize("NFC", os.environ.get("TEXTGRAM_FIRMA", "")).strip()
    if len(frase) < MINIMO:
        sys.exit(f"La frase de TEXTGRAM_FIRMA debe tener al menos {MINIMO} caracteres.")
    clave, certificado = crear_para_la_tienda(frase) if tienda else crear(frase)
    with open(sys.argv[1], "wb") as f:
        f.write(pkcs12.serialize_key_and_certificates(b"textgram", clave, certificado, None, serialization.BestAvailableEncryption(sys.argv[2].encode())))
    print("Huella de la firma para la tienda:" if tienda else "Huella de la firma:", certificado.fingerprint(hashes.SHA256()).hex(":"))


if __name__ == "__main__":
    main()
