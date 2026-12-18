# Pendiente: reproducir el duplicado de UUID en el emulador

Estado al cerrar la noche del 17 al 18 de diciembre de 2026.

## Lo que ya esta hecho y entregado

- 0.5.73 (fusion): APK entregado. Toby la probo: la sincronizacion funciona, pero
  le salio el aviso de "modificada fuera de la aplicacion".
- 0.5.74 (fusion segura): solo guarda si la fusion salio bien y recarga desde el
  archivo si falla. Compilada, no entregada (la sustituyo la 0.5.75).
- 0.5.75 (arreglo automatico de UUID repetidos): APK entregado. **Sin verificar en
  el emulador**: no se consiguio que la app abriera una boveda con el duplicado.
- 0.5.76 (respaldo encendido, aviso unico y linea de estado): APK entregado y
  probado en el emulador. La captura muestra el aviso de una sola vez con
  "Apagar" y "Entendido", y la linea de estado con el caso "todavia no hay copia".
  El caso "todo bien, sin linea" no se puede probar sin un servidor de respaldo.

Ramas: `fusion-0.5.74` (codigo), `apk` (ultimo APK sin firmar), `apk-0.5.73`,
`apk-0.5.75`, `capturas`, `capturas-uuid`.

## El problema que queda

Hay que reproducir en el emulador una boveda con dos entradas que comparten
identificador, y ver si la 0.5.75 la abre sola.

## Lo que se probo y por que no valio

1. Primera vuelta: se metio en el emulador la boveda de prueba hecha fuera
   (`prueba-uuid-duplicado.kdbx`, contrasena 0000). La app contesto "Contrasena
   incorrecta". El archivo esta bien (abre con pykeepass), pero **la app no abre
   una boveda hecha por fuera**. Prueba invalida.
2. Segunda vuelta: el flujo que crea la boveda se atasco en "Repite la
   contrasena" detras de un dialogo del lanzador. Arreglado usando `00-base.yaml`.
3. Tercera vuelta: la boveda se creo con la app y el duplicado se metio con
   pykeepass sobre ese mismo archivo (comprobado: 9 entradas, dos "Facebook" con
   el mismo UUID). La app volvio a decir "Contrasena incorrecta": **no acepta un
   archivo reescrito por pykeepass**, aunque la contrasena sea la misma.

## Por donde seguir manana

1. Sacar del emulador la boveda tal como la escribe la app (copia limpia, sin
   tocarla) y comparar su cabecera con la que escribe pykeepass: version KDBX,
   cifrado, compresion y parametros del KDF (Argon2). La diferencia esta ahi.
2. Reescribir el archivo conservando exactamente esos valores, y comprobar que la
   app lo abre antes de meter el duplicado.
3. Camino alternativo, sin tocar archivos: la sospecha de la papelera se puede
   probar con la propia app. Crear dos entradas iguales ("Recordatorio", mismo
   usuario), mandar el sobrante a la Papelera desde Duplicados, sacar la boveda y
   contar: si aparecen dos entradas con el mismo UUID, el fallo esta en
   `Database.recycle`, que quita la entrada del grupo solo si `entry.parent` no
   es nulo y la cuelga del grupo nuevo antes de apuntarla en el indice. Los
   flujos ya estan escritos: `flujos/papelera-duplicado.yaml` y
   `ci/informe-uuid.py`.
4. Arreglo de fondo, cuando toque: buscar el grupo de origen en el arbol de
   verdad en vez de fiarse de `entry.parent`, y en `addEntryTo` apuntar en el
   indice antes de colgar, o deshacer lo colgado si el indice falla.

## Como se corre

- Workflow `pruebas-uuid.yml` (rama `fusion-0.5.74`), con `ci/uuid-duplicado.sh`.
- El APK viejo se saca de la rama `apk-0.5.73` y el nuevo de `apk-0.5.75`.
- Los dos se firman en el runner con una llave de prueba de usar y tirar, para
  poder instalar uno encima del otro sin borrar los datos.
- Las capturas y los informes quedan en la rama `capturas-uuid`.
