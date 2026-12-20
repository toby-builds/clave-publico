#!/bin/bash
# Deja el emulador listo para probar el autorrelleno de Clave en un navegador.
#
# Hace tres cosas y anota lo que encuentra:
#   1. Pone a Clave como servicio de autorrelleno del sistema.
#   2. Comprueba que haya un navegador que abra enlaces; si no hay, baja uno
#      pequeno de F-Droid (no se usa nada de Toby).
#   3. Anota que hay en el telefono, para que el registro diga con que se probo.
#
# No publica nada y no toca la app oficial: el paquete de prueba es otro.
set -uo pipefail

APP_ID="${APP_ID:-com.cesarronier.clave.prueba}"
EVIDENCIA="${EVIDENCIA:-evidencia}"
SERVICIO="$APP_ID/com.kunzisoft.keepass.credentialprovider.autofill.KeeAutofillService"
mkdir -p "$EVIDENCIA"

anota() { echo "$*" | tee -a "$EVIDENCIA/autorrelleno.txt"; }

adb wait-for-device

# 1. Clave como servicio de autorrelleno.
adb shell settings put secure autofill_service "$SERVICIO" > /dev/null 2>&1
anota "servicio de autorrelleno: $(adb shell settings get secure autofill_service | tr -d '\r')"

# 2. Navegador.
anota "paquetes de navegador en la imagen:"
adb shell pm list packages 2>/dev/null | grep -iE 'chrome|browser|webview|fennec|firefox' | tee -a "$EVIDENCIA/autorrelleno.txt" || true

SALIDA=$(adb shell am start -a android.intent.action.VIEW -d "https://example.com" 2>&1)
if echo "$SALIDA" | grep -qi 'Error'; then
  anota "no hay navegador en la imagen ($SALIDA); se baja uno pequeno"
  CODIGO=$(curl -s https://f-droid.org/api/v1/packages/com.stoutner.privacybrowser.standard | sed -n 's/.*"suggestedVersionCode":\([0-9]*\).*/\1/p')
  if [ -z "${CODIGO:-}" ]; then
    anota "PARADA: F-Droid no dio la version del navegador"
    exit 2
  fi
  URL="https://f-droid.org/repo/com.stoutner.privacybrowser.standard_${CODIGO}.apk"
  anota "bajando $URL"
  curl -sL -o /tmp/navegador.apk "$URL" || { anota "PARADA: no se pudo bajar el navegador"; exit 2; }
  anota "navegador: $(stat -c%s /tmp/navegador.apk) bytes"
  adb install -r /tmp/navegador.apk 2>&1 | tee -a "$EVIDENCIA/autorrelleno.txt"
else
  anota "la imagen ya abre enlaces: $SALIDA"
fi
adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true

anota "listo"
