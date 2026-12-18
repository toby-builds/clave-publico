#!/usr/bin/env python3
"""Cuenta lo que hay dentro de una boveda, con identificadores y grupo.

Uso: informe-uuid.py <archivo.kdbx> <contrasena>

Saca una linea por entrada (titulo | grupo | uuid) y despues un resumen:
cuantas entradas hay, cuantos identificadores estan repetidos y cuales.
Es la cuenta exacta de lo que la app dejo escrito en el archivo.
"""
import sys
from collections import Counter

try:
    from pykeepass import PyKeePass
except ImportError:
    print("INFORME: falta pykeepass (pip install pykeepass)")
    sys.exit(3)


def grupo_de(entrada):
    try:
        return entrada.group.path or entrada.group.name
    except Exception:
        return "?"


def main():
    if len(sys.argv) < 3:
        print("Uso: informe-uuid.py <archivo.kdbx> <contrasena>")
        return 2
    archivo, contrasena = sys.argv[1], sys.argv[2]
    kp = PyKeePass(archivo, password=contrasena)
    print("INFORME archivo=" + archivo)
    identificadores = []
    for entrada in kp.entries:
        marca = str(entrada.uuid)
        identificadores.append(marca)
        print("entrada: %s | grupo: %s | uuid: %s" % (entrada.title, grupo_de(entrada), marca))
    print("INFORME total_entradas=" + str(len(identificadores)))
    repetidos = [m for m, veces in Counter(identificadores).items() if veces > 1]
    print("INFORME uuid_repetidos=" + str(len(repetidos)))
    for m in repetidos:
        titulos = [e.title + " (" + grupo_de(e) + ")" for e in kp.entries if str(e.uuid) == m]
        print("INFORME repetido: uuid=%s en %s" % (m, ", ".join(titulos)))
    # Las "Recordatorio" de la prueba de la papelera.
    recordatorios = [e for e in kp.entries if e.title == "Recordatorio"]
    print("INFORME recordatorios=" + str(len(recordatorios)))
    for e in recordatorios:
        print("INFORME recordatorio: grupo=%s uuid=%s" % (grupo_de(e), str(e.uuid)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
