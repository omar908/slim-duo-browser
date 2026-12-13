package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.squirrelly.slimbrowser.R

internal data class ShortcutTransferUi(val busy: Boolean = false, val preview: ShortcutCollection? = null,
    val notice: Int? = null, val imported: Int? = null)

internal class ShortcutTransferState : ViewModel() {
    private val updates = MutableStateFlow(ShortcutTransferUi())
    val ui = updates.asStateFlow()
    private var exporting: Pair<String, List<SavedShortcut>>? = null
    fun begin(): Boolean {
        if (updates.value.busy) return false
        updates.value = ShortcutTransferUi(busy = true)
        return true
    }
    fun prepareExport(store: ShortcutStore): Boolean {
        if (!begin()) return false
        return try { exporting = store.collectionId to store.shortcuts.value.toList(); true }
        catch (_: Exception) { fail(R.string.shortcut_file_export_failed); false }
    }
    fun cancel() { exporting = null; updates.value = ShortcutTransferUi() }
    fun fail(message: Int) { exporting = null; updates.value = ShortcutTransferUi(notice = message) }
    fun read(context: Context, uri: Uri?) {
        if (uri == null) { cancel(); return }
        updates.value = ShortcutTransferUi(busy = true)
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { ShortcutJson.decode(ShortcutJson.read(it)) }
                        ?: error("No input stream")
                }
                updates.value = ShortcutTransferUi(preview = parsed)
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                fail(R.string.shortcut_file_import_failed)
            }
        }
    }
    fun write(context: Context, uri: Uri?) {
        val snapshot = exporting
        exporting = null
        if (uri == null) { cancel(); return }
        if (snapshot == null) { fail(R.string.shortcut_file_export_failed); return }
        updates.value = ShortcutTransferUi(busy = true)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val text = ShortcutJson.encode(snapshot.first, snapshot.second)
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                        ?: error("No output stream")
                }
                updates.value = ShortcutTransferUi(notice = R.string.shortcut_file_exported)
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                fail(R.string.shortcut_file_export_failed)
            }
        }
    }
    fun confirm(store: ShortcutStore) {
        if (updates.value.busy) return
        val collection = updates.value.preview ?: return
        updates.value = updates.value.copy(busy = true)
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { store.importCollection(collection) }
                updates.value = ShortcutTransferUi(imported = result.additions.size)
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                fail(R.string.shortcut_file_save_failed)
            }
        }
    }
}

/** Registered with the Activity before STARTED; usable by either display's module host. */
internal class ShortcutDocuments(activity: ComponentActivity, private val state: () -> ShortcutTransferState,
    private val store: () -> ShortcutStore, private val incognito: () -> Boolean) {
    val transfer get() = state()
    private val importer = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (incognito()) state().cancel() else state().read(activity.applicationContext, uri)
    }
    private val exporter = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (incognito()) state().cancel() else state().write(activity.applicationContext, uri)
    }
    fun importFile() {
        if (incognito() || !state().begin()) return
        try { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
        catch (_: Exception) { state().fail(R.string.shortcut_file_picker_failed) }
    }
    fun exportFile() {
        if (incognito() || !state().prepareExport(store())) return
        try { exporter.launch("slim-duo-shortcuts.json") }
        catch (_: Exception) { state().fail(R.string.shortcut_file_picker_failed) }
    }
}
