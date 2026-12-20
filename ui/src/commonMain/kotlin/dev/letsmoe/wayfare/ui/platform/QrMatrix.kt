package dev.letsmoe.wayfare.ui.platform

/** The dark and light squares of a QR code, `size` squares wide. */
class QrMatrix(
    val size: Int,
    private val modules: BooleanArray,
) {
    fun isDark(
        x: Int,
        y: Int,
    ): Boolean = modules[y * size + x]
}

/** Encodes [text] as a QR code. Implemented with a Java library, so only on the JVM and Android. */
expect fun encodeQr(text: String): QrMatrix
