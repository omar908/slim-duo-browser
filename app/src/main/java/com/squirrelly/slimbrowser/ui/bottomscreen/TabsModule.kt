package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.LifecycleOwner
import com.squirrelly.slimbrowser.R

internal class TabsModule(
    private val createTabs: (Context, ViewGroup, LifecycleOwner, BottomScreenServices) -> View
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.bottom_screen_tabs

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View =
        createTabs(moduleThemeContext(context), parent, lifecycleOwner, services)

    companion object { const val ID = "tabs" }
}
