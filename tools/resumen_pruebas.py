"""Lee la salida de `am instrument -r` y dice qué pasó y qué falló. Termina con error si algo falló."""
import re
import sys

texto = open(sys.argv[1], encoding="utf-8", errors="replace").read()
bloques, fallas, pasaron, omitidas, abiertas = re.split(r"INSTRUMENTATION_STATUS_CODE: ", texto), [], [], [], []
for antes, despues in zip(bloques, bloques[1:]):
    codigo = int(re.match(r"-?\d+", despues).group())
    nombre = re.findall(r"INSTRUMENTATION_STATUS: test=(\S+)", antes)
    clase = re.findall(r"INSTRUMENTATION_STATUS: class=(\S+)", antes)
    if not nombre:
        continue
    quien = f"{clase[-1].split('.')[-1]}.{nombre[-1]}"
    if codigo == 1:
        abiertas.append(quien)
        continue
    if quien in abiertas:
        abiertas.remove(quien)
    if codigo == 0:
        pasaron.append(quien)
    elif codigo in (-3, -4):
        omitidas.append(quien)
    else:
        pila = re.findall(r"INSTRUMENTATION_STATUS: stack=(.*?)(?=INSTRUMENTATION_STATUS: |\Z)", antes, re.S)
        fallas.append((quien, pila[-1].strip() if pila else "sin detalle"))
for q in pasaron:
    print("OK     ", q)
for q in omitidas:
    print("OMITIDA", q)
for q, p in fallas:
    print("FALLA  ", q)
    print("\n".join("         " + l for l in p.splitlines()[:28]))
rotas = re.findall(r"INSTRUMENTATION_RESULT: shortMsg=(.*)|INSTRUMENTATION_FAILED: (.*)", texto)
for r in rotas:
    print("EL PROCESO SE CERRÓ:", r[0] or r[1])
for q in abiertas:
    print("SE QUEDÓ A MEDIAS:", q)
print(f"\n{len(pasaron)} pasaron, {len(fallas)} fallaron, {len(omitidas)} omitidas")
sys.exit(1 if fallas or rotas or abiertas or not pasaron else 0)
