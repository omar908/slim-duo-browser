package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.graphics.drawable.GradientDrawable
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.squirrelly.slimbrowser.R
import kotlinx.coroutines.delay

@Composable
internal fun rememberModuleButtonFeedback(): Pair<MutableInteractionSource, Boolean> {
    val interaction = remember { MutableInteractionSource() }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(interaction) {
        interaction.interactions.collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> visible = true
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    delay(150)
                    visible = false
                }
            }
        }
    }
    return interaction to visible
}

/** Immediate visual feedback without consuming touch or changing click/scroll handling. */
internal fun Modifier.moduleImmediateFeedback(source: MutableInteractionSource, enabled: Boolean = true): Modifier =
    pointerInput(source, enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val press = PressInteraction.Press(down.position)
            source.tryEmit(press)
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                source.tryEmit(PressInteraction.Cancel(press))
            }
        }
    }

@Composable
internal fun ModuleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val (interaction, pressed) = rememberModuleButtonFeedback()
    val filled = active || pressed
    OutlinedButton(
        onClick = onClick, modifier = modifier.moduleImmediateFeedback(interaction, enabled).heightIn(min = 48.dp), enabled = enabled,
        interactionSource = interaction,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (filled) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
            contentColor = if (filled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary
        ),
        contentPadding = ButtonDefaults.TextButtonContentPadding,
        content = content
    )
}

internal fun moduleThemeContext(context: Context): Context =
    com.squirrelly.slimbrowser.ui.OledTheme.context(context, R.style.Theme_SlimBrowser_Module)

/** The same fixed OLED palette for native dialog chrome and custom content in day/night modes. */
internal fun moduleDialogContext(context: Context): Context =
    com.squirrelly.slimbrowser.ui.OledTheme.context(context, R.style.ThemeOverlay_SlimBrowser_ModuleAlert)

/** Dialog sheets share the alert palette; callers inflate content with this dialog's context. */
internal fun moduleSheetDialog(context: Context) =
    com.google.android.material.bottomsheet.BottomSheetDialog(moduleDialogContext(context), R.style.ThemeOverlay_SlimBrowser_ModuleAlert).apply {
        this.context.theme.applyStyle(com.squirrelly.slimbrowser.ui.OledTheme.selected(context).style, true)
        window?.decorView?.let(com.squirrelly.slimbrowser.ui.OledTheme::bind)
    }

/** Content hosts keep the caller's original bottom-sheet theme; never apply the popup overlay. */
internal fun moduleContentSheetDialog(context: Context) =
    com.google.android.material.bottomsheet.BottomSheetDialog(context)

internal fun moduleAlertBuilder(context: Context): MaterialAlertDialogBuilder {
    val density = context.resources.displayMetrics.density
    val border = density.toInt().coerceAtLeast(1)
    return object : MaterialAlertDialogBuilder(moduleDialogContext(context), R.style.ThemeOverlay_SlimBrowser_ModuleAlert) {
        override fun create(): androidx.appcompat.app.AlertDialog = super.create().also {
            it.window?.decorView?.let(com.squirrelly.slimbrowser.ui.OledTheme::bind)
        }
    }
        .also { it.context.theme.applyStyle(com.squirrelly.slimbrowser.ui.OledTheme.selected(context).style, true) }
        .setBackground(GradientDrawable().apply {
            setColor(android.graphics.Color.BLACK)
            cornerRadius = 20 * density
            setStroke(border, android.graphics.Color.WHITE)
        })
}

/** Lets a Compose list and its View-based bottom sheet coordinate vertical drags. */
@Composable
internal fun ModuleScrollableList(
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    content: LazyListScope.() -> Unit
) {
    LazyColumn(modifier.nestedScroll(rememberNestedScrollInteropConnection()), state = state, content = content)
}

internal fun moduleComposeView(
    context: Context,
    id: String,
    owner: LifecycleOwner,
    savedStateOwner: SavedStateRegistryOwner,
    content: @Composable () -> Unit
) = ComposeView(moduleThemeContext(context)).apply {
    tag = id
    setViewTreeLifecycleOwner(owner)
    setViewTreeSavedStateRegistryOwner(savedStateOwner)
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))
    setContent { ModuleMaterialTheme { Surface(Modifier.fillMaxSize()) { content() } } }
}

@Composable
internal fun ModuleMaterialTheme(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var accent by remember { mutableStateOf(com.squirrelly.slimbrowser.ui.OledTheme.palette(context)) }
    androidx.compose.runtime.DisposableEffect(context) {
        val preferences = com.squirrelly.slimbrowser.ui.OledTheme.preferences(context)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> accent = com.squirrelly.slimbrowser.ui.OledTheme.palette(context) }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val dark = true
    val defaults = if (dark) darkColorScheme() else lightColorScheme()
    val surface = Color.Black
    MaterialTheme(
        colorScheme = defaults.copy(
            primary = Color(accent.ink),
            onPrimary = Color.Black,
            primaryContainer = Color(accent.container),
            onPrimaryContainer = Color.White,
            surface = surface,
            surfaceTint = if (dark) surface else defaults.surfaceTint,
            onSurface = Color(0xFFE2E6EF),
            background = surface,
            onBackground = Color(0xFFE2E6EF),
            surfaceVariant = Color(0xFF202631),
            onSurfaceVariant = Color(0xFFC1C7D4),
            outline = Color(0xFF9099A9)
        ),
        content = content
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ModuleListItem(
    headlineContent: @Composable () -> Unit,
    supportingContent: @Composable () -> Unit,
    trailingContent: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = headlineContent,
        supportingContent = supportingContent,
        trailingContent = trailingContent,
        colors = ListItemDefaults.colors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            headlineColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
        ),
        modifier = Modifier.padding(bottom = 4.dp).clip(MaterialTheme.shapes.large)
            .then(if (onLongClick == null) Modifier.clickable(onClick = onClick)
                else Modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick))
    )
}
