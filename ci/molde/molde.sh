#!/bin/bash
# Molde de pruebas del emulador. Uno solo, copiable a cualquier app.
#
# Cumple siete cosas, y cada una se ve en el codigo:
#   1. Espera activa: se consulta el estado de la app hasta que responde, con
#      tope. No hay ni un "sleep" de adorno para esperar que algo cargue.
#   2. Tope por accion y por flujo. Si se pasa, se anota "se paso del tope" y
#      se sigue con el siguiente; la tanda nunca se cuelga.
#   3. Solo se toca por texto o por nombre accesible: antes de correr nada se
#      revisan los flujos y, si alguno toca por coordenadas, se avisa y se
#      niega a correr ese flujo.
#   4. Las capturas se sacan con adb, se comprueba que el archivo existe y que
#      no esta vacio; si falla, se anota y la tanda sigue.
#   5. El emulador tiene perfil fijo (lo pasa el workflow: perfil, api, imagen)
#      y aqui se prepara: hora y zona automaticas, animaciones fuera, permiso
#      de avisos dado y dialogos del sistema cerrados.
#   6. El trabajo de pruebas es aparte del de compilar: si esto falla, el APK
#      ya esta publicado.
#   7. Corre solo los flujos que se le piden. La bateria entera es otra corrida
#      (la nocturna).
#
# Uso:
#   bash ci/molde/molde.sh flujos/a.yaml flujos/b.yaml
#   FLUJOS_TODOS=1 bash ci/molde/molde.sh          # la bateria entera
#
# Variables (todas con valor por defecto sensato):
#   APP_ID          paquete de la app            (obligatorio)
#   APK_GLOB        donde quedo el APK           (por defecto apk/*.apk)
#   EVIDENCIA       carpeta de capturas          (por defecto evidencia)
#   TOPE_FLUJO      segundos por flujo           (300)
#   TOPE_TANDA      segundos para toda la tanda  (2400)
#   ESPERA_ARRANQUE segundos maximos de espera   (90)
#   FLUJOS_TODOS    "1" para correr flujos/*.yaml
#   TEXTO_LISTO     texto que demuestra que la app arranco (obligatorio)
set -uo pipefail

APP_ID="${APP_ID:?falta APP_ID}"
TEXTO_LISTO="${TEXTO_LISTO:?falta TEXTO_LISTO}"
APK_GLOB="${APK_GLOB:-apk/*.apk}"
EVIDENCIA="${EVIDENCIA:-evidencia}"
TOPE_FLUJO="${TOPE_FLUJO:-300}"
TOPE_TANDA="${TOPE_TANDA:-2400}"
ESPERA_ARRANQUE="${ESPERA_ARRANQUE:-90}"
mkdir -p "$EVIDENCIA"

empieza=$(date +%s)
transcurrido() { echo $(( $(date +%s) - empieza )); }
anota() { echo "$*" | tee -a "$EVIDENCIA/corridas.txt"; }

# ---------------------------------------------------------------- 4. capturas
captura() {
  local nombre="$1" destino="$EVIDENCIA/$1.png"
  if adb exec-out screencap -p > "$destino" 2>/dev/null; then
    local bytes
    bytes=$(stat -c%s "$destino" 2>/dev/null || echo 0)
    if [ "$bytes" -gt 1000 ]; then
      anota "captura $nombre ok ($bytes bytes)"
      return 0
    fi
    anota "captura $nombre VACIA ($bytes bytes)"
    return 1
  fi
  anota "captura $nombre FALLO al sacarla"
  return 1
}

# ------------------------------------------------------- 1. espera activa
# Mira la pantalla cada segundo hasta que aparece el texto, o hasta el tope.
esperar_texto() {
  local texto="$1" tope="${2:-$ESPERA_ARRANQUE}" desde
  desde=$(date +%s)
  while [ $(( $(date +%s) - desde )) -lt "$tope" ]; do
    if adb shell uiautomator dump /sdcard/ventana.xml > /dev/null 2>&1 &&
       adb shell cat /sdcard/ventana.xml 2>/dev/null | grep -qE "$texto"; then
      anota "listo tras $(( $(date +%s) - desde ))s esperando \"$texto\""
      return 0
    fi
    sleep 1
  done
  anota "NO aparecio \"$texto\" en ${tope}s"
  return 1
}

