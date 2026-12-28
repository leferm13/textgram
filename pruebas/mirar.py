"""mirar.py <apk> <salida>: qué hace la pieza de medición de Google cuando se apaga sola. Solo lee."""
import sys, zipfile, re
from androguard.core.dex import DEX
apk, salida = sys.argv[1:]
z = zipfile.ZipFile(apk)
buscados = ("Setting app measurement enabled (FE)", "Updating Scion state (FE)", "Event not sent since app measurement is disabled", "Service available", "App measurement disabled via the manifest")
dexs = []
for n in z.namelist():
    if re.fullmatch(r"classes\d*\.dex", n):
        d = z.read(n)
        if b"Scion state" in d or b"app measurement is disabled" in d:
            dexs.append((n, DEX(d)))
metodos = []
for n, d in dexs:
    for c in d.get_classes():
        for m in c.get_methods():
            if m.get_code() is None:
                continue
            metodos.append((n, m, [(i.get_name(), i.get_output()) for i in m.get_instructions()]))
def firma(m):
    return f"{m.get_class_name()}->{m.get_name()}{m.get_descriptor().replace(' ', '')}"
def escribe(f, n, m, ins):
    f.write(f"\n##### {n} {firma(m)}\n")
    for k, (a, b) in enumerate(ins):
        f.write(f"{k:4} {a} {b}\n")
with open(salida, "w", encoding="utf-8") as f:
    interes = []
    for n, m, ins in metodos:
        hay = [b for b in buscados if any(a.startswith("const-string") and b in o for a, o in ins)]
        if hay:
            interes.append(firma(m)); f.write(f"{firma(m)}: {hay}\n"); escribe(f, n, m, ins)
    f.write("\n\n================ quién los llama\n")
    vistos = set(interes)
    for vuelta in range(2):
        nuevos = []
        for n, m, ins in metodos:
            if firma(m) in vistos:
                continue
            llama = [i for i in interes if any(a.startswith("invoke") and i.replace(' ', '') in o.replace(' ', '') for a, o in ins)]
            if llama:
                f.write(f"\n--- vuelta {vuelta}: {firma(m)} llama a {llama}\n")
                if len(ins) < 900:
                    escribe(f, n, m, ins)
                nuevos.append(firma(m)); vistos.add(firma(m))
        interes = nuevos
print("listo", len(metodos), [n for n, _ in dexs])
