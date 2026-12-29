# Avisos de terceros

TypeFlow usa estos componentes. Los textos completos de sus licencias están en cada proyecto; el de Fira Sans también viaja dentro de la app (Ajustes → Licencias).

| Componente | Uso | Licencia |
| --- | --- | --- |
| AndroidX, Jetpack Compose, CameraX, Room | Interfaz, cámara y base de datos local | Apache 2.0 |
| Kotlin, kotlinx.coroutines | Lenguaje y tareas en segundo plano | Apache 2.0 |
| Chaquopy 17 | Python dentro de la app | MIT |
| CPython 3.12 | Ejecuta el motor de escritura | PSF |
| NumPy 1.26 | Cálculo del motor | BSD de 3 cláusulas |
| Pillow 11 | Lectura y escritura de imágenes | MIT-CMU |
| ONNX Runtime 1.32 | Ejecuta en el teléfono los modelos de voz | MIT |
| ML Kit Digital Ink Recognition 19 | Lee en el teléfono lo escrito a mano | Términos de servicio de ML Kit y de las API de Google |
| Fira Sans (subconjunto) | Letra de la interfaz | SIL OFL 1.1 |

Los paquetes de voz que la persona puede bajar (español, inglés, portugués y alemán) son modelos FastConformer de NVIDIA, con licencia CC BY 4.0, convertidos al formato ONNX por el proyecto sherpa-onnx. No van dentro del APK.

El lector de letras en fotografías (`app/src/main/python/letras.bin`) es una red pequeña entrenada para TypeFlow con `tools/letras`. Aprendió con UJI Pen Characters 2 (UCI Machine Learning Repository, CC BY 4.0), con EMNIST (NIST SD 19) y con tipografías manuscritas de Google Fonts de licencia abierta. Ni esos datos ni esas tipografías se incluyen en el repositorio o en la app.

Los modelos de letra para practicar, los iconos, los diseños de hoja y las texturas de grafito y papel son originales: los dibuja el código de este repositorio. No se incluyen fotografías, imágenes de bancos ni recursos con marca de agua.
