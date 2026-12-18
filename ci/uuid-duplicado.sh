#!/bin/bash
# Prueba del arreglo de identificadores repetidos (0.5.75), de punta a punta:
#
#  1. Instala la version VIEJA (0.5.73), crea la boveda de prueba y mete en su
#     sitio el archivo que trae dos entradas con el mismo UUID. Abre y captura
#     el fallo: el aviso rojo y la app trabada.
#  2. Instala encima la version NUEVA (0.5.75) y abre la misma boveda: tiene
#     que abrir sola, sin aviso, con las tres entradas.
#  3. Cierra y vuelve a abrir: sigue abriendo, ya sin el duplicado.
#  4. Comprueba que quedo la copia del archivo original en la carpeta de la app.
#  5. Y que una boveda normal sigue abriendo y guardando.
#
# Las dos versiones se firman con la misma llave de prueba en el workflow, para
# poder instalar una encima de la otra sin desinstalar (que borraria los datos).
set -uo pipefail

APP_ID="${APP_ID:?falta APP_ID}"
APK_VIEJA="${APK_VIEJA:?falta APK_VIEJA}"
APK_NUEVA="${APK_NUEVA:?falta APK_NUEVA}"
CONTRASENA="${CONTRASENA:-ClavePrueba2026}"
EVIDENCIA="${EVIDENCIA:-evidencia}"
mkdir -p "$EVIDENCIA"

fallos=0
anota() { echo "$*" | tee -a "$EVIDENCIA/corridas.txt"; }
captura() {
  local nombre="$1"
  if adb exec-out screencap -p > "$EVIDENCIA/$nombre.png" 2>/dev/null; then
    anota "captura $nombre ok ($(stat -c%s "$EVIDENCIA/$nombre.png") bytes)"
  else
    anota "captura $nombre FALLO"
  fi
}
flujo() {
  local archivo="$1" nombre
  nombre=$(basename "$archivo" .yaml)
  timeout 400 maestro test "$archivo" > "$EVIDENCIA/maestro-$nombre.txt" 2>&1
  local codigo=$?
  if [ "$codigo" = "0" ]; then
    anota "OK $nombre"
  else
    anota "FALLO $nombre (codigo $codigo)"
    fallos=$((fallos+1))
  fi
  adb shell uiautomator dump /sdcard/ventana.xml > /dev/null 2>&1 && \
    adb shell cat /sdcard/ventana.xml > "$EVIDENCIA/ventana-$nombre.xml" 2>/dev/null || true
  return $codigo
}

adb wait-for-device
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true
adb shell input keyevent KEYCODE_BACK || true
anota "android=$(adb shell getprop ro.build.version.release) sdk=$(adb shell getprop ro.build.version.sdk)"
anota "kvm=$(test -c /dev/kvm && echo si || echo no)"
export PATH="$PATH:$HOME/.maestro/bin"
maestro --version | tee "$EVIDENCIA/maestro.txt"

# ---------------------------------------------------------------- 1. la vieja
adb install -r "$APK_VIEJA" | tee "$EVIDENCIA/instalacion-vieja.txt"
adb shell dumpsys package "$APP_ID" | grep -E "versionName|versionCode" | head -2 | tee -a "$EVIDENCIA/sistema.txt"
ACTIVIDAD=$(adb shell cmd package resolve-activity --brief "$APP_ID" 2>/dev/null | tail -1 | tr -d '\r')
anota "arranque: $ACTIVIDAD"

# La boveda de prueba, con su contrasena, y una entrada dentro.
flujo flujos/prepara-duplicado.yaml

# El duplicado se mete sobre la boveda que creo la propia app, con su misma
# contrasena: una boveda hecha por fuera la app no la abre (lo probamos: decia
# "contrasena incorrecta"), asi que la prueba tiene que hacerse sobre su archivo.
adb root > /dev/null 2>&1 || true
adb wait-for-device
adb shell am force-stop "$APP_ID"
ARCHIVO=$(adb shell "find /data/data/$APP_ID/files -maxdepth 1 -name '*.kdbx' 2>/dev/null | head -1" | tr -d '\r')
anota "boveda del telefono: ${ARCHIVO:-NO ENCONTRADA}"
if [ -z "${ARCHIVO:-}" ]; then
  anota "PARADA: no se encontro el archivo de la boveda"
  captura uuid-sin-boveda
  anota "RESUMEN fallos=99"
  exit 1
