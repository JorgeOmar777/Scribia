> **Estado real:** este paquete contiene el proyecto Android fuente, no una APK compilada. La APK se generará cuando el proyecto completo esté en el repositorio y la primera ejecución de GitHub Actions termine correctamente. Todavía no se ha probado en un teléfono físico.

# Scribia para Android — prototipo de prueba 0.1

Este proyecto parte del ZIP **Escritor_a_Mano_Windows_Calculo_v19**. No reemplaza los motores originales: integra `escribir.py`, `matematicas.py`, `escena.py`, `edicion.py`, `layout.py`, `tipografias.py`, las colecciones `Ian` y `Jorge` y las fotografías calibradas de `fondos_reales`.

## Qué incluye esta primera APK de prueba

- Interfaz Android táctil con identidad oscura inspirada en v19 y nombre Scribia.
- Nuevo texto y Nuevo cálculo.
- Selección de Ian / Jorge, tipo de hoja, fondo digital / real y tinta negro / azul / lápiz.
- Conserva textos separados al cambiar entre Nuevo texto y Nuevo cálculo.
- En Nuevo cálculo, incluye el botón original «Copiar reglas para transcribir con IA».
- Generación directa usando Python embebido con Chaquopy, sin iniciar procesos externos.
- Vista previa y navegación de páginas.
- Exportación de una página a PNG, todas las páginas a PNG, ZIP multipágina y documento PDF.
- Copia íntegra del ZIP de v19 dentro de `backup/` para restauración.

No está todavía implementado en esta primera APK: editor táctil de renglones, importación/cámara, HTR, captura de nuevas tipografías por el usuario y restauración de escenas desde la UI y flujo de publicación firmado. Se mantienen como etapas posteriores; no se simulan como si funcionaran.

## Arquitectura

- Kotlin + Jetpack Compose: interfaz Android.
- Chaquopy 17.2: puente para llamar al motor Python.
- Python 3.12, NumPy y Pillow: runtime del motor.
- `app/src/main/python/scribia_api.py`: API llamada desde Kotlin.
- `app/src/main/python/`: módulos portables del motor y recursos originales.
- `desktop-original/`: no se usa en Android; el original íntegro está preservado como ZIP en `backup/`.

### Nota sobre SciPy

La interfaz Android no incluye `extraer_letras.py` ni herramientas de plantilla de escritorio. En el runtime móvil, `escribir.py` sustituye las dos operaciones `scipy.ndimage` que usa al normalizar grosor por funciones equivalentes construidas sobre NumPy. El motor de Windows dentro del ZIP de backup no se modifica.

## Compilar localmente

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

```bash
gradle --no-daemon :app:assembleDebug
```

APK de depuración:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Compilar en GitHub Actions

El workflow `.github/workflows/android-apk.yml` compila en cada push a `main`, `develop` o `android-prototype`, en pull requests y manualmente mediante **Actions → Build Scribia Android APK → Run workflow**.

Al terminar, abre la ejecución y descarga el artefacto `scribia-debug-apk`. Antes de compilar, el workflow ejecuta una prueba Python del motor de texto y cálculo. Es una APK de depuración, no una versión de producción firmada.

## Instalar en Android

Descarga `app-debug.apk` en el dispositivo, ábrela y permite instalar desde la fuente que utilizaste para descargar el archivo. Como esta primera versión es `debug` y el runner de GitHub es temporal, no se ha configurado una clave persistente: no está garantizado que una APK debug posterior pueda instalarse encima de la anterior. Para esta etapa de pruebas, guarda fuera de la app los textos importantes y puede ser necesario desinstalar la versión anterior antes de instalar otra. Eso borra sus datos locales. Antes de distribuir actualizaciones conservando datos configuraremos una clave estable de release y la guardaremos como secreto de GitHub.

## Publicar cambios y actualizar Scribia desde GitHub

1. Extrae el ZIP del proyecto. Copia **el contenido** de `Scribia_Android_Prototype/` a la raíz del repositorio (la raíz debe contener `app/`, `build.gradle.kts`, `settings.gradle.kts` y `.github/`; no dejes todo dentro de una carpeta anidada).
2. Haz el primer commit y `push` a `main`. GitHub Actions ejecutará las pruebas Python y luego intentará compilar la APK.
3. Para cambios de prueba, trabaja en `develop` y sube los commits allí. Cuando el cambio esté probado, intégralo a `main`.
4. En GitHub abre **Actions → Build Scribia Android APK → última ejecución → Artifacts → scribia-debug-apk** y descarga el APK.
5. Los archivos que normalmente se modifican son:
   - Interfaz móvil: `app/src/main/java/com/scribia/app/MainActivity.kt`.
   - Puente Android/Python: `app/src/main/python/scribia_api.py`.
   - Generador original adaptado: `app/src/main/python/escribir.py` y `matematicas.py`.
   - Muestras de escritura: `app/src/main/python/tipografias/`.
   - Compilación y dependencias: `app/build.gradle.kts`.
   - Automatización: `.github/workflows/android-apk.yml`.
6. No modifiques `backup/Escritor_a_Mano_Windows_Calculo_v19.zip`: es la copia de seguridad de la versión de Windows.

Para futuras actualizaciones instalables sin desinstalar, mantén el mismo `applicationId` (`com.scribia.app`) y configura una clave de firma de release persistente como secreto de GitHub Actions. No pierdas esa clave: la firma debe seguir siendo la misma en las siguientes versiones. No reutilices una APK debug como si fuera una release.

## Identidad de aplicación

- Nombre mostrado: Scribia
- `applicationId`: `com.scribia.app`
- Versión de prueba: `0.1.0-test`
- `minSdk`: 29 (Android 10 o superior, para almacenamiento multimedia moderno sin permisos heredados)
- ABI incluida: `arm64-v8a` (teléfonos y tablets ARM64, incluyendo Samsung actuales)

El `applicationId` y la firma deben mantenerse después del primer release que quieras actualizar sin desinstalar.
