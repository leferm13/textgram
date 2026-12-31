# FERAGA

App de mensajería **no oficial** para Android, hecha sobre el [código abierto de Telegram](https://github.com/DrKLO/Telegram). Usa tu cuenta y tus chats de siempre, y añade:

- **Notas.** Una pestaña propia para escribir, buscar, fijar y mandar notas a cualquier chat, con etiquetas de colores y un lugar aparte para las que ya no usas. Se guardan en tu teléfono.
- **Tareas.** Con fecha, aviso a su hora y repetición. Se crean a mano o tocando un mensaje: la tarea recuerda de cuál salió.
- **De un mensaje a una nota.** Toca un mensaje, o marca varios, y elige Guardar en Notas. La nota lleva el texto, las fotos y los PDF que ya hayas descargado, y un enlace que regresa a ese mensaje.
- **Notas en cualquier chat.** Sin salir de él, en ⋮ → Notas o en Adjuntar → Archivo → Notas: pone el texto de una nota en el mensaje, para corregirlo antes de mandarlo, o manda sus documentos. Primero salen las que se guardaron de ese chat.
- **Escáner de documentos.** Convierte hojas en PDF con la cámara: detecta los bordes, endereza y junta varias páginas. Está en la pestaña Notas y, dentro de un chat, en Adjuntar → Archivo → Escanear documento.
- **Escanear texto (OCR).** El escáner también entrega el texto de la hoja en cuanto se escanea: en Notas queda escrito junto con el PDF, y en un chat queda en el mensaje, listo para corregirlo y mandarlo. Los párrafos llegan completos y cada concepto queda con su importe. Lo lee el teléfono, sin internet.
- **Buscar dentro de los documentos.** También lee los escaneos y los PDF que ya están en las notas, para encontrarlos por lo que dicen y copiar su texto.
- **Copia automática y sincronización.** Las notas, las tareas y los documentos se copian solos a tu Google Drive y aparecen en tus otros teléfonos, cerrados con una contraseña que solo tú sabes (ver [más abajo](#la-copia-en-google-drive)).
- **Búsqueda y carpetas abajo.** En la lista de chats quedan al alcance del pulgar, sobre las pestañas principales.
- **Google Drive.** En un chat, Adjuntar → Archivo → Google Drive manda archivos guardados en tu Drive.
- **Google Keep.** Importa todas tus notas de Keep de una vez, manda una nota a Keep y guarda en Notas lo que compartas desde ahí o desde cualquier app.
- **Respaldo con contraseña.** Junta tus notas y sus PDF en un archivo cifrado. Lo mandas a Mensajes guardados o lo guardas donde quieras, y se restaura al tocarlo en el chat o desde el menú de Notas.
- **Ayuda propia.** En Ajustes → Ayuda de FERAGA: cómo respaldar y recuperar las notas, cómo eliminar la cuenta, a quién escribirle y el interruptor de las estadísticas de uso. También están Acerca de FERAGA, la licencia y la política de privacidad, que se leen dentro de la app.
- **Sin las compras de Telegram.** Las estrellas, los regalos, Telegram Premium y la cartera de Telegram no aparecen.
- **Navegador.** Una pestaña para abrir páginas y los enlaces de tus chats, que siguen ahí mientras escribes. En una pantalla grande, la página queda de un lado y el chat del otro. Sirve para WhatsApp Web, que ya viene entre los accesos (ver [más abajo](#el-navegador)).
- **Regresar a donde ibas.** Si el teléfono cierra la app mientras usas otra, al volver sale el mismo chat, la misma nota o la misma página, y no la lista de chats.
- **Más cuentas y más chats fijados.** Hasta 10 cuentas y 20 chats fijados en la lista principal.
- **Íconos.** El ícono cambia de claro a oscuro con el modo oscuro del teléfono. En Ajustes → Chats se puede elegir otro: claro, oscuro, azul, marino o morado.

FERAGA no pertenece a Telegram ni a Google, ni está avalada por ellos.

El proyecto empezó como TextGram y se llamó Ferraga por unos días: el repositorio, el código y los nombres de las claves conservan el primer nombre.

## Cómo obtener el APK

Hace falta:

- un teléfono con Android 6 o posterior y Google Play (en iPhone no funciona);
- tu cuenta de Telegram abierta en la app oficial, porque el código para entrar a FERAGA te llega ahí.

### 1. Pide tus claves de Telegram

Toda app que use la red de Telegram necesita las suyas. En [my.telegram.org](https://my.telegram.org) entra con tu número, abre **API development tools** y llena el formulario: título `FERAGA`, nombre corto `feraga`, plataforma Android. Te da dos datos, `api_id` y `api_hash`. No los publiques ni los compartas.

### 2. Inventa una frase para la firma

De 20 letras o más. Con ella se firma la app, así que guárdala en un lugar seguro. Con la misma frase, las versiones nuevas se instalan encima de la anterior. Con otra, Android te obliga a desinstalar primero, y al desinstalar se borran tus notas.

### 3. Compila

#### En tu computadora con Linux

Necesita 16 GB de memoria y unos 30 GB libres en el disco. Descomprime el proyecto, abre una terminal en su carpeta y escribe:

```bash
bash compilar.sh
```

Si falta algún programa, te dice con qué comando instalarlo. Después te pide las claves y la frase, descarga lo necesario y deja el APK en esa misma carpeta. La primera vez es la más larga; las siguientes aprovechan lo ya hecho.

#### En GitHub, si no tienes una computadora así

GitHub lo compila gratis en sus computadoras, y se puede hacer todo desde el teléfono.

1. Crea una cuenta en [GitHub](https://github.com) y un repositorio **público**. Público, porque así la compilación es gratis, sin límite de minutos y en computadoras más potentes que las de uno privado. Tus claves y el APK no quedan a la vista.
2. En *Settings → Secrets and variables → Actions → New repository secret*, guarda tres secretos: `TELEGRAM_API_ID`, `TELEGRAM_API_HASH` y `TEXTGRAM_FIRMA` (la frase).
3. Sube el proyecto.
   - Desde el teléfono: sube `FERAGA.zip` tal cual (*Add file → Upload files*). Luego crea el archivo `.github/workflows/compilar.yml` (*Add file → Create new file*) y pega el contenido de ese mismo archivo, que viene dentro del ZIP.
   - Desde una computadora: descomprime el ZIP y sube la carpeta con `git` o con GitHub Desktop.
4. La compilación empieza sola y se ve en la pestaña *Actions*. Al terminar, el APK queda en *Releases*, en un borrador que solo tú puedes ver.

Si subes el proyecto antes de guardar los secretos, GitHub solo comprueba que compila. Guárdalos y elige *Actions → Compilar FERAGA → Run workflow*.

Cada compilación lleva un número que siempre sube. En la app se ve entre paréntesis, en Ajustes: `13.4.6 (12)`. Android no deja instalar una versión encima de otra con un número mayor. En tu computadora ese número es 0; si vas a instalar encima de una hecha en GitHub, pon uno más alto: `TEXTGRAM_BUILD=50 bash compilar.sh`.

### 4. Instala

Pasa el APK a tu teléfono y ábrelo. Android te pedirá permiso para instalar apps de esa fuente. FERAGA queda junto al Telegram oficial, no lo reemplaza.

Desde enero de 2027, Google irá exigiendo en todo el mundo que las apps vengan de un desarrollador registrado. Si por eso tu teléfono no deja instalarla, hay dos salidas:

- conéctalo por cable a la computadora donde compilaste, activa la depuración USB y escribe `trabajo/sdk/platform-tools/adb install -r FERAGA-13.4.6.apk`;
- o abre una [cuenta gratuita de distribución limitada](https://developer.android.com/developer-verification/guides), que sirve para hasta 50 dispositivos.

## El paquete para Google Play

La tienda no recibe el APK, sino un paquete `.aab`. En GitHub, elige *Actions → Compilar FERAGA → Run workflow* y marca la casilla del paquete; en tu computadora, `TEXTGRAM_TIENDA=true bash compilar.sh`. Sale junto al APK, con el mismo número, y sirve también en teléfonos de 32 bits.

**Llevan firmas distintas.** El `.aab` va firmado con otra llave que también sale de tu frase: con ella Google sabe que quien lo sube eres tú. La app que instala la gente la firma Google con una llave suya. Por eso, para pasar del APK a la versión de la tienda hay que hacer un respaldo de las notas, desinstalar el APK, instalar desde Google Play y restaurar.

**No sale sin la política de privacidad.** Google la pide, y la app la muestra en su propia pantalla. Cuando esté aprobada, guárdala como `politica_es.md` en la carpeta de [los demás textos](nuevo/TMessagesProj/src/main/assets/feraga); mientras no exista, la app dice que está en revisión.

## Los planes

Hoy todo está abierto y no se vende nada. En *Ajustes → FERAGA Premium* la app dice qué será siempre gratis y qué lleva Premium; no anuncia nada que no esté terminado. Usar Telegram nunca se va a cobrar.

Qué función es de qué plan se decide en un solo archivo, [`PlanCatalog.java`](nuevo/TMessagesProj/src/main/java/mx/textgram/premium/PlanCatalog.java). Ahí mismo se puede apagar una función, como la pestaña del navegador.

**Verla como si ya se vendiera.** Al final de esa pantalla está el *Modo de prueba*. Con él la app queda como la verá quien no paga, se puede comprar de mentira y ver qué pasa si la suscripción se cancela, falla el cobro o se termina. No cobra nada, los precios son inventados y no viene en el paquete para Google Play.

**Cuando cambia el plan**, las funciones aparecen o se quitan en ese momento, sin cerrar la app. Quien deja de pagar conserva lo que hizo: sus notas y documentos, sus tareas con sus avisos, las etiquetas que ya puso y las copias de su Google Drive, que puede recuperar o borrar. Lo que se cierra es hacer más.

**Cómo se confirma un pago.** Cobra Google Play. La app le manda la clave de la compra a un servidor pequeño, [`servidor/licencias.mjs`](servidor/licencias.mjs), que le pregunta a Google si es de verdad y contesta con una licencia firmada. El teléfono la guarda, así que Premium sigue abierto sin internet, y si alguien la cambia deja de valer. El servidor no guarda nada ni recibe nada más. Si no contesta, quien ya pagó tiene Premium siete días mientras se confirma.

**Para empezar a vender:**

1. En Play Console, con la app ya subida, crea las suscripciones: una mensual y una anual, o una sola con los dos planes.
2. Haz las llaves con `node servidor/llaves.mjs`, y pon el servidor en Cloudflare Workers, en Firebase o en cualquier lugar que corra JavaScript. Al principio del archivo dice qué datos pide.
3. Dale a la compilación los identificadores de los productos separados por comas, la dirección del servidor y la llave pública: en tu computadora, en `claves.txt`, como `TEXTGRAM_PRODUCTS`, `TEXTGRAM_LICENSES_URL` y `TEXTGRAM_LICENSES_KEY`; en GitHub, en los secretos `PRODUCTOS`, `LICENCIASURL` y `LICENCIASLLAVE`.
4. Pon al día la política de privacidad, la sección de seguridad de los datos y la ficha de la tienda, prueba con las cuentas de prueba de Google y, cuando la dirección lo apruebe, cambia `PREMIUM_ON_SALE` a `true` en `PlanCatalog.java`.

## Las estadísticas de uso

Cuentan cuánta gente usa la app y qué funciones: abrirla, terminar la bienvenida, entrar a la cuenta, crear una nota o una tarea, guardar un escaneo, adjuntar desde Google Drive y ver la pantalla de Premium. De cada cosa se manda solo su nombre, nunca su contenido. La lista está en [`Analytics.java`](nuevo/TMessagesProj/src/main/java/mx/textgram/Analytics.java); lo que se agregue ahí hay que decirlo también en la política de privacidad.

Las guarda Firebase Analytics, de Google, con un número al azar de la instalación y el identificador de los avisos. Lo de publicidad está apagado. Cada persona puede apagarlas, o pedir que se borre lo que ya se mandó, en *Ajustes → Ayuda de FERAGA*. Sin `google-services.json` ([más abajo](#opcional)) no se mide nada y el interruptor no sale.

Para verlas, en Firebase, *Configuración del proyecto → Integraciones → Google Analytics*, elige *Habilitar*. No actives las casillas para compartir los datos con Google ni enlaces una cuenta de anuncios. Después, en Google Analytics, *Administrar → Retención de datos*, elige 14 meses, que es lo que dice la política.

Para borrar las de alguien que lo pidió, en Google Analytics abre *Explorar → Galería de plantillas → Explorador de usuarios*, entra al número que mandó en su correo y toca el bote de basura.

## El navegador

- **Los enlaces de los chats.** Al tocarlos se abren con el navegador del teléfono, encima del chat. Al dejarlos presionados también se ofrece *Abrir en el Navegador*, o sea, en esta pestaña. Lo primero se cambia en *Ajustes → Chats → Al tocar un enlace*. El navegador que trae la app de Telegram ya solo abre los sitios `.ton`.
- **Las páginas no se cierran solas.** Siguen abiertas al ir a los chats, al cambiar de cuenta de Telegram o de tema. Se quedan cargadas tres, de preferencia las de los accesos; las demás, y todas si Android cierra la app, se cargan otra vez al mirarlas, con la sesión iniciada.
- **Lo que está sin leer.** Si un sitio lo dice en su título, como WhatsApp Web, el número sale en la pestaña. El navegador no manda avisos.
- **WhatsApp Web en el mismo teléfono.** No se puede escanear el código con la cámara. En la página elige entrar con tu número de teléfono y escribe en WhatsApp el código que te da. Se abre en la vista de computadora, la única en la que funciona; con dos dedos se acerca y con *⋮ → Pantalla completa* ocupa todo.
- **Descargas.** Van a la carpeta Descargas.
- **Privacidad.** Lo que guardan los sitios está aparte de lo que guardan las miniapps de Telegram, y se borra desde el inicio del navegador, en *⋮ → Borrar datos del navegador*. Las páginas pueden pedir el micrófono y la cámara, pero no la ubicación.

Las páginas las dibuja Android System WebView, que se actualiza desde Google Play. Un sitio puede negarse a funcionar dentro de una app: WhatsApp, por ejemplo, solo dice que acepta los navegadores más conocidos.

## Los chats fijados

Telegram guarda los primeros en su servidor, 5 o 10 con Telegram Premium, y se ven en todos tus aparatos. Los demás se quedan en el teléfono: no pasan a otro, y se pierden al cerrar la sesión o al desinstalar la app.

## Los textos que se leen en la app

Acerca de FERAGA, la licencia y la política de privacidad son archivos de [la carpeta `feraga`](nuevo/TMessagesProj/src/main/assets/feraga), escritos con unas pocas marcas que explica [`Document.java`](nuevo/TMessagesProj/src/main/java/mx/textgram/Document.java). El correo se escribe una sola vez, en [`datos.txt`](datos.txt).

Para ver en tu teléfono cómo queda un borrador de la política sin publicarlo aquí, compila con `TEXTGRAM_POLITICA=borrador.md bash compilar.sh`. En GitHub, *Run workflow* tiene un espacio para pegarlo, convertido con `base64 -w0 borrador.md`.

## Respaldar y recuperar tus notas

Las notas viven en tu teléfono. Si lo pierdes, si desinstalas la app o si borras sus datos, se recuperan de la [copia en Google Drive](#la-copia-en-google-drive), que se hace sola, o de un respaldo, que es un archivo hecho a mano.

**Hacer uno.** Notas → ⋮ → Crear respaldo. Elige a dónde va (Mensajes guardados, el teléfono o Drive) y ponle una contraseña de 8 caracteres o más. El archivo termina en `.feraga` y nadie puede leerlo sin ella. **Si la olvidas no hay forma de abrirlo:** guárdala donde guardes las demás.

**Restaurarlo.** Toca el archivo en el chat, o entra a Notas → ⋮ → Restaurar respaldo, y escribe la contraseña. Las notas que ya están en el teléfono no se borran ni se repiten; si una cambió, queda la versión más reciente.

**En otro teléfono.** Instala la app, entra con tu cuenta y restaura. Si el respaldo está en Mensajes guardados, ya lo tienes ahí.

**Si vienes de TextGram o Ferraga.** FERAGA tiene otro identificador (`mx.feraga.app`), así que Android la instala como una app aparte, vacía:

1. En la app anterior, haz un respaldo y mándalo a Mensajes guardados. Esos no llevaban contraseña y FERAGA los abre igual.
2. Instala FERAGA, entra con tu cuenta y toca ese archivo en Mensajes guardados.
3. Revisa que estén todas tus notas. Entonces desinstala la anterior y borra del chat el respaldo sin contraseña.

**Sin la app.** En una computadora, `python3 herramientas/abrir_respaldo.py "Notas 2026-12-27 10.15.00.feraga"` pide la contraseña y deja un `.zip` normal, con las notas en texto y los PDF. Cómo es el archivo por dentro está en [`BackupCrypto.java`](nuevo/TMessagesProj/src/main/java/mx/textgram/notes/BackupCrypto.java).

## La copia en Google Drive

Viene apagada. En Notas → ⋮ → Copia y sincronización se elige la cuenta de Google y una contraseña. Desde entonces:

- **Copia diaria.** Una por día si algo cambió; de cada teléfono se conservan las últimas 10. Al recuperar una, lo que falta regresa y lo que hoy es distinto llega aparte: nunca se borra ni se cambia lo que hay.
- **Sincronización.** Cada teléfono sube cómo tiene todo y lee lo de los demás. Si se cambió lo mismo en dos sin que uno supiera del otro, se juntan los cambios; si los dos reescribieron el mismo texto, se guardan las dos versiones.
- **Documentos.** Se suben una sola vez y, si no se dice otra cosa, solo con Wi-Fi. Si se pide una copia sin Wi-Fi y hay documentos esperando, la app pregunta antes de usar los datos.

La copia no pasa por ningún servidor de FERAGA: va directo del teléfono al Drive de cada persona. Usa la carpeta que Drive aparta para cada app, así que no puede ver nada más. Todo se cifra antes de subirlo, con AES-256 y una clave que solo se abre con la contraseña; **si se olvida, nadie puede abrir la copia**. Se puede cambiar desde cualquier teléfono conectado. Cómo son los archivos está en [`Vault.java`](nuevo/TMessagesProj/src/main/java/mx/textgram/cloud/Vault.java) y [`Sync.java`](nuevo/TMessagesProj/src/main/java/mx/textgram/cloud/Sync.java).

**Para que Google lo permita** hay que registrar la app una sola vez, en el proyecto de Google que ya se usa para los avisos (ver [Opcional](#opcional)). No hace falta compilar otra vez.

1. En [Google Cloud](https://console.cloud.google.com), elige ese proyecto y habilita **Google Drive API** (*APIs y servicios → Biblioteca*).
2. En *Google Auth Platform*, llena los datos de la app y elige público *Externo*. *Personal* solo deja entrar a una cuenta y no se puede cambiar después.
3. En *Clientes*, crea uno de tipo *Android* con el paquete `mx.feraga.app` y la huella SHA-1 de tu firma. La dice la compilación, al final; cuando la app esté en Google Play, agrega otro con la huella que da la tienda.
4. En *Público*, agrega como usuarios de prueba las cuentas que la van a usar, hasta 100. Google les vuelve a pedir permiso cada siete días.

Los cambios pueden tardar de cinco minutos a unas horas. Mientras tanto, o si algo no coincide, Google contesta con el código 8 o el 10 y la app dice que todavía no la reconoce.

Para abrirla a cualquiera, en *Acceso a los datos* agrega el permiso `.../auth/drive.appdata` y en *Público* toca *Publicar app*. Google pide tener antes en la web una página de la app y su política de privacidad.

## Guardar mensajes en las notas

- **Uno.** Toca el mensaje y elige Guardar en Notas.
- **Varios.** Deja el dedo sobre uno, toca los demás y luego el botón de la nota, arriba. Si los escribieron varias personas, la nota dice quién dijo cada cosa.

Las fotos se juntan en un PDF. Lo que la nota no puede llevar, como los videos, las notas de voz o un archivo que no has descargado, queda mencionado entre corchetes: sigue en el chat, y desde la nota se llega a él. No se le avisa a nadie.

No se puede guardar lo que Telegram tampoco deja copiar o reenviar: canales y chats protegidos, fotos y audios de una sola vista, y chats secretos.

## Traer las notas de Google Keep

Google solo deja que otras apps lean Keep en cuentas de empresa, así que no se puede sincronizar. Lo que sí entrega es una copia de todo:

1. En [Google Takeout](https://takeout.google.com/settings/takeout), desmarca todo y deja solo **Keep**.
2. Pide la descarga. Google avisa por correo cuando está lista.
3. Descarga el `.zip` y elígelo en Notas → ⋮ → Importar de Google Keep.

Llegan el título, el texto, las listas, las etiquetas y los enlaces. Las imágenes de cada nota se juntan en un PDF. No llegan los audios, los colores ni lo que estaba en la papelera. Se puede repetir: las notas que ya se importaron no se duplican.

## Opcional

**Avisos con la app cerrada.** Los avisos de Android pasan por Firebase, de Google, y cada app necesita el suyo (es gratis). Sin él, FERAGA avisa mientras siga abierta en segundo plano, y muchos teléfonos la cierran al rato.

1. En [console.firebase.google.com](https://console.firebase.google.com) crea un proyecto y agrégale una app Android con el nombre de paquete `mx.feraga.app`.
2. Descarga `google-services.json`. En tu computadora, déjalo en la carpeta del proyecto; en GitHub, guarda todo su contenido en el secreto `GOOGLESERVICES`. No es un archivo secreto, porque viaja dentro de la app, pero así no queda suelto en el repositorio.
3. En Firebase, *Configuración del proyecto → Cuentas de servicio*, genera una clave privada. Ese archivo **sí es secreto**: súbelo a tu app en [my.telegram.org](https://my.telegram.org), en el apartado de credenciales para avisos (*Push credentials → FCM*), y no lo guardes en ningún otro lado. Con él, los servidores de Telegram mandan los avisos a nombre de tu app.
4. Compila de nuevo.

**Mapas.** Al enviar una ubicación, el mapa sale en blanco si no hay una clave de *Maps SDK for Android*. En tu computadora, agrega a `claves.txt` la línea `GOOGLE_MAPS_KEY=tu_clave`; en GitHub, guárdala en el secreto `GOOGLEMAPSKEY`.

**Otros equipos.** El APK sirve en teléfonos de 64 bits, casi todos desde 2017. Para que funcione también en computadoras con Waydroid y en emuladores, compila con `TEXTGRAM_ABIS=arm64-v8a,x86_64 bash compilar.sh`.

## Límites

- Sin la copia en Google Drive, el respaldo no es automático. Antes de cambiar de teléfono o desinstalar, haz uno desde el menú de la pestaña Notas.
- Android puede atrasar los avisos de las tareas unos minutos, o más si el teléfono está ahorrando batería. Desde Android 14, para que lleguen a la hora exacta la persona tiene que permitirlo; la app lo explica la primera vez.
- La lectura de texto entiende los idiomas que usan nuestro alfabeto, con letra impresa. De un documento muy largo lee solo el principio. Si un archivo dañado cierra la app al leerlo, después de dos veces se queda sin leer.
- La contraseña protege el respaldo, no las notas que están en el teléfono: a esas las cuidan el bloqueo de la pantalla y el código de acceso de la app.
- En Android 10 o anterior, otras apps con permiso de almacenamiento pueden leer los PDF escaneados.
- El cambio del ícono con el modo oscuro depende de la pantalla de inicio de cada marca. En algunas se ve hasta que se vuelve a abrir la app.
- Valen las mismas reglas que en cualquier app de Telegram: el spam o las automatizaciones pueden hacer que bloqueen la cuenta.
- No incluye lo que solo funciona con la firma oficial: llaves de acceso, entrar con Google y verificación automática por SMS.
- No se puede comprar, regalar ni usar estrellas, ni escribir en chats que cobran por mensaje: FERAGA avisa que no está disponible. Quien ya tiene Premium lo conserva; a los demás no les salen, al adjuntar, los artículos ni las listas de tareas de Telegram, que lo piden. Pagarle con tarjeta a un bot algo que no es de Telegram sigue como en la app oficial.
- En algunos países Telegram cobra por mandar el código de entrada. Ahí hay que crear la cuenta con la app oficial; después, el código para entrar a FERAGA llega en esa app.
- La cuenta es de Telegram, así que se elimina en [su página](https://telegram.org/deactivate). FERAGA lleva ahí desde la ayuda y desde Ajustes → Privacidad y seguridad.
- Tampoco pide permiso para leer el registro de llamadas, que Google Play ya no acepta para entrar a una cuenta. Si Telegram confirma tu número con una llamada, escribe tú los dígitos que pide.

## Qué hay aquí

El código de Telegram no se copia: se descarga la versión indicada en `version-base.txt` y se le aplican los cambios.

| | |
|---|---|
| `compilar.sh` | hace todo, desde la descarga hasta el APK |
| `preparar.sh` | descarga Telegram y lo convierte en FERAGA |
| `nuevo/` | archivos propios: notas, tareas, documentos, respaldo, copia en Drive, escáner, navegador, Keep, cuentas, chats fijados, planes, ayuda, íconos y los textos que se leen en la app |
| `parches/` | cambios al código de Telegram, marcados con `[TEXTGRAM]` |
| `textos/` | textos nuevos, en español e inglés |
| `servidor/` | el que confirma las compras de Premium. Todavía no se usa |
| `datos.txt` | tu correo, para la ayuda y para Acerca de FERAGA |
| `arte/` | el monograma de cada ícono, de donde salen todas las imágenes |
| `herramientas/` | cambio de nombre, firma, dibujo de los íconos, lector de respaldos y revisión del archivo de Firebase |
| `pruebas/` | versión de prueba con datos inventados y recorrido en un teléfono virtual |
| `.github/workflows/` | para que GitHub compile y pruebe la app |

**Ver o cambiar el código.** Ejecuta `bash preparar.sh` y abre la carpeta `telegram` con Android Studio. Tus claves van en `~/.gradle/gradle.properties` como `TEXTGRAM_API_ID` y `TEXTGRAM_API_HASH`.

**Pasar a una versión nueva de Telegram.** Cambia el código en `version-base.txt` y compila. Si Telegram movió algo que FERAGA modifica, el proceso se detiene y dice qué parche hay que ajustar.

## Licencia

GNU GPL versión 2 o posterior, igual que Telegram para Android (ver `LICENSE`). Permite cobrar por la app. Lo que no permite es negarle el código a quien la recibe, ni impedirle que lo copie o lo cambie.

Por eso *Acerca de FERAGA* le ofrece a cualquiera el código fuente completo de su versión, por correo, sin costo y al menos por tres años. Para poder cumplirlo, no borres el historial de este repositorio: ahí queda el código de cada versión que repartiste.

De dónde sale cada parte:

| Parte | Origen | Condiciones |
|---|---|---|
| Chats, llamadas y el resto de la app | [Telegram para Android](https://github.com/DrKLO/Telegram) | GNU GPL v2 o posterior |
| Notas, tareas, respaldo, copia y sincronización, navegador, Drive, Keep y manejo de los PDF | escrito para este proyecto, en `nuevo/` | GNU GPL v2 o posterior |
| Avisos en ColorOS 16 y posteriores (`parches/11-avisos-coloros.patch`) | adaptado del arreglo de Artur Terkazarian para Telegram, [DrKLO/Telegram#2251](https://github.com/DrKLO/Telegram/pull/2251) | GNU GPL v2 o posterior |
| Cámara del escáner, recorte y creación del PDF | [ML Kit Document Scanner](https://developers.google.com/ml-kit/vision/doc-scanner), de Google | [condiciones de ML Kit](https://developers.google.com/ml-kit/terms) |
| Lectura del texto de los documentos | [ML Kit Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2), de Google | [condiciones de ML Kit](https://developers.google.com/ml-kit/terms) |
| Nombre, monograma e íconos | del autor de la app, en `arte/` | |
| Letra del logotipo | [Figtree](https://github.com/erikdkennedy/figtree) | SIL OFL 1.1 |

Google Drive y Google Keep son marcas de Google LLC.
