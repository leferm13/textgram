"""niveles.py <apk> <api-versions.xml> <dexdump> <mínimo>: lo que usa el código de FERAGA que no existe en los Android más viejos que acepta"""
import re, subprocess, sys, tempfile, zipfile, os, collections
import xml.etree.ElementTree as ET
apk, xml, dexdump, minimo = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
clases = {}
for c in ET.parse(xml).getroot().iter("class"):
    d = dict(desde=int(str(c.get("since", "1")).split(".")[0]), padres=[], cosas={})
    for x in c:
        s = int(str(x.get("since", d["desde"])).split(".")[0])
        if x.tag in ("extends", "implements"):
            d["padres"].append((x.get("name"), s))
        elif x.tag in ("method", "field"):
            d["cosas"][x.get("name")] = s
    clases[c.get("name")] = d

def desde(clase, cosa, vistos=()):
    """El nivel en que apareció esa pieza en esa clase o en lo que hereda; None si no es de Android."""
    c = clases.get(clase)
    if not c or clase in vistos:
        return None
    if cosa in c["cosas"]:
        return max(c["cosas"][cosa], c["desde"])
    r = [x for x in (desde(p, cosa, vistos + (clase,)) for p, _ in c["padres"]) if x]
    return min(r) if r else None

hallado = collections.defaultdict(set)
with tempfile.TemporaryDirectory() as t:
    with zipfile.ZipFile(apk) as z:
        for n in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", n):
                z.extract(n, t)
    total = 0
    for n in sorted(os.listdir(t)):
        p = subprocess.Popen([dexdump, "-d", os.path.join(t, n)], stdout=subprocess.PIPE, text=True, errors="replace")
        clase = metodo = ""
        for l in p.stdout:
            m = re.match(r"\s+Class descriptor\s+: 'L(.*?);'", l)
            if m:
                clase = m[1]; continue
            m = re.match(r"\s+name\s+: '(.*)'", l)
            if m:
                metodo = m[1]; continue
            if not clase.startswith("mx/textgram/"):
                continue
            m = re.search(r"invoke-\S+ \{.*?\}, L(.*?);\.(.*?):(\(.*?\)\S+)", l) or re.search(r"[is](?:get|put)\S* .*?, ?L(.*?);\.(.*?):(\S+)", l)
            if m:
                total += 1
                cosa = m[2] + m[3] if m[3].startswith("(") else m[2]
                d = desde(m[1], cosa)
                if d is None and m[1] in clases:
                    d = clases[m[1]]["desde"]
                if d and d > minimo:
                    hallado[(d, m[1], cosa)].add(clase[12:] + "." + metodo)
print(f"{total} usos revisados en mx/textgram")
for (d, c, x), q in sorted(hallado.items()):
    print(f"{d}  {c}.{x}  ←  " + ", ".join(sorted(q)[:6]))
