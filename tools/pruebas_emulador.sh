#!/bin/bash
# Pruebas en un Android en marcha (emulador o teléfono conectado). Deja las capturas en ./capturas
#   tools/pruebas_emulador.sh            todo
#   GEMINI=si tools/pruebas_emulador.sh  además hace una lectura real con Gemini
set -uo pipefail
PKG=com.typeflow.app.prueba      # cómo se llama la app de prueba para Android
CLASES=com.typeflow.app          # dónde están sus clases
APK=app/build/outputs/apk
CORREDOR=$PKG.test/androidx.test.runner.AndroidJUnitRunner
rm -rf capturas salida.txt registro.txt; mkdir -p capturas; touch registro.txt

espera_arranque() {
  timeout 300 adb wait-for-device
  for _ in $(seq 1 90); do [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
  sleep 4
  timeout 20 adb shell input keyevent 82 || true
}
# si el emulador deja de responder se enciende otra vez con los mismos datos: una caída suya no debe dejar todo colgado
revivir() {
  timeout 20 adb shell true >/dev/null 2>&1 && return 0
  echo "!! el emulador dejó de responder; se enciende otra vez" | tee -a salida.txt
  timeout 20 adb reconnect offline >/dev/null 2>&1; sleep 6
  timeout 20 adb shell true >/dev/null 2>&1 && return 0
  [ -x "${ANDROID_HOME:-}/emulator/emulator" ] || return 1
  pkill -f qemu-system || true; sleep 4
  nohup "$ANDROID_HOME/emulator/emulator" -avd test -no-snapshot-save -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -camera-back virtualscene > emulador.txt 2>&1 &
  espera_arranque
}
registro() { timeout 60 adb logcat -d -v brief 2>/dev/null | grep -E "Typeflow|AndroidRuntime|FATAL|python.stderr|DEBUG|lowmemorykiller" >> registro.txt || true; timeout 20 adb logcat -c || true; }
correr() {
  revivir
  echo "== $(date +%T) $*" | tee -a salida.txt
  # lo último que dijo el sistema, por si se cae antes de poder pedírselo
  adb logcat -v time > vivo.txt 2>/dev/null & local oido=$!
  timeout -k 10 "${TOPE:-1500}" adb shell am instrument -w -r "$@" $CORREDOR | tr -d '\r' >> salida.txt || echo "!! se cortó: $*" | tee -a salida.txt
  kill $oido 2>/dev/null; wait $oido 2>/dev/null
  if ! timeout 20 adb shell true >/dev/null 2>&1; then { echo "== $*"; tail -400 vivo.txt; } >> ultimo.txt; fi
  registro
  traer
}
traer() { timeout 120 adb exec-out run-as $PKG tar -cf - files/capturas 2>/dev/null | tar -xf - -C capturas --strip-components=2 2>/dev/null || true; }

espera_arranque
adb uninstall $PKG >/dev/null 2>&1 || true
adb install -r "$APK/debug/app-debug.apk" && adb install -r "$APK/androidTest/debug/app-debug-androidTest.apk" || exit 1
adb shell pm grant $PKG android.permission.CAMERA
adb shell settings put system screen_off_timeout 1800000
adb shell settings put secure show_ime_with_hard_keyboard 1
adb logcat -c

correr -e class $CLASES.RecorridoTest -e gemini "${GEMINI:-no}"
# la biblioteca y el teclado, en modo avión: nada de eso necesita internet
timeout 30 adb shell cmd connectivity airplane-mode enable
sleep 3; echo "== modo avión: $(timeout 20 adb shell settings get global airplane_mode_on | tr -d '\r')" | tee -a salida.txt
correr -e class $CLASES.BibliotecaEnPantallaTest
correr -e class $CLASES.TecladoTest
timeout 30 adb shell cmd connectivity airplane-mode disable
correr -e class $CLASES.NotasTest
# con VOZ=carpeta (voz.wav y voz.txt) también se baja el paquete de español y se transcribe una voz de verdad
if [ -n "${VOZ:-}" ]; then timeout 30 adb shell mkdir -p /data/local/tmp/voz; timeout 60 adb push "$VOZ/voz.wav" "$VOZ/voz.txt" /data/local/tmp/voz/ >/dev/null; timeout 30 adb shell chmod 755 /data/local/tmp/voz; timeout 30 adb shell chmod 644 /data/local/tmp/voz/voz.wav /data/local/tmp/voz/voz.txt; fi
correr -e class $CLASES.AudioTest ${VOZ:+-e voz /data/local/tmp/voz}

# matar la app de golpe y reiniciar el teléfono: lo guardado tiene que seguir ahí
timeout 20 adb shell am force-stop $PKG
timeout 30 adb reboot
sleep 5
espera_arranque
correr -e class $CLASES.DespuesDeCerrarTest

# la presentación con las animaciones encendidas: tiene que escribir de verdad, dejar leer y volver a empezar
ESCALAS="window_animation_scale transition_animation_scale animator_duration_scale"
for a in $ESCALAS; do timeout 20 adb shell settings put global $a 1; done
timeout 20 adb shell am force-stop $PKG
timeout 60 adb shell am start -W -n $PKG/$CLASES.MainActivity >/dev/null
sleep 6
for i in $(seq -w 1 14); do timeout 30 adb exec-out screencap -p > "capturas/99_presentacion_$i.png"; sleep 0.5; done
for a in $ESCALAS; do timeout 20 adb shell settings put global $a 0; done
timeout 20 adb shell am force-stop $PKG

# las mismas pantallas acostadas, en oscuro, en un teléfono chico y en una tableta
timeout 30 adb shell settings put system accelerometer_rotation 0; timeout 30 adb shell settings put system user_rotation 1
correr -e class $CLASES.PantallasTest -e prefijo acostado_
timeout 30 adb shell settings put system user_rotation 0
timeout 30 adb shell cmd uimode night yes
correr -e class $CLASES.PantallasTest -e prefijo oscuro_
timeout 30 adb shell cmd uimode night no
timeout 30 adb shell wm size 720x1280; timeout 30 adb shell wm density 320
correr -e class $CLASES.PantallasTest -e prefijo chico_
timeout 30 adb shell wm size 2560x1600; timeout 30 adb shell wm density 240
correr -e class $CLASES.PantallasTest -e prefijo tableta_
timeout 30 adb shell wm size reset; timeout 30 adb shell wm density reset

ls capturas | wc -l

grep -E "^(OK|Tests run|FAILURES|INSTRUMENTATION_RESULT: shortMsg|There w)" salida.txt
python3 tools/resumen_pruebas.py salida.txt
