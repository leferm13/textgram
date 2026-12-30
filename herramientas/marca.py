#!/usr/bin/env python3
"""Cambia el nombre, los identificadores y las claves de la app oficial por los de FERAGA.

    python3 herramientas/marca.py <carpeta con el código de Telegram>

Son sustituciones repartidas en muchos archivos; los cambios de comportamiento están en parches/. Si Telegram cambia algo
de lugar, el script se detiene y dice qué no encontró, en vez de dejar la app a medias.
"""
import os
import re
import sys

APP_ID = "mx.feraga.app"
BASE = "Telegram"
NOMBRE = "FERAGA"
AQUI = os.path.dirname(os.path.abspath(__file__))

# Textos que se reescriben completos. En los idiomas que no están aquí se quita el original y queda el inglés.
PROPIOS = {
    "Page1Title": {"en": "FERAGA", "es": "FERAGA"},
    "Page1Message": {
        "en": "An **unofficial** app for the **Telegram** network,\\nwith notes and a document scanner.",
        "es": "App **no oficial** para la red de **Telegram**,\\ncon notas y escáner de documentos.",
    },
    "TelegramVersion": {
        "en": "FERAGA %1$s\\nUnofficial app based on Telegram",
        "es": "FERAGA %1$s\\nApp no oficial basada en Telegram",
    },
}


class Codigo:
    def __init__(self, raiz):
        self.raiz = raiz
        self.fallas = []

    def leer(self, ruta):
        try:
            with open(os.path.join(self.raiz, ruta), encoding="utf-8", newline="") as f:
                return f.read()
        except FileNotFoundError:
            self.fallas.append(f"no existe {ruta}")
            return ""

    def escribir(self, ruta, texto):
        with open(os.path.join(self.raiz, ruta), "w", encoding="utf-8", newline="") as f:
            f.write(texto)

    def cambiar(self, ruta, pares):
        """pares: [(texto, reemplazo, veces que debe aparecer), ...]; con veces=None basta con que aparezca."""
        s = self.leer(ruta)
        if not s:
            return
        for viejo, nuevo, veces in pares:
            n = s.count(viejo)
            if n == 0 or (veces is not None and n != veces):
                self.fallas.append(f"{ruta}: «{viejo}» aparece {n} veces y se esperaban {veces or 'una o más'}")
            s = s.replace(viejo, nuevo)
        self.escribir(ruta, s)

    def ajustar(self, ruta, reglas):
        """reglas: [(expresión regular, reemplazo), ...]; cada una debe encontrar exactamente un lugar."""
        s = self.leer(ruta)
        if not s:
            return
        for patron, nuevo in reglas:
            s, n = re.subn(patron, nuevo, s)
            if n != 1:
                self.fallas.append(f"{ruta}: «{patron}» aparece {n} veces y se esperaba 1")
        self.escribir(ruta, s)


def cadena(clave):
    return re.compile(r'([ \t]*<string name="%s"[^>]*>)(.*?)(</string>[ \t]*\r?\n?)' % re.escape(clave), re.S)


def claves_de_la_app():
    """La lista de textos que hablan de la app vive en un solo lugar: TextGram.java."""
    with open(os.path.join(AQUI, "..", "nuevo", "TMessagesProj", "src", "main", "java", "mx", "textgram", "TextGram.java"), encoding="utf-8") as f:
        s = f.read()
    bloque = s[s.index("ABOUT_APP = setOf("):]
    return re.findall(r"R\.string\.(\w+)", bloque[:bloque.index(");")])


