# [temporal] Copia lo que dejó el recorrido con las capturas en chico: reducir.py <de> <a>
import os, shutil, sys
from PIL import Image
de, a = sys.argv[1:]
shutil.rmtree(a, ignore_errors=True)
os.makedirs(a)
for f in sorted(os.listdir(de)):
    ruta = os.path.join(de, f)
    if f.endswith(".png"):
        try:
            im = Image.open(ruta).convert("RGB")
        except Exception as e:
            print(f, e)
            continue
        im = im.resize((round(im.width * 0.42), round(im.height * 0.42)), Image.LANCZOS)
        im.save(os.path.join(a, f[:-4] + ".webp"), quality=58, method=5)
    elif f.endswith((".txt", ".feraga", ".zip")) and not f.startswith("registro-"):
        shutil.copy(ruta, a)
