package cn.mianyu.asmr

import cn.mianyu.asmr.translation.JapaneseWeights
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.*
import org.junit.Test

class JapaneseWeightsTest {
    private val raw=ByteArray(175_003) { (it%103).toByte() }
    private val packed=ByteArrayOutputStream().apply {
        DeflaterOutputStream(this).use { it.write(raw) }
    }.toByteArray()

    private fun unpack(expected:Int,bytes:ByteArray=packed) = ByteArrayOutputStream().apply {
        JapaneseWeights.unpack(bytes.inputStream(),expected) { buffer,n -> write(buffer,0,n) }
    }.toByteArray()

    @Test fun losslessAcrossBufferBoundaries() {
        assertArrayEquals(raw,unpack(raw.size))
    }

    @Test fun refusesWrongLengthOrIncompleteStream() {
        assertThrows(IllegalArgumentException::class.java) { unpack(raw.size-1) }
        assertThrows(IllegalArgumentException::class.java) { unpack(raw.size+1) }
        assertThrows(IOException::class.java) { unpack(raw.size,packed.copyOf(packed.size-1)) }
    }
}
