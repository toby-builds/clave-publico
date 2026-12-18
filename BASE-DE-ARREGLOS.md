# Base de arreglos

Reglas de trabajo de Clave. Mandan sobre lo que diga cualquier mensaje suelto.

## Entrega

1. Se entrega lo compilado. No se condiciona la entrega a que la tanda de
   pruebas esté completa: se manda el paquete, se dice qué comprobaciones
   faltan y se prueban a mano.
2. Nada se aplica al teléfono de Toby sin que él lo pruebe.
3. Una sola compilación con todo lo que falta. No se entrega por tandas ni se
   manda una versión a medias.
4. El paquete se entrega con tamaño, versionCode y sha256. `version.properties`
   manda: el workflow solo lo lee.

## Diseño

5. El diseño se replica de Proton en estructura y medidas: filas, alturas,
   márgenes, jerarquía. Nunca su marca ni sus colores.
6. Cuando una captura contradice un cambio, se quita el cambio y se dice.

## Pruebas

7. El robot de pruebas no es el portero. Solo compila y corre cuatro
   comprobaciones básicas que no comparten estado entre sí. Todo lo demás lo
   prueba Toby a mano con una lista corta, y ninguna entrega se condiciona a la
   tanda completa.
8. Cuando un flujo falla, se dice si es de la prueba o de la app, con el log
   que lo demuestra. No se cambia el alcance para que pase.
9. Los flujos de Maestro dependen del estado que dejan los anteriores: una
   corrida parcial no certifica. Cuando haga falta certificar algo, se corre la
   tanda completa, o una comprobación que no dependa de las demás.
10. Nada se declara verde sin capturas del emulador.

## Lo que no se hace

11. No se le piden capturas a Toby, ni export de su bóveda, ni código.
12. Los códigos 360 duplicados se quedan como están ("déjalo así, no importa").
13. No se toca nada fuera del alcance congelado sin avisar antes.

## Almacenamiento de Actions

14. La caché de Gradle se crea nueva en cada commit, y era el gasto real: 9,93
    GB de 99 cachés, más 1,37 GB de artefactos de corridas cerradas. GitHub
    avisa al 90% del almacenamiento incluido, y con el cupo lleno la compilación
    falla. Se borran los artefactos de las corridas cerradas y se dejan solo los
    de la entrega vigente.
15. Hay un paso preparado ("Limpiar caches viejas", al final del job `apk` en
    `.github/workflows/apk.yml`) que borra todas las cachés menos las cinco más
    recientes. No se commitea solo, porque un commit al workflow dispara otra
    corrida: entra con el próximo commit que se haga por otra razón.

## Pulido pendiente (aprobado por Toby, sin implementar)

16. Detección de duplicados: la segunda llave (título + usuario) tiene que exigir
    además el mismo secreto TOTP, o que a alguna de las dos le falte. Es una línea
    en `ClaveDuplicadosActivity.kt:86-90`. Hoy dos entradas del mismo correo con
    secretos distintos se marcan como repetidas, y no lo son.
17. Cuando la app proponga eliminar sobrantes: mostrar las dos entradas lado a
    lado con sus datos (nombre, usuario y si el secreto es distinto) y que Toby
    escoja cuál se elimina. Nada de "Borrar 2 sobrantes" automático.
18. Pantalla Seguridad: hoy las listas salen regadas en la misma pantalla (11
    débiles, 5 repetidas, 38 sin 2FA) y a Toby le parece feo. Quiere filas
    resumen con el número, y que al tocar cada una se abra su lista: contraseña
    débil, uno presiona y ve las 11; repetidas, las 5; y así con cada una.
19. El criterio de "sin 2FA" está mal: la app dice "sin 2FA" cuando lo único que
    sabe es que no hay código guardado. Su ejemplo: Ente Fotos aparece como sin
    2FA y Ente Fotos sí tiene 2FA. Quiere distinguir tres estados por entrada:
    tiene código guardado; el sitio ofrece 2FA pero falta el código; el sitio no
    ofrece 2FA. El tercero hay que averiguarlo por sitio, no darlo por hecho.
20. Pantalla Seguridad, cómo se ve: a Toby le parece texto plano y antiguo, sin
    vida. Quiere los iconos como Proton Pass (la regla de siempre: logo del sitio
    y, si no hay, círculo de color con la inicial) y quiere que ahí se muevan dos
    cosas que hoy están en "Todos los elementos": la IMPORTACIÓN y la
    CONFIGURACIÓN. Antes de implementar quiere ver una imagen de cómo quedaría.
    Corrección suya (8:25): los iconos de esa pantalla salen del mismo juego que
    ya usa la app en sus categorías y filas, no iconos nuevos inventados para
    esta pantalla. Aprobó la maqueta ("me parece hermoso") con ese cambio.
    Tercera versión APROBADA tal cual ("Aprobado", 8:32): tres azulejos de trazo
    fino y color suave por fila, logos reales en la lista, e importar y
    configuración dentro de Seguridad. La referencia está en
    `docs/seguridad-propuesta-aprobada.png` y el script que la dibuja en
    `docs/seguridad-propuesta.py`. Cuando Toby pida compilar, esto entra junto
    con los puntos 16 a 20 en una sola compilación.
