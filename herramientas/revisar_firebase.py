#!/usr/bin/env python3
"""Revisa que lo que llega por la entrada sea el google-services.json de esta app. Si no lo es, dice qué pasó y termina con error.

    python3 herramientas/revisar_firebase.py < google-services.json

Firebase entrega dos archivos .json. Este viaja dentro del APK y no es secreto. El otro, el de la clave privada, solo se sube
a my.telegram.org: con él cualquiera podría mandar avisos a nombre de la app.
"""
import json
import sys

from marca import APP_ID


def problema(texto):
    try:
        datos = json.loads(texto)
    except ValueError:
        return "El archivo de Firebase está incompleto. Copia todo su contenido, desde la primera llave hasta la última."
    if not isinstance(datos, dict) or "private_key" in datos or datos.get("type") == "service_account":
        return "Ese no es google-services.json. Si es el de la clave privada, no va aquí: solo se sube a my.telegram.org."
    apps = [c.get("client_info", {}).get("android_client_info", {}).get("package_name") for c in datos.get("client", []) if isinstance(c, dict)]
    if APP_ID not in apps:
        return f"El archivo de Firebase es de otra app ({', '.join(filter(None, apps)) or 'no dice cuál'}). Tiene que ser de {APP_ID}."
    return None


if __name__ == "__main__":
    falla = problema(sys.stdin.read())
    if falla:
        sys.exit(falla)
