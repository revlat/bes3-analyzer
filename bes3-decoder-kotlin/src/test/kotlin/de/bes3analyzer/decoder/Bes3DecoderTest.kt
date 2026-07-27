package de.bes3analyzer.decoder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Baut den kleinstmoeglichen Protobuf-Varint fuer [value] (Testhilfe). */
private fun encodeVarint(value: Long): ByteArray {
    var v = value
    val bytes = mutableListOf<Byte>()
    do {
        var b = (v and 0x7F).toInt()
        v = v ushr 7
        if (v != 0L) b = b or 0x80
        bytes.add(b.toByte())
    } while (v != 0L)
    return bytes.toByteArray()
}

class Bes3DecoderTest {

    @Test
    fun `varint round trip`() {
        for (v in listOf(0L, 1L, 127L, 128L, 300L, 16384L, 123456789L)) {
            val encoded = encodeVarint(v)
            val (decoded, next) = readVarint(encoded)
            assertEquals(v, decoded)
            assertEquals(encoded.size, next)
        }
    }

    @Test
    fun `decodeFrame extracts speed from CAN-FD payload`() {
        val header = ByteArray(12)
        val tag = hexToBytes("001C982D")
        val field = byteArrayOf(0x08) + encodeVarint(2500)
        val result = decodeFrame(header + tag + field)
        assertEquals(25.0, result["geschwindigkeit_kmh"])
    }

    @Test
    fun `decodeFrame ignores frames shorter than the header`() {
        assertTrue(decodeFrame(ByteArray(4)).isEmpty())
    }

    @Test
    fun `decodeFrame decodes packed reachable range array`() {
        val header = ByteArray(12)
        val tag = hexToBytes("9857")
        val packed = byteArrayOf(0x0A, 0x04, 80, 60, 40, 20)
        val result = decodeFrame(header + tag + packed)
        assertEquals(listOf(80L, 60L, 40L, 20L), result["reichweite_km_je_modus"])
    }

    @Test
    fun `decodeFrame decodes boolean motor support flag`() {
        val header = ByteArray(12)
        val tag = hexToBytes("00109883")
        val field = byteArrayOf(0x08, 0x01)
        val result = decodeFrame(header + tag + field)
        assertEquals(true, result["motorunterstuetzung_aktiv"])
    }

    @Test
    fun `decodeBleFrame resolves signals via lower 16 bits of the entry id`() {
        val field = byteArrayOf(0x08) + encodeVarint(2500)
        val bleFrame = byteArrayOf(0x30, (2 + field.size).toByte(), 0x98.toByte(), 0x2D) + field
        val result = decodeBleFrame(bleFrame)
        assertEquals(25.0, result["geschwindigkeit_kmh"])
    }

    @Test
    fun `decodeBleFrame treats a missing data field as zero`() {
        val bleFrame = byteArrayOf(0x30, 0x02, 0x98.toByte(), 0x2D)
        val result = decodeBleFrame(bleFrame)
        assertEquals(0.0, result["geschwindigkeit_kmh"])
    }

    @Test
    fun `parseBleLine splits a dash-separated line with leading timestamp`() {
        val (ts, data) = parseBleLine("12.5 30-04-98-2D-08-01")
        assertEquals(12.5, ts)
        assertEquals(listOf<Byte>(0x30, 0x04, 0x98.toByte(), 0x2D, 0x08, 0x01), data!!.toList())
    }

    @Test
    fun `isBleLog detects CSV headers from bes3-canfd-logger`() {
        val tmp = File.createTempFile("bes3", ".csv")
        tmp.writeText("Timestamp,ID,DLC,Data\n0.1,409,8,0000000000000000\n")
        try {
            assertFalse(isBleLog(tmp.path))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `isBleLog treats anything without a Timestamp header as a BLE log`() {
        val tmp = File.createTempFile("bes3", ".txt")
        tmp.writeText("30-04-98-2D-08-01\n")
        try {
            assertTrue(isBleLog(tmp.path))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `extractAsciiStrings requires the same string in multiple frames`() {
        val header = ByteArray(12)
        val payload = "BDU3740".toByteArray(Charsets.US_ASCII)
        val hex = (header + payload).toHexUpper()
        val tmp = File.createTempFile("bes3", ".csv")
        tmp.writeText("Timestamp,ID,DLC,Data\n0.1,409,20,$hex\n0.2,409,20,$hex\n0.3,409,20,$hex\n")
        try {
            val strings = extractAsciiStrings(tmp.path)
            assertTrue("BDU3740" in strings)
            assertEquals(3, strings.getValue("BDU3740").count)
        } finally {
            tmp.delete()
        }
    }
}
