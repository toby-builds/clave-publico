#!/bin/bash
# Prueba del arreglo de la Papelera, con la app de verdad:
#
#   1. Instala la version, crea la boveda de prueba y una entrada.
#   2. Crea dos entradas iguales ("Recordatorio", mismo usuario) y manda el
#      sobrante a la Papelera desde la pantalla de Duplicados. Ese es el camino
#      que usa Database.recycle.
#   3. Saca la boveda del telefono y cuenta: cuantas entradas hay, cuantas
#      "Recordatorio" y cuantos identificadores estan repetidos.
#
# Si el arreglo funciona, la que se movio esta UNA vez, en la Papelera, y no hay
# ningun identificador repetido en el archivo.
set -uo pipefail

APP_ID="${APP_ID:?falta APP_ID}"
APK="${APK:?falta APK}"
CONTRASENA="${CONTRASENA:-ClavePrueba2026}"
EVIDENCIA="${EVIDENCIA:-evidencia}"
mkdir -p "$EVIDENCIA"

anota() { echo "$*" | tee -a "$EVIDENCIA/corridas.txt"; }
flujo() {
  local archivo="$1" nombre
  nombre=$(basename "$archivo" .yaml)
  timeout 400 maestro test "$archivo" > "$EVIDENCIA/maestro-$nombre.txt" 2>&1
  local codigo=$?
  if [ "$codigo" = "0" ]; then anota "OK $nombre"; else anota "FALLO $nombre (codigo $codigo)"; fi
  adb exec-out screencap -p > "$EVIDENCIA/$nombre.png" 2>/dev/null || true
  return $codigo
}

adb wait-for-device
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true
adb shell input keyevent KEYCODE_BACK || true
export PATH="$PATH:$HOME/.maestro/bin"
adb install -r "$APK" | tee "$EVIDENCIA/instalacion.txt"
adb shell dumpsys package "$APP_ID" | grep -E "versionName|versionCode" | head -2 | tee -a "$EVIDENCIA/sistema.txt"

# 1 y 2. La boveda, la entrada y el borrado a la Papelera.
flujo flujos/prepara-duplicado.yaml
flujo flujos/papelera-duplicado.yaml

# 3. La cuenta exacta, leyendo el archivo que dejo la app.
adb root > /dev/null 2>&1 || true
sleep 3
adb wait-for-device
anota "usuario en el telefono: $(adb shell id 2>/dev/null | head -1)"
adb shell am force-stop "$APP_ID"
sleep 1
ARCHIVO=$(adb shell "find /data/data/$APP_ID -name '*.kdbx' 2>/dev/null | head -1" | tr -d '\r')
anota "boveda: ${ARCHIVO:-NO ENCONTRADA}"
if [ -z "${ARCHIVO:-}" ]; then
  anota "PARADA: sin archivo de boveda"
  adb shell "ls -l /data/data/$APP_ID/files/ 2>&1" | tee -a "$EVIDENCIA/corridas.txt"
  exit 1
fi
adb shell "cat '$ARCHIVO'" > "$EVIDENCIA/boveda-final.kdbx"
anota "boveda copiada ($(stat -c%s "$EVIDENCIA/boveda-final.kdbx") bytes)"
python3 ci/informe-uuid.py "$EVIDENCIA/boveda-final.kdbx" "$CONTRASENA" 2>&1 | tee "$EVIDENCIA/informe.txt"
grep '^INFORME' "$EVIDENCIA/informe.txt" >> "$EVIDENCIA/corridas.txt" || true

REPETIDOS=$(grep -c '^INFORME repetido:' "$EVIDENCIA/informe.txt" || true)
anota "RESUMEN repetidos=$REPETIDOS"
[ "$REPETIDOS" = "0" ]
