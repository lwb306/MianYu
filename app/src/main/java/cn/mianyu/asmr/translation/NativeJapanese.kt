package cn.mianyu.asmr.translation

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import android.os.SharedMemory
import android.system.ErrnoException
import android.system.OsConstants
import androidx.annotation.RequiresApi
import androidx.annotation.Keep
import java.io.File
import java.io.RandomAccessFile
import java.io.InputStream
import java.util.zip.InflaterInputStream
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
internal class NativeJapanese(private val context:Context) {
    private class Model(val weights:ByteBuffer, val pieces:JapanesePieces)
    private val failed=MutableStateFlow(false)
    val unavailable=failed.asStateFlow()
    private val model by lazy {
        System.loadLibrary("miyu_ja")
        val weights=JapaneseWeights.load(context)
        val pieces=InflaterInputStream(context.assets.open("ja_zh.vocabz"))
            .bufferedReader(Charsets.UTF_8).use { it.readLines() }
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

/** One lossless copy, created only when a phrase needs inference. No unpacked model
 * is kept on disk between runs. The native decoder reads a direct, read-only buffer. */
internal object JapaneseWeights {
    const val SIZE=78_504_288

    internal fun unpack(input:InputStream, expected:Int, write:(ByteArray,Int)->Unit) {
        val buffer=ByteArray(65536)
        var remaining=expected
        InflaterInputStream(input.buffered(65536)).use { stream ->
            while (true) {
                val n=stream.read(buffer)
                if (n<0) break
                require(n<=remaining) { "Model too large" }
                write(buffer,n)
                remaining-=n
            }
        }
        require(remaining==0) { "Truncated model" }
    }

    private fun open(context:Context)=context.assets.open("ja_zh.mymz",AssetManager.ACCESS_STREAMING)

    @RequiresApi(27)
    private fun memory(context:Context):ByteBuffer = SharedMemory.create("ja_zh",SIZE).use { region ->
        val writable=region.mapReadWrite()
        try {
            unpack(open(context),SIZE) { bytes,n -> writable.put(bytes,0,n) }
        } finally { SharedMemory.unmap(writable) }
        check(region.setProtect(OsConstants.PROT_READ))
        region.mapReadOnly()
    }

    fun load(context:Context):ByteBuffer {
        if (Build.VERSION.SDK_INT>=27) {
            try { return memory(context) } catch (_:ErrnoException) {
                // Some devices cannot allocate a shared memory region of this size.
            }
        }
        return fileMapping(context)
    }

    /** Android 8.0 fallback. Unlink the scratch file while the descriptor is open. */
    internal fun fileMapping(context:Context):ByteBuffer {
        val file=File.createTempFile("weights-",".tmp",context.cacheDir)
        try {
            return RandomAccessFile(file,"rw").use { tmp ->
                check(file.delete())
                // Write before mapping so insufficient disk space reports an IOException.
                unpack(open(context),SIZE) { bytes,n -> tmp.write(bytes,0,n) }
                tmp.channel.map(FileChannel.MapMode.READ_ONLY,0,SIZE.toLong())
            }
        } finally {
            if (file.exists()) file.delete()
        }
    }
}
