# Pruebas en un teléfono virtual

Antes de repartir una versión conviene ver sus pantallas. Aquí hay una **versión de prueba** de la app, con una cuenta y unos chats inventados, y un recorrido que la abre, toca cada función y guarda capturas. No usa tus claves ni tu cuenta, y nunca se conecta a Telegram.

En GitHub: *Actions → Probar en un teléfono virtual → Run workflow*. Al terminar, las capturas están al final de la página de la corrida, en *Artifacts*.

En tu computadora, con un teléfono virtual abierto:

```bash
TEXTGRAM_PRUEBAS=1 TEXTGRAM_ABIS=x86_64 bash compilar.sh
adb install -g Ferraga-*.apk
python3 pruebas/recorrido.py capturas
```

| | |
|---|---|
| `app/` y `gancho.patch` | la cuenta y los chats inventados; solo entran en la versión de prueba |
| `recorrido.py` | los pasos que se recorren; con el nombre de una parte al final (`python3 pruebas/recorrido.py capturas notas`) solo hace esa |
| `telefono.sh` | enciende el teléfono virtual en GitHub |
