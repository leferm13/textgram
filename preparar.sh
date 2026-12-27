#!/usr/bin/env bash
# Descarga el código oficial de Telegram para Android, en la versión de version-base.txt, y lo convierte en FERAGA.
#
#   bash preparar.sh [carpeta]      (por omisión: telegram)
#
# Sirve para abrir el código con Android Studio. Para obtener el APK basta compilar.sh, que llama a este archivo.
set -euo pipefail

AQUI="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESTINO="${1:-telegram}"
ORIGEN="${TEXTGRAM_ORIGEN:-https://github.com/DrKLO/Telegram.git}"
VERSION="$(grep -vE '^[[:space:]]*(#|$)' "$AQUI/version-base.txt" | head -n 1 | tr -d '[:space:]')"

# TEXTGRAM_REHACER (lo pone compilar.sh) aprovecha una carpeta anterior: descarta lo cambiado en ella y la vuelve a armar
if [ -e "$DESTINO" ] && [ -z "${TEXTGRAM_REHACER:-}" ]; then
  echo "La carpeta «$DESTINO» ya existe. Bórrala o indica otra: bash preparar.sh otra-carpeta" >&2
  exit 1
fi

if [ "$(git -C "$DESTINO" rev-parse HEAD 2> /dev/null)" = "$VERSION" ]; then
  echo "1/4 Telegram ya estaba descargado"
  cd "$DESTINO"
  git reset -q --hard
  git clean -fdq -- TMessagesProj/src
else
  echo "1/4 Descargando Telegram ($VERSION)"
  rm -rf "$DESTINO"
  git init -q "$DESTINO"
  cd "$DESTINO"
  git remote add origin "$ORIGEN"
  git fetch -q --depth 1 origin "$VERSION"
  git -c advice.detachedHead=false checkout -q FETCH_HEAD
fi

if [ -z "${TEXTGRAM_SIN_SUBMODULOS:-}" ]; then
  echo "2/4 Descargando sus componentes (tarda unos minutos)"
  git submodule --quiet update --init --depth 1 --jobs 4 || git submodule --quiet update --init --jobs 4
else
  echo "2/4 Componentes omitidos: así sirve para revisar los cambios, no para compilar"
fi

echo "3/4 Aplicando los cambios de FERAGA"
while IFS= read -r parche; do # por número: el 10 va después del 9 y no del 1
  if ! git apply --whitespace=nowarn "$AQUI/parches/$parche"; then
    echo "No se pudo aplicar $parche: Telegram cambió esa parte del código y hay que ajustar el parche." >&2
    exit 1
  fi
done < <(cd "$AQUI/parches" && ls ./*.patch | sed 's|^\./||' | sort -n)
python3 "$AQUI/herramientas/marca.py" .
cp -R "$AQUI/nuevo/." .
if [ -n "${TEXTGRAM_PRUEBAS:-}" ]; then
  echo "    Versión de prueba: con una cuenta y chats inventados (ver pruebas/)"
  git apply --whitespace=nowarn "$AQUI/pruebas/gancho.patch"
  cp -R "$AQUI/pruebas/app/." .
fi

echo "4/4 Listo: $(pwd)"
