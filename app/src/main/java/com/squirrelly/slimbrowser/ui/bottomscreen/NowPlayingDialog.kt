package com.squirrelly.slimbrowser.ui.bottomscreen

import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import com.squirrelly.slimbrowser.R

@Composable
internal fun NowPlayingDialog(
    inspect: ((NowPlayingPage?) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    search: (NowPlayingSuggestion) -> Unit
) {
    val anchor = LocalView.current
    val dismiss = rememberUpdatedState(onDismiss)
    val submit = rememberUpdatedState(search)
    DisposableEffect(anchor) {
        var disposed = false
        var dialog: AlertDialog? = null
        inspect { page ->
            if (!disposed && anchor.isAttachedToWindow) {
                val context = moduleAlertBuilder(anchor.context).context
                val suggestions = page?.let(NowPlaying::suggestions).orEmpty()
                val padding = (16 * context.resources.displayMetrics.density).toInt()
                val content = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(padding, padding, padding, padding)
                }
                content.addView(TextView(context).apply {
                    setTextColor(android.graphics.Color.WHITE)
                    text = context.getString(if (page?.playing == true) R.string.tracker_now_playing_active
                        else R.string.tracker_now_playing_page)
                })
                val editor = TrackerInlineEditText(context).apply {
                    setTextColor(android.graphics.Color.WHITE)
                    setOutline(android.graphics.Color.LTGRAY)
                    contentDescription = context.getString(R.string.shortcut_tracker_title_query)
                    setText(suggestions.firstOrNull()?.title.orEmpty())
                    setSelection(length())
                }
                content.addView(editor, LinearLayout.LayoutParams(-1, (56 * context.resources.displayMetrics.density).toInt()))
                suggestions.forEach { suggestion ->
                    content.addView(androidx.appcompat.widget.AppCompatButton(context).apply {
                        text = suggestion.title
                        setOnClickListener { editor.setText(suggestion.title); editor.setSelection(editor.length()) }
                    })
                }
                val episode = suggestions.firstOrNull()?.episode
                if (episode != null) content.addView(TextView(context).apply {
                    setTextColor(android.graphics.Color.WHITE)
                    text = context.getString(R.string.tracker_now_playing_episode, episode)
                })
                fun searchTitle() {
                    val title = editor.text.toString().trim().take(64)
                    if (title.isEmpty()) {
                        editor.error = context.getString(R.string.shortcut_tracker_title_query)
                    } else {
                        submit.value(NowPlayingSuggestion(title, episode))
                        dialog?.dismiss()
                    }
                }
                dialog = showTrackerDialog(anchor, moduleAlertBuilder(anchor.context)
                    .setTitle(R.string.tracker_now_playing)
                    .setView(content)
                    .setNegativeButton(android.R.string.cancel) { _, _ -> dismiss.value() }
                    .setPositiveButton(R.string.shortcut_search_tab, null))
                dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { searchTitle() }
                dialog?.setOnCancelListener { dismiss.value() }
                editor.setOnEditorActionListener { _, action, _ ->
                    if (action == EditorInfo.IME_ACTION_SEARCH) { searchTitle(); true } else false
                }
            }
        }
        onDispose { disposed = true; dialog?.dismiss() }
    }
}
