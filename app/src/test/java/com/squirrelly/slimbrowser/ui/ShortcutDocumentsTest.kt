package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.testutil.awaitMainCondition
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class ShortcutDocumentsTest {
    @Test fun filePickersPreviewBeforeMergeAndExportAValidSnapshot() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).create()
        val activity=controller.get()
        activity.getSharedPreferences("page_shortcuts",0).edit().clear().commit()
        val store=ShortcutStore(activity)
        val state=ViewModelProvider(activity)[ShortcutTransferState::class.java]
        val documents=ShortcutDocuments(activity,{state},{store},{false})
        controller.start().resume().visible()
        try {
            val file=File(activity.cacheDir,"shortcut-import.json")
            file.writeText(ShortcutJson.encode("fixture",listOf(SavedShortcut("a","Search","https://example.test/?q={query}",true,ShortcutKind.SEARCH))))
            documents.importFile()
            val request=shadowOf(activity).nextStartedActivityForResult
            assertEquals(Intent.ACTION_OPEN_DOCUMENT,request.intent.action)
            activity.activityResultRegistry.dispatchResult(request.requestCode,Activity.RESULT_OK,Intent().setData(Uri.fromFile(file)))
            awaitMainCondition{!state.ui.value.busy}
            assertNotNull(state.ui.value.preview)
            assertTrue(store.shortcuts.value.isEmpty())
            state.confirm(store)
            awaitMainCondition{!state.ui.value.busy}
            assertEquals(1,state.ui.value.imported)
            assertTrue(store.shortcuts.value.single().pinned)
            documents.exportFile()
            val export=shadowOf(activity).nextStartedActivityForResult
            assertEquals(Intent.ACTION_CREATE_DOCUMENT,export.intent.action)
            assertEquals("application/json",export.intent.type)
            val output=java.io.ByteArrayOutputStream()
            val destination=Uri.parse("content://shortcut-test/export.json")
            shadowOf(activity.contentResolver).registerOutputStream(destination,output)
            activity.activityResultRegistry.dispatchResult(export.requestCode,Activity.RESULT_OK,Intent().setData(destination))
            awaitMainCondition{!state.ui.value.busy}
            assertEquals(R.string.shortcut_file_exported,state.ui.value.notice)
            assertEquals("Search",ShortcutJson.decode(output.toString("UTF-8")).entries.single().title)
            documents.importFile()
            val cancel=shadowOf(activity).nextStartedActivityForResult
            activity.activityResultRegistry.dispatchResult(cancel.requestCode,Activity.RESULT_CANCELED,null)
            assertFalse(state.ui.value.busy)
            assertEquals(1,store.shortcuts.value.size)
        } finally {controller.pause().stop().destroy()}
    }
    @Test fun invalidFilesCannotWriteAndIncognitoCannotLaunchEitherPicker() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).create()
        val activity=controller.get()
        activity.getSharedPreferences("page_shortcuts",0).edit().clear().commit()
        val store=ShortcutStore(activity)
        val state=ViewModelProvider(activity)[ShortcutTransferState::class.java]
        val documents=ShortcutDocuments(activity,{state},{store},{true})
        controller.start().resume().visible()
        try {
            documents.importFile();documents.exportFile()
            assertNull(shadowOf(activity).nextStartedActivityForResult)
            assertFalse(state.ui.value.busy)
            val bad=File(activity.cacheDir,"shortcut-bad.json").apply{writeText("not json")}
            state.begin();state.read(activity.applicationContext,Uri.fromFile(bad))
            awaitMainCondition{!state.ui.value.busy}
            assertEquals(R.string.shortcut_file_import_failed,state.ui.value.notice)
            assertNull(state.ui.value.preview)
            assertTrue(store.shortcuts.value.isEmpty())
        } finally {controller.pause().stop().destroy()}
    }
}
