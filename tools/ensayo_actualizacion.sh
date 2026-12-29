#!/bin/bash
# La versión publicada llena el teléfono con sus pruebas y guarda su copia; junto a ella se instala la nueva, se trae la copia y se compara todo.
set -uo pipefail
PKG=com.typeflow.app; NUEVA=com.typeflow.app.prueba; CLASES=com.typeflow.app
APK=app/build/outputs/apk
mkdir -p capturas; : > salida.txt; : > registro.txt
timeout 300 adb wait-for-device
for _ in $(seq 1 90); do [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
sleep 4; adb shell input keyevent 82 || true
adb shell settings put system screen_off_timeout 1800000
correr() { local p=$1; shift; echo "== $(date +%T) $p $*" | tee -a salida.txt; timeout -k 10 1500 adb shell am instrument -w -r "$@" $p.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' >> salida.txt; }
adb install -r "vieja/$APK/debug/app-debug.apk" && adb install -r "vieja/$APK/androidTest/debug/app-debug-androidTest.apk" || exit 1
adb shell pm grant $PKG android.permission.CAMERA
correr $PKG -e class $CLASES.RecorridoTest -e gemini no
correr $PKG -e class $CLASES.HacerCopiaTest
adb shell am force-stop $PKG; sleep 2
adb exec-out run-as $PKG cat files/copia.zip > copia.zip; ls -la copia.zip; unzip -l copia.zip | tail -1
adb exec-out run-as $PKG tar -cf - databases files/typeflow shared_prefs > antes.tar 2>/dev/null
python3 - <<'PY'
import hashlib, json, os, sqlite3, tarfile, xml.etree.ElementTree as X
tarfile.open('antes.tar').extractall('antes', filter='data')
c = sqlite3.connect('antes/databases/typeflow.db'); c.row_factory = sqlite3.Row
s = {k: [dict(r) for r in c.execute(f'select * from {k}')] for k in ('trabajos', 'escaneos')}
for t in s['trabajos']:
    d = f"antes/files/typeflow/trabajos/{t['carpeta']}"
    hay = os.path.isfile(d + '/escena.npz')
    t['huella'] = hashlib.sha1(open(d + '/escena.npz', 'rb').read()).hexdigest() if hay else ''
    if not hay: print('SIN ESCENA:', t['tipo'], repr(t['titulo']), 'texto', repr(t['texto']), 'páginas', t['paginas'], 'archivos', os.listdir(d) if os.path.isdir(d) else 'no hay carpeta')
T = 'antes/files/typeflow/tipografias'
def muestras(d):
    m = f'{T}/{d}/muestras'
    return sum(len(json.load(open(f'{m}/{f}'))['muestras']) for f in os.listdir(m) if f.endswith('.json')) if os.path.isdir(m) else 0
s['tipografias'] = {d: muestras(d) for d in os.listdir(T) if os.path.isfile(f'{T}/{d}/perfil.json')}
F = 'antes/files/typeflow/fondos'
s['fondos'] = [d for d in os.listdir(F)] if os.path.isdir(F) else []
s['estilo'] = next((e.text for e in X.parse('antes/shared_prefs/typeflow.xml').getroot() if e.get('name') == 'estilo'), '') or ''
json.dump(s, open('antes.json', 'w'), ensure_ascii=False)
print('antes:', len(s['trabajos']), 'trabajos,', len(s['escaneos']), 'escaneos, tipografías', s['tipografias'], 'fondos', s['fondos'])
print('versión de la base:', c.execute('pragma user_version').fetchone()[0], ' muestra de archivos:', sorted(os.listdir(T + '/' + next(iter(s['tipografias'] or {'': 0})))) if s['tipografias'] else '')
PY
[ -s antes.json ] || { echo "!! no hay inventario" | tee -a salida.txt; }
for f in antes.json copia.zip; do adb push $f /data/local/tmp/$f; adb shell chmod 644 /data/local/tmp/$f; done
echo "== se instala la versión nueva junto a la anterior" | tee -a salida.txt
adb install -r "nueva/$APK/debug/app-debug.apk" | tee -a salida.txt
adb install -r "nueva/$APK/androidTest/debug/app-debug-androidTest.apk" || exit 1
adb shell pm list packages | grep typeflow | tee -a salida.txt
adb logcat -c || true
correr $NUEVA -e class $CLASES.TraerTest -e antes /data/local/tmp/antes.json -e copia /data/local/tmp/copia.zip -e prefijo act_
adb shell am force-stop $NUEVA
correr $NUEVA -e class $CLASES.PantallasTest -e prefijo act_
# el aviso de Inicio en un teléfono chico, acostado y en oscuro
adb shell wm size 720x1280; adb shell wm density 320
correr $NUEVA -e class $CLASES.TraerTest#z_elAviso -e prefijo act_chico_
adb shell wm size reset; adb shell wm density reset
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; adb shell cmd uimode night yes
correr $NUEVA -e class $CLASES.TraerTest#z_elAviso -e prefijo act_acostado_
adb logcat -d -v brief | grep -E "Typeflow|AndroidRuntime|FATAL|python.stderr" >> registro.txt || true
adb exec-out run-as $NUEVA tar -cf - files/capturas 2>/dev/null | tar -xf - -C capturas --strip-components=2 || true
python3 nueva/tools/resumen_pruebas.py salida.txt
