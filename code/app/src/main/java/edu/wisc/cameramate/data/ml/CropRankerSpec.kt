/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.data.ml

import edu.wisc.cameramate.domain.logic.ShotScoring

/**
 * Everything that changes when a crop-ranking model ("one resized crop in, one score out") is retrained or
 * replaced. To ship a new model of this type: put the .onnx file in `app/src/main/assets`, add a spec below,
 * and point [CURRENT] at it. No other code changes are needed.
 *
 * @param asset file name inside `app/src/main/assets`.
 * @param inputName ONNX input tensor name; the input must be float NCHW `[N, 3, inputSize, inputSize]`.
 * @param inputSize square side each crop is resized to (no padding), matching training.
 * @param mean per-channel RGB mean on the 0-1 scale, matching training normalization.
 * @param std per-channel RGB standard deviation on the 0-1 scale.
 * @param calibration output-scale constants; check them against the new model's score range.
 */
data class CropRankerSpec(
    val asset: String,
    val inputName: String,
    val inputSize: Int,
    val mean: List<Float>,
    val std: List<Float>,
    val calibration: ShotScoring.Calibration
) {
    init {
        require(inputSize > 0 && mean.size == 3 && std.size == 3 && std.all { it > 0f }) { "Invalid model spec." }
    }

    companion object {
        /**
         * FrameSense MobileNetV3-Small baseline trained on GAICv2 (exported by `framesense/scripts/export.py`).
         * Outputs GAIC mean-opinion scores (1-5); observed range ~1.6 (black frame) to ~3.5. Training pairs
         * used a 0.3 score gap, so gains under 0.15 are treated as noise.
         */
        val FRAMESENSE_BASELINE = CropRankerSpec(
            asset = "framesense_composition_ranker.onnx",
            inputName = "image",
            inputSize = 224,
            mean = listOf(0.485f, 0.456f, 0.406f),
            std = listOf(0.229f, 0.224f, 0.225f),
            calibration = ShotScoring.Calibration(
                modelVersion = "framesense-mnv3s-baseline-1",
                // Tuned on 177 SPAQ smartphone photos against human scores (testset/scoring/tune.py).
                rawLow = 1.8,
                rawHigh = 3.75,
                minGain = 0.4,
                framingPenaltyPerPoint = 2.0
            )
        )

        /** The model the app ships with. */
        val CURRENT = FRAMESENSE_BASELINE
    }
}