def textos(c):
    res = "TMessagesProj/src/main/res"
    claves = claves_de_la_app()
    for carpeta in sorted(os.listdir(os.path.join(c.raiz, res))):
        ruta = f"{res}/{carpeta}/strings.xml"
        if not carpeta.startswith("values") or not os.path.exists(os.path.join(c.raiz, ruta)):
            continue
        idioma = {"values": "en", "values-es": "es"}.get(carpeta)
        s = c.leer(ruta)

        for clave in claves:
            m = cadena(clave).search(s)
            if not m:
                if idioma == "en":
                    c.fallas.append(f"{ruta}: ya no existe el texto {clave}; quítalo de TextGram.java")
                continue
            # los contactos se sincronizan con los servidores de Telegram: ahí solo cambia quién pide el permiso
            texto = m[2].replace(BASE, NOMBRE, 1 if clave == "ContactsPermissionAlert" else -1)
            s = s[:m.start()] + m[1] + texto + m[3] + s[m.end():]

        for clave, texto in (("AppName", NOMBRE), ("AppNameBeta", NOMBRE + " Beta")):
            s = cadena(clave).sub(lambda m: m[1] + texto + m[3], s)
        for clave, porIdioma in PROPIOS.items():
            if idioma and not cadena(clave).search(s):
                c.fallas.append(f"{ruta}: falta el texto {clave}")
            s = cadena(clave).sub(lambda m: m[1] + porIdioma[idioma] + m[3] if idioma else "", s)

        if idioma and 'name="TextGramNotes"' not in s:
            with open(os.path.join(AQUI, "..", "textos", f"nuevos.{idioma}.xml"), encoding="utf-8") as f:
                nuevos = re.search(r"<resources>\r?\n(.*?)</resources>", f.read(), re.S)[1]
            fin = s.rindex("</resources>")
            s = s[:fin] + nuevos + s[fin:]
        c.escribir(ruta, s)


def identificadores(c):
    """Sin esto FERAGA no podría instalarse junto al Telegram oficial, o se mezclarían sus cuentas y contactos."""
    java = "TMessagesProj/src/main/java/org/telegram"
    xml = "TMessagesProj/src/main/res/xml"
    viejo, tipo = "org.telegram.messenger", "vnd.android.cursor.item/vnd."
    c.cambiar("gradle.properties", [(f"APP_PACKAGE={viejo}\n", f"APP_PACKAGE={APP_ID}\n", 1)])
    c.cambiar(f"{java}/messenger/ContactsController.java", [
        (f'"{viejo}"', f'"{APP_ID}"', None),
        (tipo + viejo, tipo + APP_ID, None),
    ])
    c.cambiar(f"{java}/ui/LaunchActivity.java", [(tipo + viejo, tipo + APP_ID, None)])
    c.cambiar("TMessagesProj/src/main/AndroidManifest.xml", [(tipo + viejo, tipo + APP_ID, None)])
    c.cambiar(f"{xml}/contacts.xml", [(tipo + viejo, tipo + APP_ID, None)])
    c.cambiar(f"{xml}/auth.xml", [(f'accountType="{viejo}"', f'accountType="{APP_ID}"', 1)])
    c.cambiar(f"{xml}/sync_contacts.xml", [(f'accountType="{viejo}"', f'accountType="{APP_ID}"', 1)])
    c.cambiar(f"{xml}/auth_menu.xml", [(f'targetPackage="{viejo}"', f'targetPackage="{APP_ID}"', 1)])


