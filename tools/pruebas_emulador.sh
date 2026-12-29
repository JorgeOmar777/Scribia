#!/bin/bash
# Pruebas en un Android en marcha (emulador o teléfono conectado). Deja las capturas en ./capturas
#   tools/pruebas_emulador.sh            todo
#   GEMINI=si tools/pruebas_emulador.sh  además hace una lectura real con Gemini
set -uo pipefail
PKG=com.typeflow.app
APK=app/build/outputs/apk
CORREDOR=$PKG.test/androidx.test.runner.AndroidJUnitRunner
rm -rf capturas salida.txt; mkdir -p capturas

espera_arranque() {
  adb wait-for-device
  for _ in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
  sleep 4
  adb shell input keyevent 82 || true
}
correr() { echo "== $*" | tee -a salida.txt; adb shell am instrument -w -r "$@" $CORREDOR | tr -d '\r' >> salida.txt; }

espera_arranque
adb uninstall $PKG >/dev/null 2>&1 || true
adb install -r "$APK/debug/app-debug.apk" && adb install -r "$APK/androidTest/debug/app-debug-androidTest.apk" || exit 1
adb shell pm grant $PKG android.permission.CAMERA
adb shell settings put system screen_off_timeout 1800000
adb shell settings put secure show_ime_with_hard_keyboard 1
adb logcat -c

correr -e class $PKG.RecorridoTest -e gemini "${GEMINI:-no}"
correr -e class $PKG.BibliotecaEnPantallaTest
correr -e class $PKG.NotasTest
# con VOZ=carpeta (voz.wav y voz.txt) también se baja el paquete de español y se transcribe una voz de verdad
if [ -n "${VOZ:-}" ]; then adb shell mkdir -p /data/local/tmp/voz; adb push "$VOZ/voz.wav" "$VOZ/voz.txt" /data/local/tmp/voz/ >/dev/null; adb shell chmod 755 /data/local/tmp/voz; adb shell chmod 644 /data/local/tmp/voz/voz.wav /data/local/tmp/voz/voz.txt; fi
correr -e class $PKG.AudioTest ${VOZ:+-e voz /data/local/tmp/voz}
adb logcat -d -v brief | grep -E "Typeflow|AndroidRuntime|FATAL|python.stderr" > registro.txt || true

# matar la app de golpe y reiniciar el teléfono: lo guardado tiene que seguir ahí
adb shell am force-stop $PKG
adb reboot
espera_arranque
correr -e class $PKG.DespuesDeCerrarTest

# las mismas pantallas en oscuro, en un teléfono chico y en una tableta
adb shell cmd uimode night yes
correr -e class $PKG.PantallasTest -e prefijo oscuro_
adb shell cmd uimode night no
adb shell wm size 720x1280; adb shell wm density 320
correr -e class $PKG.PantallasTest -e prefijo chico_
adb shell wm size 2560x1600; adb shell wm density 240
correr -e class $PKG.PantallasTest -e prefijo tableta_
adb shell wm size reset; adb shell wm density reset

adb logcat -d -v brief | grep -E "Typeflow|AndroidRuntime|FATAL|python.stderr" >> registro.txt || true
adb exec-out run-as $PKG tar -cf - files/capturas 2>/dev/null | tar -xf - -C capturas --strip-components=2 || true
ls capturas | wc -l

grep -E "^(OK|Tests run|FAILURES|INSTRUMENTATION_RESULT: shortMsg|There w)" salida.txt
python3 tools/resumen_pruebas.py salida.txt
