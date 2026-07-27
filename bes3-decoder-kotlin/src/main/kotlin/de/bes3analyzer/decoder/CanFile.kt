package de.bes3analyzer.decoder

import java.io.File

/**
 * Liest eine CSV (`Timestamp,ID,DLC,Data`, wie sie bes3-canfd-logger
 * schreibt), ruft intern decodeFrame() je Zeile auf und sammelt die Treffer
 * zu Zeitreihen {signalname: [(timestamp, wert), ...]}.
 *
 * Erwartet unquotiertes CSV wie vom Logger geschrieben (keine Kommas
 * innerhalb eines Feldes) -- einfache String.split(",") reicht daher.
 */
fun decodeFile(path: String): Map<String, List<Pair<Double, Any?>>> {
    val out = SIGNALS.keys.associateWithTo(LinkedHashMap()) { mutableListOf<Pair<Double, Any?>>() }
    File(path).useLines { lines ->
        val it = lines.iterator()
        if (it.hasNext()) it.next() // Kopfzeile ueberspringen
        while (it.hasNext()) {
            val row = it.next().split(",")
            if (row.size < 4) continue
            val ts = row[0].toDouble()
            val data = hexToBytes(row[3])
            for ((name, value) in decodeFrame(data)) {
                out[name]!!.add(ts to value)
            }
        }
    }
    return out
}

/**
 * Liest die konfigurierbare Fahrmodus-Liste aus ID 401 (Reihenfolge = Index).
 *
 * Format je Eintrag: 0x0a <laenge> <ascii-name>. Gibt {index: name} zurueck,
 * sonst die Default-Namen (MODI_DEFAULT).
 */
fun extractModeList(path: String): Map<Int, String> {
    val off = "OFF".toByteArray(Charsets.US_ASCII)
    val turbo = "TURBO".toByteArray(Charsets.US_ASCII)
    File(path).useLines { lines ->
        val it = lines.iterator()
        if (it.hasNext()) it.next()
        while (it.hasNext()) {
            val row = it.next().split(",")
            if (row.size < 4 || row[1] != "401") continue
            val b = hexToBytes(row[3])
            val offIdx = b.indexOfSubsequence(off)
            if (offIdx < 0 || b.indexOfSubsequence(turbo) < 0) continue
            val names = mutableListOf<String>()
            // Python nutzt hier negative Indizierung (Wraparound), falls
            // start < 0 -- absichtlich nicht nachgebildet, stattdessen sauber
            // abgebrochen, da dieser Fall in der Praxis nicht auftritt.
            var i = offIdx - 2
            while (i >= 0 && i + 2 <= b.size && b[i] == 0x0A.toByte()) {
                val ln = b[i + 1].toInt() and 0xFF
                if (i + 2 + ln > b.size) break
                val name = b.copyOfRange(i + 2, i + 2 + ln)
                if (name.isEmpty() || !name.all { c -> (c.toInt() and 0xFF) in 32 until 127 }) break
                names.add(String(name, Charsets.US_ASCII))
                i += 2 + ln
            }
            if (names.isNotEmpty()) {
                return names.withIndex().associate { (idx, n) -> idx to n }
            }
        }
    }
    return MODI_DEFAULT.toMap()
}

/** Ein wiederkehrender ASCII-String und die CAN-IDs, in denen er auftauchte. */
data class AsciiStringInfo(var count: Int = 0, val canIds: MutableSet<String> = mutableSetOf())

private val ASCII_RUN = Regex("[\\x20-\\x7e]{6,}")

