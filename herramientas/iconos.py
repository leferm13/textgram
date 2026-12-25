#!/usr/bin/env python3
"""Dibuja el ícono, el logotipo y las demás imágenes de TextGram.

Las imágenes ya vienen hechas en nuevo/; solo hace falta correrlo si cambias la forma o los colores de abajo:

    pip install cairocffi pillow fonttools brotli
    python3 herramientas/iconos.py --letra figtree-latin-800-normal.woff2

Sin --letra se conserva el logotipo «TextGram» que ya está en nuevo/.
"""
import argparse
import io
import math
import os

import cairocffi as cairo
from PIL import Image

VIOLETA_CLARO, VIOLETA, VIOLETA_OSCURO = "#8F72EE", "#7657DA", "#5636C2"
TINTA = "#5B3CC4"            # renglones del ícono
AMARILLO = "#FFC94A"         # la esquina doblada
BLANCO = "#FFFFFF"

DENSIDADES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "nuevo", "TMessagesProj", "src", "main", "res")
AVISO = "<!-- TextGram: generado por herramientas/iconos.py -->\n"


# --- Trazos: solo líneas y curvas cúbicas, para usarlos igual en PNG, en vectores de Android y en SVG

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


def poligono(puntos):
    """Polígono con esquinas redondeadas: [(x, y, radio), ...] en orden."""
    n, t, inicio = len(puntos), Trazo(), None
    for i, (x, y, r) in enumerate(puntos):
        ax, ay, _ = puntos[i - 1]
        bx, by, _ = puntos[(i + 1) % n]
        da, db = math.hypot(ax - x, ay - y), math.hypot(bx - x, by - y)
        ua, ub = ((ax - x) / da, (ay - y) / da), ((bx - x) / db, (by - y) / db)
        ang = math.acos(max(-1, min(1, ua[0] * ub[0] + ua[1] * ub[1])))
        d = 0 if r == 0 else min(r / math.tan(ang / 2), da / 2, db / 2)
        p, q = (x + ua[0] * d, y + ua[1] * d), (x + ub[0] * d, y + ub[1] * d)
        t.m(*p) if inicio is None else t.l(*p)
        inicio = inicio or p
        if d:
            k = 4 / 3 * math.tan((math.pi - ang) / 4) * math.tan(ang / 2)  # arco de círculo aproximado
            t.c(p[0] - ua[0] * d * k, p[1] - ua[1] * d * k, q[0] - ub[0] * d * k, q[1] - ub[1] * d * k, *q)
    return t.z()


def barra(x1, x2, y, alto):
    r = alto / 2
    return poligono([(x1, y - r, r), (x2, y - r, r), (x2, y + r, r), (x1, y + r, r)])


def disco(cx, cy, r):
    k = 0.5522847 * r
    return (Trazo().m(cx, cy - r).c(cx + k, cy - r, cx + r, cy - k, cx + r, cy).c(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
            .c(cx - k, cy + r, cx - r, cy + k, cx - r, cy).c(cx - r, cy - k, cx - k, cy - r, cx, cy - r).z())


# --- El símbolo: un mensaje que también es una nota, con la esquina doblada. Vive en un cuadro de 100 × 100

HOJA = poligono([(12, 12, 16), (88, 12, 16), (88, 55, 0), (63, 80, 0), (47, 80, 2), (29, 95, 3), (29, 80, 0), (12, 80, 16)])
ESQUINA = poligono([(88, 55, 1.5), (63, 55, 9), (63, 80, 1.5)])
RENGLONES = barra(27, 73, 29.5, 7) + barra(27, 73, 44.5, 7) + barra(27, 49, 59.5, 7)
# en un solo color, la esquina se separa con un hueco y los renglones se calan
HOJA_CALADA = poligono([(12, 12, 16), (88, 12, 16), (88, 49, 0), (64, 49, 13), (57, 56, 13), (57, 80, 0), (47, 80, 2), (29, 95, 3), (29, 80, 0), (12, 80, 16)])
ESQUINA_SUELTA = poligono([(88, 57, 1.5), (65, 57, 8), (65, 80, 1.5)])
UN_COLOR = HOJA_CALADA + ESQUINA_SUELTA
CENTRO = (50, 50)


def color(h, a=1.0):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)) + (a,)


def lienzo(ancho, alto):
    s = cairo.ImageSurface(cairo.FORMAT_ARGB32, ancho, alto)
    return s, cairo.Context(s)


