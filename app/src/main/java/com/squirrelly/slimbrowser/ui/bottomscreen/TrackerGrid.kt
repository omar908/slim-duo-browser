package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R
import kotlin.math.floor

internal data class TrackerGridRowKey(val firstId:Int) : java.io.Serializable
internal fun trackerGridColumns(width:Float,maximum:Int):Int {
    val fitting=floor((width+8)/88).toInt().coerceIn(2,6)
    return if(maximum==0)floor((width+8)/120).toInt().coerceIn(2,fitting)else maximum.coerceIn(2,fitting)
}
internal class TrackerGridPreferences(context:Context) {
    private val prefs=context.getSharedPreferences("myanimelist_tracker",Context.MODE_PRIVATE)
    var grid by mutableStateOf(prefs.getBoolean("poster_grid",false));private set
    var columns by mutableStateOf(prefs.getInt("grid_columns",0).let { if(it==0)0 else it.coerceIn(2,6) });private set
    fun chooseGrid(value:Boolean){grid=value;prefs.edit().putBoolean("poster_grid",value).apply()}
    fun chooseColumns(value:Int){columns=if(value==0)0 else value.coerceIn(2,6);prefs.edit().putInt("grid_columns",columns).apply()}
}

@Composable
internal fun TrackerLayoutMenu(grid:Boolean,choose:(Boolean)->Unit,showLabel:Boolean=false) {
    var expanded by remember{mutableStateOf(false)}
    val label=stringResource(if(grid)R.string.tracker_layout_grid else R.string.tracker_layout_rows)
    Box {
        val content: @Composable RowScope.() -> Unit = {
                Icon(painterResource(if(grid)R.drawable.ic_modules else R.drawable.ic_tracker_rows),null,Modifier.size(24.dp))
                if(showLabel)Text(label,Modifier.padding(horizontal=6.dp))
                Icon(painterResource(R.drawable.ic_module_dropdown),null,Modifier.size(12.dp))
        }
        if(showLabel)ModuleButton(onClick={expanded=true},content=content)
        else ModuleIconButton(stringResource(R.string.tracker_layout_current,label),onClick={expanded=true}) {
            Row(verticalAlignment=Alignment.CenterVertically,content=content)
        }
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) {
            listOf(false,true).forEach{value->
                val selected = value == grid
                DropdownMenuItem(text={Text(stringResource(if(value)R.string.tracker_layout_grid else R.string.tracker_layout_rows))},
                    modifier=Modifier.background(if(selected)MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .semantics { this.selected = selected },
                    leadingIcon={Icon(painterResource(if(value)R.drawable.ic_modules else R.drawable.ic_tracker_rows),null,Modifier.size(24.dp))},
                    trailingIcon={if(selected)Text("✓",color=MaterialTheme.colorScheme.onSecondaryContainer)},
                    colors=MenuDefaults.itemColors(
                        textColor=if(selected)MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        leadingIconColor=if(selected)MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant),
                    onClick={expanded=false;choose(value)})
            }
        }
    }
}

@Composable
internal fun TrackerGridSettings(display:TrackerGridPreferences) {
    var expanded by remember{mutableStateOf(false)}
    Text(stringResource(R.string.tracker_grid_settings),style=MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.tracker_grid_help),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        TrackerLayoutMenu(display.grid,display::chooseGrid,showLabel=true)
        Box {
            ModuleButton(enabled=display.grid,onClick={expanded=true}) {Text(if(display.columns==0)stringResource(R.string.tracker_grid_auto)else stringResource(R.string.tracker_grid_columns,display.columns))}
            DropdownMenu(expanded=expanded && display.grid,onDismissRequest={expanded=false}) {
                (listOf(0)+(2..6)).forEach{count->DropdownMenuItem(text={Text(if(count==0)stringResource(R.string.tracker_grid_auto)else stringResource(R.string.tracker_grid_columns,count))},
                    onClick={expanded=false;display.chooseColumns(count)})}
            }
        }
    }
}

@Composable
internal fun TrackerGridTile(anime:TrackedAnime,busy:Boolean,catalogOnly:Boolean,progress:MyAnimeListProgress?,
    modifier:Modifier=Modifier,openMal:(String)->Unit,openDetails:()->Unit,openTitles:(()->Unit)?=null) {
    val anchor=LocalView.current
    val createShortcut=LocalTrackerCreateSearchShortcut.current
    val watched=if(catalogOnly)progress?.watched else anime.watched
    val score=if(catalogOnly)progress?.personalScore else anime.personalScore
    val total=anime.total.takeIf{it>0}?.toString()?:"?"
    val description=stringResource(R.string.tracker_grid_open_details,anime.title)
    Box(modifier.aspectRatio(2f/3f).clip(MaterialTheme.shapes.medium)
        .clickable(enabled=!busy,role=Role.Button,onClick=openDetails).semantics{contentDescription=description}) {
        TrackerPoster(anime.poster?:anime.largePoster,Modifier.fillMaxSize())
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Box(Modifier.weight(1f)) {
        Text("${watched?.toString()?:"—"}/$total",Modifier
            .background(Color.Black.copy(alpha=0.8f),MaterialTheme.shapes.small).padding(horizontal=4.dp,vertical=2.dp),
            style=MaterialTheme.typography.labelSmall,color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Text(trackerScoreLabel(score),Modifier
            .background(Color.Black.copy(alpha=0.8f),MaterialTheme.shapes.small).padding(horizontal=4.dp,vertical=2.dp),
            style=MaterialTheme.typography.labelSmall,color=Color.White,maxLines=1)
        }
        Text(anime.title,Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=0.95f))))
            .clickable(role=Role.Button,onClick={if(openTitles!=null)openTitles()else showTrackerTitles(anchor,anime,openMal,createShortcut)})
            .padding(6.dp).heightIn(min=36.dp),style=MaterialTheme.typography.labelMedium,color=Color.White,
            minLines=2,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

