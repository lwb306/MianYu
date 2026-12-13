package cn.mianyu.asmr.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
data class Settings(
    val feeds: List<String> = emptyList(),
    val adultFeeds: List<String> = emptyList(),
    val checkUpdates: Boolean = true,
    val hideSamples: Boolean = false,
    val wifiOnly: Boolean = false,
    val hideRestrictedArt: Boolean = true,
    val keepHistory: Boolean = true,
    val speed: Float = 1f,
    val translateJapanese: Boolean = true,
)

fun Settings.feedsFor(adult: Boolean) = if (adult) adultFeeds else feeds

/** Older builds also persisted the default list verbatim after "restore defaults". */
internal fun Settings.migrateDefaults(): Settings {
    val oldDefaults=setOf("ac1a7faf4c2635e7bfd74c68","d968d2b02e92386766443c76",
        "13185aff9997ab3baa1175c7","a69e9597b0ae5e44d2711bf5")
    return if (feeds.isNotEmpty() && feeds.map { it.stableId() }.toSet()==oldDefaults)
        copy(feeds=emptyList()) else this
}

class Library(context: Context) {
    private val prefs = context.getSharedPreferences("library_v1", Context.MODE_PRIVATE)
    private inline fun <reified T> read(key: String, default: T): T = runCatching {
        codec.decodeFromString<T>(prefs.getString(key, null) ?: return default)
    }.getOrDefault(default)

    private inline fun <reified T> store(key: String, value: T) =
        prefs.edit { putString(key, codec.encodeToString(value)) }

    private val _settings = MutableStateFlow(read("settings", Settings()).migrateDefaults())
    private val _favorites = MutableStateFlow(read("liked", emptyList<Work>()).map { it.migrated() })
    private val _history = MutableStateFlow(read("history", emptyList<Listening>()).map { it.copy(work=it.work.migrated()) })
    private val priorKey=listOf("catalog_v4","catalog_v3","catalog_v2").firstOrNull(prefs::contains)
    private fun restored(): Catalog {
        val old=read(priorKey ?: return Catalog(),Catalog())
        return old.forAsmrLibrary(priorKey!="catalog_v4")
    }
    private val _cache = MutableStateFlow(restored())
    init {
        if (priorKey!=null && priorKey!="catalog_v4") prefs.edit {
            putString("catalog_v4",codec.encodeToString(_cache.value))
            remove("catalog_v3")
            remove("catalog_v2")
        }
    }
    private val observed=mutableMapOf<String,Rating>()
    fun permitted(work: Work) = work.eligible && (observed[work.id] ?: work.rating)==work.rating
    val settings = _settings.asStateFlow()
    val favorites = _favorites.asStateFlow()
    val history = _history.asStateFlow()
    val cache = _cache.asStateFlow()

    fun update(value: Settings) {
        _settings.value = value
        store("settings",value)
    }

    fun toggle(work: Work): Boolean {
        if (!permitted(work)) return false
        val current = favorites.value
        val exists = current.any { it.id == work.id }
        _favorites.value = if (exists) current.filterNot { it.id == work.id } else listOf(work) + current
        store("liked",favorites.value)
        return !exists
    }

    fun record(value: Listening) {
        if (!settings.value.keepHistory || !permitted(value.work)) return
        _history.value = listOf(value.copy(savedAt = System.currentTimeMillis())) +
            history.value.asSequence().filterNot { it.work.id == value.work.id }.take(59)
        store("history",history.value)
    }

    /** A change of age or sound type takes effect in all views, including open details. */
    fun applyCatalog(incoming: Catalog,adult: Boolean) {
        applyMetadata(incoming)
        cache(cache.value.mergeSection(adult,incoming))
    }

    // Details from the isolated site can update a saved item but never get merged into RSS.
    fun applyMetadata(incoming: Catalog) {
        val fresh=incoming.works.associateBy { it.id }
        observed.putAll(incoming.observed)
        fun revise(work: Work) = fresh[work.id] ?: if (incoming.withdraws(work))
            work.copy(rating=Rating.UNKNOWN,labelVersion=0) else work
        val liked=favorites.value.map(::revise)
        if (liked!=favorites.value) {
            _favorites.value=liked
            store("liked",liked)
        }
        val recent=history.value.map { old ->
            val current=revise(old.work)
            if (current.fromHentai && current!=old.work) {
                val key=old.index.takeIf { it in old.work.tracks.indices }?.let(old.work::key)
                val index=current.tracks.indices.firstOrNull { current.key(it)==key }
                old.copy(work=current,index=index ?: 0,ms=if (index!=null) old.ms else 0L)
            } else old.copy(work=current)
        }
        if (recent!=history.value) {
            _history.value=recent
            store("history",recent)
        }
    }

    fun clearHistory() {
        _history.value = emptyList()
        prefs.edit { remove("history") }
    }

    fun cache(value: Catalog) {
        _cache.value = value.copy(works=value.works.filter(Work::eligible),observed=emptyMap())
        store("catalog_v4",cache.value)
    }
}
