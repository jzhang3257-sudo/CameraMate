/* T-16 (#9): photo-handling disclosure text. Generated with the assistance of Anthropic Claude */
package edu.wisc.cameramate.ui

/**
 * Single source for how CameraMate explains photo handling before analysis (AC-01, US-08).
 * Retention facts verified 2026-11-08:
 *  - OpenRouter does not store prompt/response content unless the account opts in to logging
 *    (https://openrouter.ai/blog/insights/zero-data-retention/).
 *  - Google, the Gemini provider, may keep requests for a limited time under its own terms
 *    (e.g. abuse monitoring); see https://openrouter.ai/docs/guides/privacy/provider-logging.
 */
object PhotoHandlingText {
    const val COMPOSE_TITLE = "AI Compose uses the cloud"

    const val COMPOSE_MESSAGE =
        "One snapshot of your camera preview will leave this phone and be sent to OpenRouter " +
            "and Google Gemini for analysis. CameraMate does not save it as a photo. OpenRouter " +
            "does not keep the image by default, but Google may keep it for a limited time under " +
            "its own terms (for example, abuse monitoring). Continue?"

    const val SETTINGS_MESSAGE =
        "On-device scoring does not upload or save frames. Photos stay in app storage until you " +
            "choose Save to Photos. AI Compose is off by default and asks before uploading one " +
            "preview frame to OpenRouter and Google Gemini. OpenRouter does not keep it by default; " +
            "Google may keep it for a limited time under its own terms. AI Beautify sends one preview " +
            "to fal.ai when you tap it and downloads the edited image to this phone; the original is " +
            "never changed."
}
