package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.NetworkManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DnsChoicesTest {
    private fun all(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()
    @Test fun choicesAreInPageAndSaveWithClearRestartWordingWithoutRestartingImmediately() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previous = NetworkManager.getSelectedDns(context)
        NetworkManager.setSelectedDns(context, "System Default")
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<View>(R.id.settings_group_network).performClick()
            activity.findViewById<View>(R.id.settings_dns_header).performClick()
            assertFalse(activity.findViewById<View>(R.id.btnChangeDns).isShown)
            val rows = all(activity.window.decorView).filterIsInstance<SettingsChoiceRow>()
            assertEquals(NetworkManager.DNS_PROVIDERS.size + if (NetworkManager.getSavedCustomDns(context) != null) 1 else 0, rows.size)
            assertTrue(rows.all { it.isShown })
            rows[NetworkManager.DNS_PROVIDERS.indexOfFirst { it.name == "Cloudflare" }].performClick()
            assertEquals("Cloudflare", NetworkManager.getSelectedDns(activity).name)
            val dialog = ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            assertTrue(all(dialog.window!!.decorView).filterIsInstance<TextView>().any { it.text.toString() == "DNS settings saved" })
            dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            assertFalse(activity.isFinishing)
            assertEquals("Cloudflare", NetworkManager.getSelectedDns(activity).name)
        } finally {
            NetworkManager.setSelectedDns(context, previous.name, if (previous.name == "Custom") previous.url else null)
            controller.pause().stop().destroy()
        }
    }
}
