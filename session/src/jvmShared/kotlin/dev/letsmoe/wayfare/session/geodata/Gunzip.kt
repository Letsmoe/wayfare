package dev.letsmoe.wayfare.session.geodata

import java.util.zip.GZIPInputStream

internal actual fun gunzip(data: ByteArray): ByteArray = GZIPInputStream(data.inputStream()).use { it.readBytes() }
