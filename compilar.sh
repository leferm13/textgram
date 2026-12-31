#!/usr/bin/env bash
# Compila FERAGA en una computadora con Linux y deja el APK en esta carpeta.
#
#   bash compilar.sh
#   TEXTGRAM_TIENDA=true bash compilar.sh      (además deja el .aab que se sube a Google Play; tarda bastante más)
#   TEXTGRAM_POLITICA=borrador.md bash compilar.sh      (para ver en la app una política que todavía no se aprueba)
#
# La primera vez pide tus claves (README.md, paso 1) y las guarda en claves.txt, solo en tu computadora.
# Todo lo que descarga queda en la carpeta trabajo/: no toca el resto del sistema, y para empezar de cero basta borrarla.
# GitHub usa este mismo archivo (.github/workflows/compilar.yml); allí las claves llegan como secretos.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
AQUI="$PWD"
TRABAJO="$AQUI/trabajo"
SDK="$TRABAJO/sdk"
REGISTRO="$TRABAJO/registro.txt"
if [ -n "${CI:-}" ]; then SDK="$ANDROID_HOME"; fi

alto() {
  if [ -n "${GITHUB_ACTIONS:-}" ]; then echo "::error::$1"; fi
  echo "$1" >&2
  exit 1
}
azar() { python3 -c 'import secrets; print(secrets.token_hex(24))'; }

# ---------- 1. Lo que tiene que haber en la computadora ----------
[ "$(uname -sm)" = "Linux x86_64" ] || alto "Esto funciona en Linux de 64 bits. En otra computadora, compila con GitHub (README.md)."

