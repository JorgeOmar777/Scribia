# Third-party notices

## PaddleOCR Android inference components

Scribia includes Android inference code adapted from the PaddleOCR project:

- Project: https://github.com/PaddlePaddle/PaddleOCR
- Android inference implementation: `deploy/ppocr-android/ppocr-sdk`
- License: Apache License 2.0
- License text: https://www.apache.org/licenses/LICENSE-2.0

The copied Kotlin source components retain their Apache-2.0 copyright and license headers. They are combined in `app/src/main/java/com/scribia/app/PaddleOfflineHtrCore.kt`.

## DocScanner text-line detection model

The text-line detection ONNX weights are downloaded from:

- Model repository: https://huggingface.co/wycliffeassociates/docscanner-ocr
- Pinned revision: `6309f00`
- License: Apache License 2.0

Scribia downloads the detector only and verifies its SHA-256 prefix before use.

## Kraken PP-OCRv6 Medium handwritten recognizer

The handwritten line-recognition ONNX export and alphabet are sourced from the FPInk Android implementation, which pins the Kraken PP-OCRv6 Medium model:

- Source project: https://github.com/MaxDac/fpink
- Pinned source commit: `9f208853705f3f2c4fef5f94f2875fa50cc1bb1f`
- Model: `ppocrv6-medium-recognition.onnx` (64,204,317 bytes)
- Alphabet: `ppocrv6-medium-alphabet.txt` (5,615 bytes)
- Model card / canonical release: https://huggingface.co/small-models-for-glam/kraken-ppocrv6-medium
- DOI: https://doi.org/10.5281/zenodo.21788410
- License: Apache License 2.0

The app downloads the pinned detector, Kraken ONNX recognizer, and alphabet on first use, verifies each file against its SHA-256 digest, and caches them in app-private storage. The combined download is approximately 69 MB. Recognition runs locally on the Android device; user photographs are not uploaded to the model host.

## Runtime dependencies

- ONNX Runtime for Android: https://github.com/microsoft/onnxruntime — MIT License.
- OpenCV Android bindings: https://github.com/quickbirdstudios/opencv-android — see the dependency's published license.
- AndroidX Camera, ExifInterface, and ML Kit Text Recognition are distributed under their respective Google open-source / product terms.
