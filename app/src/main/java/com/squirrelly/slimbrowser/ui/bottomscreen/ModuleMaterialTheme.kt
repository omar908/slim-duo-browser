package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import com.squirrelly.slimbrowser.R

internal fun moduleThemeContext(context: Context): Context =
    ContextThemeWrapper(context, R.style.Theme_SlimBrowser_Module)

/** Lets a Compose list and its View-based bottom sheet coordinate vertical drags. */
@Composable
internal fun ModuleScrollableList(
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(modifier.nestedScroll(rememberNestedScrollInteropConnection()), content = content)
}

internal fun moduleComposeView(
    context: Context,
    id: String,
    owner: LifecycleOwner,
    savedStateOwner: SavedStateRegistryOwner,
    content: @Composable () -> Unit
) = ComposeView(context).apply {
    tag = id
    setViewTreeLifecycleOwner(owner)
    setViewTreeSavedStateRegistryOwner(savedStateOwner)
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))
    setContent { ModuleMaterialTheme { Surface(Modifier.fillMaxSize()) { content() } } }
}

@Composable
internal fun ModuleMaterialTheme(content: @Composable () -> Unit) {
    val defaults = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    val surface = colorResource(R.color.module_surface)
    MaterialTheme(
        colorScheme = defaults.copy(
            primary = colorResource(R.color.module_primary),
            onPrimary = colorResource(R.color.module_on_primary),
            primaryContainer = colorResource(R.color.module_primary_container),
            onPrimaryContainer = colorResource(R.color.module_on_primary_container),
            surface = surface,
            onSurface = colorResource(R.color.module_on_surface),
            background = surface,
            onBackground = colorResource(R.color.module_on_surface),
            surfaceVariant = colorResource(R.color.module_container),
            onSurfaceVariant = colorResource(R.color.module_on_variant),
            outline = colorResource(R.color.module_outline)
        ),
        content = content
    )
}

@Composable
internal fun ModuleListItem(
    headlineContent: @Composable () -> Unit,
    supportingContent: @Composable () -> Unit,
    trailingContent: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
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
        modifier = Modifier.padding(bottom = 4.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onClick)
    )
}
