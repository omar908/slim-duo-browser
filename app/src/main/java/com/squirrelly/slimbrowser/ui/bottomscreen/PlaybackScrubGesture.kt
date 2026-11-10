package com.squirrelly.slimbrowser.ui.bottomscreen

internal class PlaybackScrubGesture(x: Float, private val startY: Float, private val threshold: Float) {
    var position = x.coerceIn(0f, 1f)
        private set
    var fine = false
        private set
    private var lastX = x

    fun move(x: Float, y: Float) {
        val nextFine = y - startY >= threshold * if (fine) 0.75f else 1f
        if (nextFine == fine) {
            val scale = if (fine) 0.1f else 1f
            position = (position + (x - lastX) * scale).coerceIn(0f, 1f)
        }
        fine = nextFine
        lastX = x
    }
}
