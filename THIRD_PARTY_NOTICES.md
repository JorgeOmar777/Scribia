# Third-party notices

## PaddleOCR Android inference components

Scribia includes Android inference code adapted from the PaddleOCR project:

- Project: https://github.com/PaddlePaddle/PaddleOCR
- Android inference implementation: `deploy/ppocr-android/ppocr-sdk`
- License: Apache License 2.0
- License text: https://www.apache.org/licenses/LICENSE-2.0

The copied Kotlin source components retain their Apache-2.0 copyright and license headers. They are combined in `app/src/main/java/com/scribia/app/PaddleOfflineHtrCore.kt`.

## PP-OCRv6 Small text detector and Kraken PP-OCRv6 Medium recognizer

Scribia downloads the ONNX detector, handwritten line recognizer, and alphabet from the FPInk Android implementation:

- Source project: https://github.com/MaxDac/fpink
- Pinned source commit: `9f208853705f3f2c4fef5f94f2875fa50cc1bb1f`
- Detector: `PP-OCRv6_small_det.onnx` (9,880,512 bytes)
- Recognizer: `ppocrv6-medium-recognition.onnx` (64,204,317 bytes)
- Alphabet: `ppocrv6-medium-alphabet.txt` (5,615 bytes)
- Kraken model card / canonical release: https://huggingface.co/small-models-for-glam/kraken-ppocrv6-medium
- DOI: https://doi.org/10.5281/zenodo.21788410
- License: Apache License 2.0

The app downloads the three pinned files on first use, verifies each SHA-256 digest, and caches them in app-private storage. Combined model size is approximately 74 MB. Recognition runs locally on the Android device; user photographs are not uploaded to the model host.

## Runtime dependencies

- ONNX Runtime for Android: https://github.com/microsoft/onnxruntime — MIT License.
- OpenCV Android bindings: https://github.com/quickbirdstudios/opencv-android — see the dependency's published license.
- AndroidX Camera, ExifInterface, and ML Kit Text Recognition are distributed under their respective Google open-source / product terms.
