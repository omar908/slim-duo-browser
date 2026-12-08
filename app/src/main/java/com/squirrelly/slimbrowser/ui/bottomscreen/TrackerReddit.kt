package com.squirrelly.slimbrowser.ui.bottomscreen

import android.graphics.Color
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltipBox
import androidx.compose.material3.PlainTooltipState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.squirrelly.slimbrowser.R
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.coroutines.launch

internal fun trackerDiscussionEpisode(anime: TrackedAnime, detected: Int?): Int =
    (detected?.takeIf { it > 0 } ?: anime.watched.takeIf { it > 0 } ?: 1)
        .let { if (anime.total > 0) it.coerceAtMost(anime.total) else it }

// Search is deliberate: a MAL ID does not identify a Reddit thread, and episode numbering can differ.
internal fun trackerRedditUrl(anime: TrackedAnime, episode: Int): String {
    require(episode > 0 && (anime.total <= 0 || episode <= anime.total))
    // Prefer the on-device successful plain query. Exact title phrases and a required flair
    // can exclude threads whose title or tagging differs from MAL's metadata.
    val title = anime.title.trim().replace(Regex("\\s+"), " ")
    return "https://www.reddit.com/r/anime/search/".toHttpUrl().newBuilder()
        .addQueryParameter("q", "$title episode $episode discussion")
        .addQueryParameter("restrict_sr", "on")
        .addQueryParameter("sort", "relevance")
        .addQueryParameter("t", "all").build().toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackerRedditButton(anime: TrackedAnime, detected: Int? = null,
                                 open: (String) -> Unit) {
    val anchor = LocalView.current
    TrackerActionButton(stringResource(R.string.tracker_reddit), onClick = {
        showTrackerReddit(anchor, anime, detected, open)
    }) { Icon(painterResource(R.drawable.ic_reddit), null, Modifier.size(28.dp)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackerActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit,
                                 content: @Composable () -> Unit) {
    val tooltip = remember { PlainTooltipState() }
    val scope = rememberCoroutineScope()
    val action = {
        scope.launch { tooltip.dismiss() }
        onClick()
    }
    val (interaction, pressed) = rememberModuleButtonFeedback()
    PlainTooltipBox(tooltip = { Text(label) }, tooltipState = tooltip, containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        IconButton(onClick = action, enabled = enabled, interactionSource = interaction,
            modifier = Modifier.tooltipAnchor().size(48.dp).moduleImmediateFeedback(interaction)
                .then(Modifier.semantics { contentDescription = label }),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (pressed) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)) {
            content()
        }
    }
}

internal fun showTrackerReddit(anchor: View, anime: TrackedAnime, detected: Int?, open: (String) -> Unit) {
    val builder = moduleAlertBuilder(anchor.context)
    val context = builder.context
    val padding = (16 * context.resources.displayMetrics.density).toInt()
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, padding)
    }
    content.addView(TextView(context).apply {
        setTextColor(Color.WHITE)
        text = context.getString(R.string.tracker_reddit_explanation, anime.title)
    })
    val editor = TrackerInlineEditText(context).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setTextColor(Color.WHITE)
        setOutline(Color.LTGRAY)
        contentDescription = context.getString(R.string.tracker_reddit_episode)
        setText(trackerDiscussionEpisode(anime, detected).toString())
        selectAll()
    }
    content.addView(editor, LinearLayout.LayoutParams(-1, (56 * context.resources.displayMetrics.density).toInt()))
    val dialog = showTrackerDialog(anchor, builder.setTitle(R.string.tracker_reddit)
        .setView(content).setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.tracker_reddit_search, null)) ?: return
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val episode = editor.text.toString().trim().toIntOrNull()
        if (episode == null || episode <= 0 || (anime.total > 0 && episode > anime.total)) {
            editor.error = context.getString(R.string.tracker_reddit_invalid_episode)
        } else {
            dialog.dismiss()
            open(trackerRedditUrl(anime, episode))
        }
    }
}
