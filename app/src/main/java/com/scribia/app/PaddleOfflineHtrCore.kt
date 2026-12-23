package com.scribia.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Log
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

// PaddleOCR Android ONNX inference components (Apache-2.0).

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.


data class EngineConfig(
    val numThreads: Int = 4,
)

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.


data class PaddleOCRConfig(
    val detImgMode: String = "BGR",
    val detLimitSideLen: Int = 64,
    val detLimitType: String = "min",
    val detMaxSideLimit: Int = 4000,
    val detThresh: Float = 0.3f,
    val detBoxThresh: Float = 0.6f,
    val detUnclipRatio: Float = 1.5f,
    val detMaxCandidates: Int = 3000,
    val detUseDilation: Boolean = false,
    val detScoreMode: String = "fast",
    val detBoxType: String = "quad",
    val recScoreThresh: Float = 0.0f,
    val recBatchSize: Int = 1,
)

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



class DetectionEngine(
    private val ortManager: ORTSessionManager,
    private val config: PaddleOCRConfig,
) {
    data class DetectionResult(
        val boxes: List<OCRBox>,
        val preprocessMs: Long,
        val inferenceMs: Long,
        val postprocessMs: Long,
        val timeMs: Long,
        val inputShape: List<Int>,
    )

    fun detect(bitmap: Bitmap): DetectionResult {
        return detect {
            DetPreprocessor.preprocess(
                bitmap,
                config.detLimitSideLen,
                config.detLimitType,
                config.detMaxSideLimit,
                config.detImgMode,
            )
        }
    }

    /**
     * @param rejected optional sink for candidate regions the post-processor discarded,
     *   with the reason. Used only by diagnostics; null keeps the normal behaviour.
     * @param probabilitySink optional receiver of the raw detector probability map
     *   (values, width, height). Used only by diagnostics.
     */
    fun detect(
        src: Mat,
        rejected: MutableList<RejectedBox>? = null,
        probabilitySink: ((FloatArray, Int, Int) -> Unit)? = null,
    ): DetectionResult {
        return detect(rejected, probabilitySink) {
            DetPreprocessor.preprocess(
                src,
                config.detLimitSideLen,
                config.detLimitType,
                config.detMaxSideLimit,
                config.detImgMode,
            )
        }
    }

    private fun detect(preprocessor: () -> DetPreprocessResult): DetectionResult =
        detect(null, null, preprocessor)

    private fun detect(
        rejected: MutableList<RejectedBox>?,
        probabilitySink: ((FloatArray, Int, Int) -> Unit)?,
        preprocessor: () -> DetPreprocessResult,
    ): DetectionResult {
        val preStart = System.currentTimeMillis()
        val preResult = preprocessor()
        val preprocessMs = System.currentTimeMillis() - preStart

        val infStart = System.currentTimeMillis()
        val (outputData, outputShape) = ortManager.runDetection(preResult.tensorData, preResult.shape)
        val inferenceMs = System.currentTimeMillis() - infStart
        if (probabilitySink != null && outputShape.size >= 4) {
            probabilitySink(outputData, outputShape[3].toInt(), outputShape[2].toInt())
        }

        val postStart = System.currentTimeMillis()
        val boxes = DBPostProcessor.process(
            pred = outputData,
            predShape = outputShape,
            thresh = config.detThresh,
            boxThresh = config.detBoxThresh,
            unclipRatio = config.detUnclipRatio,
            maxCandidates = config.detMaxCandidates,
            useDilation = config.detUseDilation,
            scoreMode = config.detScoreMode,
            boxType = config.detBoxType,
            originalH = preResult.originalH,
            originalW = preResult.originalW,
            rejected = rejected,
        )
        val postprocessMs = System.currentTimeMillis() - postStart

        return DetectionResult(
            boxes = boxes,
            preprocessMs = preprocessMs,
            inferenceMs = inferenceMs,
            postprocessMs = postprocessMs,
            timeMs = preprocessMs + inferenceMs + postprocessMs,
            inputShape = listOf(1, 3, preResult.shape[2].toInt(), preResult.shape[3].toInt()),
        )
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



class RecognitionEngine(
    private val ortManager: ORTSessionManager,
    private val characterList: List<String>,
) {
    /** Spanish-only CTC classes (null if the alphabet is not the expected one). */
    private val spanishClasses: IntArray? = ScribiaSpanishCharset.allowedClassIndices(characterList)

    /** Name of each allowed class ("" for the CTC blank), in the order used by [CtcFrames]. */
    internal val classChars: Array<String>? =
        spanishClasses?.let { CtcFrames.classChars(characterList, it) }

    data class RecognitionResult(
        val texts: List<Pair<String, Float>>,
        val preprocessMs: Long,
        val inferenceMs: Long,
        val postprocessMs: Long,
        val timeMs: Long,
        val inputShape: List<Int>,
        /** Per-frame probabilities of the Spanish classes, one entry per crop (empty if unrestricted). */
        val frames: List<CtcFrames> = emptyList(),
    )

    fun recognize(crops: List<Mat>): RecognitionResult {
        // Preprocess
        val preStart = System.currentTimeMillis()
        val preResult = RecPreprocessor.preprocessBatch(crops)
        val preprocessMs = System.currentTimeMillis() - preStart

        // Inference
        val infStart = System.currentTimeMillis()
        val (outputData, outputShape) = ortManager.runRecognition(preResult.tensorData, preResult.shape)
        val inferenceMs = System.currentTimeMillis() - infStart

        // PaddleOCR CTC layout: blank + charset + final space class.
        if (
            outputShape.size != 3 ||
            outputShape[0] != crops.size.toLong() ||
            outputShape[2] != characterList.size.toLong() + 1L
        ) {
            throw OCRError.DecodeError("La salida del reconocedor no coincide con el alfabeto descargado.")
        }

        // Postprocess (CTC decode)
        val postStart = System.currentTimeMillis()
        val decoded = CTCDecoder.decode(outputData, outputShape, characterList, spanishClasses)
        val postprocessMs = System.currentTimeMillis() - postStart

        // Keep the probabilities too: the dictionary-aware reader re-decides each word from them.
        val classes = spanishClasses
        val names = classChars
        val frames = if (classes != null && names != null) {
            val steps = outputShape[1].toInt()
            val width = outputShape[2].toInt()
            List(crops.size) { b ->
                CtcFrames.fromModelOutput(outputData, b * steps * width, steps, width, classes, names)
            }
        } else {
            emptyList()
        }

        val inputShape = preResult.shape.map { it.toInt() }
        val timeMs = preprocessMs + inferenceMs + postprocessMs
        return RecognitionResult(
            texts = decoded,
            preprocessMs = preprocessMs,
            inferenceMs = inferenceMs,
            postprocessMs = postprocessMs,
            timeMs = timeMs,
            inputShape = inputShape,
            frames = frames,
        )
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



class KrakenRecognitionEngine(
    private val ortManager: ORTSessionManager,
    private val alphabet: List<String>,
) {
    companion object {
        private const val INPUT_HEIGHT = 96
        private const val HORIZONTAL_PADDING = 16
        private const val MAX_CONTENT_WIDTH = 4096
    }

    fun recognize(crop: Mat): String {
        require(!crop.empty() && crop.cols() > 0 && crop.rows() > 0) { "El recorte manuscrito está vacío." }
        val contentWidth = (crop.cols().toFloat() * INPUT_HEIGHT / crop.rows())
            .toInt().coerceIn(1, MAX_CONTENT_WIDTH)
        val inputWidth = contentWidth + HORIZONTAL_PADDING * 2
        val rgb = Mat()
        val resized = Mat()
        try {
            Imgproc.cvtColor(crop, rgb, Imgproc.COLOR_BGR2RGB)
            Imgproc.resize(
                rgb,
                resized,
                Size(contentWidth.toDouble(), INPUT_HEIGHT.toDouble()),
                0.0,
                0.0,
                Imgproc.INTER_LINEAR
            )
            val pixels = ByteArray(INPUT_HEIGHT * contentWidth * 3)
            resized.get(0, 0, pixels)
            val plane = INPUT_HEIGHT * inputWidth
            // Kraken's pinned export expects inverted RGB in NCHW, with 16px white padding.
            val tensor = FloatArray(3 * plane)
            for (y in 0 until INPUT_HEIGHT) {
                for (x in 0 until contentWidth) {
                    val source = (y * contentWidth + x) * 3
                    val target = y * inputWidth + x + HORIZONTAL_PADDING
                    tensor[target] = 1f - (pixels[source].toInt() and 0xff) / 255f
                    tensor[plane + target] = 1f - (pixels[source + 1].toInt() and 0xff) / 255f
                    tensor[2 * plane + target] = 1f - (pixels[source + 2].toInt() and 0xff) / 255f
                }
            }
            val (output, shape) = ortManager.runRecognition(
                tensor,
                longArrayOf(1L, 3L, INPUT_HEIGHT.toLong(), inputWidth.toLong())
            )
            check(shape.size == 3 && shape[0] == 1L && shape[2] == alphabet.size + 1L) {
                "La salida del modelo Kraken no coincide con el alfabeto descargado."
            }
            return CTCDecoder.decode(output, shape, alphabet).firstOrNull()?.first.orEmpty()
        } finally {
            resized.release()
            rgb.release()
        }
    }
}

// -----------------------------------------------------------------------------

class ORTSessionManager(
    private val context: Context,
    private val config: EngineConfig,
) {
    private var env: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var detInputName: String = "x"
    private var recInputName: String = "x"
    var coldLoadTimeMs: Long = 0
        private set

    fun loadModels(detAssetPath: String, recAssetPath: String) {
        val loadStart = System.currentTimeMillis()
        env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(config.numThreads)
        }
        try {
            val ortEnv = env ?: throw OCRError.ModelLoadFailed("OCR", Exception("Environment not initialized"))
            val detBytes = readModelAsset(detAssetPath)
            val recBytes = readModelAsset(recAssetPath)
            try {
                detSession = ortEnv.createSession(detBytes, opts)
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("detection", t)
            }
            try {
                recSession = ortEnv.createSession(recBytes, opts)
            } catch (t: Throwable) {
                detSession?.close()
                detSession = null
                throw OCRError.ModelLoadFailed("recognition", t)
            }

            detInputName = try {
                detSession!!.inputNames.iterator().next()
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("detection", t)
            }
            recInputName = try {
                recSession!!.inputNames.iterator().next()
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("recognition", t)
            }
            coldLoadTimeMs = System.currentTimeMillis() - loadStart
        } finally {
            opts.close()
        }
    }


    /**
     * Opens the pinned handwriting model files directly from app-private storage.
     * No image or recognition request is sent to a server.
     */
    fun loadModelsFromFiles(detModelPath: String, recModelPath: String) {
        val loadStart = System.currentTimeMillis()
        env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(config.numThreads)
        }
        try {
            val ortEnv = env ?: throw OCRError.ModelLoadFailed("OCR", Exception("Environment not initialized"))
            if (!File(detModelPath).isFile || !File(recModelPath).isFile) {
                throw OCRError.ModelNotFound("Local handwriting models")
            }
            try {
                detSession = ortEnv.createSession(detModelPath, opts)
            } catch (t: Throwable) {
                throw OCRError.ModelLoadFailed("detection", t)
            }
            try {
                recSession = ortEnv.createSession(recModelPath, opts)
            } catch (t: Throwable) {
                detSession?.close()
                detSession = null
                throw OCRError.ModelLoadFailed("recognition", t)
            }
            detInputName = detSession!!.inputNames.iterator().next()
            recInputName = recSession!!.inputNames.iterator().next()
            coldLoadTimeMs = System.currentTimeMillis() - loadStart
        } finally {
            opts.close()
        }
    }

    fun runDetection(input: FloatArray, shape: LongArray): Pair<FloatArray, LongArray> {
        val session = detSession
            ?: throw OCRError.ModelLoadFailed("detection", Exception("Session not initialized"))
        val ortEnv = env
            ?: throw OCRError.ModelLoadFailed("detection", Exception("Environment not initialized"))
        return runSession(ortEnv, session, detInputName, input, shape, "detection")
    }

    fun runRecognition(input: FloatArray, shape: LongArray): Pair<FloatArray, LongArray> {
        val session = recSession
            ?: throw OCRError.ModelLoadFailed("recognition", Exception("Session not initialized"))
        val ortEnv = env
            ?: throw OCRError.ModelLoadFailed("recognition", Exception("Environment not initialized"))
        return runSession(ortEnv, session, recInputName, input, shape, "recognition")
    }

    fun release() {
        try {
            detSession?.close()
        } finally {
            detSession = null
            try {
                recSession?.close()
            } finally {
                recSession = null
                env = null
            }
        }
    }

    private fun readModelAsset(assetPath: String): ByteArray {
        return try {
            context.assets.open(assetPath).use { it.readBytes() }
        } catch (t: Throwable) {
            throw OCRError.ModelNotFound(assetPath, t)
        }
    }

    private fun runSession(
        ortEnv: OrtEnvironment,
        session: OrtSession,
        inputName: String,
        input: FloatArray,
        shape: LongArray,
        modelName: String,
    ): Pair<FloatArray, LongArray> {
        val tensor = try {
            OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(input), shape)
        } catch (t: Throwable) {
            throw OCRError.InferenceFailed(modelName, t)
        }
        val result = try {
            try {
                session.run(mapOf(inputName to tensor))
            } catch (t: Throwable) {
                throw OCRError.InferenceFailed(modelName, t)
            }
        } finally {
            tensor.close()
        }

        return try {
            try {
                val outputName = session.outputNames.iterator().next()
                val ortValue = result.get(outputName)
                    .orElseThrow { Exception("No output tensor found") }
                val outputTensor = ortValue as? OnnxTensor
                    ?: throw Exception("Output is not an ONNX tensor")
                Pair(copyFloatBuffer(outputTensor.floatBuffer), outputTensor.info.shape)
            } catch (t: Throwable) {
                throw OCRError.InferenceFailed(modelName, t)
            }
        } finally {
            result.close()
        }
    }

    private fun copyFloatBuffer(buffer: FloatBuffer): FloatArray {
        val duplicate = buffer.duplicate()
        duplicate.rewind()
        val output = FloatArray(duplicate.remaining())
        duplicate.get(output)
        return output
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



/** A candidate region discarded by the detector post-processing (diagnostics only). */
data class RejectedBox(
    val points: List<PointF>,
    val reason: String,
    val score: Float,
)

data class OCRBox(
    val points: List<PointF>,
) {
    init {
        require(points.size == 4) { "OCRBox must have exactly 4 points, got ${points.size}" }
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.


sealed class OCRError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class ModelNotFound(modelPath: String, cause: Throwable? = null) : OCRError("Model not found: $modelPath", cause)
    class ModelLoadFailed(modelName: String, cause: Throwable) : OCRError("Failed to load $modelName model", cause)
    class ConfigParseFailed(path: String, cause: Throwable? = null) : OCRError("Failed to parse config: $path", cause)
    class InvalidImage : OCRError("Input image is empty or invalid")
    class InferenceFailed(stage: String, cause: Throwable) : OCRError("Inference failed at stage '$stage'", cause)
    class DecodeError(message: String, cause: Throwable? = null) : OCRError(message, cause)
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



object BoxSorter {
    private data class PositionedBox(
        val box: OCRBox,
        val centerX: Float,
        val centerY: Float,
        val height: Float
    )

    fun sortInReadingOrder(boxes: List<OCRBox>): List<OCRBox> {
        if (boxes.size <= 1) return boxes

        val positioned = boxes.map { box ->
            val xs = box.points.map { it.x }
            val ys = box.points.map { it.y }
            PositionedBox(
                box = box,
                centerX = (xs.minOrNull()!! + xs.maxOrNull()!!) / 2f,
                centerY = (ys.minOrNull()!! + ys.maxOrNull()!!) / 2f,
                height = (ys.maxOrNull()!! - ys.minOrNull()!!).coerceAtLeast(1f)
            )
        }.sortedBy { it.centerY }

        // Group detected fragments by their vertical position using each box's
        // own height. A fixed pixel band fails on notebook photos at different scales.
        val rows = mutableListOf<MutableList<PositionedBox>>()
        for (item in positioned) {
            val candidate = rows.mapNotNull { row ->
                val rowCenter = row.map { it.centerY }.average().toFloat()
                val rowHeight = row.map { it.height }.average().toFloat()
                val distance = kotlin.math.abs(item.centerY - rowCenter)
                val tolerance = max(14f, max(item.height, rowHeight) * 0.7f)
                if (distance <= tolerance) row to distance else null
            }.minByOrNull { it.second }?.first

            if (candidate == null) rows.add(mutableListOf(item)) else candidate.add(item)
        }

        return rows
            .sortedBy { row -> row.map { it.centerY }.average() }
            .flatMap { row -> row.sortedBy { it.centerX }.map { it.box } }
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.


object CTCDecoder {
    private const val BLANK_IDX = 0

    /**
     * @param allowedClasses when not null, only these CTC classes (0 = blank) can win the argmax.
     *   Scribia passes the Spanish alphabet so handwriting scribbles are never read as CJK/emoji.
     */
    fun decode(
        output: FloatArray,
        shape: LongArray,
        characterList: List<String>,
        allowedClasses: IntArray? = null
    ): List<Pair<String, Float>> {
        val batchSize = shape[0].toInt()
        val timeSteps = shape[1].toInt()
        val numClasses = shape[2].toInt()

        val results = mutableListOf<Pair<String, Float>>()
        for (b in 0 until batchSize) {
            val baseOffset = b * timeSteps * numClasses

            val indices = IntArray(timeSteps)
            val probs = FloatArray(timeSteps)
            for (t in 0 until timeSteps) {
                val offset = baseOffset + t * numClasses
                var maxIdx = 0
                var maxVal = output[offset]
                if (allowedClasses == null) {
                    for (c in 1 until numClasses) {
                        val v = output[offset + c]
                        if (v > maxVal) {
                            maxVal = v
                            maxIdx = c
                        }
                    }
                } else {
                    for (c in allowedClasses) {
                        if (c <= 0 || c >= numClasses) continue
                        val v = output[offset + c]
                        if (v > maxVal) {
                            maxVal = v
                            maxIdx = c
                        }
                    }
                }
                indices[t] = maxIdx
                probs[t] = maxVal
            }

            val keptProbs = mutableListOf<Float>()
            val sb = StringBuilder()
            var prevIdx = -1
            for (t in 0 until timeSteps) {
                val idx = indices[t]
                if (idx != BLANK_IDX && idx != prevIdx) {
                    val charIdx = idx - 1
                    if (charIdx >= 0 && charIdx < characterList.size) {
                        sb.append(characterList[charIdx])
                        keptProbs.add(probs[t])
                    }
                }
                prevIdx = idx
            }

            val confidence = if (keptProbs.isNotEmpty()) keptProbs.average().toFloat() else 0f
            results.add(Pair(sb.toString(), confidence))
        }
        return results
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



object DBPostProcessor {
    private const val MIN_SIZE_BEFORE_UNCLIP = 3f
    private const val MIN_SIZE_AFTER_UNCLIP = 3f

    fun process(
        pred: FloatArray,
        predShape: LongArray,
        thresh: Float,
        boxThresh: Float,
        unclipRatio: Float,
        maxCandidates: Int,
        useDilation: Boolean,
        scoreMode: String,
        boxType: String,
        originalH: Int,
        originalW: Int,
        rejected: MutableList<RejectedBox>? = null,
    ): List<OCRBox> {
        require(boxType == "quad") { "Only DBPostProcess box_type=quad is supported" }

        val pH = predShape[2].toInt()
        val pW = predShape[3].toInt()
        val scaleX = originalW.toDouble() / pW
        val scaleY = originalH.toDouble() / pH
        val normalizedScoreMode = scoreMode.lowercase()

        val rawProb = Mat(pH, pW, CvType.CV_32FC1)
        val mask = Mat(pH, pW, CvType.CV_8UC1)
        val contours = mutableListOf<MatOfPoint>()
        val hierarchy = Mat()
        var contourMask = mask

        return try {
            rawProb.put(0, 0, pred)
            val threshMat = Mat()
            try {
                Imgproc.threshold(rawProb, threshMat, thresh.toDouble(), 255.0, Imgproc.THRESH_BINARY)
                threshMat.convertTo(mask, CvType.CV_8UC1)
            } finally {
                threshMat.release()
            }

            contourMask = if (useDilation) {
                val kernel = Mat.ones(2, 2, CvType.CV_8UC1)
                try {
                    Mat().also { Imgproc.dilate(mask, it, kernel) }
                } finally {
                    kernel.release()
                }
            } else {
                mask
            }

            Imgproc.findContours(contourMask, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            val boxes = mutableListOf<OCRBox>()
            val numContours = minOf(contours.size, maxCandidates)
            for (index in 0 until numContours) {
                val contour = contours[index]
                val contour2f = MatOfPoint2f(*contour.toArray())
                val rect = try {
                    Imgproc.minAreaRect(contour2f)
                } finally {
                    contour2f.release()
                }
                val sside = minOf(rect.size.width, rect.size.height)
                val rectPoints = Array(4) { Point() }
                rect.points(rectPoints)
                val orderedPoints = QuadGeometry.orderMinAreaRectPoints(rectPoints)
                if (sside < MIN_SIZE_BEFORE_UNCLIP) {
                    rejected?.add(rejectedBox(orderedPoints, "tamaño", 0f, scaleX, scaleY, originalW, originalH))
                    continue
                }
                val score = if (normalizedScoreMode == "slow") {
                    computeBoxScore(rawProb, contour.toList())
                } else {
                    computeBoxScore(rawProb, orderedPoints)
                }
                if (score < boxThresh) {
                    rejected?.add(rejectedBox(orderedPoints, "puntaje", score, scaleX, scaleY, originalW, originalH))
                    continue
                }

                val expandedPts = PolygonUnclip.unclip(orderedPoints, unclipRatio)
                val expandedRect = MatOfPoint2f().let { expanded2f ->
                    try {
                        expanded2f.fromList(expandedPts)
                        Imgproc.minAreaRect(expanded2f)
                    } finally {
                        expanded2f.release()
                    }
                }
                val sside2 = minOf(expandedRect.size.width, expandedRect.size.height)
                if (sside2 < MIN_SIZE_AFTER_UNCLIP) {
                    rejected?.add(rejectedBox(orderedPoints, "tamaño", score, scaleX, scaleY, originalW, originalH))
                    continue
                }

                val expandedBox = Array(4) { Point() }
                expandedRect.points(expandedBox)
                val ePts = QuadGeometry.orderMinAreaRectPoints(expandedBox)
                val scaled = listOf(
                    scalePoint(ePts[0], scaleX, scaleY, originalW, originalH),
                    scalePoint(ePts[1], scaleX, scaleY, originalW, originalH),
                    scalePoint(ePts[2], scaleX, scaleY, originalW, originalH),
                    scalePoint(ePts[3], scaleX, scaleY, originalW, originalH),
                )

                val boxW = kotlin.math.hypot(
                    scaled[1].x - scaled[0].x,
                    scaled[1].y - scaled[0].y,
                )
                val boxH = kotlin.math.hypot(
                    scaled[3].x - scaled[0].x,
                    scaled[3].y - scaled[0].y,
                )
                if (boxW <= 3 || boxH <= 3) {
                    rejected?.add(RejectedBox(scaled, "tamaño", score))
                    continue
                }

                boxes.add(OCRBox(points = scaled))
            }
            boxes
        } finally {
            hierarchy.release()
            if (contourMask !== mask) {
                contourMask.release()
            }
            contours.forEach { it.release() }
            mask.release()
            rawProb.release()
        }
    }

    private fun rejectedBox(
        points: List<Point>,
        reason: String,
        score: Float,
        scaleX: Double,
        scaleY: Double,
        originalW: Int,
        originalH: Int,
    ) = RejectedBox(points.map { scalePoint(it, scaleX, scaleY, originalW, originalH) }, reason, score)

    private fun scalePoint(
        point: Point,
        scaleX: Double,
        scaleY: Double,
        originalW: Int,
        originalH: Int,
    ): PointF {
        return PointF(
            MathUtils.roundHalfToEven(point.x * scaleX).coerceIn(0, originalW).toFloat(),
            MathUtils.roundHalfToEven(point.y * scaleY).coerceIn(0, originalH).toFloat(),
        )
    }

    private fun computeBoxScore(probMap: Mat, points: List<Point>): Float {
        if (points.isEmpty()) return 0f

        val h = probMap.rows()
        val w = probMap.cols()
        val xmin = points.minOf { kotlin.math.floor(it.x).toInt() }.coerceIn(0, w - 1)
        val xmax = points.maxOf { kotlin.math.ceil(it.x).toInt() }.coerceIn(0, w - 1)
        val ymin = points.minOf { kotlin.math.floor(it.y).toInt() }.coerceIn(0, h - 1)
        val ymax = points.maxOf { kotlin.math.ceil(it.y).toInt() }.coerceIn(0, h - 1)

        val mask = Mat(ymax - ymin + 1, xmax - xmin + 1, CvType.CV_8UC1, Scalar(0.0))
        val pts = MatOfPoint().apply {
            fromList(
                points.map { Point((it.x - xmin).toInt().toDouble(), (it.y - ymin).toInt().toDouble()) }
            )
        }
        Imgproc.fillPoly(mask, mutableListOf(pts), Scalar(1.0))

        val roi = probMap.submat(ymin, ymax + 1, xmin, xmax + 1)
        val mean = Core.mean(roi, mask)
        roi.release()
        mask.release()
        pts.release()
        return mean.`val`[0].toFloat()
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



internal object PolygonUnclip {
    private const val EPS = 1e-6
    private const val ARC_TOLERANCE = 0.25

    fun unclip(points: List<Point>, unclipRatio: Float): List<Point> {
        if (points.size < 3) return points

        val signedArea = signedArea(points)
        val area = abs(signedArea)
        val perimeter = perimeter(points)
        if (!area.isFinite() || !perimeter.isFinite() || area <= EPS || perimeter <= EPS) {
            return points
        }

        val distance = area * unclipRatio / perimeter
        if (!distance.isFinite() || distance <= EPS) return points

        val clockwiseInImageCoords = signedArea > 0.0
        val normals = mutableListOf<Point>()
        for (i in points.indices) {
            val start = points[i]
            val end = points[(i + 1) % points.size]
            val dx = end.x - start.x
            val dy = end.y - start.y
            val len = hypot(dx, dy)
            if (!len.isFinite() || len <= EPS) return points

            val normal = if (clockwiseInImageCoords) {
                Point(dy / len, -dx / len)
            } else {
                Point(-dy / len, dx / len)
            }
            normals.add(normal)
        }

        val expanded = mutableListOf<Point>()
        for (i in points.indices) {
            appendRoundJoin(
                output = expanded,
                center = points[i],
                fromNormal = normals[(i - 1 + normals.size) % normals.size],
                toNormal = normals[i],
                distance = distance,
                clockwiseInImageCoords = clockwiseInImageCoords,
            )
        }
        return if (expanded.size >= 3) expanded else points
    }

    private fun appendRoundJoin(
        output: MutableList<Point>,
        center: Point,
        fromNormal: Point,
        toNormal: Point,
        distance: Double,
        clockwiseInImageCoords: Boolean,
    ) {
        var startAngle = atan2(fromNormal.y, fromNormal.x)
        var endAngle = atan2(toNormal.y, toNormal.x)
        if (clockwiseInImageCoords) {
            while (endAngle < startAngle) endAngle += 2.0 * PI
        } else {
            while (endAngle > startAngle) endAngle -= 2.0 * PI
        }

        val sweep = endAngle - startAngle
        val steps = ceil(abs(sweep) / arcStepAngle(distance)).toInt().coerceAtLeast(1)
        for (step in 0..steps) {
            val angle = startAngle + sweep * step.toDouble() / steps.toDouble()
            appendPoint(
                output,
                Point(
                    center.x + cos(angle) * distance,
                    center.y + sin(angle) * distance,
                )
            )
        }
    }

    private fun arcStepAngle(distance: Double): Double {
        val ratio = (1.0 - ARC_TOLERANCE / distance).coerceIn(-1.0, 1.0)
        val step = 2.0 * acos(ratio)
        return if (step.isFinite() && step > EPS) step else PI / 8.0
    }

    private fun appendPoint(output: MutableList<Point>, point: Point) {
        val last = output.lastOrNull()
        if (last == null || hypot(point.x - last.x, point.y - last.y) > EPS) {
            output.add(point)
        }
    }

    private fun signedArea(points: List<Point>): Double {
        var sum = 0.0
        for (i in points.indices) {
            val p1 = points[i]
            val p2 = points[(i + 1) % points.size]
            sum += p1.x * p2.y - p2.x * p1.y
        }
        return sum / 2.0
    }

    private fun perimeter(points: List<Point>): Double {
        var length = 0.0
        for (i in points.indices) {
            val p1 = points[i]
            val p2 = points[(i + 1) % points.size]
            length += hypot(p2.x - p1.x, p2.y - p1.y)
        }
        return length
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



internal object QuadGeometry {
    fun orderMinAreaRectPoints(points: Array<Point>): List<Point> {
        val sorted = points.sortedBy { it.x }
        val topLeft: Point
        val bottomLeft: Point
        if (sorted[1].y > sorted[0].y) {
            topLeft = sorted[0]
            bottomLeft = sorted[1]
        } else {
            topLeft = sorted[1]
            bottomLeft = sorted[0]
        }

        val topRight: Point
        val bottomRight: Point
        if (sorted[3].y > sorted[2].y) {
            topRight = sorted[2]
            bottomRight = sorted[3]
        } else {
            topRight = sorted[3]
            bottomRight = sorted[2]
        }
        return listOf(topLeft, topRight, bottomRight, bottomLeft)
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



object QuadTextCrop {
    private const val VERTICAL_CROP_RATIO = 1.5

    /**
     * @param allowVerticalRotation PaddleOCR rotates crops taller than 1.5x their width.
     *   Handwritten lines are never vertical, so line splitting disables it.
     */
    fun crop(src: Mat, box: OCRBox, allowVerticalRotation: Boolean = true): Mat {
        // Align with PaddleX CropByPolys.get_minarea_rect_crop: recompute minAreaRect
        // from the detected quad before perspective transform.
        val rectPoints = box.points.map { Point(it.x.toDouble(), it.y.toDouble()) }
        val rectInput = MatOfPoint2f()
        rectInput.fromList(rectPoints)
        val boundingBox = Imgproc.minAreaRect(rectInput)
        rectInput.release()

        val boxPoints = Array(4) { Point() }
        boundingBox.points(boxPoints)
        val ordered = QuadGeometry.orderMinAreaRectPoints(boxPoints)

        val widthTop = hypot(ordered[0].x - ordered[1].x, ordered[0].y - ordered[1].y)
        val widthBottom = hypot(ordered[2].x - ordered[3].x, ordered[2].y - ordered[3].y)
        val heightLeft = hypot(ordered[0].x - ordered[3].x, ordered[0].y - ordered[3].y)
        val heightRight = hypot(ordered[1].x - ordered[2].x, ordered[1].y - ordered[2].y)

        val dstW = max(widthTop, widthBottom).toInt().coerceAtLeast(1)
        val dstH = max(heightLeft, heightRight).toInt().coerceAtLeast(1)

        val srcPts = MatOfPoint2f()
        srcPts.fromList(ordered)
        val dstPts = MatOfPoint2f()
        dstPts.fromList(
            listOf(
                Point(0.0, 0.0),
                Point(dstW.toDouble(), 0.0),
                Point(dstW.toDouble(), dstH.toDouble()),
                Point(0.0, dstH.toDouble()),
            )
        )
        val m = Imgproc.getPerspectiveTransform(srcPts, dstPts)
        srcPts.release()
        dstPts.release()

        val dst = Mat(dstH, dstW, CvType.CV_8UC3)
        Imgproc.warpPerspective(
            src,
            dst,
            m,
            Size(dstW.toDouble(), dstH.toDouble()),
            Imgproc.INTER_CUBIC,
            Core.BORDER_REPLICATE,
        )
        m.release()

        if (allowVerticalRotation && dst.rows().toDouble() / dst.cols() >= VERTICAL_CROP_RATIO) {
            val rotated = Mat()
            Core.rotate(dst, rotated, Core.ROTATE_90_COUNTERCLOCKWISE)
            dst.release()
            return rotated
        }
        return dst
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



data class DetPreprocessResult(
    val tensorData: FloatArray,
    val shape: LongArray,
    val originalH: Int,
    val originalW: Int,
)

object DetPreprocessor {
    private val mean = doubleArrayOf(0.485, 0.456, 0.406)
    private val std = doubleArrayOf(0.229, 0.224, 0.225)
    private const val scale = 1.0 / 255.0

    fun preprocess(
        bitmap: Bitmap,
        limitSideLen: Int,
        limitType: String,
        maxSideLimit: Int,
        imgMode: String,
    ): DetPreprocessResult {
        val src = BitmapUtils.bitmapToBGRMat(bitmap)
        return try {
            preprocess(src, limitSideLen, limitType, maxSideLimit, imgMode)
        } finally {
            src.release()
        }
    }

    fun preprocess(
        src: Mat,
        limitSideLen: Int,
        limitType: String,
        maxSideLimit: Int,
        imgMode: String,
    ): DetPreprocessResult {
        val originalH = src.rows()
        val originalW = src.cols()
        val input = if (imgMode.uppercase() == "RGB") {
            Mat().also { Imgproc.cvtColor(src, it, Imgproc.COLOR_BGR2RGB) }
        } else {
            src
        }

        val resized = ImageUtils.resizeToMultipleOf32(input, limitSideLen, limitType, maxSideLimit)
        if (input !== src) input.release()

        val h = resized.rows()
        val w = resized.cols()
        val floatMat = Mat(h, w, CvType.CV_32FC3)
        resized.convertTo(floatMat, CvType.CV_32F)

        val channels = mutableListOf<Mat>()
        Core.split(floatMat, channels)
        for (c in 0..2) {
            Core.multiply(channels[c], Scalar(scale), channels[c])
            Core.subtract(channels[c], Scalar(mean[c]), channels[c])
            Core.divide(channels[c], Scalar(std[c]), channels[c])
        }
        resized.release()
        floatMat.release()

        val channelSize = h * w
        val tensorData = FloatArray(3 * channelSize)
        for (c in 0..2) {
            val chan = channels[c]
            val buf = FloatArray(channelSize)
            chan.get(0, 0, buf)
            System.arraycopy(buf, 0, tensorData, c * channelSize, channelSize)
            chan.release()
        }

        return DetPreprocessResult(
            tensorData = tensorData,
            shape = longArrayOf(1, 3, h.toLong(), w.toLong()),
            originalH = originalH,
            originalW = originalW,
        )
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



data class RecPreprocessResult(
    val tensorData: FloatArray,
    val shape: LongArray,
)

object RecPreprocessor {
    private const val FIXED_HEIGHT = 48
    private const val MAX_IMG_W = 3200

    /** PaddleOCR always feeds the recognizer at least 320 px of width (base shape 3x48x320). */
    private const val MIN_IMG_W = 320

    fun preprocessBatch(crops: List<Mat>): RecPreprocessResult {
        // Resize to fixed height while preserving aspect ratio. The crop stays in BGR order:
        // PaddleOCR recognizers are trained and run on BGR images (cv2.imread). Swapping to RGB
        // changed how ink colour and shadows look to the network compared with training.
        val resizedMats = mutableListOf<Mat>()
        for (crop in crops) {
            val h = crop.rows()
            val w = crop.cols()
            val aspectRatio = if (h > 0) w.toDouble() / h else 1.0
            val newW = ceil(FIXED_HEIGHT * aspectRatio).toInt().coerceIn(1, MAX_IMG_W)
            val dst = Mat()
            Imgproc.resize(crop, dst, Size(newW.toDouble(), FIXED_HEIGHT.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
            resizedMats.add(dst)
        }

        // Convert to float and normalize: (x / 255 - 0.5) / 0.5 = x / 127.5 - 1
        val floatMats = mutableListOf<Mat>()
        for (mat in resizedMats) {
            val floatMat = Mat(mat.rows(), mat.cols(), CvType.CV_32FC3)
            mat.convertTo(floatMat, CvType.CV_32F)
            // Use Scalar with all 3 channels set — single-value Scalar only sets val[0]!
            Core.divide(floatMat, org.opencv.core.Scalar(127.5, 127.5, 127.5), floatMat)
            Core.subtract(floatMat, org.opencv.core.Scalar(1.0, 1.0, 1.0), floatMat)

            floatMats.add(floatMat)
            mat.release()  // Release resized mat
        }
        resizedMats.clear()

        val contentMaxW = floatMats.maxOf { it.cols() }
        // PaddleOCR PP-OCRv6 expects the recognition width padded to a multiple of 32, and never
        // narrower than 320 px (short words were previously fed in a much narrower tensor).
        // Values outside the crop stay at zero after normalization (mid-grey).
        val paddedWidth = (((maxOf(contentMaxW, MIN_IMG_W) + 31) / 32) * 32).coerceAtMost(MAX_IMG_W)
        val n = floatMats.size

        val paddedMats = mutableListOf<Mat>()
        for (mat in floatMats) {
            if (mat.cols() == paddedWidth) {
                paddedMats.add(mat)
            } else {
                val padded = Mat(FIXED_HEIGHT, paddedWidth, CvType.CV_32FC3, org.opencv.core.Scalar(0.0))
                val roi = padded.submat(0, FIXED_HEIGHT, 0, mat.cols())
                mat.copyTo(roi)
                roi.release()
                mat.release()
                paddedMats.add(padded)
            }
        }
        floatMats.clear()

        // Build tensor data
        val channelSize = FIXED_HEIGHT * paddedWidth
        val tensorData = FloatArray(n * 3 * channelSize)
        for (b in 0 until n) {
            val mat = paddedMats[b]
            val channels = mutableListOf<Mat>()
            Core.split(mat, channels)
            for (c in 0..2) {
                val buf = FloatArray(channelSize)
                channels[c].get(0, 0, buf)
                System.arraycopy(buf, 0, tensorData, (b * 3 + c) * channelSize, channelSize)
                channels[c].release()
            }
            mat.release()
        }
        paddedMats.clear()

        return RecPreprocessResult(
            tensorData = tensorData,
            shape = longArrayOf(n.toLong(), 3, FIXED_HEIGHT.toLong(), paddedWidth.toLong()),
        )
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



object BitmapUtils {

    fun imdecodeBGR(imageBytes: ByteArray): Mat {
        val encoded = MatOfByte(*imageBytes)
        return try {
            Imgcodecs.imdecode(encoded, Imgcodecs.IMREAD_COLOR)
        } finally {
            encoded.release()
        }
    }

    fun bitmapToBGRMat(bitmap: Bitmap): Mat {
        return bitmapToMat(bitmap, Imgproc.COLOR_RGBA2BGR)
    }

    fun bitmapToRGBMat(bitmap: Bitmap): Mat {
        return bitmapToMat(bitmap, Imgproc.COLOR_RGBA2RGB)
    }

    fun bgrMatToBitmap(mat: Mat): Bitmap {
        val rgba = Mat()
        return try {
            Imgproc.cvtColor(mat, rgba, Imgproc.COLOR_BGR2RGBA)
            Bitmap.createBitmap(rgba.cols(), rgba.rows(), Bitmap.Config.ARGB_8888).also { bitmap ->
                Utils.matToBitmap(rgba, bitmap)
            }
        } finally {
            rgba.release()
        }
    }

    private fun bitmapToMat(bitmap: Bitmap, colorConversionCode: Int): Mat {
        val bmp = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val rgba = Mat(bmp.height, bmp.width, CvType.CV_8UC4)
        val dst = Mat()
        return try {
            Utils.bitmapToMat(bmp, rgba)
            Imgproc.cvtColor(rgba, dst, colorConversionCode)
            dst
        } catch (t: Throwable) {
            dst.release()
            throw t
        } finally {
            bmp.recycle()
            rgba.release()
        }
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



object ImageUtils {

    fun resizeToMultipleOf32(
        src: Mat,
        limitSideLen: Int,
        limitType: String,
        maxSideLimit: Int,
    ): Mat {
        val h = src.rows()
        val w = src.cols()
        var ratio = when (limitType.lowercase()) {
            "max" -> if (maxOf(h, w) > limitSideLen) limitSideLen.toDouble() / maxOf(h, w) else 1.0
            "min" -> if (minOf(h, w) < limitSideLen) limitSideLen.toDouble() / minOf(h, w) else 1.0
            "resize_long" -> limitSideLen.toDouble() / maxOf(h, w)
            else -> throw IllegalArgumentException("Unsupported det limit type: $limitType")
        }

        var newH = (h * ratio).toInt()
        var newW = (w * ratio).toInt()
        if (maxOf(newH, newW) > maxSideLimit) {
            ratio = maxSideLimit.toDouble() / maxOf(newH, newW)
            newH = (newH * ratio).toInt()
            newW = (newW * ratio).toInt()
        }

        // DocScanner's PP-OCRv5 detector scales the long side to 960,
        // then floors each dimension to a multiple of 32.
        newH = maxOf((newH / 32) * 32, 32)
        newW = maxOf((newW / 32) * 32, 32)
        val dst = Mat()
        Imgproc.resize(src, dst, Size(newW.toDouble(), newH.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)
        return dst
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



object MathUtils {

    fun roundHalfToEven(value: Double): Int {
        val floored = floor(value)
        val diff = value - floored
        return when {
            diff < 0.5 -> floored.toInt()
            diff > 0.5 -> floored.toInt() + 1
            floored.toInt() % 2 == 0 -> floored.toInt()
            else -> floored.toInt() + 1
        }
    }
}

// -----------------------------------------------------------------------------

// Copyright (c) 2026 PaddlePaddle Authors. All Rights Reserved.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.



object OpenCVUtils {

    @Volatile
    private var initialized = false

    @Volatile
    var initializationError: String? = null
        private set

    @Synchronized
    fun init(context: Context): Boolean {
        if (initialized) return true

        return try {
            // QuickBird's Android artifact provides OpenCVLoader.initDebug(), which loads
            // the packaged JNI library and runs OpenCV's native initialization routine.
            initialized = OpenCVLoader.initDebug()
            if (initialized) {
                // Touch the native API so a partially loaded library cannot be reported
                // as ready when its JNI bindings are not usable.
                Core.getBuildInformation()
                initializationError = null
                Log.i("OpenCVUtils", "OpenCV loaded successfully.")
            } else {
                initializationError =
                    "OpenCVLoader.initDebug() devolvió false. Comprueba que libopencv_java4.so esté empaquetada para arm64-v8a."
                Log.e("OpenCVUtils", initializationError ?: "OpenCV initialization failed.")
            }
            initialized
        } catch (failure: Throwable) {
            initialized = false
            initializationError =
                "${failure.javaClass.simpleName}: ${failure.message ?: "sin detalles"}"
            Log.e("OpenCVUtils", "Failed to initialize OpenCV", failure)
            false
        }
    }
}