# Pruebas en un teléfono virtual

Antes de repartir una versión conviene ver sus pantallas. Aquí hay una **versión de prueba** de la app, con una cuenta y unos chats inventados, y un recorrido que la abre, toca cada función y guarda capturas. No usa tus claves ni tu cuenta ni tu proyecto de Firebase, y nunca se conecta a Telegram.

En GitHub: *Actions → Probar en un teléfono virtual → Run workflow*. La recorre en Android 11, 14, 15, 16 y 17. Al terminar, las capturas están al final de la página de la corrida, en *Artifacts* (de Android 17 solo queda lo que anotó el recorrido).

En tu computadora, con un teléfono virtual abierto:

```bash
TEXTGRAM_PRUEBAS=1 TEXTGRAM_ABIS=x86_64 bash compilar.sh
adb install -g FERAGA-*.apk
python3 pruebas/recorrido.py capturas
```

| | |
|---|---|
| `app/` y `gancho.patch` | la cuenta y los chats inventados; solo entran en la versión de prueba |
| `recorrido.py` | los pasos que se recorren; con el nombre de una parte al final (`python3 pruebas/recorrido.py capturas notas`) solo hace esa. Tres partes usan internet y solo se recorren si se piden: `whatsapp` abre la página verdadera de WhatsApp Web, hasta la entrada; `google` pide el permiso de Drive en la pantalla verdadera de Google, hasta donde se puede sin una cuenta; y `envio` anota en `firebase.txt` todo lo que mandan las estadísticas de uso, para compararlo con la política de privacidad |
| `sitio.py` | un sitio inventado para probar el navegador sin salir a internet |
| `tienda.mjs` y `servidor.mjs` | un Google Play de mentira, para comprar, cancelar y dejar de pagar sin que se cobre nada, y la revisión del servidor de las licencias (`node --test pruebas/servidor.mjs`). Necesitan Node 20 o posterior |
| `drive.py` y `otro.py` | un Google Drive de mentira y otro teléfono que sincroniza con él, para las partes `copia` y `recuperar`. Se recorren si se piden |
| `telefono.sh` | enciende el teléfono virtual en GitHub |
