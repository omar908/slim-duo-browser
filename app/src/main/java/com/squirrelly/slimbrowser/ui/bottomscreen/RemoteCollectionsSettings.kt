package com.squirrelly.slimbrowser.ui.bottomscreen

import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RemoteCollectionsSettings(store: ShortcutStore, controller: RemoteShortcutCollections, anchor: View) {
    val sources by store.remoteSources.collectAsState()
    var url by remember { mutableStateOf(TextFieldValue()) }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Divider()
        Text(stringResource(R.string.remote_collections),style=MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.remote_collection_help),style=MaterialTheme.typography.bodySmall)
        ModuleTextField(url,{url=it},stringResource(R.string.remote_collection_url),Modifier.fillMaxWidth(),
            maxLength=8192,
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI,
            imeAction=android.view.inputmethod.EditorInfo.IME_ACTION_GO,
            onSubmit={ if(remoteShortcutUrl(it)!=null)controller.subscribe(it) })
        ModuleButton(enabled=remoteShortcutUrl(url.text)!=null,onClick={controller.subscribe(url.text)}) {
            Text(stringResource(R.string.remote_collection_add))
        }
        sources.forEach { source ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(source.name,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                    Text(source.url,maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text(stringResource(if(source.enabled)R.string.remote_collection_enabled else R.string.remote_collection_disabled),Modifier.weight(1f))
                        Switch(checked=source.enabled,onCheckedChange={controller.enable(source.id,it)})
                    }
                    Text(if(source.lastSuccess==null)stringResource(R.string.remote_collection_never)
                        else stringResource(R.string.remote_collection_last_success,java.text.DateFormat.getDateTimeInstance().format(java.util.Date(source.lastSuccess))),
                        style=MaterialTheme.typography.bodySmall)
                    source.error?.let { Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall) }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        ModuleButton(enabled=source.enabled,onClick={controller.refresh(source.id)}){Text(stringResource(R.string.remote_collection_refresh))}
                        ModuleButton(onClick={
                            showTrackerDialog(anchor,moduleAlertBuilder(anchor.context).setTitle(source.name)
                                .setMessage(R.string.remote_collection_remove_help)
                                .setNegativeButton(android.R.string.cancel,null)
                                .setNeutralButton(R.string.remote_collection_keep){_,_->controller.remove(source.id,true)}
                                .setPositiveButton(R.string.remote_collection_delete){_,_->controller.remove(source.id,false)})
                        }){Text(stringResource(R.string.remote_collection_remove))}
                    }
                }
            }
        }
    }
}
