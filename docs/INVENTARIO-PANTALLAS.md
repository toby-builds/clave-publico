# Inventario de pantallas de Clave y estado del lavado de cara

Estados:
- **IGUAL**: medidas sacadas del codigo de Proton Pass y aplicadas, y comprobado en el emulador.
- **A MEDIAS**: ya usa los colores y el tema de Clave (morado, superficies, letra), pero sus
  tamanos, espacios y reparto no estan medidos contra Proton todavia.
- **VIEJA**: sigue siendo la pantalla original de KeePassDX, con su tema y sus colores.

## Las que se usan a diario

| # | Pantalla | Como se llega | Estado | Que le falta |
|---|---|---|---|---|
| 1 | Abrir la boveda | al abrir la app | IGUAL | nada (titulo 28 sp hero, textos 16 sp) |
| 2 | Crear la boveda | primera vez | IGUAL | nada |
| 3 | Lista de elementos | al entrar | IGUAL | nada (barra, buscador, filas, barra de abajo) |
| 4 | Buscar | tocar el buscador | IGUAL | nada |
| 5 | Cajon de bovedas | boton de arriba a la izquierda | IGUAL | nada (iconos 48 dp, titulo 16, subtitulo 14) |
| 6 | Ficha de la entrada | tocar una entrada | A MEDIAS | reparto de los campos, botones de copiar, fila de codigo 2FA |
| 7 | Crear / editar entrada | boton + o "Editar" | A MEDIAS | tipografia y espacios de cada campo, botones |
| 8 | Hoja de "crear" | boton + | IGUAL | nada (esquinas 8 dp, filas de 40/16/14) |
| 9 | Seguridad | escudo de la barra de abajo | A MEDIAS | reparto de las filas y las tarjetas |
| 10 | Importar | Seguridad > Importar | A MEDIAS | el aviso y el resumen de importacion |
| 11 | Ajustes | perfil de la barra de abajo | A MEDIAS | filas, interruptores y tarjetas |
| 12 | Categorias | rejilla de la barra de abajo | A MEDIAS | tarjetas y contadores |
| 13 | Codigos 2FA | cajon > Codigos | A MEDIAS | tarjetas, contador y boton de copiar |
| 14 | Duplicados | cajon > Herramientas > Duplicados | A MEDIAS | lista y aviso |
| 15 | Estadisticas | cajon > Ajustes | A MEDIAS | numeros y tarjetas |
| 16 | Cambiar contrasena maestra | cajon > Ajustes | A MEDIAS | campos y botones |
| 17 | Recortar el icono | al elegir una imagen | A MEDIAS | marco y botones |
| 18 | Papelera | cajon > Papelera | A MEDIAS | usa las filas nuevas, falta el aviso de vaciar |
| 19 | Generar contrasena | cajon > Crear > Generar | VIEJA | toda (es la pantalla de KeePassDX) |
| 20 | Escanear QR | cajon > Herramientas | VIEJA | toda |

## Las que casi no se ven pero existen

| # | Pantalla | Como se llega | Estado | Que le falta |
|---|---|---|---|---|
| 21 | Historial de la entrada | ficha > historial | VIEJA | toda (fragmento de KeePassDX) |
| 22 | Adjuntos de la entrada | ficha > adjuntos | VIEJA | toda |
| 23 | Elegir icono | editar boveda > icono | VIEJA | toda |
| 24 | Ajustes de KeePassDX | Ajustes > avanzado | VIEJA | toda (y sus 5 pantallas: apariencia, desbloqueo, teclado, autollenado, passkeys) |
| 25 | Ajustes de passkeys | Ajustes > passkeys | VIEJA | toda |
| 26 | Acerca de | Ajustes > acerca de | VIEJA | toda |
| 27 | Elegir archivo / boveda | al abrir otra boveda | VIEJA | toda |
| 28 | Ver una imagen adjunta | tocar un adjunto | VIEJA | toda |
| 29 | Pantallas del autollenado | al rellenar en otra app | VIEJA | toda |
| 30 | Avisos del sistema (notificaciones) | al copiar, al importar | VIEJA | toda |

## Dialogos y menus sueltos

| # | Dialogo | Estado |
|---|---|---|
| 31 | Menu de tres puntos de una fila | A MEDIAS |
| 32 | Confirmar borrado / mover a papelera | A MEDIAS |
| 33 | Elegir boveda al crear | A MEDIAS |
| 34 | Respaldo automatico (detalles) | A MEDIAS |
| 35 | Aviso de importacion | A MEDIAS |

## Lo que no tiene comparable en Proton Pass

- Papelera como pantalla aparte: en Proton es un filtro del cajon; aqui es lo mismo, pero
  conviene confirmarlo con el.
- Ajustes de KeePassDX (apariencia, teclado, autollenado): Proton no los tiene porque no es
  un lector de KeePass. Se pueden vestir con el mismo tema sin copiar nada.
- Historial y adjuntos existen en Proton, pero su pantalla es distinta; hay que decidir si se
  copia o se deja el comportamiento de KeePass con la cara nueva.

## Orden propuesto para terminar

1. Ficha de la entrada (6) y editor (7): es donde se pasa el tiempo.
2. Seguridad (9), Importar (10), Ajustes (11).
3. Categorias (12), Codigos (13), Duplicados (14), Estadisticas (15), Cambiar contrasena (16).
4. Generar contrasena (19) y Escanear QR (20): pantallas de KeePassDX que hay que vestir enteras.
5. Historial (21), Adjuntos (22), Elegir icono (23), Ver imagen (28).
6. Ajustes de KeePassDX y passkeys (24, 25), Acerca de (26), Elegir archivo (27).
7. Dialogos y avisos (31-35).
