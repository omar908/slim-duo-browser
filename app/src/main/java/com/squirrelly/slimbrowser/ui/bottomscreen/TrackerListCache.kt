package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class TrackerListSnapshot(val entries: List<TrackedAnime>, val nextOffset: Int?,
    val pageIds: List<Int>, val checkedAt: Long) {
    fun fresh(now: Long) = checkedAt > 0 && now >= checkedAt && now - checkedAt < 5 * 60_000L
}
internal data class TrackerCachedAccount(val id: Long, val name: String)

/** Official MAL summaries only; no tokens or image bytes. All disk access is on the caller's IO dispatcher. */
internal class TrackerListCache(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val preferences=context.getSharedPreferences("myanimelist_tracker",Context.MODE_PRIVATE)
    private val file=AtomicFile(File(context.noBackupFilesDir,"mal-lists-v1.json"))
    private val lists=linkedMapOf<String,TrackerListSnapshot>()
    var account:TrackerCachedAccount?=null; private set
    val enabled get()=preferences.getBoolean("cache_lists",true)
    @Synchronized fun restore():TrackerCachedAccount? {
        lists.clear();account=null
        if(!enabled)return null
        try {
            if(file.baseFile.length()>16*1024*1024)return null
            val root=JSONObject(file.openRead().use{it.readBytes().toString(Charsets.UTF_8)})
            require(root.getInt("version")==1)
            val id=root.getLong("account");val name=root.getString("name")
            require(id>0&&name.isNotBlank())
            account=TrackerCachedAccount(id,name)
            val values=root.getJSONObject("lists")
            values.keys().asSequence().take(24).forEach { key ->
                runCatching {
                    require(validKey(key))
                    val value=values.getJSONObject(key)
                    val rows=value.getJSONArray("entries")
                    require(rows.length()<=10000)
                    val entries=(0 until rows.length()).map{decode(rows.getJSONObject(it))}.distinctBy{it.id}
                    if(key=="rated")require(entries.all{it.status!=null&&it.personalScore in 1..10} &&
                        entries.zipWithNext().all{(a,b)->a.personalScore!!>=b.personalScore!!})
                    val ids=value.getJSONArray("page")
                    lists[key]=TrackerListSnapshot(entries,value.optInt("next",-1).takeIf{it>=0},
                        (0 until ids.length()).map{ids.getInt(it)},value.getLong("checked"))
                }
            }
        } catch(_:Exception) { lists.clear();account=null }
        return account
    }
    @Synchronized fun open(id:Long,name:String) {
        if(account?.id!=id)lists.clear()
        account=TrackerCachedAccount(id,name);persist()
    }
    @Synchronized fun get(key:String):TrackerListSnapshot? = if(enabled)lists[key]else null
    @Synchronized fun put(key:String,value:TrackerListSnapshot) {
        if(!enabled)return
        lists.remove(key);lists[key]=value
        while(lists.size>24)lists.remove(lists.keys.first())
        persist()
    }
    @Synchronized fun complete(key:String,expected:TrackerListSnapshot,value:TrackerListSnapshot) {
        // A newer request, edit, disconnect, or cache toggle must win over this UI follow-up.
        if(enabled && lists[key]===expected) { lists[key]=value;persist() }
    }
    @Synchronized fun setEnabled(value:Boolean) {
        preferences.edit().putBoolean("cache_lists",value).commit()
        if(!value){lists.clear();file.delete()}else persist()
    }
    @Synchronized fun update(saved:TrackedAnime) {
        lists.replaceAll { key, snapshot ->
            val matching=snapshot.entries.any{it.id==saved.id}
            val home=key.startsWith("home:")
            if(!matching&&!home&&key!="rated")snapshot else {
                val entries=snapshot.entries.map{if(it.id==saved.id)it.copy(watched=saved.watched,status=saved.status,personalScore=saved.personalScore?:it.personalScore)else it}
                val selected=key.removePrefix("home:")
                val filtered=if(home)entries.filter{it.status==selected}else entries
                val updated=if(key=="rated")trackerRatedRows(entries,saved)
                    else if(home&&saved.status==selected)listOf(saved)+filtered.filterNot{it.id==saved.id}else filtered
                snapshot.copy(entries=updated,checkedAt=0,
                    nextOffset=snapshot.nextOffset?.let{it+updated.size-snapshot.entries.size})
            }
        }
        persist()
    }
    @Synchronized fun clear() { lists.clear();account=null;file.delete() }
    fun now()=clock()
    private fun persist() {
        if(!enabled)return
        val owner=account?:return
        try {
            val values=JSONObject()
            lists.forEach { (key,snapshot) -> values.put(key,JSONObject().put("entries",JSONArray(snapshot.entries.map(::encode)))
                .put("next",snapshot.nextOffset?:-1).put("page",JSONArray(snapshot.pageIds)).put("checked",snapshot.checkedAt)) }
            val bytes=JSONObject().put("version",1).put("account",owner.id).put("name",owner.name).put("lists",values)
                .toString().toByteArray(Charsets.UTF_8)
            if(bytes.size>16*1024*1024)return
            val output=file.startWrite()
            try { output.write(bytes);file.finishWrite(output) }catch(failure:Exception){file.failWrite(output)}
        } catch(_:Exception) { /* Optional cache failure never changes a confirmed MAL action. */ }
    }
    private fun encode(a:TrackedAnime)=JSONObject().put("id",a.id).put("title",a.title).put("total",a.total)
        .put("watched",a.watched).put("status",a.status?:JSONObject.NULL).put("year",a.year)
        .put("poster",a.poster?:JSONObject.NULL).put("large",a.largePoster?:JSONObject.NULL)
        .put("genres",JSONArray(a.genres)).put("alternatives",JSONArray(a.alternatives)).put("season",a.season)
        .put("airing",a.airing).put("genreIds",JSONObject(a.genreIds)).put("personalScore",a.personalScore?:JSONObject.NULL)
    private fun decode(o:JSONObject):TrackedAnime {
        fun text(key:String)=o.opt(key) as? String
        fun strings(key:String)=o.optJSONArray(key)?.let { array -> (0 until array.length()).map{array.getString(it)} }.orEmpty()
        require(o.getInt("id")>0&&o.getString("title").isNotBlank()&&o.getInt("total")>=0&&o.getInt("watched")>=0)
        val genres=o.optJSONObject("genreIds")
        return TrackedAnime(o.getInt("id"),o.getString("title"),o.getInt("total"),o.getInt("watched"),text("status"),o.getInt("year"),
            poster=text("poster"),genres=strings("genres"),season=o.optString("season"),airing=o.optString("airing"),
            largePoster=text("large"),alternatives=strings("alternatives"),personalScore=o.optInt("personalScore",-1).takeIf{it in 0..10},
            genreIds=genres?.keys()?.asSequence()?.associateWith{genres.getInt(it)}.orEmpty())
    }
    private fun validKey(key:String):Boolean = when {
        key=="rated"->true
        key.startsWith("home:")->key.removePrefix("home:") in listOf("watching","completed","on_hold","dropped","plan_to_watch")
        key.startsWith("search:")->key.removePrefix("search:").let{it.isNotBlank()&&it.length<=64}
        key.startsWith("season:")->key.split(':').let{it.size==3&&it[1].toIntOrNull() in 1900..3000&&Season.entries.any{season->season.name==it[2]}}
        else->false
    }
}

internal fun trackerListChanged(old:List<TrackedAnime>, fresh:TrackerListSnapshot):Boolean {
    fun summary(a:TrackedAnime)=a.copy(synopsis="",information=AnimeInformation(),related=emptyList())
    return old.take(fresh.entries.size).map(::summary)!=fresh.entries.map(::summary) ||
        (fresh.nextOffset==null&&old.size!=fresh.entries.size)
}

internal fun trackerListOrderChanged(old:List<TrackedAnime>,fresh:TrackerListSnapshot):Boolean =
    old.take(fresh.entries.size).map{it.id}!=fresh.entries.map{it.id} ||
        (fresh.nextOffset==null&&old.size!=fresh.entries.size)

internal fun trackerShouldDeferListUpdate(old:List<TrackedAnime>,fresh:TrackerListSnapshot,
    scrolled:Boolean,dirtyDraft:Boolean,visible:Boolean):Boolean =
    !visible || dirtyDraft || scrolled && trackerListOrderChanged(old,fresh)
