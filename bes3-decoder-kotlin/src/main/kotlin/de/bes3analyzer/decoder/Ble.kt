package de.bes3analyzer.decoder

import java.io.File

// ============================================================================
// BLE-Unterstuetzung
//
// CAN-FD und BLE sind zwei Transportwege desselben Bosch-Smart-Systems mit
// demselben Protobuf-Varint-Wire-Format und denselben Signal-IDs. Verifiziert:
// die 2-Byte-ID im BLE-Frame ist identisch mit den unteren 16 Bit der 4-Byte-
// Entry-ID (z. B. BLE-ID `98 2D` <-> CAN-Entry-ID `001C982D`, Geschwindigkeit).
// Deshalb hier keine eigene Signal-Tabelle -- SIGNALS und die Per-Signal-
// Funktionen aus Signals.kt werden unveraendert wiederverwendet, nur der
// Rahmen wird anders geparst.
//
// BLE-Frame-Format (ein Frame traegt genau ein Signal):
//
//     30 <len> <id_hi> <id_lo> [ 08 <varint...> ]
//
//     - 0x30: Startbyte.
//     - len: Anzahl Bytes NACH dem Laengenbyte (Framegroesse gesamt = 2 + len).
//     - id_hi/id_lo: 2-Byte-Signal-ID (big-endian) = untere 16 Bit der
//       CAN-Entry-ID.
//     - Feld: Protobuf-Wire-Format wie bei CAN (0x08 = Tag "Feld 1, Varint"),
//       kann fehlen (len == 2) -- das bedeutet Wert 0, siehe decodeBleFrame().
//
// Eine einzelne BLE-Notification kann mehrere `30...`-Frames hintereinander
// enthalten (bis zur MTU-Grenze); decodeBleFrame() verarbeitet einen Puffer
// mit einem oder mehreren Frames.
//
// WICHTIG -- kein BLE-Client: dieser Abschnitt baut KEINE BLE-Verbindung auf,
// kennt keine UUID und enthaelt keine Bluetooth-Stack-Logik. "Live" heisst
// hier ausschliesslich, dass decodeBleFrame(bytes) pro eintreffender
// Notification aufgerufen wird -- woher die Bytes kommen (Log, Sniffer, der
// Android BLE-Stack selbst), ist irrelevant.
// ============================================================================

// Signale, die zwar in SIGNALS stehen, aber auf BLE nicht ueber dieses
// Kurzframe-Format aufloesbar sind -- werden aus dem LOW16-Lookup ausgelassen.
//
// antriebsstrom_a (000061A8): einziges Signal OHNE 0x08-Marker (rohe 64-Bit-
// BE-Bytes), gehoert zu einem CAN-spezifischen Schema und taucht auf BLE
// praktisch nicht in diesem Format auf. Ausgelassen, damit ein 985x-Varint nie
// faelschlich als 64-Bit-Rohwert interpretiert wird.
private val CAN_ONLY = setOf("antriebsstrom_a")

/**
 * Baut aus SIGNALS den Lookup "letzte 4 Hex-Zeichen der Entry-ID" ->
 * (signalname, SignalSpec). Bei einer Kollision (zwei verschiedene Entry-IDs
 * mit denselben unteren 16 Bit) wird eine Warnung ausgegeben und die
 * betroffene ID aus dem Lookup ausgelassen (mehrdeutig -> keine sichere
 * BLE-Aufloesung moeglich). Im aktuellen SIGNALS-Stand gibt es keine
 * Kollision -- der Guard ist reine Zukunftssicherung.
 */
private fun buildLow16(): Map<String, Pair<String, SignalSpec>> {
    val byKey = LinkedHashMap<String, MutableList<Pair<String, SignalSpec>>>()
    for ((name, spec) in SIGNALS) {
        if (name in CAN_ONLY) continue
        val key = spec.tagHex.takeLast(4).uppercase()
        byKey.getOrPut(key) { mutableListOf() }.add(name to spec)
    }
    val lookup = LinkedHashMap<String, Pair<String, SignalSpec>>()
    for ((key, entries) in byKey) {
        if (entries.size > 1) {
            val names = entries.joinToString(", ") { it.first }
            System.err.println(
                "WARNUNG: BLE-ID $key ist mehrdeutig zwischen mehreren Signalen " +
                    "($names) -- wird aus dem BLE-Lookup ausgelassen."
            )
            continue
        }
        lookup[key] = entries[0]
    }
    return lookup
}

/** "982D" -> (signalname, SignalSpec) */
val LOW16: Map<String, Pair<String, SignalSpec>> = buildLow16()

