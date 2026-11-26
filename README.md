# Scribia — Android

Repositorio de trabajo para la versión de prueba Android de Scribia, basada en Escritor a Mano Windows v19.

## Cargar el proyecto completo (una sola vez)

El conector de GitHub que tengo disponible no puede transmitir directamente desde esta sesión el ZIP binario de 7 MB. Por eso, el repositorio está preparado para completar la importación en cuanto se adjunte el archivo:

**`Scribia_Android_Prototype_Source.zip`**

1. Abre la pestaña **Code** de este repositorio.
2. Pulsa **Add file → Upload files**.
3. Arrastra `Scribia_Android_Prototype_Source.zip` a la raíz del repositorio.
4. Confirma el commit en la rama `main`.

El workflow `.github/workflows/scribia-bootstrap.yml` extraerá el proyecto, colocará sus carpetas y archivos en la raíz, realizará un commit con todo el código y recursos y compilará la APK de depuración.

## Descargar la APK

Cuando termine la ejecución:
1. Abre **Actions**.
2. Entra en **Bootstrap and build Scribia Android**.
3. Abre la última ejecución correcta.
4. Descarga el artefacto **`scribia-debug-apk`**.

## Qué incluye el proyecto de prueba

- Interfaz Android con Kotlin y Jetpack Compose.
- Motor Python de texto y matemáticas integrado mediante Chaquopy.
- Colecciones originales de glifos Ian y Jorge.
- Fondos digitales y fotografías calibradas.
- Variantes de tinta negra, azul y grafito.
- Vista previa y exportación de páginas.

La cámara, HTR, edición táctil avanzada de renglones y creación de perfiles de escritura por usuarios quedan fuera de esta primera prueba.

## Importante

Esta es una APK de depuración para probar funcionamiento. No hay todavía una clave de firma de producción configurada; por tanto, las futuras APK debug no garantizan actualización directa sobre instalaciones previas ni conservación de sus datos. Antes de distribuir una versión estable se configurará una clave persistente de firma release como secreto del repositorio.

No compartas nunca la clave privada de firma en el código fuente ni en mensajes.
