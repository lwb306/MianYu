package cn.mianyu.asmr.translation

import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serial decoding avoids competing with playback. Identical visible strings share a result.
 * Old jobs may not repopulate a cleared cache after lock, language change or teardown. */
internal class TranslationCache(
    private val permitted: (Boolean)->Boolean,
    private val predict: (String, ()->Boolean)->String?
) {
    private val worker=Mutex()
    private val stored=object:LinkedHashMap<String,String>(96,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,String>) = size>480
    }
    @Volatile private var generation=0L

    fun clear()=synchronized(stored) {
        generation++
        stored.clear()
    }

    fun cached(raw:String,restricted:Boolean):String? = synchronized(stored) {
        if (permitted(restricted)) stored[raw] else null
    }

    suspend fun translate(raw:String,restricted:Boolean):String {
        if (!permitted(restricted) || !JapaneseText.needs(raw)) return raw
        val session=generation
        val job:Job=currentCoroutineContext().job
        fun stopped() = !job.isActive || session!=generation || !permitted(restricted)
        return worker.withLock {
            if (stopped()) return@withLock raw
            cached(raw,restricted)?.let { return@withLock it }
            val value=JapaneseText.translate(raw) { part ->
                if (stopped()) null else predict(part,::stopped)
            }
            currentCoroutineContext().ensureActive()
            synchronized(stored) {
                if (stopped()) raw else {
                    stored[raw]=value
                    value
                }
            }
        }
    }
}
