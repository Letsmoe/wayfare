package dev.letsmoe.wayfare.session.sync

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

internal actual fun deflate(data: ByteArray): ByteArray {
    val deflater = Deflater(Deflater.BEST_COMPRESSION)
    deflater.setInput(data)
    deflater.finish()
    val output = ByteArrayOutputStream(data.size / 2 + 64)
    val buffer = ByteArray(8192)
    while (!deflater.finished()) output.write(buffer, 0, deflater.deflate(buffer))
    deflater.end()
    return output.toByteArray()
}

internal actual fun inflate(data: ByteArray): ByteArray {
    val inflater = Inflater()
    inflater.setInput(data)
    val output = ByteArrayOutputStream(data.size * 4)
    val buffer = ByteArray(8192)
    while (!inflater.finished()) {
        val count = inflater.inflate(buffer)
        if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) error("truncated compressed data")
        output.write(buffer, 0, count)
        check(output.size() <= MAX_INFLATED) { "compressed data expands too far" }
    }
    inflater.end()
    return output.toByteArray()
}

/** A game definition is a few hundred KB at most; refuse anything that would expand beyond this. */
private const val MAX_INFLATED = 8 * 1024 * 1024
