/* Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui.viewmodel

/** Which model explains a score (T-33): Gemma on the phone, or Gemini in the cloud after the user chose it. */
enum class AiEngine { DEVICE, CLOUD }

/** Where the AI explanation of the current score is (T-33). */
sealed interface AiExplainState {
    data object Idle : AiExplainState

    data class Downloading(val bytes: Long, val total: Long) : AiExplainState {
        val percent: Int get() = if (total <= 0) 0 else (bytes * 100 / total).toInt()
    }

    data class Verifying(val percent: Int) : AiExplainState

    data class Thinking(val cloud: Boolean) : AiExplainState

    data class Tips(val tips: List<String>) : AiExplainState

    data class Failed(val message: String) : AiExplainState

    /** True while a download, check or answer is running and the button cancels it. */
    val busy: Boolean get() = this is Downloading || this is Verifying || this is Thinking
}