jdk=""
for j in "${JAVA_HOME:-/ninguno}" /usr/lib/jvm/* "$HOME"/.jdks/*; do
  if [ -x "$j/bin/javac" ] && [[ "$("$j/bin/javac" -version 2>&1)" == *"javac 17."* ]]; then jdk="$j"; break; fi
done
faltan=()
for programa in git curl unzip python3; do command -v "$programa" > /dev/null || faltan+=("$programa"); done
python3 -c 'import ensurepip' 2> /dev/null || faltan+=(python3-venv)
[ -n "$jdk" ] || faltan+=(openjdk-17-jdk)
[ ${#faltan[@]} -eq 0 ] || alto "Faltan programas. Instálalos con este comando y vuelve a intentarlo:   sudo apt install ${faltan[*]}"

if [ -z "${CI:-}" ] && [ ! -d "$TRABAJO/telegram" ]; then
  memoria="$(awk '/^MemTotal/ { print int($2 / 1048576 + 0.5) }' /proc/meminfo)"
  libre="$(df --output=avail -BG . | tail -n 1 | tr -dc '0-9')"
  [ "$memoria" -ge 15 ] || alto "Hacen falta 16 GB de memoria y esta computadora tiene $memoria. Compila con GitHub (README.md)."
  [ "$libre" -ge 30 ] || alto "Hacen falta unos 30 GB libres en el disco y quedan $libre."
fi

# ---------- 2. Tus claves ----------
# la versión de prueba (pruebas/) trae datos inventados: nunca lleva claves ni se conecta a Telegram
if [ -n "${TEXTGRAM_PRUEBAS:-}" ]; then TEXTGRAM_COMPROBAR=true; fi
if [ "${TEXTGRAM_COMPROBAR:-}" = true ]; then
  echo "Solo se comprueba que compila: el APK que salga no podrá conectarse a Telegram."
  TELEGRAM_API_ID=0
  TELEGRAM_API_HASH=""
  TEXTGRAM_FIRMA="$(azar)"
else
  if [ -z "${CI:-}" ] && [ -f claves.txt ]; then
    while IFS= read -r linea || [ -n "$linea" ]; do
      case "$linea" in
        TELEGRAM_API_ID=* | TELEGRAM_API_HASH=* | TEXTGRAM_FIRMA=* | GOOGLE_MAPS_KEY=* | TEXTGRAM_PRODUCTS=* | TEXTGRAM_LICENSES_URL=* | TEXTGRAM_LICENSES_KEY=*) declare "${linea%%=*}=${linea#*=}" ;;
      esac
    done < claves.txt
  elif [ -z "${CI:-}" ]; then
    echo "Tus claves se guardarán en claves.txt, solo en esta computadora. No compartas ese archivo."
    read -r -p "api_id (te lo da my.telegram.org): " TELEGRAM_API_ID || alto "Falta el api_id."
    read -r -p "api_hash: " TELEGRAM_API_HASH || alto "Falta el api_hash."
    read -r -p "Inventa una frase larga para la firma, de 20 letras o más: " TEXTGRAM_FIRMA || alto "Falta la frase."
  fi
  TELEGRAM_API_ID="$(tr -d '[:space:]' <<< "${TELEGRAM_API_ID:-}")"
  TELEGRAM_API_HASH="$(tr -d '[:space:]' <<< "${TELEGRAM_API_HASH:-}")"
  [[ "$TELEGRAM_API_ID" =~ ^[0-9]+$ ]] || alto "TELEGRAM_API_ID falta o no es un número (README.md, paso 1)."
  [[ "$TELEGRAM_API_HASH" =~ ^[0-9a-f]{32}$ ]] || alto "TELEGRAM_API_HASH falta o no son 32 letras y números (README.md, paso 1)."
  [ "$(tr -d '[:space:]' <<< "${TEXTGRAM_FIRMA:-}" | wc -m)" -ge 20 ] || alto "TEXTGRAM_FIRMA falta o tiene menos de 20 letras (README.md, paso 2)."
  if [ -z "${CI:-}" ] && [ ! -f claves.txt ]; then
    (umask 077; printf '%s\n' "TELEGRAM_API_ID=$TELEGRAM_API_ID" "TELEGRAM_API_HASH=$TELEGRAM_API_HASH" "TEXTGRAM_FIRMA=$TEXTGRAM_FIRMA" > claves.txt)
  fi
fi

# lo de Firebase es opcional: sirve para que lleguen los avisos con la app cerrada (README.md)
if [ -z "${CI:-}" ] && [ -f google-services.json ]; then GOOGLE_SERVICES_JSON="$(cat google-services.json)"; fi
if [ -n "${GOOGLE_SERVICES_JSON:-}" ]; then
  falla="$(PYTHONDONTWRITEBYTECODE=1 python3 herramientas/revisar_firebase.py 2>&1 <<< "$GOOGLE_SERVICES_JSON")" || alto "$falla"
fi

CORREO="$(sed -n 's/^CORREO=//p' datos.txt | tail -n 1 | tr -d '[:space:]')"
[[ "$CORREO" =~ ^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$ ]] || alto "En datos.txt falta CORREO o no parece un correo: $CORREO"

# lo que hace falta para vender Premium (README.md, «Los planes»). Sin eso la app sale igual y no vende nada
if [ -z "${TEXTGRAM_PRUEBAS:-}" ] && grep -q 'PREMIUM_ON_SALE = true' nuevo/TMessagesProj/src/main/java/mx/textgram/premium/PlanCatalog.java; then
  for dato in TEXTGRAM_PRODUCTS TEXTGRAM_LICENSES_URL TEXTGRAM_LICENSES_KEY; do
    [ -n "${!dato:-}" ] || alto "PlanCatalog.java dice que Premium ya se vende, pero falta $dato (README.md, «Los planes»)."
  done
fi

# la política de privacidad aprobada es parte del proyecto. Un borrador se indica aparte y solo sale en el APK
politica=TMessagesProj/src/main/assets/feraga/politica_es.md
if [ -n "${TEXTGRAM_POLITICA:-}" ] && [ ! -s "$TEXTGRAM_POLITICA" ]; then alto "No encuentro el borrador de la política: $TEXTGRAM_POLITICA"; fi
if [ "${TEXTGRAM_TIENDA:-}" = true ] && [ -z "${TEXTGRAM_PRUEBAS:-}" ] && { [ ! -f "nuevo/$politica" ] || [ -n "${TEXTGRAM_POLITICA:-}" ]; }; then
  alto "Lo que va a Google Play necesita la política de privacidad ya aprobada, en nuevo/$politica"
fi

# ---------- 3. El código: Telegram con los cambios de FERAGA -----------
mkdir -p "$TRABAJO"
: > "$REGISTRO"
# si cambió algo de FERAGA desde la última vez, se vuelve a armar (sin descargar otra vez lo que ya está)
version_textgram="${TEXTGRAM_PRUEBAS:+prueba-}$(find preparar.sh version-base.txt parches nuevo textos herramientas ${TEXTGRAM_PRUEBAS:+pruebas/app pruebas/gancho.patch} ${TEXTGRAM_POLITICA:+"$TEXTGRAM_POLITICA"} -type f -not -name '*.pyc' -print0 | sort -z | xargs -0 sha256sum | sha256sum | cut -c 1-16)"
if [ "$(cat "$TRABAJO/telegram/.textgram" 2> /dev/null)" != "$version_textgram" ]; then
  rm -f "$TRABAJO/telegram/.textgram"
  TEXTGRAM_REHACER=1 bash preparar.sh "$TRABAJO/telegram"
  if [ -n "${TEXTGRAM_POLITICA:-}" ]; then cp "$TEXTGRAM_POLITICA" "$TRABAJO/telegram/$politica"; fi
  echo "$version_textgram" > "$TRABAJO/telegram/.textgram"
fi

# ---------- 4. Las herramientas de Android, en las versiones que usa Telegram ----------
version() { grep -oP "^ENV $1=\K\S+" "$TRABAJO/telegram/Dockerfile"; }
ndk="$(version ANDROID_NDK_VERSION)"
sdkmanager="$SDK/cmdline-tools/latest/bin/sdkmanager"
export JAVA_HOME="$jdk" ANDROID_HOME="$SDK"
unset ANDROID_SDK_ROOT
if [ ! -x "$sdkmanager" ]; then
  echo "Descargando las herramientas de Android"
  mkdir -p "$SDK/cmdline-tools"
  curl -fL --progress-bar -o "$SDK/herramientas.zip" "https://dl.google.com/android/repository/commandlinetools-linux-$(version ANDROID_CMDLINE_TOOLS_VERSION)_latest.zip"
  unzip -qo "$SDK/herramientas.zip" -d "$SDK/cmdline-tools"
  mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm "$SDK/herramientas.zip"
fi
paquetes=("platform-tools" "platforms;android-$(version ANDROID_VERSION)" "build-tools;$(version ANDROID_BUILD_TOOLS_VERSION)" "ndk;$ndk" "$(grep -oP '"\Kcmake;[^"]+' "$TRABAJO/telegram/Dockerfile")")
completas() { local p; for p in "${paquetes[@]}"; do [ -f "$SDK/${p//;//}/package.xml" ] || return 1; done; }
if [ -n "${CI:-}" ]; then
  yes 2> /dev/null | "$sdkmanager" --sdk_root="$SDK" --licenses > /dev/null || true
  "$sdkmanager" --sdk_root="$SDK" "${paquetes[@]}" > /dev/null || true
elif ! completas; then
  echo "Google pide aceptar sus licencias para usar estas herramientas. Léelas y responde y para aceptar."
  "$sdkmanager" --sdk_root="$SDK" --licenses || true
  "$sdkmanager" --sdk_root="$SDK" "${paquetes[@]}" || true
fi
completas || alto "No se instalaron todas las herramientas de Android. Vuelve a intentarlo; si pregunta por las licencias, hay que aceptarlas."
export PATH="$JAVA_HOME/bin:$PATH:$SDK/ndk/$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"

# ---------- 5. Firma y claves, donde las busca la compilación ----------
clave="$(azar)"
if [ -n "${GITHUB_ACTIONS:-}" ]; then echo "::add-mask::$clave"; fi
# la versión va fija porque el certificado debe salir idéntico cada vez
[ -x "$TRABAJO/python/bin/pip" ] || python3 -m venv "$TRABAJO/python"
"$TRABAJO/python/bin/pip" install -q --disable-pip-version-check cryptography==50.0.1
TEXTGRAM_FIRMA="$TEXTGRAM_FIRMA" "$TRABAJO/python/bin/python" herramientas/firma.py "$TRABAJO/telegram/TMessagesProj/config/release.keystore" "$clave"

export GRADLE_USER_HOME="$TRABAJO/gradle"
mkdir -p "$GRADLE_USER_HOME"
rm -f "$GRADLE_USER_HOME/gradle.properties"
(
  umask 077
  {
    echo "RELEASE_STORE_PASSWORD=$clave"
    echo "RELEASE_KEY_PASSWORD=$clave"
    echo "RELEASE_KEY_ALIAS=textgram"
    echo "TEXTGRAM_API_ID=$TELEGRAM_API_ID"
    echo "TEXTGRAM_API_HASH=$TELEGRAM_API_HASH"
    echo "TEXTGRAM_MAPS_KEY=$(tr -d '[:space:]' <<< "${GOOGLE_MAPS_KEY:-}")"
    # a dónde manda la app cuando hace falta una versión más nueva
    echo "TEXTGRAM_UPDATES_URL=https://play.google.com/store/apps/details?id=$(grep -oP '^APP_PACKAGE=\K\S+' "$TRABAJO/telegram/gradle.properties")"
    echo "TEXTGRAM_ABIS=${TEXTGRAM_ABIS:-}"
    # el número de la compilación: GitHub las cuenta. Android no deja instalar una versión encima de otra con un número mayor
    echo "TEXTGRAM_BUILD=${TEXTGRAM_BUILD:-${GITHUB_RUN_NUMBER:-0}}"
    echo "TEXTGRAM_CONTACT=$CORREO"
    for dato in TEXTGRAM_PRODUCTS TEXTGRAM_LICENSES_URL TEXTGRAM_LICENSES_KEY; do
      if [ -n "${!dato:-}" ]; then echo "$dato=$(tr -d '[:space:]' <<< "${!dato}")"; fi
    done
    if [ -n "${GOOGLE_SERVICES_JSON:-}" ]; then echo "TEXTGRAM_PUSH=true"; fi
  } > "$GRADLE_USER_HOME/gradle.properties"
)
if [ -n "${GOOGLE_SERVICES_JSON:-}" ]; then printf '%s' "$GOOGLE_SERVICES_JSON" > "$TRABAJO/telegram/TMessagesProj_App/google-services.json"; fi
# lo que sigue no necesita las claves sueltas
export -n TELEGRAM_API_ID TELEGRAM_API_HASH TEXTGRAM_FIRMA GOOGLE_SERVICES_JSON GOOGLE_MAPS_KEY 2> /dev/null || true

# ---------- 6. Compilar ----------
if command -v ccache > /dev/null; then # si está instalado, recuerda lo ya compilado
  export CMAKE_C_COMPILER_LAUNCHER=ccache CMAKE_CXX_COMPILER_LAUNCHER=ccache CCACHE_DIR="$TRABAJO/ccache" CCACHE_MAXSIZE=4G
fi
gradle() {
  # el api_hash no debe quedar en el registro, por si lo compartes
  (cd "$TRABAJO/telegram" && bash ./gradlew "$@" --no-daemon --console=plain) 2>&1 | sed -u "s/${TELEGRAM_API_HASH:-sin_api_hash}/(oculto)/g" | tee -a "$REGISTRO"
}

echo "Revisando el código y los recursos"
# va primero porque es lo rápido: si hay un error, se sabe en minutos
gradle :TMessagesProj_App:processAfatReleaseResources :TMessagesProj_App:compileAfatReleaseJavaWithJavac || alto "Hay un error en el código o en los recursos. El detalle quedó en trabajo/registro.txt"
echo "Compilando la parte nativa. Es la más larga."
# va sola porque ocupa mucha memoria; si algo falla aquí, el paso siguiente lo repite y muestra el error
gradle :TMessagesProj:externalNativeBuildRelease || true
echo "Armando el APK"
gradle :TMessagesProj_App:assembleAfatRelease --stacktrace || alto "No compiló. El detalle quedó en trabajo/registro.txt"

# ---------- 7. El APK ----------
apk="FERAGA-$(grep -oP '^APP_VERSION_NAME=\K\S+' "$TRABAJO/telegram/gradle.properties").apk"
hecho="$(find "$TRABAJO/telegram/TMessagesProj_App/build/outputs/apk/afat/release" -name '*.apk' | head -n 1)"
[ -n "$hecho" ] || alto "Terminó sin dejar el APK. El detalle quedó en trabajo/registro.txt"
firma="$("$SDK/build-tools/$(version ANDROID_BUILD_TOOLS_VERSION)/apksigner" verify --print-certs "$hecho")" || alto "El APK salió sin una firma válida."
mv "$hecho" "$apk"

# ---------- 8. El paquete para Google Play, si se pide ----------
if [ "${TEXTGRAM_TIENDA:-}" = true ]; then
  paquete="${apk%.apk}.aab"
  # lleva otra firma (ver herramientas/firma.py), sirve también en teléfonos de 32 bits y no trae el modo de prueba de Premium
  TEXTGRAM_FIRMA="$TEXTGRAM_FIRMA" "$TRABAJO/python/bin/python" herramientas/firma.py "$TRABAJO/telegram/TMessagesProj/config/release.keystore" "$clave" tienda
  tienda=("-PTEXTGRAM_ABIS=armeabi-v7a,arm64-v8a" "-PTEXTGRAM_STORE=true")
  echo "Compilando la parte nativa para teléfonos de 32 bits"
  gradle :TMessagesProj:externalNativeBuildRelease "${tienda[@]}" || true
  echo "Armando el paquete para Google Play"
  gradle :TMessagesProj_App:bundleBundleAfatRelease "${tienda[@]}" --stacktrace || alto "No salió el paquete para Google Play. El detalle quedó en trabajo/registro.txt"
  hecho="$(find "$TRABAJO/telegram/TMessagesProj_App/build/outputs/bundle/bundleAfatRelease" -name '*.aab' | head -n 1)"
  [ -n "$hecho" ] || alto "Terminó sin dejar el paquete para Google Play. El detalle quedó en trabajo/registro.txt"
  "$JAVA_HOME/bin/jarsigner" -J-Duser.language=en -verify "$hecho" | grep -q '^jar verified' || alto "El paquete para Google Play salió sin una firma válida."
  mv "$hecho" "$paquete"
fi

echo
echo "Listo: $AQUI/$apk"
echo "Pásalo a tu teléfono Android y ábrelo para instalarlo."
grep 'SHA-256 digest' <<< "$firma" || true
echo "La huella SHA-1 de la firma, que pide Google Cloud para la copia en Drive (ver README): $(sed -nE 's/.*SHA-1 digest: //p' <<< "$firma" | head -n 1 | tr a-f A-F | sed -E 's/../&:/g; s/:$//')"
if [ -n "${paquete:-}" ]; then echo "Para Google Play: $AQUI/$paquete"; fi
