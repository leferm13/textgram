#!/usr/bin/env python3
"""Hace los íconos de Ferraga, el logotipo y las demás imágenes a partir de lo que hay en arte/.

Las imágenes ya vienen hechas en nuevo/; solo hace falta correrlo si cambias algo de arte/ o de este archivo:

    pip install cairocffi pillow fonttools brotli
    python3 herramientas/iconos.py --letra figtree-latin-800-normal.woff2

Sin --letra se conserva el logotipo «Ferraga» que ya está en nuevo/.

En arte/ está el monograma de cada ícono con fondo transparente (claro, oscuro, azul, marino y morado), el fondo del oscuro
y trazos.json, el mismo monograma en líneas, para lo que se dibuja chico o animado.
"""
import argparse
import io
import json
import os

import cairocffi as cairo
from PIL import Image, ImageDraw, ImageFilter

AQUI = os.path.dirname(os.path.abspath(__file__))
ARTE = os.path.join(AQUI, "..", "arte")
RES = os.path.join(AQUI, "..", "nuevo", "TMessagesProj", "src", "main", "res")
AVISO = "<!-- Ferraga: generado por herramientas/iconos.py -->\n"
DENSIDADES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

# Los cinco íconos. El oscuro no tiene un color de fondo sino una imagen.
FONDOS = {"light": ("claro", "#FFFFFF"), "dark": ("oscuro", None), "blue": ("azul", "#0039D4"), "navy": ("marino", "#01091E"), "purple": ("morado", "#6D15E4")}
# Cada uno ocupa un lugar que ya existía en el manifiesto de Telegram, así no se pierde el que la persona tenía elegido.
# El primero es el automático: claro de día y oscuro cuando el teléfono está en modo oscuro.
LUGARES = {"ic_launcher": "auto", "icon_6_launcher": "light", "icon_4_launcher": "dark", "icon_3_launcher": "blue", "icon_5_launcher": "navy", "icon_2_launcher": "purple"}
MARCA = "#6D15E4"
ALTO = 55                    # del monograma, en un lienzo de 108 dp; lo que nunca se recorta es un círculo de 66


# --- Trazos: líneas y curvas cúbicas, para usarlos igual en PNG y en vectores de Android

class Trazo:
    def __init__(self, ops=None):
        self.ops = ops or []

    def m(self, x, y):
        self.ops.append(("M", [(x, y)]))
        return self

    def l(self, x, y):
        self.ops.append(("L", [(x, y)]))
        return self

    def c(self, *p):
        self.ops.append(("C", [(p[0], p[1]), (p[2], p[3]), (p[4], p[5])]))
        return self

    def z(self):
        self.ops.append(("Z", []))
        return self

    def __add__(self, otro):
        return Trazo(self.ops + otro.ops)

    def mover(self, escala, dx=0.0, dy=0.0):
        return Trazo([(o, [(x * escala + dx, y * escala + dy) for x, y in pts]) for o, pts in self.ops])

    def datos(self, dec=2):
        def n(v):
            s = f"{v:.{dec}f}".rstrip("0").rstrip(".")
            return "0" if s in ("", "-0") else s
        return " ".join(o + " ".join(f"{n(x)},{n(y)}" for x, y in pts) for o, pts in self.ops)

    def a_cairo(self, cr):
        for o, p in self.ops:
            if o == "M":
                cr.move_to(*p[0])
            elif o == "L":
                cr.line_to(*p[0])
            elif o == "C":
                cr.curve_to(*p[0], *p[1], *p[2])
            else:
                cr.close_path()


def disco(cx, cy, r):
    k = 0.5522847 * r
    return (Trazo().m(cx, cy - r).c(cx + k, cy - r, cx + r, cy - k, cx + r, cy).c(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
            .c(cx - k, cy + r, cx - r, cy + k, cx - r, cy).c(cx - r, cy - k, cx - k, cy - r, cx, cy - r).z())


def leer_trazos():
    def trazo(ops):
        return Trazo([(o[0], [tuple(p) for p in o[1:]]) for o in ops])
    with open(f"{ARTE}/trazos.json", encoding="utf-8") as f:
        t = json.load(f)
    blanco = Trazo()
    for ops in t["blanco"]:
        blanco += trazo(ops)
    return blanco, {n: [(trazo(p["trazo"]), p["degradado"]) for p in t[n]] for n in ("claro", "oscuro")}


# El monograma con centro en 0,0 y 100 de alto: de un solo color, y en sus tres cintas con degradado
MONOGRAMA, CINTAS = leer_trazos()


def color(h, a=1.0):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)) + (a,)


def lienzo(ancho, alto):
    s = cairo.ImageSurface(cairo.FORMAT_ARGB32, ancho, alto)
    return s, cairo.Context(s)


