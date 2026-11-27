# Third-party notices

## PaddleOCR Android inference components

Scribia includes Android inference code adapted from the PaddleOCR project:

- Project: https://github.com/PaddlePaddle/PaddleOCR
- Android inference implementation: `deploy/ppocr-android/ppocr-sdk`
- License: Apache License 2.0
- License text: https://www.apache.org/licenses/LICENSE-2.0

The copied Kotlin source components retain their Apache-2.0 copyright and license headers. They are combined in `app/src/main/java/com/scribia/app/PaddleOfflineHtrCore.kt`.

## DocScanner PP-OCRv5 detector and PP-OCRv6 Latin recognizer

Scribia downloads a matched detector, recognizer, and character table from the DocScanner on-device OCR model repository:

- Model repository: https://huggingface.co/wycliffeassociates/docscanner-ocr
- Source application: https://github.com/Bible-Translation-Tools/doc-scanner
- Pinned model-weight revision: `6309f00`
- Detector: `detector/det_model.onnx` — PP-OCRv5_mobile_det
- Recognizer: `ppocrv6/rec_model.onnx` — PP-OCRv6_medium_rec
- Character table: `ppocrv6/charset.json`
- License: Apache License 2.0

The three files are downloaded once on first use, checked against their published SHA-256 values (the character table uses the published 8-character SHA-256 prefix), and cached in app-private storage. Their combined download is approximately 78 MiB. Recognition runs locally on the Android device; photographs are not uploaded to the model host. The model card reports handwriting benchmarks for Spanish/French, but these are provider-reported sample results and are not a guarantee for every handwriting style or camera condition.

Model card and interface details: https://huggingface.co/wycliffeassociates/docscanner-ocr

## Runtime dependencies

- ONNX Runtime for Android: https://github.com/microsoft/onnxruntime — MIT License.
- OpenCV Android bindings: https://github.com/QuickBirdEng/opencv-android — Maven artifact `com.quickbirdstudios:opencv:4.5.3.0`, Apache License 2.0.
- AndroidX Camera and ExifInterface are distributed under their respective AndroidX / Google open-source terms.


## Spanish word-frequency dictionary

Scribia bundles a Spanish 50,000-word frequency list from the FrequencyWords project:

- Project: https://github.com/hermitdave/FrequencyWords
- Source file: `content/2016/es/es_50k.txt`
- Pinned source commit: `525f9b560de45753a5ea01069454e72e9aa541c6`
- Dataset license: Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0), as stated by the source project.
- Bundled file: `app/src/main/assets/dictionaries/es_50k.txt`

## Spanish contextual bigram frequencies

Scribia bundles the 50,000 most frequent ordered Spanish word pairs from the predictive-bigrams project:

- Project: https://github.com/synth-inc/predictive-bigrams
- Source file: `data/es_bigrams_50k.txt`
- Source corpus: Leipzig Corpora Collection, University of Leipzig.
- Dataset license: Creative Commons Attribution (CC BY), as stated by the source project.
- Bundled file: `app/src/main/assets/dictionaries/es_bigrams_50k.txt`

These resources are processed locally. A SymSpell-style delete index finds nearby Spanish spellings; word frequency supplies the default ranking, while available bigram counts improve the choice using neighboring words. The corrector does not replace the original OCR engine and protects likely proper names and valid words that already fit their context.