def claves(c):
    """Quita las claves de la app oficial y apaga lo que solo funciona con su firma. Las tuyas llegan al compilar."""
    marca = " // [TEXTGRAM]"
    c.ajustar("TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java", [
        (r"APP_ID = \d+;", "APP_ID = BuildConfig.TEXTGRAM_API_ID;" + marca),
        (r'APP_HASH = "[^"]*";', "APP_HASH = BuildConfig.TEXTGRAM_API_HASH;" + marca),
        (r'SAFETYNET_KEY = "[^"]*";', 'SAFETYNET_KEY = "";' + marca),
        (r'GOOGLE_AUTH_CLIENT_ID = "[^"]*";', 'GOOGLE_AUTH_CLIENT_ID = "";' + marca),
        (r'PLAYSTORE_APP_URL = "[^"]*";', "PLAYSTORE_APP_URL = BuildConfig.TEXTGRAM_UPDATES_URL;" + marca),
        (r"CHECK_UPDATES = true;", "CHECK_UPDATES = false;" + marca),
        (r"IS_BILLING_UNAVAILABLE = false;", "IS_BILLING_UNAVAILABLE = true;" + marca),
        (r"SUPPORTS_PASSKEYS = true;", "SUPPORTS_PASSKEYS = false;" + marca),
        (r"SUPPORTS_FPNV = true;", "SUPPORTS_FPNV = false;" + marca),
    ])
    # «Iniciar sesión con Google», al entrar con un correo o al cambiarlo: Google solo se lo acepta a la app oficial. Queda el código que llega al correo
    c.cambiar("TMessagesProj/src/main/java/org/telegram/ui/LoginActivity.java", [
        ('int v = params.getBoolean("googleSignInAllowed") && ', 'int v = /* [TEXTGRAM] */ false && params.getBoolean("googleSignInAllowed") && ', 2),
    ])
    # las llaves de acceso (passkeys): SUPPORTS_PASSKEYS quita casi todo, menos lo que dice de ellas en los Ajustes y un enlace que las abre
    c.cambiar("TMessagesProj/src/main/java/org/telegram/ui/SettingsActivity.java", [("getString(R.string.SettingsPrivacySecurityInfo)", "getString(R.string.TextGramPrivacyInfo /* [TEXTGRAM] */)", 1)])
    c.cambiar("TMessagesProj/src/main/java/org/telegram/ui/LinkManager.java", [('"passkey".equalsIgnoreCase(second) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)', '"passkey".equalsIgnoreCase(second) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && BuildVars.SUPPORTS_PASSKEYS /* [TEXTGRAM] */)', 1)])
    # los valores entre llaves los pone TMessagesProj_App/build.gradle
    c.ajustar("TMessagesProj/config/release/AndroidManifest_SDK23.xml", [
        (r'([ \t]*)<meta-data android:name="com\.google\.android\.maps\.v2\.API_KEY" android:value="[^"]*" />',
         r'\1<meta-data android:name="com.google.android.maps.v2.API_KEY" android:value="${textgramMapsKey}" />\n'
         r'\1<meta-data android:name="firebase_messaging_auto_init_enabled" android:value="${textgramPush}" />'),
    ])


def colores(c):
    """El azul de las barras del sistema mientras la app arranca. El resto sale del tema (ver TextGram.java)."""
    for carpeta in ("values-v21", "values-v31"):
        c.cambiar(f"TMessagesProj/src/main/res/{carpeta}/styles.xml", [("#527da3", "#7657DA", None), ("#426482", "#5636C2", None)])


def imagenes(c):
    """Quita las capas de los íconos de Telegram. Los propios están en nuevo/ con otros nombres (ver iconos.py)."""
    res = os.path.join(c.raiz, "TMessagesProj/src/main/res")
    sobran = [os.path.join(carpeta, archivo) for carpeta in sorted(os.listdir(res)) for archivo in sorted(os.listdir(os.path.join(res, carpeta)))
              if carpeta.startswith(("drawable", "mipmap")) and re.fullmatch(r"icon_(\d_)?(background|foreground)(_round|_sa)?\.\w+|icon_plane\.xml", archivo)]
    if len(sobran) < 60:
        c.fallas.append(f"solo encontré {len(sobran)} imágenes de los íconos de Telegram: cambiaron de nombre o de lugar")
    for ruta in sobran:
        os.remove(os.path.join(res, ruta))


def main():
    if len(sys.argv) != 2 or not os.path.isdir(os.path.join(sys.argv[1], "TMessagesProj")):
        sys.exit(__doc__)
    c = Codigo(sys.argv[1])
    textos(c)
    identificadores(c)
    claves(c)
    colores(c)
    imagenes(c)
    if c.fallas:
        sys.exit("No pude aplicar la marca FERAGA:\n  - " + "\n  - ".join(c.fallas))
    print("Marca FERAGA aplicada")


if __name__ == "__main__":
    main()
