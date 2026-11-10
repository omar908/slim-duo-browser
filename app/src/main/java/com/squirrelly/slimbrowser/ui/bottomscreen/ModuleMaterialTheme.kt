package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

internal fun moduleThemeContext(context: Context): Context =
    ContextThemeWrapper(context, R.style.Theme_SlimBrowser_Module)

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
    trailingContent: @Composable () -> Unit,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = headlineContent,
        supportingContent = supportingContent,
        trailingContent = trailingContent,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.padding(bottom = 4.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onClick)
    )
}
