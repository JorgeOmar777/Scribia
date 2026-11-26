# Third-party notices

## PaddleOCR Android inference components

Scribia includes Android inference code adapted from the PaddleOCR project:

- Project: https://github.com/PaddlePaddle/PaddleOCR
- Android inference implementation: `deploy/ppocr-android/ppocr-sdk`
- License: Apache License 2.0
- License text: https://www.apache.org/licenses/LICENSE-2.0

The copied Kotlin source components retain their Apache-2.0 copyright and license headers. They are combined in `app/src/main/java/com/scribia/app/PaddleOfflineHtrCore.kt`.

## DocScanner handwritten OCR model weights

The handwritten detection and Latin recognition ONNX weights and character table are downloaded from:

- Model repository: https://huggingface.co/wycliffeassociates/docscanner-ocr
- Pinned revision: `6309f00`
- License: Apache License 2.0

The app downloads only the detector, Latin recognizer, and corresponding character table. It verifies downloaded files against the SHA-256 prefixes published by the model repository. The first download is approximately 82 MB. Model inference runs locally on the Android device; user photographs are not uploaded to the model host.

## Runtime dependencies

- ONNX Runtime for Android: https://github.com/microsoft/onnxruntime — MIT License.
- OpenCV Android bindings: https://github.com/quickbirdstudios/opencv-android — see the dependency's published license.
- AndroidX Camera, ExifInterface, and ML Kit Text Recognition are distributed under their respective Google open-source / product terms.
