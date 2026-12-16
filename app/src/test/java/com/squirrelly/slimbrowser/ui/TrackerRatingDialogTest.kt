package com.squirrelly.slimbrowser.ui

import android.widget.FrameLayout
import android.widget.Spinner
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.descendants
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class TrackerRatingDialogTest {
    private val anime=TrackedAnime(1,"Fixture",12,12,"watching",2025,personalScore=8)
    private fun fixture(block:(FrameLayout)->Unit) {
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {val root=FrameLayout(activity.get());activity.get().setContentView(root);block(root)}finally{activity.pause().stop().destroy()}
    }
    private fun dialog()=ShadowDialog.getLatestDialog() as AlertDialog
    private fun picker()=(dialog().window!!.decorView as android.view.ViewGroup).descendants.filterIsInstance<Spinner>().single()
    @Test fun detailsCanClearAndCancelOrStaleEntryDoesNotWrite()=fixture { anchor ->
        val writes=mutableListOf<Int>();var current=true
        showTrackerRating(anchor,anime,{current}){writes.add(it)}
        assertEquals(9,picker().selectedItemPosition)
        picker().setSelection(1);dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(0),writes)
        showTrackerRating(anchor,anime,{current}){writes.add(it)}
        picker().setSelection(11);dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(0),writes)
        showTrackerRating(anchor,anime,{current}){writes.add(it)}
        picker().setSelection(10);current=false;dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(0),writes)
    }
    @Test fun completingCanKeepAnExistingScoreOrSubmitASelectedScore()=fixture { anchor ->
        val scores=mutableListOf<Int?>();var fallback=0
        fun show(){showTrackerCompletion(anchor,anime,{true},ratedComplete={scores.add(it)}){fallback++}}
        show();assertEquals(0,picker().selectedItemPosition)
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(listOf<Int?>(null),scores)
        show();picker().setSelection(10);dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(null,9),scores);assertEquals(0,fallback)
    }
    @Test fun ratingPickerSelectionAndRatedMembershipAreIndependentOfWatchStatus()=fixture { anchor ->
        val picker=TrackerRatingPicker(anchor.context,0,false)
        assertEquals(0,picker.selectedScore)
        val rated=trackerRatedRows(listOf(anime.copy(id=2,personalScore=9)),anime.copy(status="dropped",personalScore=10))
        assertEquals(listOf(1,2),rated.map{it.id})
        assertEquals(10,trackerRatedRows(rated,anime.copy(personalScore=null)).first{it.id==1}.personalScore)
        assertEquals(listOf(2),trackerRatedRows(rated,anime.copy(personalScore=0)).map{it.id})
        assertEquals(listOf(2),trackerRatedRows(rated,anime.copy(status=null,personalScore=10)).map{it.id})
    }
}
