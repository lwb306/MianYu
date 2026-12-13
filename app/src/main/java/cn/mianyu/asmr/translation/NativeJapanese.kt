package cn.mianyu.asmr.translation

import android.content.res.AssetManager
import androidx.annotation.Keep
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@Keep
internal class InferenceGuard(private val stop:()->Boolean) {
    fun cancelled():Boolean = stop()
}

/** Loaded on a worker only for a Japanese phrase that isn't in the ASMR glossary. */
@Keep
internal class NativeJapanese(private val assets:AssetManager) {
    private class Model(val weights:ByteBuffer, val pieces:JapanesePieces)
    private val failed=MutableStateFlow(false)
    val unavailable=failed.asStateFlow()
    private val model by lazy {
        System.loadLibrary("miyu_ja")
        val weights=assets.openFd("ja_zh.mym").use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use {
                it.channel.map(FileChannel.MapMode.READ_ONLY,descriptor.startOffset,descriptor.length)
            }
        }
        val pieces=assets.open("ja_zh.vocab").bufferedReader(Charsets.UTF_8).use { it.readLines() }
        Model(weights,JapanesePieces(pieces))
    }

    private external fun decode(weights:ByteBuffer,ids:IntArray,guard:InferenceGuard):IntArray?

    fun predict(text:String,stop:()->Boolean):String? {
        if (failed.value || stop()) return null
        return try {
            val data=model
            val ids=data.pieces.encode(text) ?: return null
            val output=decode(data.weights,ids,InferenceGuard(stop)) ?: return null
            data.pieces.decode(output)
        } catch (e:CancellationException) {
            throw e
        } catch (_:LinkageError) {
            failed.value=true
            null
        } catch (_:Exception) {
            failed.value=true
            null
        }
    }
}
