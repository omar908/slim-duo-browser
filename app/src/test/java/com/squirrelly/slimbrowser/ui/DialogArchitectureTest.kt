package com.squirrelly.slimbrowser.ui

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Centralize construction without treating content-host sheets as popup dialogs. */
class DialogArchitectureTest {
    @Test fun contentHostPathsDoNotUsePopupStyling() {
        val sources = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        for ((file, method) in listOf("MainActivity.kt" to "showModuleSheet", "SettingsContent.kt" to "showSiteControls",
            "HistoryActivity.kt" to "showDomainDetails")) {
            val code = File(sources, "com/squirrelly/slimbrowser/ui/$file").readText().replace("\r\n", "\n")
            val body = code.substringAfter("private fun $method(").substringBefore("\n    }")
            assertTrue("$method must retain the content-host sheet", body.contains("moduleContentSheetDialog("))
            assertFalse("$method must not inherit popup chrome", body.contains("moduleSheetDialog(") || body.contains("moduleAlertBuilder("))
        }
    }
    @Test fun productionDialogsUseSharedFactories() {
        val sources = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
            ?: error("Cannot locate app sources")
        val directConstructor = Regex("\\b(?:AlertDialog\\s*\\.\\s*Builder|MaterialAlertDialogBuilder|BottomSheetDialog)\\s*\\(")
        val bypasses = sources.walkTopDown().filter { it.extension == "kt" && it.name != "ModuleMaterialTheme.kt" }
            .filter { directConstructor.containsMatchIn(it.readText()) }.map { it.relativeTo(sources).path }.toList()
        assertEquals("Use shared alert/popup factories; content hosts use moduleContentSheetDialog without the popup overlay", emptyList<String>(), bypasses)
    }
}