esperar_paquete() {
  local tope="${1:-$ESPERA_ARRANQUE}" desde
  desde=$(date +%s)
  while [ $(( $(date +%s) - desde )) -lt "$tope" ]; do
    if adb shell pidof "$APP_ID" > /dev/null 2>&1; then
      anota "proceso de $APP_ID vivo tras $(( $(date +%s) - desde ))s"
      return 0
    fi
    sleep 1
  done
  anota "el proceso de $APP_ID no arranco en ${tope}s"
  return 1
}

# --------------------------------------------------- 3. nada por coordenadas
revisar_flujo() {
  local archivo="$1"
  if grep -qE '^\s*-?\s*tapOn:\s*$' "$archivo" && grep -qE '^\s*point:' "$archivo"; then
    anota "NO se corre $archivo: toca por coordenadas (point:)"
    return 1
  fi
  if grep -qE '^\s*-\s*tapOn:\s*"[0-9]+%,' "$archivo"; then
    anota "NO se corre $archivo: toca por porcentaje"
    return 1
  fi
  return 0
}

# ------------------------------------------- 5. el emulador, siempre igual
preparar_emulador() {
  adb wait-for-device
  anota "android=$(adb shell getprop ro.build.version.release) sdk=$(adb shell getprop ro.build.version.sdk)"
  anota "kvm=$(test -c /dev/kvm && echo si || echo no)"
  adb shell settings put global window_animation_scale 0 || true
  adb shell settings put global transition_animation_scale 0 || true
  adb shell settings put global animator_duration_scale 0 || true
  adb shell settings put global auto_time 1 || true
  adb shell settings put global auto_time_zone 1 || true
  adb shell settings put system time_12_24 24 || true
  # Los dialogos del sistema que tapan la pantalla en un emulador recien nacido.
  adb shell input keyevent KEYCODE_BACK || true
  adb shell pm grant "$APP_ID" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
  adb shell mkdir -p /sdcard/Download /sdcard/Pictures || true
  # Las imagenes de prueba que usan los flujos (los QR y el recorte): sin esto
  # el flujo del QR se queda buscando un archivo que no esta en el telefono.
  for imagen in ci/prueba-qr.png ci/prueba-qr-sitio.png ci/prueba-recorte.png; do
    if [ -f "$imagen" ]; then
      adb push "$imagen" /sdcard/Download/ > /dev/null 2>&1 || true
      adb push "$imagen" /sdcard/Pictures/ > /dev/null 2>&1 || true
    fi
  done
  for nombre in prueba-qr.png prueba-qr-sitio.png prueba-recorte.png; do
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
      -d "file:///sdcard/Download/$nombre" > /dev/null 2>&1 || true
  done
}

# ------------------------------------- 8. precondiciones, en segundos
# Antes de tocar el emulador se comprueba lo que se va a usar: el APK, su
# paquete y cada flujo. Si falta algo se para aqui, con la ruta resuelta y lo
# que se esperaba; no se gasta la corrida para fallar al final.
_aapt2() {
  local a2="${ANDROID_HOME:-/usr/lib/android-sdk}/build-tools/36.0.0/aapt2"
  if command -v aapt2 > /dev/null 2>&1; then echo "aapt2"; return 0; fi
  if [ -x "$a2" ]; then echo "$a2"; return 0; fi
  return 1
}

# El paquete sale de "aapt2 dump packagename", que devuelve una sola palabra:
# asi no se adivina ningun formato. Si no hay aapt2, se dice y no se comprueba.
paquete_del_apk() {
  local apk="$1" herramienta
  herramienta=$(_aapt2) || return 1
  "$herramienta" dump packagename "$apk" 2>/dev/null | head -1 | tr -d '\r'
}

