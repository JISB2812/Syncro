#!/usr/bin/env bash
# Re-firma el APK de release con v1 + v2 + v3.
#
# Por qué: con minSdk 30, AGP (Android Gradle Plugin) ignora `enableV1Signing = true` y firma solo con
# v2/v3. MIUI/HyperOS a veces rechaza con "No se instaló la app" (genérico) los APK que no traen firma v1
# al instalarlos desde el explorador de archivos. Este script agrega v1 manualmente con apksigner.
#
# Uso:  ./firmar-release.sh            (usa el APK recién compilado)
#       ./firmar-release.sh salida.apk (copia a esa ruta y la re-firma)
#
# Requiere: assembleRelease ya corrido, y la clave ../syncro.jks (misma de siempre).
set -euo pipefail
cd "$(dirname "$0")"

BT="$(ls -d "${ANDROID_HOME:-/opt/android-sdk}"/build-tools/* 2>/dev/null | sort -V | tail -1)"
SRC="app/build/outputs/apk/release/app-release.apk"
OUT="${1:-$SRC}"

[ -f "$SRC" ] || { echo "No existe $SRC — corré primero: gradle assembleRelease"; exit 1; }
[ "$OUT" != "$SRC" ] && cp "$SRC" "$OUT"

"$BT/apksigner" sign \
  --ks syncro.jks --ks-key-alias syncro --ks-pass pass:syncro-personal --key-pass pass:syncro-personal \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --min-sdk-version 30 \
  "$OUT"

echo "Firmado v1+v2+v3. Verificación:"
"$BT/apksigner" verify --print-certs "$OUT" 2>/dev/null | grep -i "SHA-256 digest"
echo "Esperado: ffce48afceca9aee9b5a6036cc3bfc1d0f2926018bbe0d50537be9ded1322708"
unzip -l "$OUT" "META-INF/*.RSA" >/dev/null 2>&1 && echo "v1 presente (META-INF/*.RSA): OK"
