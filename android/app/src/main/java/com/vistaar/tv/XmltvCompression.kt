package com.vistaar.tv

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.util.zip.GZIPInputStream

internal class XmltvDecodedStream(val stream: InputStream, val gzipLayers: Int) : Closeable {
    override fun close() = stream.close()
}

/** Detect compression by bytes, not URL or headers; handles transparent and double gzip safely. */
internal fun openXmltvStream(input: InputStream): XmltvDecodedStream {
    var stream = BufferedInputStream(input)
    var layers = 0
    while (layers < 2) {
        stream.mark(2)
        val first = stream.read(); val second = stream.read()
        stream.reset()
        if (first != 0x1f || second != 0x8b) break
        stream = BufferedInputStream(GZIPInputStream(stream)); layers++
    }
    return XmltvDecodedStream(stream, layers)
}
