package dev.letsmoe.wayfare.ui.platform

import io.nayuki.qrcodegen.QrCode

// Compiled by both the jvm and the android target (see ui/build.gradle.kts).
actual fun encodeQr(text: String): QrMatrix {
    val qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM)
    val modules = BooleanArray(qr.size * qr.size) { qr.getModule(it % qr.size, it / qr.size) }
    return QrMatrix(qr.size, modules)
}
