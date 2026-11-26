package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.webkit.WebView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.SiteKey

/** On-demand native overlay over the main WebView. Close/navigation restores preview edits. */
class ElementInspectorController(private val activity: Activity, private val view: WebView,
                                 private val parent: FrameLayout) : AutoCloseable {
    private var engine: ElementInspectorEngine? = null
    private var overlay: FrameLayout? = null
    private var picker: Picker? = null
    private var status: TextView? = null
    private var dialog: AlertDialog? = null
    private var report: ElementInspectorReport? = null
    private var busy = false
    val active get() = engine != null
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> position() }

    fun start() {
        close()
        if (SiteKey.fromUrl(view.url.orEmpty()) == null || !view.settings.javaScriptEnabled) {
            Toast.makeText(activity, R.string.inspector_unavailable, Toast.LENGTH_LONG).show(); return
        }
        val context = SettingsUi.context(activity)
        val root = FrameLayout(context)
        val drawing = Picker(context) { x, y -> run(ElementInspectorEngine.Action.PICK, x, y, showDetails = true) }
        root.addView(drawing, FrameLayout.LayoutParams(-1, -1))
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
            val padding = (4 * resources.displayMetrics.density).toInt(); setPadding(padding, padding, padding, padding)
        }
        val message = TextView(context).apply { textSize = 12f; setTextColor(Color.WHITE); setText(R.string.inspector_pick_help) }
        status = message; bar.addView(message)
        val actions = LinearLayout(context)
        fun button(label: Int, allowBusy: Boolean = false, action: () -> Unit) {
            actions.addView(MaterialButton(context).apply {
                setText(label); textSize = 11f; minWidth = 0; minimumWidth = 0; setPadding(0, 0, 0, 0)
                setOnClickListener { if (!busy || allowBusy) action() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        button(R.string.inspector_pick) { drawing.picking = true; drawing.invalidate(); message.setText(R.string.inspector_pick_help) }
        button(R.string.inspector_details) { if (report != null) run(ElementInspectorEngine.Action.STATUS, showDetails = true) }
        button(R.string.inspector_undo) { run(ElementInspectorEngine.Action.UNDO) }
        button(R.string.inspector_close, allowBusy = true) { close() }
        bar.addView(actions)
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        overlay = root; picker = drawing; parent.addView(root)
        view.addOnLayoutChangeListener(layoutListener); position()
        val session = ElementInspectorEngine(view)
        engine = session; busy = true
        session.start completed@{ outcome ->
            if (engine !== session) return@completed
            busy = false
            if (outcome == null) fail() else { report = outcome; drawing.picking = true }
        }
    }

    private fun position() {
        val root = overlay ?: return
        val childPosition = IntArray(2); val parentPosition = IntArray(2)
        view.getLocationInWindow(childPosition); parent.getLocationInWindow(parentPosition)
        root.layoutParams = FrameLayout.LayoutParams(view.width, view.height).apply {
            leftMargin = childPosition[0] - parentPosition[0]; topMargin = childPosition[1] - parentPosition[1]
        }
    }

    private fun run(action: ElementInspectorEngine.Action, x: Float = 0f, y: Float = 0f, showDetails: Boolean = false) {
        if (busy) return
        val session = engine ?: return
        busy = true
        session.perform(action, x, y) { outcome ->
            if (engine !== session) return@perform
            busy = false
            if (outcome == null) { fail(); return@perform }
            report = outcome
            picker?.apply { picking = false; bounds = outcome.bounds; invalidate() }
            status?.text = outcome.message
            if (showDetails) details()
        }
    }

    private fun details() {
        val current = report ?: return
        dialog?.dismiss()
        val context = SettingsUi.context(activity)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (12 * resources.displayMetrics.density).toInt(); setPadding(p, p, p, p)
        }
        column.addView(TextView(context).apply {
            text = current.message + "\n" + context.getString(R.string.inspector_dialog_help)
            setTextColor(Color.WHITE); textSize = 12f; setTextIsSelectable(true)
        })
        fun button(label: Int, enabled: Boolean = true, action: () -> Unit) {
            column.addView(MaterialButton(context).apply {
                setText(label); isEnabled = enabled
                setOnClickListener { dialog?.dismiss(); dialog = null; action() }
            })
        }
        button(R.string.inspector_parent, current.hasSelection) { run(ElementInspectorEngine.Action.PARENT, showDetails = true) }
        button(R.string.inspector_hide, current.hasSelection && !current.protected) { run(ElementInspectorEngine.Action.HIDE) }
        button(R.string.inspector_repair) { run(ElementInspectorEngine.Action.REPAIR) }
        button(R.string.inspector_copy) {
            (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(
                ClipData.newPlainText("Element diagnostic", current.copyText()))
            Toast.makeText(activity, R.string.inspector_copied, Toast.LENGTH_SHORT).show()
        }
        column.addView(TextView(context).apply {
            text = context.getString(R.string.inspector_limits) + "\n\n" + current.diagnostic.toString(2)
            setTextColor(Color.WHITE); textSize = 12f; setTextIsSelectable(true)
        })
        dialog = AlertDialog.Builder(context).setTitle(R.string.inspector_title)
            .setView(ScrollView(context).apply { addView(column) })
            .setPositiveButton(R.string.inspector_test, null).create().also {
                it.setOnCancelListener { close() }
                it.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
                it.window?.setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.BLACK); setStroke(1, Color.WHITE)
                })
                it.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Color.WHITE)
            }
    }
    private fun fail() {
        close(); Toast.makeText(activity, R.string.inspector_expired, Toast.LENGTH_LONG).show()
    }
    override fun close() {
        val session = engine
        engine = null; busy = false
        dialog?.dismiss(); dialog = null
        view.removeOnLayoutChangeListener(layoutListener)
        overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        overlay = null; picker = null; status = null; report = null
        session?.close()
    }

    private class Picker(context: Context, private val pick: (Float, Float) -> Unit) : View(context) {
        var picking = true
        var bounds: RectF? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.CYAN; strokeWidth = 3 * resources.displayMetrics.density; style = Paint.Style.STROKE
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            bounds?.let { canvas.drawRect(it.left * width, it.top * height, it.right * width, it.bottom * height, paint) }
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!picking) return false
            if (event.actionMasked == MotionEvent.ACTION_UP && width > 0 && height > 0) {
                picking = false; performClick(); pick(event.x / width, event.y / height)
            }
            return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
    }
}
