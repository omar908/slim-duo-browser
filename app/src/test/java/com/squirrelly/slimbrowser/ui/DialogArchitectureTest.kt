package com.squirrelly.slimbrowser.ui

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Prevent new call sites from bypassing the shared palette/constructor again. */
class DialogArchitectureTest {
    @Test fun productionDialogsUseSharedFactories() {
        val sources = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
            ?: error("Cannot locate app sources")
        val directConstructor = Regex("\\b(?:AlertDialog\\s*\\.\\s*Builder|MaterialAlertDialogBuilder|BottomSheetDialog)\\s*\\(")
        val bypasses = sources.walkTopDown().filter { it.extension == "kt" && it.name != "ModuleMaterialTheme.kt" }
            .filter { directConstructor.containsMatchIn(it.readText()) }.map { it.relativeTo(sources).path }.toList()
        assertEquals("Construct dialogs through moduleAlertBuilder/moduleSheetDialog and use their content context", emptyList<String>(), bypasses)
    }
}
