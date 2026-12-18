# Plano de Proton Pass, medido en su codigo

Todo lo de aqui sale del codigo publicado de Proton Pass para Android
(`protonpass/android-pass`, licencia GPLv3) y de su biblioteca de tema
(`me.proton.core:presentation-compose` 36.8.0, que es de donde salen los
tamanos de letra). Nada esta sacado de mirar una captura: la captura solo
sirve despues, para comprobar que quedo igual.

## Colores (PassPalette.kt y PassColors.kt)

| Uso en Proton | Token | Claro | Oscuro |
|---|---|---|---|
| fondo de pantalla | backgroundNorm | `#FFFFFF` | `#191927` |
| fondo debil / hojas | backgroundWeak | `#FFFFFF` | `#1F1F31` |
| fondo medio | backgroundMedium | `#EDEDED` | `#302D45` |
| caja de buscar | searchBarBackground | `#F6F5F8` | `#0E0E0E` |
| barra de abajo | bottomBarBackground | `#FFFFFF` | `#13131D` |
| texto normal | textNorm | `#333333` | `#D1D1D4` |
| texto suave | textWeak | `#666666` | `#8C8C93` |
| texto de ayuda | textHint | `#ADADAD` | `#50505B` |
| borde de campo | inputBorderNorm | `#EBEBEB` | `#343441` |
| accion (morado) | interactionNormMajor2 | `#6243E6` | `#9292F9` |
| accion secundaria | interactionNormMajor1 | `#A792FF` | `#7777F8` |
| peligro | signalDanger | `#CC2D4F` | `#F08FA4` |
| exito | signalSuccess | `#007B58` | `#4AB89A` |
| aviso | signalWarning | `#E65200` | `#FFB84D` |
| informacion | signalInfo | `#00AFE6` | `#4AC0FF` |
| velo de fondo | backdrop | `#52000000` | `#52000000` |

## Letra (Typography.kt de presentation-compose 36.8.0)

La app **no lleva ninguna tipografia propia**: en el APK publicado no hay ni un
`.ttf` ni un `.otf`, y el codigo usa `FontFamily.Default`. O sea: la letra es la
del sistema, lo que cambia son los tamanos, pesos y espaciados.

| Estilo | Tamano | Peso | Interletra | Alto de linea | Se usa en |
|---|---|---|---|---|---|
| hero | 28 sp | 700 | 0.45 sp | 34 sp | titulos grandes |
| headline | 20 sp | 700 | 0.01 em | 24 sp | titulo de la barra de arriba |
| subheadline | 20 sp | 400 | 0.01 em | 24 sp | |
| body1 (default) | 16 sp | 400 / 500 / 700 | 0.03 em | 24 sp | titulo de fila, caja de buscar, accion |
| body2 (defaultSmall) | 14 sp | 400 / 500 | 0.02 em | 20 sp | subtitulo de fila |
| caption | 12 sp | 400 / 500 | 0.03 em | 16 sp | etiquetas de seccion |
| overline | 10 sp | 400 / 500 | 0.03 em | 16 sp | |

## Espacios (PassDimens.kt)

Escala: 4, 8, 12, 16, 24, 32, 64 dp.

## Barra de arriba de la lista (CollapsibleSearchTopBar.kt)

- 16 dp arriba, 16 dp a la izquierda, 4 dp a la derecha (cuando hay accion).
- Fila de 40 dp: icono de la boveda (40 dp) a la izquierda, **titulo centrado**
  en `headline`, accion a la derecha.
- Caja de buscar debajo, separada 8 dp: 48 dp de alto, esquinas de 16 dp,
  16 dp de relleno a los lados, 8 dp entre el icono y el texto, texto en
  `default` (16 sp).
- Al bajar la lista, la caja de buscar se encoge y sube a la fila del titulo.

## Fila de la lista (ItemRow.kt, LoginRow.kt, LoginIcon.kt)

- Icono de 40 dp (el logo del sitio, o la inicial).
- Texto a 14 dp del icono, 20 dp de margen derecho.
- Titulo en `default` (16 sp, peso 400) y debajo los subtitulos en
  `defaultSmallWeak` (14 sp, peso 400, color texto suave), una linea cada uno.

## Barra de abajo (PassHomeBottomBar.kt)

- 56 dp de alto, 5 puestos: lista, escudo, mas, rejilla, perfil.
- Iconos de 24 dp. El puesto elegido va en `interactionNormMajor2` (morado);
  los demas en `textNorm`.

## Nota de licencia

Proton Pass es GPLv3. Clave es un fork de KeePassDX (GPLv3) y copia medidas y
colores de Proton Pass, asi que la atribucion y la licencia se mantienen como
estan en el repositorio.
