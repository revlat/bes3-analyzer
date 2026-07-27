package de.bes3analyzer.decoder

/** Wandelt einen Hex-String (z. B. "001C982D" oder "08 56") in Bytes um. */
fun hexToBytes(hex: String): ByteArray {
    val clean = hex.trim()
    require(clean.length % 2 == 0) { "Hex-String mit ungerader Laenge: $hex" }
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

fun ByteArray.toHexUpper(): String = joinToString("") { "%02X".format(it) }

/** Aequivalent zu Pythons `bytes.find()`: erster Index von [sub] ab [from], sonst -1. */
fun ByteArray.indexOfSubsequence(sub: ByteArray, from: Int = 0): Int {
    if (sub.isEmpty()) return from.coerceIn(0, size)
    outer@ for (i in from..size - sub.size) {
        for (j in sub.indices) {
            if (this[i + j] != sub[j]) continue@outer
        }
        return i
    }
    return -1
}