def rellenar(cr, trazo, tinta, regla=cairo.FILL_RULE_WINDING):
    cr.new_path()
    trazo.a_cairo(cr)
    cr.set_fill_rule(regla)
    cr.set_source(tinta) if isinstance(tinta, cairo.Pattern) else cr.set_source_rgba(*(color(tinta) if isinstance(tinta, str) else tinta))
    cr.fill()


def degradado(x0, y0, x1, y1, *colores):
    g = cairo.LinearGradient(x0, y0, x1, y1)
    for i, c in enumerate(colores):
        g.add_color_stop_rgba(i / (len(colores) - 1), *color(c))
    return g


def simbolo(cr, cx, cy, lado, hoja=BLANCO, esquina=AMARILLO, tinta=TINTA):
    e, dx, dy = lado / 100, cx - CENTRO[0] * lado / 100, cy - CENTRO[1] * lado / 100
    rellenar(cr, HOJA.mover(e, dx, dy), hoja)
    rellenar(cr, ESQUINA.mover(e, dx, dy), esquina)
    rellenar(cr, RENGLONES.mover(e, dx, dy), tinta)


def simbolo_un_color(cr, cx, cy, lado, tinta=BLANCO):
    e, dx, dy = lado / 100, cx - CENTRO[0] * lado / 100, cy - CENTRO[1] * lado / 100
    rellenar(cr, (UN_COLOR + RENGLONES).mover(e, dx, dy), tinta, cairo.FILL_RULE_EVEN_ODD)


def guardar(superficie, ruta, **opciones):
    os.makedirs(os.path.dirname(ruta), exist_ok=True)
    b = io.BytesIO()
    superficie.write_to_png(b)
    Image.open(b).convert("RGBA").save(ruta, **opciones)


def escribir(ruta, texto):
    os.makedirs(os.path.dirname(ruta), exist_ok=True)
    with open(ruta, "w", encoding="utf-8") as f:
        f.write(texto)


# --- Variantes que la app deja elegir en Ajustes: fondo (ángulo de Android + colores) y colores del símbolo

VARIANTES = {
    "": dict(angulo=270, fondo=(VIOLETA_CLARO, VIOLETA_OSCURO), hoja=BLANCO, esquina=AMARILLO, tinta=TINTA),
    "2_": dict(angulo=270, fondo=("#2C2750", "#14122B"), hoja=BLANCO, esquina=AMARILLO, tinta=TINTA),               # Nox
    "3_": dict(angulo=315, fondo=("#F06FB8", "#8C5BF0"), hoja=BLANCO, esquina="#FFD76A", tinta="#A24FD0"),           # Premium
    "4_": dict(angulo=315, fondo=("#2BC5B4", "#0F7F9E"), hoja=BLANCO, esquina=AMARILLO, tinta=TINTA),               # Aqua
    "5_": dict(angulo=315, fondo=("#FF9A4D", "#E8456B"), hoja=BLANCO, esquina="#FFE07A", tinta="#D6455F"),           # Turbo
    "6_": dict(angulo=270, fondo=("#F3E6C8", "#E2CDA0"), hoja="#FFFDF7", esquina="#E9A13B", tinta="#6B5637"),        # Vintage
}
PRIMER_PLANO_PROPIO = ("", "3_", "5_", "6_")   # las demás usan el de la variante principal
LADO_ADAPTABLE = 0.44                          # del lienzo de 108 dp; lo seguro es un círculo de 66 dp


def fondo(cr, lado, v):
    a = v["angulo"]
    g = degradado(0, 0, lado, lado, *v["fondo"]) if a == 315 else degradado(0, 0, 0, lado, *v["fondo"])
    return g


