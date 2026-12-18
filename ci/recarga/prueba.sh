#!/bin/bash
# Prueba de la recarga de la lista (0.5.78), en el emulador.
#
# A) Con la boveda abierta y la lista a la vista, se cambia el archivo por
#    fuera (se repone una copia anterior) y se vuelve a la app: la lista tiene
#    que enterarse sola, sin cerrar la boveda. La entrada que solo estaba en la
#    copia nueva desaparece.
# B) Con texto escrito sin guardar en una entrada, se cambia el archivo por
#    fuera: el texto sigue ahi.
#
# Todo lo que pasa se anota en evidencia/registro.txt y se sacan capturas.
set -uo pipefail

APP="${APP_ID:-com.cesarronier.clave.prueba}"
EV="${EVIDENCIA:-evidencia}"
mkdir -p "$EV"
anota() { echo "$*" | tee -a "$EV/registro.txt"; }
cap() {
  adb exec-out screencap -p > "$EV/$1.png" 2>/dev/null
  anota "captura $1 ($(stat -c%s "$EV/$1.png" 2>/dev/null || echo 0) bytes)"
}
flujo() {
  local f="$1"
  if timeout 300 maestro test "$f" > "$EV/$(basename "$f" .yaml).log" 2>&1; then
    anota "flujo $f OK"
    return 0
  fi
  anota "flujo $f FALLO"
  return 1
}

adb root > /dev/null 2>&1
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r apk/clave-prueba.apk || { anota "no se pudo instalar el APK"; exit 1; }
adb shell pm grant "$APP" android.permission.POST_NOTIFICATIONS 2>/dev/null || true

# --- A) la lista se entera sola del cambio hecho por fuera
flujo flujos/recarga-1-prepara.yaml || true
cap 01-lista-con-alfa

RUTA=$(adb shell "find /data/data/$APP /data/user/0/$APP /sdcard -name '*.kdbx' 2>/dev/null | head -1" | tr -d '\r')
anota "boveda en: ${RUTA:-NO ENCONTRADA}"
if [ -z "$RUTA" ]; then
  cap 99-sin-boveda
  exit 1
fi
adb pull "$RUTA" "$EV/copia-con-alfa.kdbx" > /dev/null 2>&1 && anota "copia con alfa guardada"

flujo flujos/recarga-2-crea.yaml || true
cap 02-lista-con-zeta

adb push "$EV/copia-con-alfa.kdbx" "$RUTA" > /dev/null 2>&1
adb shell "touch '$RUTA'" > /dev/null 2>&1
anota "boveda repuesta por fuera (sin ZetaRecarga)"
cap 03-archivo-cambiado

adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 5
cap 04-tras-volver

if flujo flujos/recarga-3-comprueba.yaml; then
  anota "PRUEBA A OK: la lista se entero sola"
else
  anota "PRUEBA A FALLO: la lista no se entero"
fi

# --- B) lo escrito sin guardar no se pierde
flujo flujos/recarga-4-sin-guardar.yaml || true
cap 05-escribiendo-sin-guardar

adb push "$EV/copia-con-alfa.kdbx" "$RUTA" > /dev/null 2>&1
adb shell "touch '$RUTA'" > /dev/null 2>&1
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell monkey -p "$APP" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 5
cap 06-tras-volver-con-texto

if flujo flujos/recarga-5-comprueba-texto.yaml; then
  anota "PRUEBA B OK: el texto sin guardar sigue ahi"
else
  anota "PRUEBA B FALLO: se perdio el texto sin guardar"
fi

anota "fin"