/**
 * Findet wiederkehrende druckbare ASCII-Teilstrings (>=6 Zeichen) ueber alle
 * Frames einer Aufnahme -- Bauteil-Typcodes, Modus-Namen, Region/
 * Geschwindigkeitsbegrenzung, Parameter-Codes, Teile-/Seriennummern etc.
 * Generischer strings(1)-artiger Scan, keine Interpretation der Bedeutung --
 * ABER jeder String wird mit der Menge der CAN-IDs zurueckgegeben, in denen
 * er auftaucht.
 *
 * Bei Antriebsstrang-Frames werden die ersten 12 Byte (MAC+Freshness-Header)
 * uebersprungen; die Ladegeraet-/Akku-Domaene (CAN-ID beginnt mit "6") hat
 * keinen solchen Header und wird komplett gescannt.
 *
 * Nur Strings, die in mindestens [minCount] VERSCHIEDENEN Frames auftauchen,
 * werden zurueckgegeben (filtert Zufallsrauschen im Header).
 */
fun extractAsciiStrings(path: String, minCount: Int = 3): Map<String, AsciiStringInfo> {
    val found = LinkedHashMap<String, AsciiStringInfo>()
    File(path).useLines { lines ->
        val it = lines.iterator()
        if (it.hasNext()) it.next()
        while (it.hasNext()) {
            val row = it.next().split(",")
            if (row.size < 4) continue
            val canId = row[1]
            val data = hexToBytes(row[3])
            val body = if (canId.startsWith("6")) data else data.copyOfRange(minOf(12, data.size), data.size)
            // ISO-8859-1 bildet jedes Byte 1:1 auf denselben Codepoint ab --
            // damit funktioniert der Regex ueber Rohbytes wie in Python.
            val bodyStr = String(body, Charsets.ISO_8859_1)
            for (m in ASCII_RUN.findAll(bodyStr)) {
                val entry = found.getOrPut(m.value) { AsciiStringInfo() }
                entry.count += 1
                entry.canIds.add(canId)
            }
        }
    }
    return found.filterValues { it.count >= minCount }
}

/** Bekannte Bosch-Bauteil-Typcodes, siehe "Klartext-Kennungen" in der Haupt-README. */
val KNOWN_COMPONENT_CODES: Map<String, String> = linkedMapOf(
    "BDU3740" to "Antriebseinheit/Motor (Performance Line CX)",
    "BBP3770" to "Akku (Battery Pack)",
    "BCM3100" to "ConnectModule",
    "BHU3600" to "Bedien-/Steuereinheit (Display)",
)

/** Bekannte CAN-ID-Domaenen fuer Klartext-Strings, siehe "Klartext-Kennungen"
 * bzw. "Ladegeraet-/Akku-Domaene (6xx)" in der Haupt-README. Beobachtung,
 * keine offizielle Spezifikation -- nur als Einordnungshilfe gedacht. */
val CAN_ID_HINTS: Map<String, String> = linkedMapOf(
    "613" to "Ladegeraet-Seriennummer/EN-Nummer",
    "603" to "Akku-Seriennummer",
    "401" to "Konfig-/Parameter-Tabelle",
    "3C2" to "Konfig-/Parameter-Tabelle",
    "409" to "Konfig-/Parameter-Tabelle",
)

/**
 * Ordnet eine Menge CAN-IDs (aus extractAsciiStrings) einer bekannten Domaene
 * zu, wenn eine der IDs in CAN_ID_HINTS bekannt ist -- zeigt sonst (bzw.
 * zusaetzlich) die rohen IDs, damit auch unbekannte, aber stabile
 * ID-Kombinationen sichtbar bleiben.
 */
fun describeCanIds(canIds: Set<String>): String {
    val idsStr = canIds.sorted().joinToString(",")
    val hints = canIds.mapNotNull { CAN_ID_HINTS[it] }.toSortedSet()
    return if (hints.isNotEmpty()) "$idsStr [${hints.joinToString("/")}]" else idsStr
}

/**
 * Format-Erkennung: CAN-CSV-Logs von bes3-canfd-logger haben immer eine
 * Kopfzeile, deren erstes Feld woertlich "Timestamp" ist. Alles andere gilt
 * als BLE-Hex-Log.
 */
fun isBleLog(path: String): Boolean {
    File(path).useLines { lines ->
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val firstField = trimmed.split(",", limit = 2)[0].trim()
            return firstField.lowercase() != "timestamp"
        }
    }
    return false
}