# versionCode y versionName, del badging. Es informativo: la version que cuenta
# es la que el telefono dice tener instalada, y esa se anota despues.
version_del_apk() {
  local apk="$1" herramienta salida
  herramienta=$(_aapt2) || return 1
  salida=$("$herramienta" dump badging "$apk" 2>/dev/null | grep -m1 '^package:')
  [ -n "$salida" ] || return 1
  local code nombre
  code=$(echo "$salida" | sed -n "s/.*versionCode='\([^']*\)'.*/\1/p")
  nombre=$(echo "$salida" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")
  echo "code=$code nombre=$nombre"
}

# ------------------------------------------------------------- 2. correr
fallos=0
corridos=0
correr_flujo() {
  local archivo="$1" nombre desde
  nombre=$(basename "$archivo" .yaml)
  if [ "$(transcurrido)" -ge "$TOPE_TANDA" ]; then
    anota "SE SALTA $nombre: la tanda paso del tope de ${TOPE_TANDA}s"
    return 0
  fi
  if ! revisar_flujo "$archivo"; then
    fallos=$((fallos+1))
    return 0
  fi
  anota "== $nombre"
  # El registro se vacia antes de la base, no despues: el desbloqueo (y la llave
  # del respaldo) ocurren en la base, y vaciarlo despues borraba justo esas
  # lineas, que son las que hacen falta cuando el respaldo falla. Ademas se le
  # da mas sitio, porque un flujo largo tira las del principio.
  adb logcat -G 16M 2>/dev/null || true
  adb logcat -c 2>/dev/null || true
  cerrar_dialogos
  # Lo que hay en la cortina de avisos antes de tocar nada: la pantalla no
  # siempre enseña el texto del aviso en el arbol de accesibilidad, pero el
  # sistema si lo guarda, y asi queda la prueba de que el aviso salio y decia.
  adb shell dumpsys notification --noredact > "$EVIDENCIA/avisos-antes-$nombre.txt" 2>/dev/null || true
  desde=$(date +%s)
  # Arranque limpio en cada flujo: si el anterior dejo la app a medias (un
  # formulario abierto, un dialogo), launchApp la retomaba ahi y el flujo
  # fallaba en la primera comprobacion de la lista. Con la app parada, cada
  # flujo empieza en la pantalla de desbloqueo, que es lo que sus pasos esperan.
  adb shell am force-stop "$APP_ID" > /dev/null 2>&1 || true
  timeout "$TOPE_FLUJO" maestro test -e APP_ID="$APP_ID" "$archivo" > "$EVIDENCIA/maestro-$nombre.txt" 2>&1
  local codigo=$?
  local tardo=$(( $(date +%s) - desde ))
  corridos=$((corridos+1))
  if [ "$codigo" = "124" ]; then
    anota "SE PASO DEL TOPE $nombre: ${TOPE_FLUJO}s"
    fallos=$((fallos+1))
  elif [ "$codigo" != "0" ]; then
    anota "FALLO $nombre en ${tardo}s"
    fallos=$((fallos+1))
  else
    anota "OK $nombre en ${tardo}s"
  fi
  adb logcat -d -v threadtime > "$EVIDENCIA/logcat-$nombre.txt" 2>/dev/null || true
  adb shell dumpsys notification --noredact > "$EVIDENCIA/avisos-despues-$nombre.txt" 2>/dev/null || true
  captura "$nombre"
  # Maestro deja sus takeScreenshot donde le parece (junto al flujo o en la
  # raiz); se recogen todos para que la rama de capturas los tenga.
  find . -path ./.git -prune -o -name 'v*.png' -print -exec cp {} "$EVIDENCIA/" \; 2>/dev/null || true
  # Las capturas del flujo se guardan en el telefono, en Pictures: se bajan.
  adb pull /sdcard/Pictures/. "$EVIDENCIA/" > /dev/null 2>&1 || true
  # La ventana en XML: si un flujo falla, aqui se ve que habia en pantalla y
  # con que texto, sin tener que adivinar ni volver a lanzar la tanda.
  if adb shell uiautomator dump /sdcard/ventana.xml > /dev/null 2>&1; then
    adb shell cat /sdcard/ventana.xml > "$EVIDENCIA/ventana-$nombre.xml" 2>/dev/null || true
  fi
}

# ------------------------------------------------------------------ arranque
# Los flujos pedidos, o la bateria entera si se pide con la palabra "todos"
# o con FLUJOS_TODOS=1. Se resuelve la lista antes de nada.
if [ "${1:-}" = "todos" ]; then
  set --
  FLUJOS_TODOS=1
fi
if [ "${FLUJOS_TODOS:-0}" = "1" ] || [ "$#" -eq 0 ]; then
  set -- $(ls flujos/*.yaml 2>/dev/null | sort)
fi

# --- precondiciones: en segundos, no al final ---
[ "$#" -gt 0 ] || { anota "PARADA: no hay ningun flujo que correr"; exit 2; }
for archivo in "$@"; do
  [ -s "$archivo" ] || { anota "PARADA: no existe el flujo $archivo, o esta vacio"; exit 2; }
done
APK=$(ls $APK_GLOB 2>/dev/null | head -1)
[ -n "${APK:-}" ] || { anota "PARADA: no hay APK en $APK_GLOB"; exit 2; }
APK=$(readlink -f "$APK")
BYTES_APK=$(stat -c%s "$APK" 2>/dev/null || echo 0)
[ "$BYTES_APK" -gt 100000 ] || {
  anota "PARADA: el APK esta vacio o a medias: $APK ($BYTES_APK bytes)"; exit 2; }
DATOS=$(version_del_apk "$APK" || true)
PAQUETE_APK=$(paquete_del_apk "$APK" || true)
if [ -z "$PAQUETE_APK" ]; then
  anota "AVISO: no se pudo leer el paquete del APK; se sigue con APP_ID=$APP_ID"
elif [ "$PAQUETE_APK" != "$APP_ID" ]; then
  anota "PARADA: el APK es de '$PAQUETE_APK' y se pidio APP_ID='$APP_ID'"
  exit 2
fi
anota "apk=$APK bytes=$BYTES_APK paquete=${PAQUETE_APK:-?} ${DATOS:-sin badging}"
anota "flujos=$#: $*"

preparar_emulador
export PATH="$PATH:$HOME/.maestro/bin"
maestro --version | tee "$EVIDENCIA/maestro.txt"

adb install -r "$APK" | tee "$EVIDENCIA/instalacion.txt"
adb shell dumpsys package "$APP_ID" | grep -E "versionName|versionCode" | head -3 | tee -a "$EVIDENCIA/sistema.txt"

# La pantalla de arranque se pregunta al telefono, no se escribe a mano: cada
# app la tiene en su paquete, y escribirla mal fue lo que dejo el molde sin
# arrancar la primera vez.
ACTIVIDAD="${ACTIVIDAD:-$(adb shell cmd package resolve-activity --brief "$APP_ID" 2>/dev/null | tail -1 | tr -d '\r')}"
anota "arranque: $ACTIVIDAD"
adb shell am start -n "$ACTIVIDAD" > /dev/null 2>&1 || \
  adb shell monkey -p "$APP_ID" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1 || true
if ! esperar_paquete "$ESPERA_ARRANQUE"; then
  captura "no-arranco"
  anota "RESUMEN flujos=$corridos fallos=$fallos segundos=$(transcurrido)"
  exit 1
fi
esperar_texto "$TEXTO_LISTO" "$ESPERA_ARRANQUE" || captura "no-listo"

# El punto de partida (crear o abrir la boveda de prueba) se corre antes de
# CADA flujo, no solo al principio: asi un flujo no hereda el desastre del
# anterior. Es barato (abrir y entrar) y es lo que hace que una tanda corta
# signifique algo.
# El lanzador del emulador saca "Quickstep isn't responding" y tapa la app.
# Se cierra por teclado (la opcion "Wait" es la segunda): nada de coordenadas.
cerrar_dialogos() {
  local intento
  for intento in 1 2 3; do
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1 || true
    adb shell input keyevent KEYCODE_DPAD_DOWN > /dev/null 2>&1 || true
    adb shell input keyevent KEYCODE_ENTER > /dev/null 2>&1 || true
    sleep 1
  done
}

for archivo in "$@"; do
  correr_flujo "$archivo"
done

anota "RESUMEN flujos=$corridos fallos=$fallos segundos=$(transcurrido)"
[ "$fallos" -eq 0 ]