def iconos():
    for d, k in DENSIDADES.items():
        for nombre, v in VARIANTES.items():
            tinta = {c: v[c] for c in ("hoja", "esquina", "tinta")}
            # antes de Android 8: el ícono completo, de 48 dp
            t = round(48 * k)
            for sufijo in ("", "_round"):
                s, cr = lienzo(t, t)
                forma = disco(t / 2, t / 2, t * 0.46) if sufijo else poligono([(t * 0.06, t * 0.06, t * 0.2), (t * 0.94, t * 0.06, t * 0.2), (t * 0.94, t * 0.94, t * 0.2), (t * 0.06, t * 0.94, t * 0.2)])
                rellenar(cr, forma, fondo(cr, t, v))
                simbolo(cr, t / 2, t / 2, t * (0.60 if sufijo else 0.64), **tinta)
                guardar(s, f"{RES}/mipmap-{d}/{('icon_' + nombre) if nombre else 'ic_'}launcher{sufijo}.png")
            # Android 8 en adelante: primer plano de 108 dp
            if nombre in PRIMER_PLANO_PROPIO:
                t = round(108 * k)
                s, cr = lienzo(t, t)
                simbolo(cr, t / 2, t / 2, t * LADO_ADAPTABLE, **tinta)
                for sufijo in ("", "_round", "_sa"):
                    guardar(s, f"{RES}/mipmap-{d}/icon_{nombre}foreground{sufijo}.png")
        t = round(108 * k)
        s, cr = lienzo(t, t)
        cr.set_source(fondo(cr, t, VARIANTES["2_"]))
        cr.paint()
        guardar(s, f"{RES}/mipmap-{d}/icon_2_background_sa.png")

    for nombre, v in VARIANTES.items():
        capa = f"@{'mipmap' if nombre == '2_' else 'drawable'}/icon_{nombre}background_sa"
        for sufijo in ("", "_round"):
            escribir(f"{RES}/drawable/icon_{nombre}background{sufijo}.xml",
                     '<?xml version="1.0" encoding="utf-8"?>\n' + AVISO +
                     f'<layer-list xmlns:android="http://schemas.android.com/apk/res/android">\n    <item android:drawable="{capa}" />\n</layer-list>\n')
        if nombre != "2_":
            escribir(f"{RES}/drawable/icon_{nombre}background_sa.xml",
                     '<?xml version="1.0" encoding="utf-8"?>\n' + AVISO +
                     '<shape xmlns:android="http://schemas.android.com/apk/res/android">\n    <gradient\n        android:type="linear"\n'
                     f'        android:angle="{v["angulo"]}"\n        android:startColor="{v["fondo"][0]}"\n        android:endColor="{v["fondo"][1]}" />\n</shape>\n')

    un_color = (UN_COLOR + RENGLONES).mover(0.9 * LADO_ADAPTABLE, 45 - 45 * LADO_ADAPTABLE, 45 - 45 * LADO_ADAPTABLE)
    escribir(f"{RES}/drawable/icon_plane.xml", vector(90, 90, [(un_color, "#FFFFFF", "evenOdd")]))


def vector(ancho, alto, trazos, dp=None):
    dp = dp or (ancho, alto)
    cuerpo = "".join(
        f'    <path\n        android:fillColor="{c}"\n' + ('        android:fillType="evenOdd"\n' if regla == "evenOdd" else "") +
        f'        android:pathData="{t.datos()}" />\n' for t, c, regla in trazos)
    return ('<?xml version="1.0" encoding="utf-8"?>\n' + AVISO + '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{dp[0]:g}dp"\n    android:height="{dp[1]:g}dp"\n    android:viewportWidth="{ancho:g}"\n    android:viewportHeight="{alto:g}">\n{cuerpo}</vector>\n')


def otras_imagenes():
    for d, k in DENSIDADES.items():
        # aviso en la barra de estado: silueta blanca de 24 dp (no hay en xxxhdpi en el original)
        if d != "xxxhdpi":
            t = round(24 * k)
            s, cr = lienzo(t, t)
            simbolo_un_color(cr, t / 2, t / 2, t * 0.94)
            guardar(s, f"{RES}/drawable-{d}/notification.webp", lossless=True)
        # círculo de color con el símbolo: contactos en avisos, accesos directos y términos del servicio
        for nombre, dp, ext in (("ic_launcher_dr", 48, "webp"), ("book_logo", 15, "webp"), ("logo_middle", 68, None)):
            if nombre == "logo_middle":
                if d == "xxxhdpi":
                    continue
                ext = "png" if d in ("xhdpi", "xxhdpi") else "webp"
            t = round(dp * k) if nombre != "book_logo" else {"mdpi": 15, "hdpi": 22, "xhdpi": 30, "xxhdpi": 45, "xxxhdpi": 60}[d]
            s, cr = lienzo(t, t)
            rellenar(cr, disco(t / 2, t / 2, t / 2), degradado(0, 0, 0, t, VIOLETA_CLARO, VIOLETA_OSCURO))
            simbolo(cr, t / 2, t / 2, t * 0.62)
            guardar(s, f"{RES}/drawable-{d}/{nombre}.{ext}", **({"lossless": True} if ext == "webp" else {}))
        # símbolo de la animación de bienvenida: se dibuja con un ancla de (6, -5) dp, por eso va corrido
        if d != "xxxhdpi":
            an, al = {"mdpi": (82, 74), "hdpi": (123, 111), "xhdpi": (164, 148), "xxhdpi": (246, 222)}[d]
            s, cr = lienzo(an, al)
            simbolo(cr, an / 2 + 6 * k, al / 2 - 5 * k + 1.5 * k, 76 * k)
            guardar(s, f"{RES}/drawable-{d}/intro_tg_plane.webp", lossless=True)


