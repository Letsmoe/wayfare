package dev.letsmoe.wayfare.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class Sha256Test {
    @Test
    fun `digests match the published test vectors`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.digest(ByteArray(0)).toHex(),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.digest("abc".encodeToByteArray()).toHex(),
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.digest("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()).toHex(),
        )
        assertEquals(
            "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0",
            Sha256.digest(ByteArray(1_000_000) { 'a'.code.toByte() }).toHex(),
        )
    }

    @Test
    fun `hex round-trips`() {
        val bytes = byteArrayOf(0, 1, -1, 127, -128)
        assertEquals("0001ff7f80", bytes.toHex())
        assertEquals(bytes.toList(), "0001ff7f80".hexToBytes().toList())
    }
}