def rellenar(cr, trazo, tinta):
    cr.new_path()
    trazo.a_cairo(cr)
    cr.set_source_rgba(*color(tinta))
    cr.fill()


def monograma(cr, cx, cy, alto, tinta="#FFFFFF"):
    rellenar(cr, MONOGRAMA.mover(alto / 100, cx, cy), tinta)


def imagen(superficie):
    b = io.BytesIO()
    superficie.write_to_png(b)
    return Image.open(b).convert("RGBA")


def guardar(im, ruta, **opciones):
    os.makedirs(os.path.dirname(ruta), exist_ok=True)
    (im if isinstance(im, Image.Image) else imagen(im)).save(ruta, **opciones)


def escribir(ruta, texto):
    os.makedirs(os.path.dirname(ruta), exist_ok=True)
    with open(ruta, "w", encoding="utf-8") as f:
        f.write(texto)


# --- Íconos

def arte(nombre):
    return Image.open(f"{ARTE}/{nombre}.webp").convert("RGBA")


def frente(clave, lado, alto=ALTO / 108):
    """El monograma centrado en un cuadro transparente."""
    m = arte(FONDOS[clave][0])
    t = (round(m.width * lado * alto / m.height), round(lado * alto))
    capa = Image.new("RGBA", (lado, lado))
    capa.alpha_composite(m.convert("RGBa").resize(t, Image.LANCZOS).convert("RGBA"), ((lado - t[0]) // 2, (lado - t[1]) // 2))
    return capa


def fondo(clave, lado):
    if FONDOS[clave][1]:
        return Image.new("RGBA", (lado, lado), FONDOS[clave][1])
    return arte("oscuro_fondo").resize((lado, lado), Image.LANCZOS)


def mitades(a, b):
    """Una diagonal: arriba a la izquierda una imagen y abajo a la derecha la otra."""
    n, k = a.width, 4
    corte = Image.new("L", (n * k, n * k), 0)
    ImageDraw.Draw(corte).polygon([(n * k, 0), (n * k, n * k), (0, n * k)], fill=255)
    return Image.composite(b, a, corte.resize((n, n), Image.LANCZOS))


def iconos():
    for d, k in DENSIDADES.items():
        t = round(108 * k)
        for clave in FONDOS:
            guardar(frente(clave, t), f"{RES}/mipmap-{d}/appicon_{clave}_fg.webp", quality=96, method=6)
        guardar(mitades(frente("light", t), frente("dark", t)), f"{RES}/mipmap-{d}/appicon_auto_fg.webp", quality=96, method=6)

        # antes de Android 8: el ícono completo, de 48 dp
        t = round(48 * k)
        for archivo, clave in LUGARES.items():
            clave = "light" if clave == "auto" else clave
            for sufijo in ("", "_round"):
                g = t * 4
                margen = g * (0.04 if sufijo else 0.06)
                caja = (margen, margen, g - margen, g - margen)
                forma = Image.new("L", (g, g), 0)
                if sufijo:
                    ImageDraw.Draw(forma).ellipse(caja, fill=255)
                else:
                    ImageDraw.Draw(forma).rounded_rectangle(caja, radius=g * 0.22, fill=255)
                util = round(g - 2 * margen)
                # se ve lo mismo que deja un lanzador moderno: los 72 dp del centro de los 108
                grande = round(util * 108 / 72)
                capa = fondo(clave, grande)
                capa.alpha_composite(frente(clave, grande))
                corte = (grande - util) // 2
                pieza = Image.new("RGBA", (g, g))
                pieza.paste(capa.crop((corte, corte, corte + util, corte + util)), (round(margen), round(margen)))
                pieza.putalpha(forma)
                lienzo_ = Image.new("RGBA", (g, g))
                if clave == "light":  # el blanco necesita una sombra para no perderse en fondos claros
                    sombra = Image.new("RGBA", (g, g), (20, 30, 80, 0))
                    sombra.putalpha(forma.filter(ImageFilter.GaussianBlur(g * 0.012)).point(lambda v: v * 0.45))
                    lienzo_.alpha_composite(sombra, (0, round(g * 0.008)))
                lienzo_.alpha_composite(pieza)
                guardar(lienzo_.convert("RGBa").resize((t, t), Image.LANCZOS).convert("RGBA"), f"{RES}/mipmap-{d}/{archivo}{sufijo}.png")

    guardar(fondo("dark", 432).convert("RGB"), f"{RES}/drawable-nodpi/appicon_dark_bg.webp", quality=94, method=6)
    # vista previa del automático en Ajustes: mitad y mitad
    guardar(mitades(fondo("light", 432), fondo("dark", 432)).convert("RGB"), f"{RES}/drawable-nodpi/appicon_auto_bg.webp", quality=94, method=6)
    for clave, (_, c) in FONDOS.items():
        if c:
            escribir(f"{RES}/drawable/appicon_{clave}_bg.xml", '<?xml version="1.0" encoding="utf-8"?>\n' + AVISO +
                     f'<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n    <solid android:color="{c}" />\n</shape>\n')

    # Android 8 en adelante. La versión -night la elige el sistema cuando está en modo oscuro.
    def adaptable(clave):
        return ('<?xml version="1.0" encoding="utf-8"?>\n' + AVISO + '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                f'    <background android:drawable="@drawable/appicon_{clave}_bg" />\n    <foreground android:drawable="@mipmap/appicon_{clave}_fg" />\n'
                '    <monochrome android:drawable="@drawable/appicon_mono" />\n</adaptive-icon>\n')
    for archivo, clave in LUGARES.items():
        for sufijo in ("", "_round"):
            escribir(f"{RES}/mipmap-anydpi-v26/{archivo}{sufijo}.xml", adaptable("light" if clave == "auto" else clave))
            if clave == "auto":
                escribir(f"{RES}/mipmap-night-anydpi-v26/{archivo}{sufijo}.xml", adaptable("dark"))
    escribir(f"{RES}/drawable/appicon_mono.xml", vector(108, 108, [(MONOGRAMA.mover(0.9 * ALTO / 100, 54, 54), "#FFFFFF")]))


def vector(ancho, alto, trazos, dp=None):
    dp = dp or (ancho, alto)
    cuerpo = "".join(f'    <path\n        android:fillColor="{c}"\n        android:pathData="{t.datos()}" />\n' for t, c in trazos)
    return ('<?xml version="1.0" encoding="utf-8"?>\n' + AVISO + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{dp[0]:g}dp"\n    android:height="{dp[1]:g}dp"\n    android:viewportWidth="{ancho:g}"\n    android:viewportHeight="{alto:g}">\n{cuerpo}</vector>\n')


# --- Lo demás que lleva el símbolo dentro de la app

def otras_imagenes():
    for d, k in DENSIDADES.items():
        # aviso en la barra de estado: silueta blanca de 24 dp (no hay en xxxhdpi en el original)
        if d != "xxxhdpi":
            t = round(24 * k)
            s, cr = lienzo(t, t)
            monograma(cr, t / 2, t / 2, t * 0.92)
            guardar(s, f"{RES}/drawable-{d}/notification.webp", lossless=True)
        # círculo de color con el símbolo: contactos en avisos, accesos directos y términos del servicio
        for nombre, dp, ext in (("ic_launcher_dr", 48, "webp"), ("book_logo", 15, "webp"), ("logo_middle", 68, None)):
            if nombre == "logo_middle":
                if d == "xxxhdpi":
                    continue
                ext = "png" if d in ("xhdpi", "xxhdpi") else "webp"
            t = round(dp * k) if nombre != "book_logo" else {"mdpi": 15, "hdpi": 22, "xhdpi": 30, "xxhdpi": 45, "xxxhdpi": 60}[d]
            s, cr = lienzo(t, t)
            rellenar(cr, disco(t / 2, t / 2, t / 2), MARCA)
            monograma(cr, t / 2, t / 2, t * 0.68)
            guardar(s, f"{RES}/drawable-{d}/{nombre}.{ext}", **({"lossless": True} if ext == "webp" else {}))
        # símbolo de la animación de bienvenida: se dibuja con un ancla de (6, -5) dp, por eso va corrido
        if d != "xxxhdpi":
            an, al = {"mdpi": (82, 74), "hdpi": (123, 111), "xhdpi": (164, 148), "xxhdpi": (246, 222)}[d]
            s, cr = lienzo(an, al)
            monograma(cr, an / 2 + 6 * k, al / 2 - 5 * k + 1 * k, 60 * k)
            guardar(s, f"{RES}/drawable-{d}/intro_tg_plane.webp", lossless=True)


def arranque():
    """Animación de arranque de Android 12+: el monograma aparece creciendo, claro u oscuro según el sistema."""
    def pieza(i, trazo, g):
        e, n = 1.5, len(g["colores"])  # 150 de los 320 del lienzo; el sistema solo recorta fuera de un círculo de 213
        colores = "".join(f'                                <item android:offset="{j / (n - 1):.4g}" android:color="{c}" />\n' for j, c in enumerate(g["colores"]))
        return (f'                <path\n                    android:name="cinta{i}"\n                    android:fillAlpha="0"\n                    android:pathData="{trazo.mover(e, 160, 160).datos()}">\n'
                f'                    <aapt:attr name="android:fillColor">\n                        <gradient\n                            android:type="linear"\n'
                f'                            android:startX="{g["p0"][0] * e + 160:.2f}"\n                            android:startY="{g["p0"][1] * e + 160:.2f}"\n'
                f'                            android:endX="{g["p1"][0] * e + 160:.2f}"\n                            android:endY="{g["p1"][1] * e + 160:.2f}">\n{colores}'
                '                        </gradient>\n                    </aapt:attr>\n                </path>\n')

    def animacion(prop, inicio, dura, de, a, curva):
        return (f'                <objectAnimator\n                    android:duration="{dura}"\n                    android:interpolator="@android:anim/{curva}"\n'
                f'                    android:propertyName="{prop}"\n                    android:startOffset="{inicio}"\n                    android:valueFrom="{de}"\n                    android:valueTo="{a}"\n'
                '                    android:valueType="floatType" />\n')

    for carpeta, nombre in (("drawable", "claro"), ("drawable-night", "oscuro")):
        cintas = "".join(pieza(i, t, g) for i, (t, g) in enumerate(CINTAS[nombre]))
        alfas = "".join(f'    <target android:name="cinta{i}">\n        <aapt:attr name="android:animation">\n            <set>\n{animacion("fillAlpha", 150 + 50 * i, 150, 0, 1, "linear_interpolator")}'
                        '            </set>\n        </aapt:attr>\n    </target>\n' for i in range(len(CINTAS[nombre])))
        escribir(f"{RES}/{carpeta}/tg_splash_320.xml", f'''<?xml version="1.0" encoding="utf-8"?>
{AVISO}<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt">
    <aapt:attr name="android:drawable">
        <vector
            android:name="splash"
            android:width="320dp"
            android:height="320dp"
            android:viewportWidth="320"
            android:viewportHeight="320">
            <group
                android:name="monograma"
                android:pivotX="160"
                android:pivotY="160"
                android:scaleX="0.6"
                android:scaleY="0.6">
{cintas}            </group>
        </vector>
    </aapt:attr>
    <target android:name="monograma">
        <aapt:attr name="android:animation">
            <set>
{animacion("scaleX", 150, 350, 0.6, 1, "overshoot_interpolator")}{animacion("scaleY", 150, 350, 0.6, 1, "overshoot_interpolator")}            </set>
        </aapt:attr>
    </target>
{alfas}</animated-vector>
''')


def logotipo(ruta_letra):
    """«Ferraga» como trazo, en los mismos marcos que ocupaba el logotipo original (bienvenida y lista de chats)."""
    from fontTools.pens.basePen import BasePen
    from fontTools.ttLib import TTFont

    class Pluma(BasePen):
        def __init__(self, gs, dx):
            super().__init__(gs)
            self.t, self.dx = Trazo(), dx

        def _moveTo(self, p): self.t.m(p[0] + self.dx, -p[1])
        def _lineTo(self, p): self.t.l(p[0] + self.dx, -p[1])
        def _curveToOne(self, a, b, c): self.t.c(a[0] + self.dx, -a[1], b[0] + self.dx, -b[1], c[0] + self.dx, -c[1])
        def _closePath(self): self.t.z()

    f = TTFont(ruta_letra)
    gs, cm, em, x, total = f.getGlyphSet(), f.getBestCmap(), f["head"].unitsPerEm, 0, Trazo()
    ajuste = {"Fe": -0.045, "er": -0.012, "rr": -0.012, "ra": -0.02, "ag": -0.012, "ga": -0.012}
    texto = "Ferraga"
    for i, ch in enumerate(texto):
        p = Pluma(gs, x)
        gs[cm[ord(ch)]].draw(p)
        total += p.t
        x += gs[cm[ord(ch)]].width + ajuste.get(texto[i:i + 2], 0) * em
    xs = [q[0] for _, pts in total.ops for q in pts]
    baja = max(q[1] for _, pts in total.ops for q in pts)  # lo que la g baja del renglón
    mayuscula = f["OS/2"].sCapHeight
    # (archivo, ancho, alto, altura de la T en el original, tamaño en dp, dónde va en su marco)
    for nombre, an, al, alto_t, dp, lugar in (("telegram_logo", 249, 57, 43, (83, 19), 0.5), ("telegram_logo_2", 269, 61, 46, (90, 20.4), 0)):
        largo = max(xs) - min(xs)
        e = min(alto_t / mayuscula, an / largo, (al - 1.5) / (mayuscula + baja))
        # las medidas del marco no cambian: en la bienvenida la palabra va al centro y en la lista de chats, al principio
        escribir(f"{RES}/drawable/{nombre}.xml", vector(an, al, [(total.mover(e, (an - largo * e) * lugar - min(xs) * e, 1 + mayuscula * e), "#FFFFFF")], dp))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--letra", help="tipografía (.ttf, .otf o .woff2) para rehacer el logotipo")
    a = ap.parse_args()
    iconos()
    otras_imagenes()
    arranque()
    if a.letra:
        logotipo(a.letra)
    print("Listo:", os.path.normpath(RES))
