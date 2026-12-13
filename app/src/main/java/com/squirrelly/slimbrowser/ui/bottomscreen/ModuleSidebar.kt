package com.squirrelly.slimbrowser.ui.bottomscreen

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ModuleRailAction(
    label: String,
    icon: Int,
    isSelected: Boolean,
    enabled: Boolean = true,
    destination: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val (interaction, pressed) = rememberModuleButtonFeedback()
    val filled = isSelected || pressed
    Surface(shape = MaterialTheme.shapes.large,
        color = if (filled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
        Box(Modifier.size(48.dp)
            .semantics { contentDescription = label; selected = isSelected }
            .moduleImmediateFeedback(interaction, enabled)
            .combinedClickable(interactionSource = interaction, indication = LocalIndication.current,
                enabled = enabled, role = if (destination) Role.Tab else Role.Button,
                onLongClick = { Toast.makeText(context, label, Toast.LENGTH_SHORT).show() }, onClick = onClick),
            contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp),
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    filled -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                })
        }
    }
}


/** Shared compact rail; scrollable when the host cannot fit its touch targets. */
@Composable
internal fun ModuleSidebar(minimumHeight: androidx.compose.ui.unit.Dp, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.width(48.dp).fillMaxHeight()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .height(maxOf(maxHeight, minimumHeight)), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}
