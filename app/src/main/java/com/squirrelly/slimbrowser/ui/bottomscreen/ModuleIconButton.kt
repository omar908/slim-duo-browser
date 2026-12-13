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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModuleIconButton(label: String, enabled: Boolean = true, onClick: () -> Unit,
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

