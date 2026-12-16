package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.OledTheme

internal fun trackerRatedRows(rows:List<TrackedAnime>,saved:TrackedAnime):List<TrackedAnime> {
    val confirmed=saved.copy(personalScore=saved.personalScore?:rows.firstOrNull{it.id==saved.id}?.personalScore)
    return (rows.filterNot{it.id==saved.id}+listOfNotNull(confirmed.takeIf{it.status!=null&&(it.personalScore?:0)>0}))
        .sortedByDescending{it.personalScore?:0}
}

internal fun trackerScoreLabel(score:Int?)="★ ${score?.takeIf{it>0}?.toString()?:"—"}"

/** Shared native selection used by details and the completion dialog; null means preserve. */
internal class TrackerRatingPicker(context:Context,score:Int?,optional:Boolean):LinearLayout(context) {
    val choices:List<Int?> = listOf(null)+(0..10).toList()
    val spinner:Spinner
    val selectedScore:Int? get()=choices[spinner.selectedItemPosition.coerceIn(choices.indices)]
    init {
        orientation=VERTICAL
        val dp=resources.displayMetrics.density
        setPadding((16*dp).toInt(),(8*dp).toInt(),(16*dp).toInt(),(8*dp).toInt())
        addView(TextView(context).apply {setText(if(optional)R.string.tracker_rating_optional else R.string.tracker_your_score);setTextColor(Color.LTGRAY)})
        val labels=choices.map { value -> when(value) {
            null->context.getString(R.string.tracker_rating_keep)+(score?.takeIf{it>0}?.let{" ($it/10)"}?:"")
            0->context.getString(R.string.tracker_unrated)
            else->"$value/10"
        } }
        spinner=Spinner(context,Spinner.MODE_DROPDOWN).apply {
            contentDescription=context.getString(R.string.tracker_your_score)
            backgroundTintList=ColorStateList.valueOf(OledTheme.palette(context).ink)
            setPopupBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
        val dropdown=moduleSingleChoiceAdapter(context,labels)
        spinner.adapter=object:ArrayAdapter<String>(context,android.R.layout.simple_spinner_item,labels) {
            override fun getView(position:Int,recycled:View?,parent:ViewGroup):View =
                (super.getView(position,recycled,parent) as TextView).apply {setTextColor(Color.WHITE);textSize=16f}
            override fun getDropDownView(position:Int,recycled:View?,parent:ViewGroup):View =
                (dropdown.getView(position,recycled,parent) as CheckedTextView).apply {isChecked=position==spinner.selectedItemPosition}
        }
        spinner.setSelection(if(optional)0 else choices.indexOf(score).coerceAtLeast(0))
        addView(spinner,LayoutParams(-1,(56*dp).toInt()))
    }
}

internal fun showTrackerRating(anchor:View,anime:TrackedAnime,isCurrent:()->Boolean,save:(Int)->Unit) {
    if(!isCurrent())return
    val builder=moduleAlertBuilder(anchor.context).setTitle(anchor.context.getString(R.string.tracker_rating_title,anime.title))
    val picker=TrackerRatingPicker(builder.context,anime.personalScore,false)
    showTrackerDialog(anchor,builder.setView(picker).setNegativeButton(android.R.string.cancel,null)
        .setPositiveButton(R.string.shortcut_save){_,_->
            if(isCurrent())picker.selectedScore?.takeIf{it!=anime.personalScore}?.let(save)
        })
}

@Composable
internal fun TrackerRatingAction(anime:TrackedAnime,busy:Boolean) {
    val anchor=LocalView.current
    val label=anime.personalScore?.takeIf{it>0}?.let{stringResource(R.string.tracker_your_score_value,it)}
        ?:stringResource(R.string.tracker_your_score)+": "+stringResource(R.string.tracker_unrated)
    ModuleButton(enabled=!busy,onClick={
        val account=MyAnimeListTracker.result.value.account
        showTrackerRating(anchor,anime,isCurrent={
            val state=MyAnimeListTracker.result.value
            anchor.isAttachedToWindow && account!=null && state.account==account && !state.busy &&
                state.details?.let{it.id==anime.id&&it.status==anime.status&&it.personalScore==anime.personalScore}==true
        }) {score->MyAnimeListTracker.save(anime,null,score=score)}
    }) {Text(label)}
}
