package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class XmltvCompressionTest {
    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(bytes) }
    }.toByteArray()

    @Test fun readsPlainGzipAndDoubleGzipByMagicBytes() {
        val xml = "<tv><channel id=\"9XM.in@SD\"/></tv>".toByteArray()
        listOf(xml to 0, gzip(xml) to 1, gzip(gzip(xml)) to 2).forEach { (bytes, count) ->
            openXmltvStream(ByteArrayInputStream(bytes)).use { decoded ->
                assertEquals(count, decoded.gzipLayers)
                assertEquals(String(xml), decoded.stream.readBytes().toString(Charsets.UTF_8))
            }
        }
    }
}
