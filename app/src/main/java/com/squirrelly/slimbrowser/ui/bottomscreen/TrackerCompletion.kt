package com.squirrelly.slimbrowser.ui.bottomscreen

import android.view.View
import com.squirrelly.slimbrowser.R

/** Only a successful manual progress increase to a known total offers completion. */
internal fun trackerCompletionCandidate(before: TrackedAnime, saved: TrackedAnime, requested: Int): Boolean =
    before.total > 0 && before.watched < before.total && requested == before.total &&
        saved.id == before.id && saved.total == before.total && saved.watched == requested &&
        before.status != null && before.status != "completed" &&
        saved.status != null && saved.status != "completed"

/** The save callback is success-only; staging, failed saves and refreshes cannot open a prompt. */
internal fun saveEpisodesOfferingCompletion(
    before: TrackedAnime, watched: Int,
    save: (TrackedAnime, Int, (TrackedAnime) -> Unit) -> Unit,
    offer: (TrackedAnime) -> Unit
) {
    save(before, watched) { saved ->
        if (trackerCompletionCandidate(before, saved, watched)) offer(saved)
    }
}

internal fun showTrackerCompletion(anchor: View, saved: TrackedAnime,
                                   isCurrent: () -> Boolean, ratedComplete: ((Int?) -> Unit)? = null,
                                   complete: () -> Unit): androidx.appcompat.app.AlertDialog? {
    if (!isCurrent()) return null
    val builder=moduleAlertBuilder(anchor.context)
    val picker=if(ratedComplete!=null)TrackerRatingPicker(builder.context,saved.personalScore,true)else null
    if(picker!=null)builder.setView(picker)
    return showTrackerDialog(anchor, builder
        .setTitle(anchor.context.getString(R.string.tracker_complete_title, saved.title))
        .setMessage(anchor.context.getString(R.string.tracker_complete_message, saved.watched, saved.total))
        .setNegativeButton(R.string.tracker_complete_later, null)
        .setPositiveButton(R.string.tracker_complete_action) { _, _ ->
            if (isCurrent()) { if(ratedComplete!=null)ratedComplete(picker?.selectedScore)else complete() }
        })
}
