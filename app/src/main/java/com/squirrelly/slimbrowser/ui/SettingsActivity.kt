package com.squirrelly.slimbrowser.ui

import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.NetworkManager
import java.text.NumberFormat

class SettingsActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvProgress: TextView
    private lateinit var btnUpdate: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply Dynamic Colors (Material You)
        com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        tvStatus = findViewById(R.id.tvStatus)
        tvProgress = findViewById(R.id.tvProgress)
        btnUpdate = findViewById(R.id.btnUpdateBlocklist)
        
        findViewById<View>(R.id.btnCloseSettings).setOnClickListener {
            finish()
        }

        btnUpdate.setOnClickListener {
            if (NetworkManager.isUpdating()) {
                // "Unless force stopping it then a pull is allowed"
                NetworkManager.cancelUpdate()
                refreshUI()
            } else {
                startUpdate()
            }
        }

        // Data Saver Switch
        val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val switchBlockImages = findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchBlockImages)
        
        if (switchBlockImages != null) {
            switchBlockImages.isChecked = prefs.getBoolean("block_images", false)
            switchBlockImages.setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean("block_images", isChecked).apply()
            }
        }
        // SPLIT PREFS: NetworkManager uses "slimbrowser_prefs"
        val adPrefs = getSharedPreferences("slimbrowser_prefs", MODE_PRIVATE)

        // Master AdBlock Switch
        val switchEnableAdBlock = findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchEnableAdBlock)
        val switchAutoUpdate = findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchAutoUpdate)
        
        if (switchEnableAdBlock != null) {
            val isEnabled = adPrefs.getBoolean("enable_ad_block", true)
            switchEnableAdBlock.isChecked = isEnabled
            
            // Initial Visibility
            val visibility = if (isEnabled) View.VISIBLE else View.GONE
            switchAutoUpdate?.visibility = visibility
            btnUpdate.visibility = visibility
            tvStatus.visibility = visibility
            
            switchEnableAdBlock.setOnCheckedChangeListener { _, isChecked ->
                adPrefs.edit().putBoolean("enable_ad_block", isChecked).apply()
                
                if (!isChecked) {
                    clearBrowserCache()
                    android.widget.Toast.makeText(this, "AdBlocking Disabled & Cache Cleared", android.widget.Toast.LENGTH_SHORT).show()
                }
                
                // Toggle dependencies
                val v = if (isChecked) View.VISIBLE else View.GONE
                switchAutoUpdate?.visibility = v
                btnUpdate.visibility = v
                tvStatus.visibility = v
            }
        }

        // Auto Update Blocklist Switch
        if (switchAutoUpdate != null) {
            switchAutoUpdate.isChecked = adPrefs.getBoolean("auto_update_blocklist", true)
            switchAutoUpdate.setOnCheckedChangeListener { _, isChecked ->
                adPrefs.edit().putBoolean("auto_update_blocklist", isChecked).apply()
            }
        }
        
        // Theme Logic
        val currentMode = prefs.getInt("theme_mode", androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        val groupTheme = findViewById<android.widget.RadioGroup>(R.id.radioGroupTheme)
        
        when (currentMode) {
            androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO -> groupTheme.check(R.id.rbThemeLight)
            androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES -> groupTheme.check(R.id.rbThemeDark)
            else -> groupTheme.check(R.id.rbThemeSystem)
        }
        
        groupTheme.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbThemeLight -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
                R.id.rbThemeDark -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                else -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            prefs.edit().putInt("theme_mode", mode).apply()
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(mode)
        }
        
        // Privacy Controls
        findViewById<Button>(R.id.btnClearCache).setOnClickListener {
            clearBrowserCache()
            android.widget.Toast.makeText(this, "Cache Cleared", android.widget.Toast.LENGTH_SHORT).show()
        }
        
        findViewById<Button>(R.id.btnClearCookies).setOnClickListener {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
            android.widget.Toast.makeText(this, "Cookies Cleared", android.widget.Toast.LENGTH_SHORT).show()
        }
        
        findViewById<Button>(R.id.btnClearHistory).setOnClickListener {
             // 1. Clear SQLite Database
             com.squirrelly.slimbrowser.data.HistoryManager(this).clearHistory()
             
             // 2. Clear WebView backstack (Internal history)
             // We set a flag to clear it on next resume in MainActivity.
             prefs.edit().putBoolean("clear_history_flag", true).apply()
             android.widget.Toast.makeText(this, "History Cleared", android.widget.Toast.LENGTH_SHORT).show()
        }

        // Clear Blocklist
        findViewById<Button>(R.id.btnClearBlocklist).setOnClickListener {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Clear AdBlock Rules?")
                .setMessage("This will remove all downloaded blocklists and clear the browser cache to ensure changes take effect.")
                .setPositiveButton("Clear") { _, _ ->
                    NetworkManager.clearBlocklist(this)
                    clearBrowserCache() // FIX GHOST BLOCKING
                    refreshUI()
                    android.widget.Toast.makeText(this, "Rules & Cache Cleared", android.widget.Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        
        // Manage Custom Sources
        findViewById<Button>(R.id.btnManageSources).setOnClickListener {
            showManageSourcesDialog()
        }

        refreshUI()
    }
    
    private fun showManageSourcesDialog() {
        val sources = NetworkManager.getCustomSources(this).toMutableList()
        val builder = androidx.appcompat.app.AlertDialog.Builder(this)
        builder.setTitle("Custom Blocklist Sources")
        
        val adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, sources)
        
        builder.setAdapter(adapter) { _, which ->
            // On Click -> Confirm Delete
            val urlToRemove = sources[which]
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Remove Source?")
                .setMessage(urlToRemove)
                .setPositiveButton("Remove") { _, _ ->
                    NetworkManager.removeCustomSource(this, urlToRemove)
                    android.widget.Toast.makeText(this, "Removed. Force Update to apply.", android.widget.Toast.LENGTH_SHORT).show()
                    showManageSourcesDialog() // Re-open to refresh
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        
        builder.setPositiveButton("Add Source") { _, _ ->
            showAddSourceDialog()
        }
        
        builder.setNegativeButton("Close", null)
        builder.show()
    }

    private fun showAddSourceDialog() {
        val input = android.widget.EditText(this)
        input.hint = "https://example.com/hosts.txt"
        input.inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
        
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Add Host Source URL")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty() && (url.startsWith("http://") || url.startsWith("https://"))) {
                    NetworkManager.addCustomSource(this, url)
                    android.widget.Toast.makeText(this, "Added. Force Update to apply.", android.widget.Toast.LENGTH_SHORT).show()
                    showManageSourcesDialog() // Re-open
                } else {
                    android.widget.Toast.makeText(this, "Invalid URL", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel") { _, _ -> showManageSourcesDialog() }
            .show()
    }
    
    private fun clearBrowserCache() {
        try {
            android.webkit.WebStorage.getInstance().deleteAllData()
            // Clear disk cache
            cacheDir.deleteRecursively() 
            // Also try to reach into WebView cache specifically if possible, 
            // but cacheDir usually covers the app's cache. 
            // The system WebView cache is in app_webview/Cache, which is inside data dir, not necessarily cacheDir.
            // Let's try to delete that too.
            val webViewCache = java.io.File(dataDir, "app_webview/Cache")
            if (webViewCache.exists()) webViewCache.deleteRecursively()
            
            val webViewCodeCache = java.io.File(dataDir, "app_webview/Code Cache")
            if (webViewCodeCache.exists()) webViewCodeCache.deleteRecursively()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }      
    private fun startUpdate() {
        tvProgress.visibility = View.VISIBLE
        tvProgress.text = "Starting download..."
        
        NetworkManager.downloadAndUpdateBlocklists(this, object : NetworkManager.UpdateListener {
            override fun onProgress(message: String) {
                runOnUiThread {
                    tvProgress.text = message
                }
            }

            override fun onFinished(success: Boolean, count: Int) {
                runOnUiThread {
                    tvProgress.visibility = View.GONE
                    
                    // Explicitly reset button state because job might still be structurally "active"
                    btnUpdate.text = "Force Update Blocklist"
                    btnUpdate.isEnabled = true
                    
                    val msg = if (success) "Update Complete! $count rules." else "Update Failed."
                    android.widget.Toast.makeText(this@SettingsActivity, msg, android.widget.Toast.LENGTH_LONG).show()
                    
                    // Refresh labels (timestamps etc)
                    // We call refreshUI but prevent it from reverting the button if checking isUpdating
                    // Actually, refreshUI checks isUpdating.
                    // If isUpdating is TRUE, it reverts to CANCEL.
                    // So we must rely on NetworkManager finishing soon.
                    // Or we assume that by the time we click again, it's done.
                    // Let's just update the status text manually here to be safe.
                    val timeString = DateUtils.getRelativeTimeSpanString(System.currentTimeMillis())
                    val countString = NumberFormat.getInstance().format(count.toLong())
                    tvStatus.text = "Rules Loaded: $countString\nLast Updated: $timeString"
                }
            }
        })
        
        refreshUI()
    }

    private fun refreshUI() {
        val count = NetworkManager.getBlocklistCount()
        val lastUpdated = NetworkManager.getLastUpdated(this)
        val isUpdating = NetworkManager.isUpdating()

        val timeString = if (lastUpdated == 0L) "Never" else DateUtils.getRelativeTimeSpanString(lastUpdated)
        val countString = NumberFormat.getInstance().format(count.toLong())

        tvStatus.text = "Rules Loaded: $countString\nLast Updated: $timeString"

        if (isUpdating) {
            btnUpdate.text = "Cancel / Stop Update"
            btnUpdate.isEnabled = true // "Force stopping it"
        } else {
            btnUpdate.text = "Force Update Blocklist"
            btnUpdate.isEnabled = true
        }
    }
}
