package com.squirrelly.slimbrowser.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.HistoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.app.AlertDialog

open class HistoryActivity : AppCompatActivity() {

    private lateinit var rvHistory: RecyclerView
    private lateinit var historyManager: HistoryManager

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply Dynamic Colors
        com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        
        // Theme Apply (From Prefs - consistent with Main)
        val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val themeMode = prefs.getInt("theme_mode", androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(themeMode)
        
        val isIncognito = intent.getBooleanExtra("is_incognito", false)
        if (isIncognito) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        
        setContentView(R.layout.activity_history)
        
        val historyDbName = if (isIncognito) "history_incognito.db" else "history.db"
        historyManager = HistoryManager(this, historyDbName)
        rvHistory = findViewById(R.id.rvHistory)
        rvHistory.layoutManager = LinearLayoutManager(this)
        
        findViewById<View>(R.id.btnCloseHistory).setOnClickListener { finish() }
        
        if (isIncognito) {
            findViewById<View>(android.R.id.content).rootView.setBackgroundColor(android.graphics.Color.parseColor("#1A0B2E"))
        }

        loadHistory()
        
        // Search Logic
        val etSearch = findViewById<android.widget.EditText>(R.id.etSearch)
        val btnClear = findViewById<View>(R.id.btnClearSearch)
        var searchJob: kotlinx.coroutines.Job? = null
        
        btnClear.setOnClickListener {
            etSearch.setText("")
        }
        
        etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                searchJob?.cancel()
                val query = s.toString().trim()
                
                // Toggle Clear Button
                btnClear.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
                
                searchJob = CoroutineScope(Dispatchers.Main).launch {
                    kotlinx.coroutines.delay(300) // Debounce
                    if (query.isEmpty()) {
                        loadHistory()
                    } else {
                        performSearch(query)
                    }
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }
    
    private fun performSearch(query: String) {
        CoroutineScope(Dispatchers.IO).launch {
            val results = historyManager.searchHistory(query)
            withContext(Dispatchers.Main) {
                if (results.isEmpty()) {
                    findViewById<View>(R.id.tvEmptyState).visibility = View.VISIBLE
                    rvHistory.visibility = View.GONE
                } else {
                    findViewById<View>(R.id.tvEmptyState).visibility = View.GONE
                    rvHistory.visibility = View.VISIBLE
                    // Reuse PageAdapter for results (it handles grouping/headers automatically!)
                    rvHistory.adapter = PageAdapter(results) { url ->
                        val isIncog = getIntent().getBooleanExtra("is_incognito", false)
                        val activityClass = if (isIncog) IncognitoActivity::class.java else MainActivity::class.java
                        val intent = android.content.Intent(this@HistoryActivity, activityClass)
                        intent.data = android.net.Uri.parse(url)
                        intent.putExtra(MainActivity.EXTRA_IS_INCOGNITO, isIncog)
                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        startActivity(intent)
                    }
                }
            }
        }
    }
    
    private fun loadHistory() {
        CoroutineScope(Dispatchers.IO).launch {
            val groups = historyManager.getGroupedHistory()
            withContext(Dispatchers.Main) {
                if (groups.isEmpty()) {
                    findViewById<View>(R.id.tvEmptyState).visibility = View.VISIBLE
                    rvHistory.visibility = View.GONE
                } else {
                    findViewById<View>(R.id.tvEmptyState).visibility = View.GONE
                    rvHistory.visibility = View.VISIBLE
                    rvHistory.adapter = DomainAdapter(groups.toMutableList())
                }
            }
        }
    }
    
    // --- ADAPTERS ---
    
    private fun showDomainDetails(domain: String) {
        CoroutineScope(Dispatchers.IO).launch {
            val details = historyManager.getHistoryForDomain(domain)
            withContext(Dispatchers.Main) {
                // Use a BottomSheetDialog for a cleaner, modern list view
                val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this@HistoryActivity)
                
                // Container Layout
                val container = android.widget.LinearLayout(this@HistoryActivity).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    // setPadding(0, 32, 0, 0)
                }
                
                // Header
                val header = TextView(this@HistoryActivity).apply {
                    text = domain
                    textSize = 20f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(getColorFromAttr(android.R.attr.textColorPrimary))
                    setPadding(48, 48, 48, 24)
                }
                container.addView(header)
                
                // RecyclerView
                val rv = RecyclerView(this@HistoryActivity)
                rv.layoutManager = LinearLayoutManager(this@HistoryActivity)
                rv.adapter = PageAdapter(details) { url ->
                    val isIncog = getIntent().getBooleanExtra("is_incognito", false)
                    val activityClass = if (isIncog) IncognitoActivity::class.java else MainActivity::class.java
                    val intent = android.content.Intent(this@HistoryActivity, activityClass)
                    intent.data = android.net.Uri.parse(url)
                    intent.putExtra(MainActivity.EXTRA_IS_INCOGNITO, isIncog)
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(intent)
                    dialog.dismiss()
                }
                container.addView(rv)
                
                dialog.setContentView(container)
                dialog.show()
            }
        }
    }
    
    // --- ADAPTERS ---
    
    inner class DomainAdapter(
        private val items: MutableList<HistoryManager.DomainGroup>
    ) : RecyclerView.Adapter<DomainAdapter.ViewHolder>() {
        
        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvDomain: TextView = view.findViewById(R.id.tvDomain)
            val tvInfo: TextView = view.findViewById(R.id.tvInfo)
            val btnDelete: View = view.findViewById(R.id.btnDeleteDomain)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_history_domain, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.tvDomain.text = item.domain
            
            // "Quick Peek"
            holder.tvInfo.text = "${item.lastTitle}  •  ${item.visitCount}"
            
            holder.itemView.setOnClickListener {
                showDomainDetails(item.domain)
            }
            
            holder.btnDelete.setOnClickListener {
                // Confirmation Dialog
                val dialog = AlertDialog.Builder(holder.itemView.context)
                    .setTitle("Delete History?")
                    .setMessage("Are you sure you want to delete all history for ${item.domain}?")
                    .setPositiveButton("Delete") { _, _ ->
                         // Remove from DB
                        historyManager.deleteDomain(item.domain)
                        // Remove from UI
                        items.removeAt(holder.adapterPosition)
                        notifyItemRemoved(holder.adapterPosition)
                    }
                    .setNegativeButton("Cancel", null)
                    .create()
                
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(android.graphics.Color.WHITE)
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(android.graphics.Color.WHITE)
                }
                dialog.show()
            }
        }

        override fun getItemCount() = items.size
    }
    
    // PageAdapter for Details (Supports Grouping & Expansion)
    inner class PageAdapter(
        originalItems: List<HistoryManager.HistoryItem>, 
        private val onClick: (String) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        
        private val displayList = ArrayList<Any>()
        private val sortedGroups: List<Map.Entry<String, List<HistoryManager.HistoryItem>>>
        private val expandedGroups = HashSet<String>()
        
        init {
            // 1. Grouping Logic
            val grouped = originalItems.groupBy { item ->
                val title = item.title.trim()
                
                // Priority 1: Delimiters
                if (title.contains(" - ")) return@groupBy title.substringBefore(" - ").trim()
                if (title.contains(" | ")) return@groupBy title.substringBefore(" | ").trim()
                if (title.contains(" : ")) return@groupBy title.substringBefore(" : ").trim()
                
                // Priority 2: First 2 Words
                val words = title.split(" ")
                if (words.size >= 2) {
                     "${words[0]} ${words[1]}"
                } else {
                    "Pages" // Fallback
                }
            }
            
            // 2. Sort by Recency
            sortedGroups = grouped.entries.sortedByDescending { entry ->
                entry.value.maxOfOrNull { it.timestamp } ?: 0L
            }
            
            // 3. Default: All Expanded
            sortedGroups.forEach { expandedGroups.add(it.key) }
            
            updateDisplayList()
        }
        
        private fun updateDisplayList() {
            displayList.clear()
            sortedGroups.forEach { (groupName, items) ->
                // Always show header for subgroups (even singular), skip for generic "Pages"
                if (groupName != "Pages") {
                    displayList.add(groupName) // Header
                    
                    // Only add items if expanded
                    if (expandedGroups.contains(groupName)) {
                        displayList.addAll(items)
                    }
                } else {
                    // "Pages" (Fallback) - Always show items, no header (or header logic?)
                    // Let's stick to: No header for fallback, just list them.
                    displayList.addAll(items)
                }
            }
        }
        
        inner class PageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvTitle: TextView = view.findViewById(R.id.tvPageTitle)
            val tvUrl: TextView = view.findViewById(R.id.tvPageUrl)
            val tvTime: TextView = view.findViewById(R.id.tvTime)
        }
        
        inner class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
             val tvHeader: TextView = view as TextView
        }

        override fun getItemViewType(position: Int): Int {
            return if (displayList[position] is String) 0 else 1
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == 0) {
                // Header View with chevron
                val tv = TextView(parent.context).apply {
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(getColorFromAttr(android.R.attr.textColorSecondary))
                    setPadding(16, 24, 16, 8)
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    // Add chevron to end
                    setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, android.R.drawable.arrow_down_float, 0)
                    compoundDrawablePadding = 16
                }
                HeaderViewHolder(tv)
            } else {
                val view = LayoutInflater.from(parent.context).inflate(R.layout.item_history_page, parent, false)
                PageViewHolder(view)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val obj = displayList[position]
            
            if (holder is HeaderViewHolder && obj is String) {
                holder.tvHeader.text = obj
                
                // Chevron State
                val isExpanded = expandedGroups.contains(obj)
                val iconRes = if (isExpanded) android.R.drawable.arrow_up_float else android.R.drawable.arrow_down_float
                holder.tvHeader.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, iconRes, 0)
                
                holder.itemView.setOnClickListener {
                    if (isExpanded) expandedGroups.remove(obj) else expandedGroups.add(obj)
                    updateDisplayList()
                    notifyDataSetChanged() // Simple enough for this list size
                }
                
            } else if (holder is PageViewHolder && obj is HistoryManager.HistoryItem) {
                holder.tvTitle.text = if (obj.title.isNotBlank()) obj.title else obj.url
                holder.tvUrl.text = obj.url
                holder.tvTime.text = android.text.format.DateUtils.getRelativeTimeSpanString(
                    obj.timestamp, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS
                )
                holder.itemView.setOnClickListener { onClick(obj.url) }
            }
        }

        override fun getItemCount() = displayList.size
    }

    override fun onStart() {
        super.onStart()
        if (intent.getBooleanExtra("is_incognito", false)) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    fun getColorFromAttr(attr: Int): Int {
        val typedValue = android.util.TypedValue()
        theme.resolveAttribute(attr, typedValue, true)
        return if (typedValue.resourceId != 0) getColor(typedValue.resourceId) else typedValue.data
    }
}
