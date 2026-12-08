package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

internal fun copyTrackerTitle(context: Context, value: String) {
    val label = context.getString(R.string.tracker_copy_title)
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
    if (android.os.Build.VERSION.SDK_INT < 33) {
        android.widget.Toast.makeText(context, R.string.tracker_title_copied, android.widget.Toast.LENGTH_SHORT).show()
    }
}

internal fun showTrackerTitles(anchor: View, anime: TrackedAnime, open: ((String) -> Unit)? = null,
                               createShortcut: () -> Unit = {}) {
    val names = anime.titles
    showTrackerDialog(anchor, moduleAlertBuilder(anchor.context)
        .setTitle(R.string.tracker_show_titles)
        .setItems(names.toTypedArray()) { _, index -> copyTrackerTitle(anchor.context, names[index]) }
        .apply {
            if (open != null) setNeutralButton(R.string.tracker_search_using) { _, _ ->
                showTrackerSearchShortcuts(anchor, anime, open, createShortcut)
            }
        }
        .setNegativeButton(android.R.string.cancel, null))?.listView?.apply {
        val density = resources.displayMetrics.density
        val inset = (22 * density).toInt()
        divider = InsetDrawable(ColorDrawable(0xFF484C55.toInt()), inset, 0, inset, 0)
        dividerHeight = density.toInt().coerceAtLeast(1)
    }
}

internal fun showTrackerDialog(anchor: View, builder: AlertDialog.Builder): AlertDialog? {
    if (!anchor.isAttachedToWindow) return null
    val dialog = builder.create()
    val detach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) { dialog.dismiss() }
    }
    dialog.window?.apply {
        setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
        attributes = attributes.apply { token = anchor.applicationWindowToken }
    }
    anchor.addOnAttachStateChangeListener(detach)
    dialog.setOnDismissListener { anchor.removeOnAttachStateChangeListener(detach) }
    dialog.show()
    return dialog
}