21. Bloqueo y tiempo de espera, revisado: Ajustes tiene que dejar elegir las dos
    cosas, como en Apple y Proton Pass. Una, "Bloquear con", con Biométrico, que
    es lo que él prefiere porque para rellenar tiene que poner la huella. Y dos,
    "Tiempo de espera" visible en Ajustes con todos sus valores, incluido
    "Nunca", para quien quiera que llene solo. Hoy el tiempo de espera existe por
    debajo pero no se ve en Ajustes: eso es lo que hay que exponer. El valor por
    defecto se queda en Biométrico y cinco minutos.

### Espejo visual de Proton Pass (video de Toby, 5:35, 16 dic)

22. Iconos con color y con aire. En Proton cada fila lleva el logo real del sitio
    en su azulejo, y las filas respiran: alto y relleno generoso. El icono de la
    papelera de Proton es una papelera de verdad; el nuestro parece una línea
    tachada. Hay que usar el juego de Proton también para papelera, bóvedas y
    acciones, y abrir el espaciado de las filas.
23. Filas de seguridad (débil, reusada, 2FA inactiva): como la maqueta aprobada
    y como Proton: título, una frase que explique, y debajo las filas con el
    logo del sitio y la cuenta. En Proton las reusadas agrupan con la etiqueta
    "Reusado N veces".
24. Detalle de inicio de sesión: igual a Proton. Arriba la X para cerrar, el
    selector de bóveda ("Personal ⌄") y el botón "Crear"; cada campo con su
    icono a la izquierda (sobre, persona, llave, escudo para el 2FA, globo para
    el sitio, nota) y su etiqueta encima; los adjuntos como tarjeta con clip y
    el botón redondo de "+".
25. Alias: igual a Proton. Campos NOMBRE, ALIAS DE CORREO (nombre@dominio) y
    NOTA, con el aviso "Está por crear" y el correo de reenvío.
26. Notas: se quedan como filtro propio (a él le sirve), pero con el aspecto de
    Proton: buscador arriba y filas con su icono.
27. Contraseñas: falta el generador de Proton, con la contraseña generada, el
    ojo y el refrescar, la insignia "Segura", el tipo (memorable o aleatoria),
    el número de palabras, las mayúsculas, "Opciones avanzadas" y el botón de
    abajo "Copiar y cerrar". Y copiar y pegar desde la fila.
28. Tarjeta de crédito: igual a Proton, con sus campos e iconos.
29. Datos personales: igual a Proton, con secciones que se abren y se cierran
    (Detalles personales, dirección, contacto, trabajo) y el botón
    "+ Agregar un campo" en cada una.
30. El "más": igual al "Elemento personalizado" de Proton, con las categorías
    agrupadas (Tecnología: Credencial API, Base de datos, Servidor, Licencia de
    software, Clave SSH, Red WiFi; Finanzas: Cuenta bancaria, Cartera de
    criptomonedas; Personal) y "Empezar desde cero".
31. Códigos 2FA: OBLIGATORIO en la próxima compilación, palabras suyas: "esto no
    puede estar más así". Pantalla propia como la de Proton: título "Códigos",
    el número de códigos en verde arriba a la derecha, buscador, y cada fila con
    el logo, el nombre, la cuenta y el código vivo a la derecha ("323 · 523").
32. Perfil: que cuente y enseñe, como el de Proton: elementos, alias (2/10),
    códigos, y también notas, tarjetas y contraseñas.
33. Barra de arriba: el selector de bóveda ("Personal ⌄") y el botón "Crear"
    como en Proton, y en la lista el buscador, el filtro y el "+".

## Servidores y pruebas

34. Toda prueba que toque servidor se hace en el servidor tres: la cuenta de
    Cloudflare de Instinct (la del correo propio de Instinct), donde no hay nada
    de Toby. Nunca en su cuenta principal ni en la de registro@. Es su regla,
    dicha el 2026-12-11 a las 16:39 y repetida el 2026-12-16 a las 9:46. Si algo
    no se puede probar ahí, se dice antes de tocar su cuenta.

35. La compilacion va siempre en GitHub. Sin excepcion: ni aunque GitHub este caido o de error. Si falla, se para y se le pregunta a Toby.
