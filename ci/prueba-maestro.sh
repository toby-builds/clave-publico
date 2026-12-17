set -uo pipefail
mkdir -p evidencia
adb wait-for-device
echo "android=$(adb shell getprop ro.build.version.release) sdk=$(adb shell getprop ro.build.version.sdk)" | tee evidencia/sistema.txt
echo "kvm=$(test -c /dev/kvm && echo si || echo no)" | tee -a evidencia/sistema.txt
adb install -r apk/*.apk | tee evidencia/instalacion.txt
adb shell dumpsys package com.cesarronier.clave | grep -E "versionName|versionCode" | head -3 | tee -a evidencia/sistema.txt

# Imagen de prueba para el recorte circular del icono (la usa el ultimo flujo).
adb push ci/prueba-recorte.png /sdcard/Pictures/prueba-recorte.png > /dev/null 2>&1 || true
# Tambien en Descargas: es la carpeta que el selector del sistema muestra primero.
adb push ci/prueba-recorte.png /sdcard/Download/prueba-recorte.png > /dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Pictures/prueba-recorte.png > /dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Download/prueba-recorte.png > /dev/null 2>&1 || true

# Los archivos de prueba de los importadores (Ente Auth y Proton Pass).
adb push ci/ente-codigos.txt /sdcard/Download/ente-codigos.txt > /dev/null 2>&1 || true
adb push ci/ente-cifrado.json /sdcard/Download/ente-cifrado.json > /dev/null 2>&1 || true
adb push ci/proton-export-prueba.zip /sdcard/Download/proton-export-prueba.zip > /dev/null 2>&1 || true
# Los importadores nuevos (Enpass y KeePass) y la imagen del codigo QR.
adb push ci/enpass-prueba.csv /sdcard/Download/enpass-prueba.csv > /dev/null 2>&1 || true
adb push ci/keepass-prueba.csv /sdcard/Download/keepass-prueba.csv > /dev/null 2>&1 || true
adb push ci/keepass-prueba.xml /sdcard/Download/keepass-prueba.xml > /dev/null 2>&1 || true
adb push ci/prueba-qr.png /sdcard/Download/prueba-qr.png > /dev/null 2>&1 || true
# Tambien en Imagenes: el flujo del icono que cambia necesita dos fotos distintas.
adb push ci/prueba-qr.png /sdcard/Pictures/prueba-qr.png > /dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Pictures/prueba-qr.png > /dev/null 2>&1 || true
for archivo in enpass-prueba.csv keepass-prueba.csv keepass-prueba.xml prueba-qr.png; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d "file:///sdcard/Download/$archivo" > /dev/null 2>&1 || true
done
export PATH="$PATH:$HOME/.maestro/bin"
maestro --version | tee evidencia/maestro.txt

# Maestro deja los PNG en su carpeta de pruebas, no en evidencia/ de la raiz.
recoger() {
  find "$HOME/.maestro/tests" -name '*.png' -exec cp -f {} evidencia/ \; 2>/dev/null || true
  if [ -d .maestro/evidencia ]; then cp -f .maestro/evidencia/*.png evidencia/ 2>/dev/null || true; fi
}

fallos=0
# Tope por flujo: si uno se cuelga esperando algo que no llega, no se lleva la
# tanda entera por delante. Cinco minutos es de sobra para cualquiera de ellos;
# la tanda completa rara vez pasa de 25.
TOPE_FLUJO="${TOPE_FLUJO:-300}"
empezado=$(date +%s)
correr() {
  echo "== $1" | tee -a evidencia/corridas.txt
  adb logcat -c 2>/dev/null || true
  if ! timeout "$TOPE_FLUJO" maestro test "$2" 2>&1 | tee -a "evidencia/maestro-$1.txt"; then
    codigo=${PIPESTATUS[0]}
    if [ "$codigo" = "124" ]; then
      echo "FALLO en $1: se paso del tope de ${TOPE_FLUJO}s" | tee -a evidencia/corridas.txt
    else
      echo "FALLO en $1" | tee -a evidencia/corridas.txt
    fi
    fallos=$((fallos+1))
  fi
  echo "   $1 tardo $(( $(date +%s) - empezado ))s desde el principio" | tee -a evidencia/corridas.txt
  # El recorte con tail se comia las trazas del guardado: pasan a mitad del flujo y
  # el resto del registro las empuja fuera de las ultimas 300 lineas. Lo que hable
  # de ClaveGuardado o de kdbx se guarda siempre, ademas del recorte, y el registro
  # completo queda aparte para no perder nada.
  adb logcat -d -v threadtime 2>/dev/null > "evidencia/logcat-completo-$1.txt" || true
  { grep -iE 'ClaveGuardado|kdbx' "evidencia/logcat-completo-$1.txt" || true
    grep -iE "clave|kunzisoft|AndroidRuntime|FATAL|Exception|kdbx" "evidencia/logcat-completo-$1.txt" | tail -300 || true
  } | awk '!visto[$0]++' > "evidencia/logcat-$1.txt" || true
  adb shell ps -A 2>/dev/null | grep cesarronier > "evidencia/proceso-$1.txt" || echo "proceso no encontrado" > "evidencia/proceso-$1.txt"
  recoger
}

adb shell cmd uimode night no || true
sleep 2

# Si se pasan flujos como argumentos, se corren solo esos. Sirve para repetir
# unicamente lo que fallo, en vez de esperar la tanda entera cada vez.
if [ "$#" -gt 0 ]; then
  echo "== solo estos flujos: $*" | tee -a evidencia/corridas.txt
  for f in "$@"; do
    correr "$(basename "$f" .yaml)" "$f"
  done
  exit "$fallos"
fi

correr persistente flujos/guardado-persistente.yaml
correr propio .maestro/persistente-propio.yaml
correr claro .maestro/arranque-claro.yaml
adb shell cmd uimode night yes || true
sleep 3
correr oscuro .maestro/arranque-oscuro.yaml
# El flujo de los iconos arranca con clearState: va al final para no borrarle
# la boveda a los flujos que cuentan con lo que dejo el anterior.
correr iconos flujos/iconos-y-editar.yaml
# El icono propio se cambia de verdad: A, despues B, y en la lista se ve B.
correr icono-cambia flujos/icono-cambia.yaml
# El recorte del icono y las bovedas van al final: usan la boveda y las entradas
# que dejo el flujo de los iconos.
correr recorte-y-bovedas flujos/recorte-y-bovedas.yaml
# Los importadores nuevos van antes que Ente: asi el codigo de Stripe tiene una
# entrada del mismo sitio (Pagos online) en la que caer por dominio.
correr importar-enpass-keepass flujos/importar-enpass-keepass.yaml
# El importador de Ente Auth va despues: usa la boveda que ya tiene entradas.
correr importar-ente flujos/importar-ente.yaml
# Los duplicados, el codigo QR y los adjuntos, al final: usan la boveda llena.
correr notas flujos/notas.yaml
correr duplicados flujos/duplicados.yaml
correr atras flujos/atras.yaml
correr dos-pasos flujos/dos-pasos.yaml
correr qr flujos/qr.yaml
correr adjuntos flujos/adjuntos.yaml
# La ultima: renombra "Personal" y borra lo que otras pruebas dejan.
correr bovedas flujos/bovedas.yaml
correr papelera flujos/papelera.yaml
correr mas-en-boveda flujos/mas-en-boveda.yaml
# El respaldo cifrado, con la boveda ya llena: sube la copia del dia y la baja.
correr respaldo flujos/respaldo.yaml

# Lo que el flujo no puede ver en pantalla se comprueba en el registro: el
# codigo de Stripe tiene que haber caido en la entrada del mismo sitio (por
# dominio, no por titulo) y el adjunto tiene que haberse guardado.
comprobar() {
  if grep -q "$2" "evidencia/logcat-completo-$1.txt"; then
    echo "OK $1: $3" | tee -a evidencia/corridas.txt
  else
    echo "FALLO $1: $3" | tee -a evidencia/corridas.txt
    fallos=$((fallos+1))
  fi
}
comprobar importar-ente "codigo puesto en la entrada del sitio" \
  "el codigo de Stripe cae en la entrada de dashboard.stripe.com"
comprobar importar-enpass-keepass "formato=CSV de Enpass" "se leyo el CSV de Enpass"
comprobar importar-enpass-keepass "formato=CSV de KeePass" "se leyo el CSV de KeePass"
comprobar importar-enpass-keepass "formato=XML de KeePass" "se leyo el XML de KeePass"
comprobar duplicados "ClaveDuplicados *: resumen" "los sobrantes se fueron a la papelera"
comprobar notas "ClaveGuardado *: Boveda escrita" "la nota se escribio en el archivo"
comprobar qr "ClaveQr *: entrada creada" "el QR creo la entrada"
comprobar dos-pasos "ClaveAnillo *: restantes=[1-5] " "el anillo llego a los ultimos segundos"
comprobar bovedas "ClaveBoveda *: renombrada" "la boveda se renombro"
# Dos hashes distintos: el icono propio se reemplazo de verdad, no se quedo el viejo.
if [ "$(grep -o "ClaveIcono *: icono propio hash=[0-9-]*" "evidencia/logcat-completo-icono-cambia.txt" | sort -u | wc -l)" -ge 2 ]; then
  echo "OK icono-cambia: el icono propio cambio (dos hashes distintos)" | tee -a evidencia/corridas.txt
else
  echo "FALLO icono-cambia: el icono propio no cambio" | tee -a evidencia/corridas.txt
  fallos=$((fallos+1))
fi
comprobar bovedas "ClaveBoveda *: icono puesto" "la boveda quedo con su icono"
comprobar bovedas "ClaveBoveda *: boveda eliminada" "la boveda se elimino"
comprobar papelera "ClavePapelera *: fila en el cajon" "la papelera aparecio en el cajon con lo suyo"
comprobar papelera "ClavePapelera *: borrada para siempre" "la papelera borro para siempre"
comprobar adjuntos "ClaveAdjuntos *: adjunto nombre=" "el adjunto se guardo en la entrada"
adb shell cmd uimode night no || true

adb shell dumpsys window | grep -E "mStatusBarColor|mNavigationBarColor" | head -6 | tee evidencia/barras.txt || true
cp -r "$HOME/.maestro/tests" evidencia/maestro-tests 2>/dev/null || true
recoger
ls -l evidencia | tee evidencia/capturas.txt
exit $fallos