fi
adb shell "cat '$ARCHIVO'" > "$EVIDENCIA/boveda-original.kdbx" 2>/dev/null || true
anota "boveda original copiada ($(stat -c%s "$EVIDENCIA/boveda-original.kdbx" 2>/dev/null) bytes)"
python3 ci/duplicar-uuid.py "$EVIDENCIA/boveda-original.kdbx" "$CONTRASENA" Facebook 2>&1 | tee -a "$EVIDENCIA/duplicar.txt"
if ! grep -q 'repetidos=1' "$EVIDENCIA/duplicar.txt"; then
  anota "PARADA: no se pudo meter el duplicado en la boveda"
  anota "RESUMEN fallos=99"
  exit 1
fi
adb push "$EVIDENCIA/boveda-original.kdbx" /data/local/tmp/dup.kdbx > /dev/null 2>&1
# Se escribe encima con "cat >", que conserva dueno y permisos del archivo.
adb shell "cat /data/local/tmp/dup.kdbx > '$ARCHIVO'"
anota "duplicado metido en la boveda ($(adb shell "stat -c%s '$ARCHIVO'" | tr -d '\r') bytes)"

adb shell am start -n "$ACTIVIDAD" > /dev/null 2>&1 || true
flujo flujos/uuid-antes.yaml
captura uuid-antes
adb shell "dumpsys activity activities | grep -m3 $APP_ID" > "$EVIDENCIA/actividad-antes.txt" 2>/dev/null || true

# ---------------------------------------------------------------- 2. la nueva
adb install -r "$APK_NUEVA" | tee "$EVIDENCIA/instalacion-nueva.txt"
adb shell dumpsys package "$APP_ID" | grep -E "versionName|versionCode" | head -2 | tee -a "$EVIDENCIA/sistema.txt"
adb shell am force-stop "$APP_ID"
adb shell am start -n "$ACTIVIDAD" > /dev/null 2>&1 || true
flujo flujos/uuid-despues.yaml
captura uuid-despues

# ------------------------------------------------- 4. la copia del original
anota "== copias en la carpeta de la app"
adb shell "ls -l /data/data/$APP_ID/files/" 2>/dev/null | tee -a "$EVIDENCIA/copias.txt"
COPIAS=$(adb shell "ls /data/data/$APP_ID/files/clave-antes-de-arreglar-*.kdbx 2>/dev/null" | tr -d '\r' | head -1)
if [ -n "${COPIAS:-}" ]; then
  anota "copia del original guardada: $COPIAS ($(adb shell "stat -c%s '$COPIAS'" | tr -d '\r') bytes)"
  adb shell "cat '$COPIAS'" > "$EVIDENCIA/copia-original.kdbx" 2>/dev/null || true
  anota "sha256 de la copia: $(sha256sum "$EVIDENCIA/copia-original.kdbx" 2>/dev/null | cut -d' ' -f1)"
  anota "sha256 del original:  $(sha256sum "$FIXTURE" | cut -d' ' -f1)"
else
  anota "NO se encontro la copia del original en la carpeta de la app"
  fallos=$((fallos+1))
fi

# ------------------------------------------------- 5. una boveda normal
flujo flujos/guardado-normal.yaml
captura guardado-normal

# --------------------------------- 6. borrar una entrada: ¿se mueve o se copia?
flujo flujos/papelera-duplicado.yaml
captura papelera-despues

# La cuenta exacta, leyendo el archivo que dejo la app.
adb shell am force-stop "$APP_ID"
adb shell "cat '$ARCHIVO'" > "$EVIDENCIA/boveda-final.kdbx" 2>/dev/null || true
if [ -s "$EVIDENCIA/boveda-final.kdbx" ]; then
  anota "boveda final copiada ($(stat -c%s "$EVIDENCIA/boveda-final.kdbx") bytes)"
  python3 ci/informe-uuid.py "$EVIDENCIA/boveda-final.kdbx" "$CONTRASENA" 2>&1 | tee -a "$EVIDENCIA/informe.txt"
  grep '^INFORME' "$EVIDENCIA/informe.txt" >> "$EVIDENCIA/corridas.txt" 2>/dev/null || true
else
  anota "no se pudo copiar la boveda final para contarla"
fi

anota "RESUMEN fallos=$fallos"
[ "$fallos" -eq 0 ]
