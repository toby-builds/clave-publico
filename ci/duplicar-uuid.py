#!/usr/bin/env python3
"""Mete a proposito una entrada con el identificador repetido en una boveda.

Uso: duplicar-uuid.py <archivo.kdbx> <contrasena> [titulo]

Coge la primera entrada (o la del titulo indicado), copia su nodo tal cual
—mismo identificador, mismo contenido— y lo cuelga del mismo grupo. Guarda y
vuelve a abrir para comprobar que el duplicado quedo de verdad.

Se hace asi, sobre una boveda creada por la propia app y con su misma
contrasena, porque una boveda hecha por fuera no la abre la app y entonces la
prueba no vale para nada.
"""
import copy
import sys
from collections import Counter

try:
    from pykeepass import PyKeePass
except ImportError:
    print("DUPLICAR: falta pykeepass (pip install pykeepass)")
    sys.exit(3)


def main():
    if len(sys.argv) < 3:
        print("Uso: duplicar-uuid.py <archivo.kdbx> <contrasena> [titulo]")
        return 2
    archivo, contrasena = sys.argv[1], sys.argv[2]
    titulo = sys.argv[3] if len(sys.argv) > 3 else None

    kp = PyKeePass(archivo, password=contrasena)
    candidatas = [e for e in kp.entries if titulo is None or e.title == titulo]
    if not candidatas:
        print("DUPLICAR: no hay ninguna entrada que duplicar")
        return 1
    objetivo = candidatas[0]
    elemento = objetivo._element
    padre = elemento.getparent()
    padre.append(copy.deepcopy(elemento))
    kp.save()
    print("DUPLICAR hecha: %s | uuid %s" % (objetivo.title, objetivo.uuid))

    # Comprobacion, releyendo el archivo.
    kp2 = PyKeePass(archivo, password=contrasena)
    cuentas = Counter(str(e.uuid) for e in kp2.entries)
    repetidos = [u for u, veces in cuentas.items() if veces > 1]
    print("DUPLICAR entradas=%d repetidos=%d" % (len(kp2.entries), len(repetidos)))
    for u in repetidos:
        titulos = [e.title for e in kp2.entries if str(e.uuid) == u]
        print("DUPLICAR repetido: %s en %s" % (u, ", ".join(titulos)))
    return 0 if repetidos else 1


if __name__ == "__main__":
    sys.exit(main())