def arranque():
    """Animación de arranque de Android 12+: aparece el círculo y encima el símbolo. Mismos tiempos que la original."""
    chico, grande = disco(160, 160, 50).datos(3), disco(160, 160, 100).datos(3)
    lado = 122
    pos = (lado / 100, 160 - lado / 2, 160 - lado / 2)
    partes = [("hoja", HOJA, BLANCO), ("esquina", ESQUINA, AMARILLO), ("renglones", RENGLONES, TINTA)]
    trazos = "".join(
        f'                    <path\n                        android:name="{n}"\n                        android:fillAlpha="0"\n                        android:fillColor="{c}"\n'
        f'                        android:pathData="{t.mover(*pos).datos()}" />\n' for n, t, c in partes)

    def alfa(nombre):
        return (f'    <target android:name="{nombre}">\n        <aapt:attr name="android:animation">\n            <objectAnimator\n                android:duration="100"\n'
                '                android:interpolator="@android:anim/linear_interpolator"\n                android:propertyName="fillAlpha"\n                android:startOffset="250"\n'
                '                android:valueFrom="0"\n                android:valueTo="1"\n                android:valueType="floatType" />\n        </aapt:attr>\n    </target>\n')

    def escala(prop):
        return (f'                <objectAnimator\n                    android:duration="300"\n                    android:interpolator="@android:anim/overshoot_interpolator"\n'
                f'                    android:propertyName="{prop}"\n                    android:startOffset="200"\n                    android:valueFrom="0.5"\n                    android:valueTo="1"\n'
                '                    android:valueType="floatType" />\n')

    escribir(f"{RES}/drawable/tg_splash_320.xml", f'''<?xml version="1.0" encoding="utf-8"?>
{AVISO}<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt">
    <aapt:attr name="android:drawable">
        <vector
            android:name="splash"
            android:width="320dp"
            android:height="320dp"
            android:viewportWidth="320"
            android:viewportHeight="320">
            <path
                android:name="circle"
                android:fillAlpha="0"
                android:fillColor="{VIOLETA}"
                android:pathData="{chico}" />
            <group
                android:name="fg"
                android:pivotX="160"
                android:pivotY="160"
                android:scaleX="0.5"
                android:scaleY="0.5">
{trazos}            </group>
        </vector>
    </aapt:attr>
    <target android:name="circle">
        <aapt:attr name="android:animation">
            <set>
                <objectAnimator
                    android:duration="300"
                    android:interpolator="@android:anim/overshoot_interpolator"
                    android:propertyName="pathData"
                    android:startOffset="200"
                    android:valueFrom="{chico}"
                    android:valueTo="{grande}"
                    android:valueType="pathType" />
                <objectAnimator
                    android:duration="100"
                    android:interpolator="@android:anim/linear_interpolator"
                    android:propertyName="fillAlpha"
                    android:startOffset="200"
                    android:valueFrom="0"
                    android:valueTo="1"
                    android:valueType="floatType" />
            </set>
        </aapt:attr>
    </target>
    <target android:name="fg">
        <aapt:attr name="android:animation">
            <set>
{escala("scaleX")}{escala("scaleY")}            </set>
        </aapt:attr>
    </target>
{alfa("hoja")}{alfa("esquina")}{alfa("renglones")}</animated-vector>
''')


def logotipo(ruta_letra):
    """«TextGram» como trazo, en los mismos marcos que ocupaba el logotipo original (bienvenida y lista de chats)."""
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
    ajuste = {"Te": -0.075, "ex": -0.012, "xt": -0.012, "tG": -0.012, "Gr": -0.008, "ra": -0.012, "am": -0.008}
    texto = "TextGram"
    for i, ch in enumerate(texto):
        p = Pluma(gs, x)
        gs[cm[ord(ch)]].draw(p)
        total += p.t
        x += gs[cm[ord(ch)]].width + ajuste.get(texto[i:i + 2], 0) * em
    xs = [q[0] for _, pts in total.ops for q in pts]
    mayuscula = f["OS/2"].sCapHeight
    # (archivo, ancho, alto, altura de la T en el original, tamaño en dp)
    for nombre, an, al, alto_t, dp in (("telegram_logo", 249, 57, 43, (83, 19)), ("telegram_logo_2", 269, 61, 46, (90, 20.4))):
        e = min(alto_t / mayuscula, an / (max(xs) - min(xs)))
        escribir(f"{RES}/drawable/{nombre}.xml", vector(an, al, [(total.mover(e, -min(xs) * e, 1 + mayuscula * e), "#FFFFFF", "")], dp))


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