/**
 * Dekodiert einen rohen BLE-Notification-Puffer, der einen ODER MEHRERE
 * aneinandergereihte `30...`-Frames enthalten kann, und gibt
 * {signalname: wert} fuer alle im Puffer gefundenen Signale zurueck (leere
 * Map, wenn keins passt). Zustandslos -- wie decodeFrame direkt fuer
 * Live-Dekodierung pro eintreffender Notification verwendbar.
 *
 * Unbekannte IDs werden uebersprungen, nicht als Fehler behandelt. Ein Frame
 * ohne Datenfeld (len == 2) wird wie `08 00` behandelt (= Wert 0). Taucht
 * dasselbe Signal mehrfach im selben Puffer auf, gewinnt der letzte Wert (wie
 * bei decodeFrame).
 */
fun decodeBleFrame(data: ByteArray): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    var i = 0
    val n = data.size
    while (i < n) {
        if (data[i] != 0x30.toByte()) {
            i++
            continue
        }
        if (i + 1 >= n) break
        val length = data[i + 1].toInt() and 0xFF
        val frame = data.copyOfRange(i + 2, minOf(i + 2 + length, n))
        i += 2 + length
        if (frame.size < 2) continue

        val id16 = frame.copyOfRange(0, 2).toHexUpper()
        var field = frame.copyOfRange(2, frame.size)
        if (field.isEmpty()) field = byteArrayOf(0x08, 0x00)

        val entry = LOW16[id16] ?: continue
        val (name, spec) = entry
        val value = spec.decode(field)
        if (value != null) out[name] = value
    }
    return out
}

private val HEX_BYTE = Regex("^[0-9A-Fa-f]{2}$")

/**
 * Zerlegt eine Log-Zeile in (timestamp_oder_null, frame_bytes_oder_null).
 *
 * Toleriert `-` und Leerzeichen (inkl. Tab) als Trennzeichen sowie eine
 * optionale fuehrende Timestamp-Spalte: gesucht wird das erste
 * zusammenhaengende Hex-Token '30', alles davor gilt als optionaler
 * Zeitstempel. Zeilen ohne ein solches Token oder mit Nicht-Hex-Muell im
 * Frame-Teil ergeben (null, null).
 *
 * EINSCHRAENKUNG: Der Timestamp muss durch `-` oder Whitespace vom Frame
 * getrennt sein. Ist die Timestamp-Spalte stattdessen per KOMMA abgetrennt
 * (CSV-Stil), verschmilzt das Komma mit der "30" zu einem Token und die
 * Zeile wird NICHT erkannt (ergibt (null, null), kein Crash, aber auch kein
 * Ergebnis).
 */
fun parseBleLine(line: String): Pair<Any?, ByteArray?> {
    val tokens = line.trim().split(Regex("[-\\s]+")).filter { it.isNotEmpty() }
    var start = -1
    for ((idx, tok) in tokens.withIndex()) {
        if (HEX_BYTE.matches(tok) && tok.uppercase() == "30") {
            start = idx
            break
        }
    }
    if (start == -1) return null to null

    val frameTokens = tokens.subList(start, tokens.size)
    if (!frameTokens.all { HEX_BYTE.matches(it) }) return null to null

    val tsRaw = tokens.subList(0, start).joinToString(" ")
    val ts: Any? = tsRaw.toDoubleOrNull() ?: tsRaw.ifEmpty { null }

    val data = hexToBytes(frameTokens.joinToString(""))
    return ts to data
}

/**
 * Liest ein BLE-Hex-Log (ein Frame-Puffer pro Zeile, siehe parseBleLine) und
 * sammelt Zeitreihen ueber decodeBleFrame(): {signalname: [(ts, wert), ...]}.
 * Rueckgabestruktur analog zu decodeFile. Leerzeilen und Nicht-Hex-Muell
 * werden uebersprungen, keine Zeile bringt das Parsen zum Absturz.
 */
fun decodeBleFile(path: String): Map<String, List<Pair<Any, Any?>>> {
    val out = LOW16.values.associateTo(LinkedHashMap()) { (name, _) -> name to mutableListOf<Pair<Any, Any?>>() }
    File(path).useLines { lines ->
        for ((lineNo, line) in lines.withIndex()) {
            if (line.isBlank()) continue
            val (tsRaw, data) = parseBleLine(line)
            if (data == null) continue
            val ts: Any = tsRaw ?: lineNo
            for ((name, value) in decodeBleFrame(data)) {
                out.getOrPut(name) { mutableListOf() }.add(ts to value)
            }
        }
    }
    return out
}