@Composable
internal fun TrackerPosterViewer(anime: TrackedAnime, close: () -> Unit) {
    var loaded by remember(anime.id) { mutableStateOf(false) }
    val bitmap by produceState<android.graphics.Bitmap?>(null, anime.id) {
        value = anime.largePoster?.let { MyAnimeListPosters.load(it, fullSize = true) }
            ?: anime.poster?.let { MyAnimeListPosters.load(it, fullSize = true) }
        loaded = true
    }
    var scale by remember(anime.id) { mutableFloatStateOf(1f) }
    var offset by remember(anime.id) { mutableStateOf(Offset.Zero) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        ModuleButton(onClick = close) { Text(stringResource(R.string.tracker_close_poster)) }
        ModuleButton(enabled = scale != 1f, onClick = { scale = 1f; offset = Offset.Zero }) {
            Text(stringResource(R.string.tracker_reset_zoom))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        fun clampPan(candidate: Offset): Offset {
            val image = bitmap ?: return Offset.Zero
            val fit = minOf(constraints.maxWidth.toFloat() / image.width, constraints.maxHeight.toFloat() / image.height)
            val limitX = ((image.width * fit * scale - constraints.maxWidth) / 2).coerceAtLeast(0f)
            val limitY = ((image.height * fit * scale - constraints.maxHeight) / 2).coerceAtLeast(0f)
            return Offset(candidate.x.coerceIn(-limitX, limitX), candidate.y.coerceIn(-limitY, limitY))
        }
        val transform = rememberTransformableState { zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(1f, 5f)
            offset = clampPan(offset + pan)
        }
        val image = bitmap
        when {
            image != null -> Box(Modifier.fillMaxSize().pointerInput(anime.id, image, constraints) {
                detectTapGestures(onDoubleTap = { point ->
                    if (scale > 1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        scale = 2.5f
                        offset = clampPan((center - point) * (scale - 1f))
                    }
                })
            }.transformable(transform)) {
                Image(image.asImageBitmap(), anime.title,
                    Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }, contentScale = ContentScale.Fit)
            }
            loaded -> Text(stringResource(R.string.tracker_poster_unavailable))
            else -> androidx.compose.material3.CircularProgressIndicator()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackerShowInformation(anime: TrackedAnime, expanded: Boolean, setExpanded: (Boolean) -> Unit,
                                    onCatalog: (CatalogQuery) -> Unit, enabled: Boolean) {
    Text(stringResource(R.string.tracker_synopsis), style = MaterialTheme.typography.titleMedium)
    Text(anime.synopsis.ifBlank { stringResource(R.string.tracker_no_synopsis) })
    ModuleButton(onClick = { setExpanded(!expanded) }, active = expanded) {
        Text(stringResource(if (expanded) R.string.tracker_hide_information else R.string.tracker_show_information))
    }
    if (!expanded) return
    val info = anime.information
    val season = anime.season.replaceFirstChar { it.titlecase() }
    if (season.isNotEmpty() && anime.year > 0) Text("$season ${anime.year}")
    info.score?.let { Text(stringResource(R.string.tracker_score, it)) }
    if (info.rank > 0) Text(stringResource(R.string.tracker_rank, info.rank))
    if (info.popularity > 0) Text(stringResource(R.string.tracker_popularity, info.popularity))
    if (info.episodeSeconds > 0) Text(stringResource(R.string.tracker_episode_minutes, (info.episodeSeconds + 30) / 60))
    if (info.type.isNotBlank()) Text(stringResource(R.string.tracker_media_type, info.type.uppercase().replace('_', ' ')))
    if (info.source.isNotBlank()) Text(stringResource(R.string.tracker_source, info.source.replace('_', ' ')))
    if (info.rating.isNotBlank()) Text(stringResource(R.string.tracker_rating, info.rating.uppercase().replace('_', ' ')))
    if (info.start.isNotBlank()) Text(stringResource(R.string.tracker_started, info.start))
    if (info.end.isNotBlank() && info.end != info.start) Text(stringResource(R.string.tracker_ended, info.end))
    if (anime.genres.isNotEmpty()) {
        Text(stringResource(R.string.tracker_genres), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            anime.genres.forEach { genre ->
                val id = anime.genreIds[genre]
                if (id == null) Text(genre)
                else ModuleButton(enabled = enabled, onClick = { onCatalog(CatalogQuery(CatalogKind.GENRE, genre, id)) }) {
                    Text(genre)
                }
            }
        }
    }
    if (info.studios.isNotEmpty()) {
        Text(stringResource(R.string.tracker_studios), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            info.studios.forEach { studio ->
                ModuleButton(enabled = enabled, onClick = { onCatalog(CatalogQuery(CatalogKind.STUDIO, studio.name, studio.id)) }) {
                    Text(studio.name)
                }
            }
        }
    }
}

@Composable
internal fun TrackerCastRow(entry: AnimeCast, showPortraits: Boolean, enabled: Boolean, onCatalog: (CatalogQuery) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        TrackerCastCredit(entry.character, CatalogKind.CHARACTER, showPortraits, enabled, onCatalog)
        entry.actors.forEach { actor ->
            TrackerCastCredit(actor, CatalogKind.VOICE_ACTOR, showPortraits, enabled, onCatalog)
        }
    }
}

@Composable
private fun TrackerCastCredit(
    member: CastMember, kind: CatalogKind, showPortrait: Boolean, enabled: Boolean,
    onCatalog: (CatalogQuery) -> Unit
) {
    val isCharacter = kind == CatalogKind.CHARACTER
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(enabled = enabled) { onCatalog(CatalogQuery(kind, member.name, member.id)) }
            .padding(start = if (isCharacter) 12.dp else 24.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showPortrait) TrackerPoster(member.portrait, Modifier.size(40.dp, 48.dp)
            .clip(MaterialTheme.shapes.small))
        Column {
            Text(member.name, style = if (isCharacter) MaterialTheme.typography.titleSmall
                else MaterialTheme.typography.bodyMedium)
            if (member.language.isNotBlank()) {
                Text(member.language, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
