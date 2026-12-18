#!/bin/bash
# Diagnostico del formato de la boveda: por que la app no abre un archivo que
# escribe otra herramienta.
#
#   1. Instala la app y crea la boveda con la propia app (A).
#   2. Saca A del telefono tal cual.
#   3. Hace con pykeepass una copia reescrita sin cambiar nada (B).
#   4. Compara las cabeceras de A y B: version, cifrado, compresion y KDF.
#   5. Mete A otra vez y comprueba que la app la abre (control).
#   6. Mete B y mira si la app la abre. Si no, la diferencia esta en el paso 4.
#
# Deja los dos archivos en la rama de capturas para poder mirarlos despues.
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
  adb logcat -c 2>/dev/null || true
  timeout 400 maestro test "$archivo" > "$EVIDENCIA/maestro-$nombre.txt" 2>&1
  local codigo=$?
  if [ "$codigo" = "0" ]; then anota "OK $nombre"; else anota "FALLO $nombre (codigo $codigo)"; fi
  adb logcat -d -v brief > "$EVIDENCIA/logcat-$nombre.txt" 2>/dev/null || true
  grep -i -E 'ClaveGuardado|KDBX|Exception|keepass|Database' "$EVIDENCIA/logcat-$nombre.txt" 2>/dev/null | tail -25 > "$EVIDENCIA/traza-$nombre.txt" || true
  return $codigo
}

adb wait-for-device
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true
adb shell input keyevent KEYCODE_BACK || true
export PATH="$PATH:$HOME/.maestro/bin"
adb install -r "$APK" | tee "$EVIDENCIA/instalacion.txt"

# 1. La boveda, creada por la app.
flujo flujos/00-base.yaml || { anota "PARADA: no se pudo crear la boveda"; exit 1; }

# 2. Sacarla tal cual.
adb root > /dev/null 2>&1 || true
sleep 3
adb wait-for-device
if ! adb shell id 2>/dev/null | grep -q 'uid=0'; then
  anota "AVISO: sin root al primer intento; se reintenta"
  adb root > /dev/null 2>&1 || true
  sleep 5
  adb wait-for-device
fi
anota "usuario en el telefono: $(adb shell id 2>/dev/null | head -1)"
adb shell am force-stop "$APP_ID"
sleep 1
ARCHIVO=$(adb shell "find /data/data/$APP_ID -name '*.kdbx' 2>/dev/null | head -1" | tr -d '\r')
anota "boveda: ${ARCHIVO:-NO ENCONTRADA}"
[ -n "${ARCHIVO:-}" ] || { anota "PARADA: sin archivo de boveda"; adb shell "ls -l /data/data/$APP_ID/files/ 2>&1" | tee -a "$EVIDENCIA/corridas.txt"; exit 1; }
adb shell "cat '$ARCHIVO'" > "$EVIDENCIA/A-la-de-la-app.kdbx"

# 3. Reescrita sin cambiar nada.
python3 - "$EVIDENCIA/A-la-de-la-app.kdbx" "$EVIDENCIA/B-reescrita.kdbx" "$CONTRASENA" <<'PY' 2>&1 | tee "$EVIDENCIA/reescritura.txt"
import sys
from pykeepass import PyKeePass
origen, destino, contrasena = sys.argv[1], sys.argv[2], sys.argv[3]
kp = PyKeePass(origen, password=contrasena)
print("REESCRITURA entradas=%d" % len(kp.entries))
kp.save(destino)
print("REESCRITURA guardada en %s" % destino)
PY

# 4. Cabeceras, una al lado de la otra.
python3 - "$EVIDENCIA/A-la-de-la-app.kdbx" "$EVIDENCIA/B-reescrita.kdbx" <<'PY' 2>&1 | tee "$EVIDENCIA/cabeceras.txt"
import struct, sys

NOMBRES = {2: "CipherID", 3: "Compresion", 4: "MasterSeed", 5: "TransformSeed",
           6: "TransformRounds", 7: "EncryptionIV", 8: "ProtectedStreamKey",
           9: "StreamStartBytes", 10: "InnerRandomStreamID", 11: "KdfParams",
           0: "FinCabecera", 1: "Comentario"}

def leer(ruta):
    d = open(ruta, "rb").read()
    sig1, sig2, ver = struct.unpack("<III", d[:12])
    print("%s: firma=%08x%08x version=%08x bytes=%d" % (ruta, sig1, sig2, ver, len(d)))
    i = 12
    while i < len(d) - 3:
        cid, size = struct.unpack("<BH", d[i:i + 3])
        val = d[i + 3:i + 3 + size]
        nombre = NOMBRES.get(cid, "campo%d" % cid)
        if cid in (2, 3, 10):
            print("   %-20s %s" % (nombre, struct.unpack("<I", val)[0] if len(val) == 4 else val.hex()))
        elif cid == 11:
            kdf = struct.unpack("<I", val[:4])[0] if len(val) >= 4 else 0
            print("   %-20s kdf=%08x (%d bytes)" % (nombre, kdf, size))
            # parametros del KDF: pares (tipo, longitud, valor)
            j = 4
            while j + 4 <= len(val):
                tipo, largo = struct.unpack("<HH", val[j:j + 4])
                j += 4
                dato = val[j:j + largo]
                j += largo
                if tipo == 2:      # S (sal)
                    print("      sal %d bytes" % largo)
                elif tipo == 3:    # P (paralelismo / rondas)
                    print("      paralelismo=%d" % struct.unpack("<I", dato)[0])
                elif tipo == 4:    # M (memoria)
                    print("      memoria=%d bytes" % struct.unpack("<Q", dato)[0])
                elif tipo == 5:    # I (iteraciones)
                    print("      iteraciones=%d" % struct.unpack("<Q", dato)[0])
                elif tipo == 6:    # V (version argon2)
                    print("      argon2_version=%s" % dato.hex())
        elif cid == 0:
            print("   %-20s (en el byte %d)" % (nombre, i))
            break
        else:
            print("   %-20s %d bytes" % (nombre, size))
        i += 3 + size

for ruta in sys.argv[1:]:
    leer(ruta)
PY

# 5. Control: la de la app otra vez.
adb shell am force-stop "$APP_ID"
adb shell am start -n "$(adb shell cmd package resolve-activity --brief "$APP_ID" | tail -1 | tr -d '\r')" > /dev/null 2>&1 || true
flujo flujos/abre-boveda.yaml && anota "A (la de la app) abre: SI" || anota "A (la de la app) abre: NO"

# 6. La reescrita.
adb push "$EVIDENCIA/B-reescrita.kdbx" /data/local/tmp/b.kdbx > /dev/null 2>&1
adb shell "cat /data/local/tmp/b.kdbx > '$ARCHIVO'"
adb shell am force-stop "$APP_ID"
adb shell am start -n "$(adb shell cmd package resolve-activity --brief "$APP_ID" | tail -1 | tr -d '\r')" > /dev/null 2>&1 || true
flujo flujos/abre-boveda.yaml && anota "B (reescrita) abre: SI" || anota "B (reescrita) abre: NO"

adb shell "cat '$ARCHIVO'" > "$EVIDENCIA/tras-la-prueba.kdbx" 2>/dev/null || true
anota "RESUMEN fin del diagnostico"
