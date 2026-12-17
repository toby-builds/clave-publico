# El molde de pruebas del emulador

Uno solo, para todas las apps. Se copia, se cambian cinco valores y ya corre.

## Qué archivos se copian

| Archivo | Qué es |
| --- | --- |
| `ci/molde/molde.sh` | El que hace el trabajo: prepara el emulador, espera a la app, corre los flujos con tope, saca capturas y anota todo. |
| `.github/workflows/molde-pruebas.yml` | El trabajo de GitHub Actions, reutilizable, con el perfil del emulador fijo. |
| `.github/workflows/noche.yml` | La batería completa, de noche. |
| `flujos/*.yaml` | Los flujos de Maestro de cada app. |

## Lo que hay que cambiar en cada app

1. `app_id` — el paquete real (en Clave: `com.cesarronier.clave`).
2. `texto_listo` — un texto que solo aparece cuando la app ya cargó. En Clave es
   "Buscar en todos los elementos". Si la app pide contraseña al arrancar, el
   primer flujo la pone y este texto es el de la pantalla siguiente.
3. `artefacto_apk` — el nombre del artefacto donde el trabajo `apk` deja el APK.
4. `flujos` — la lista corta del día a día (dos o tres, los de lo que cambió) y
   la batería entera para la corrida de noche.
5. `imagen` — `default` salvo que la prueba sea de avisos, que necesita
   `google_apis`.
6. `flujo_base` — el flujo que deja la app lista (crear o abrir la bóveda). En
   Clave es `flujos/00-base.yaml`. Sin esto, una tanda corta de dos flujos
   falla porque no hay bóveda; con esto, no depende de los dieciocho anteriores.

## Las siete reglas, y dónde se cumplen

1. **Espera activa.** `esperar_paquete` y `esperar_texto` consultan el estado de
   verdad (proceso vivo, texto en pantalla) cada segundo, con tope. No hay
   esperas fijas de adorno.
2. **Tope por acción y por flujo.** Cada flujo corre con `timeout $TOPE_FLUJO`
   (300 s por defecto) y la tanda entera tiene `TOPE_TANDA`. Cuando algo se
   pasa, se anota "SE PASO DEL TOPE" y se sigue; nunca se cuelga.
3. **Solo por texto.** `revisar_flujo` mira el YAML antes de correrlo: si toca
   por coordenadas (`point:`) o por porcentaje, no lo corre y lo anota.
4. **Capturas comprobadas.** `captura` usa `adb exec-out screencap`, y verifica
   que el archivo existe y pasa de 1000 bytes; si no, lo anota y sigue.
5. **Emulador con perfil fijo.** Perfil, API e imagen vienen del workflow;
   `preparar_emulador` fija hora y zona automáticas, quita animaciones, da el
   permiso de avisos y cierra los diálogos del sistema que tapan la pantalla.
6. **Dos trabajos.** `apk` compila, verifica y publica; `pruebas` es aparte y,
   si falla, el APK ya está entregado.
7. **Solo lo que cambió.** Por defecto corren dos o tres flujos; la batería
   completa es la corrida de noche.

## Antes de lanzar: las precondiciones

`molde.sh` comprueba en los primeros segundos lo que va a usar, y si falta algo
se para ahí con la ruta resuelta y lo que esperaba, en vez de gastar la tanda
entera para fallar al final:

- cada flujo pedido existe y no está vacío;
- hay un APK, con ruta absoluta, y pasa de 100 KB (si no, está a medias);
- el paquete del APK, leído del propio APK con `aapt2 dump packagename`, es el
  mismo que el `app_id` que se pidió. Si no coincide, para y dice los dos.
- el `versionCode` y el `versionName` se anotan leídos del APK, no escritos a
  mano en el guion. La versión que cuenta es la que el teléfono dice tener
  instalada, y esa se anota después de instalar.

## Cómo leer el resultado

Todo queda en la carpeta `evidencia/`, que se sube como artefacto:

- `corridas.txt` — una línea por flujo: OK, FALLO, SE PASÓ DEL TOPE, con sus
  segundos. Al final, el resumen `flujos=N fallos=N segundos=N`.
- `maestro-<flujo>.txt` — la salida de Maestro de ese flujo.
- `logcat-<flujo>.txt` — el registro del teléfono durante ese flujo.
- `ventana-<flujo>.xml` — la pantalla en XML al terminar ese flujo. Cuando un
  flujo falla, aquí se ve qué había y con qué texto exacto, sin volver a lanzar
  la tanda para adivinarlo.
- `<flujo>.png` — la captura de ese flujo, ya comprobada.
