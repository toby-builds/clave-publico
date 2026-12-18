import io, os

ANR = """
# El emulador recien nacido a veces saca el aviso del lanzador ("Quickstep isn't
# responding") encima de la app. Se cierra antes de tocar nada.
- runFlow:
    when:
      visible: "isn't responding"
    commands:
      - tapOn: "Wait"
"""

for p in ("flujos/visual-importar.yaml", "flujos/visual-capturas.yaml"):
    s = io.open(p, encoding="utf-8").read()
    if "isn't responding" in s:
        print(p, "ya lo tiene")
        continue
    marca = "appId: com.cesarronier.clave.prueba\n---\n"
    if marca not in s:
        print(p, "SIN MARCA")
        continue
    s = s.replace(marca, marca + ANR, 1)
    io.open(p, "w", encoding="utf-8").write(s)
    print(p, "tocado")
