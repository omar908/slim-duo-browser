package com.squirrelly.slimbrowser.privacy

enum class FilterLoadStage { READING, VALIDATING, RESTORING, COMPILING, SAVING, READY }
data class FilterLoadProgress(val stage: FilterLoadStage = FilterLoadStage.READING, val completed: Int = 0, val total: Int = 0)
data class FilterStartupTimings(val readMs: Long = 0, val validationMs: Long = 0,
    val compilationMs: Long = 0, val restoreMs: Long = 0, val saveMs: Long = 0, val totalMs: Long = 0, val restored: Boolean = false)
