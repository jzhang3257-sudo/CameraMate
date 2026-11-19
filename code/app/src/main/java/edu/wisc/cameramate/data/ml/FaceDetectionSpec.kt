/* Generated with the assistance of DeepSeek */
package edu.wisc.cameramate.data.ml

/**
 * Everything that changes when the on-device face detector is replaced. To ship a new YuNet export:
 * put the .onnx file in `app/src/main/assets`, add a spec below, and point [CURRENT] at it.
 *
 * The 2023mar export has a fixed 640 x 640 BGR input and twelve stride outputs. Keep [inputSize]
 * at 640 unless the model metadata is checked again; [FaceDetector] validates the shape on load.
 */
data class FaceDetectionSpec(
    val asset: String,
    val inputName: String,
    val inputSize: Int,
    val scoreThreshold: Float,
    val nmsThreshold: Float,
    val modelVersion: String
) {
    init {
        require(asset.isNotBlank() && inputName.isNotBlank() && modelVersion.isNotBlank()) { "Invalid face detection spec." }
        require(inputSize > 0 && inputSize % 32 == 0) { "Face detector input must be a multiple of 32." }
        require(scoreThreshold in 0f..1f && nmsThreshold in 0f..1f) { "Face detector thresholds must be in 0..1." }
    }

    companion object {
        /** YuNet 2023mar from the OpenCV Zoo (MIT); SHA-256 in THIRD_PARTY_NOTICES.md. */
        val YUNET_2023MAR = FaceDetectionSpec(
            asset = "face_detection_yunet_2023mar.onnx",
            inputName = "input",
            inputSize = 640,
            scoreThreshold = 0.6f,
            nmsThreshold = 0.3f,
            modelVersion = "yunet-2023mar"
        )

        /** The detector the app ships with. */
        val CURRENT = YUNET_2023MAR
    }
}
