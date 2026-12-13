package com.squirrelly.slimbrowser.ui.bottomscreen

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShortcutSearchActions(enabled: Boolean, linkActions: Boolean, cancel: () -> Unit,
    paste: () -> Unit, pasteAndSearch: () -> Unit, submit: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ModuleIconButton(stringResource(android.R.string.cancel), onClick = cancel) {
            Icon(painterResource(R.drawable.ic_close), null, Modifier.size(24.dp))
        }
        ModuleIconButton(stringResource(R.string.shortcut_paste), onClick = paste) {
            Icon(painterResource(R.drawable.ic_paste), null, Modifier.size(24.dp))
        }
        if (!linkActions) ModuleButton(onClick = pasteAndSearch) { Text(stringResource(R.string.shortcut_paste_and_search)) }
        ModuleButton(enabled = enabled, active = enabled, onClick = submit) {
            Text(stringResource(if (linkActions) R.string.link_actions_title else R.string.shortcut_search_tab))
        }
    }
}
