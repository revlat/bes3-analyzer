package de.bes3analyzer.decoder

import java.math.BigInteger

/**
 * Kotlin-Port von decode_bes3.py -- Kernlogik fuer BES3-Signale ueber CAN-FD
 * und BLE (Bosch Smart System, zwei Transportwege desselben Systems).
 *
 * Massgeblich fuer Herleitung/Belege jeder Skala ist weiterhin die
 * Haupt-README (../../README.md) im Repo-Root. Diese Datei ist ein reiner
 * Sprach-Port, keine Neuinterpretation der Signale.
 */

/** Liest einen Protobuf-Varint ab Position [start]. Gibt (Wert, naechste Position) zurueck. */
fun readVarint(b: ByteArray, start: Int = 0): Pair<Long?, Int> {
    var result = 0L
    var shift = 0
    var i = start
    while (i < b.size) {
        val byte = b[i].toInt() and 0xFF
        result = result or ((byte.toLong() and 0x7F) shl shift)
        i++
        if (byte and 0x80 == 0) {
            return result to i
        }
        shift += 7
    }
    return null to i
}

/** Erwartet b[0] == 0x08 (Protobuf-Tag Feld 1/Varint), liest den Varint danach. */
fun varintAfterMarker(b: ByteArray): Long? {
    if (b.size < 2 || b[0] != 0x08.toByte()) return null
    return readVarint(b, 1).first
}

// Entry-ID (als Hex-String) -> Dekodierfunktion auf die Bytes NACH dem Tag

private fun speed(b: ByteArray): Double? =                    // 001C982D "DISPLAYED_BIKE_SPEED": Varint/100 -> km/h
    varintAfterMarker(b)?.let { it / 100.0 }

private fun current(b: ByteArray): Double? {                  // 000061A8: KEIN 08-Marker, rohe 64-bit BE Bytes direkt
    // (anderes Schema als die Address-Registry-Felder, s. Haupt-README).
    // Gesamtstrom der Antriebseinheit, nicht nur Motor.
    if (b.size < 8) return null
    val raw = BigInteger(1, b.copyOfRange(0, 8))
    return raw.toDouble() * 5.684341886e-14
}

private fun soc(b: ByteArray): Long? =                         // 00108088 "STATE_OF_CHARGE": Varint DIREKT -> %
    varintAfterMarker(b)

private fun remainingEnergyWh(b: ByteArray): Double? =         // 00148091 "REMAINING_ENERGY_FOR_RIDER": Varint/10 -> Wh
    varintAfterMarker(b)?.let { it / 10.0 }

private fun torque(b: ByteArray): Double? =                    // 00149815 "MOTOR_TORQUE": Varint/10 -> Nm
    varintAfterMarker(b)?.let { it / 10.0 }

private fun fetTemp(b: ByteArray): Double? =                   // 001480d2 "PRESENT_FET_TEMPERATURE": Varint/10 -> Grad C direkt
    varintAfterMarker(b)?.let { it / 10.0 }

private fun pcbTemp(b: ByteArray): Double? =                   // 00149884 "PRESENT_PCB_TEMPERATURE": Varint/10 -> Grad C direkt
    varintAfterMarker(b)?.let { it / 10.0 }

private fun packTemp(b: ByteArray): Double? =                  // 0014808b "PRESENT_PACK_TEMPERATURE": Varint/10 -> Grad C direkt
    varintAfterMarker(b)?.let { it / 10.0 }

private fun riderCadence(b: ByteArray): Long? =                // 0010985a "RIDER_CADENCE": Varint direkt -> U/min
    varintAfterMarker(b)

private fun motorCadence(b: ByteArray): Long? =                // 0010985c "MOTOR_CADENCE": Varint direkt -> U/min
    varintAfterMarker(b)

private fun motorPower(b: ByteArray): Long? =                  // 0014985d "MOTOR_POWER": Varint direkt -> W
    varintAfterMarker(b)

private fun riderPower(b: ByteArray): Long? =                  // 0014985b "RIDER_POWER": Varint direkt -> W
    varintAfterMarker(b)

private fun batteryVoltage(b: ByteArray): Double? =            // 0018808c "PRESENT_BATTERY_VOLTAGE": Varint/1000 -> V
    varintAfterMarker(b)?.let { it / 1000.0 }

private fun calories(b: ByteArray): Long? =                    // 0014a251 "CALORIES_CONSUMED": monotoner Zaehler,
    // Skala unkalibriert (evtl. roh=kcal direkt, keine unabhaengige Referenz vorhanden)
    varintAfterMarker(b)

private fun bikeSpeedRaw(b: ByteArray): Double? =              // 001C9808 "BIKE_SPEED": Varint/100 -> km/h. Ungerundeter
    // Rohwert, anders als DISPLAYED_BIKE_SPEED (fuer die Anzeige gerundet/gefiltert) --
    // Werteverlauf korreliert eng mit DISPLAYED_BIKE_SPEED, nur ohne dessen Glaettung.
    varintAfterMarker(b)?.let { it / 100.0 }

private fun riderTorque(b: ByteArray): Double? =               // 00149814 "RIDER_TORQUE": Varint/10 -> Nm. Pedal-/
    // Fahrer-Drehmoment, analog zu MOTOR_TORQUE (gleiche Skala, plausibler
    // Wertebereich, korreliert mit MOTOR_TORQUE).
    varintAfterMarker(b)?.let { it / 10.0 }

private fun remainingEnergyTotalWh(b: ByteArray): Double? =    // 00148092 "REMAINING_ENERGY": Varint/10 -> Wh.
    // Ohne Fahrer-Normierung (s. remainingEnergyWh), aehnlicher Wertebereich.
    varintAfterMarker(b)?.let { it / 10.0 }

private fun motorSupportActive(b: ByteArray): Boolean? =       // 00109883 "MOTOR_SUPPORT_ACTIVE": Varint DIREKT -> Bool (0/1)
    varintAfterMarker(b)?.let { it != 0L }

private fun continuousPackPower(b: ByteArray): Long? =         // 001480D5 "CONTINUOUS_PACK_POWER": Varint DIREKT, keine
    // Skalierung -> W (Dauerleistung des Akku-Packs).
    varintAfterMarker(b)

private fun roadSlope(b: ByteArray): Long? =                   // 0010981D "ROAD_SLOPE": Varint DIREKT, keine Skalierung.
    // Einheit vermutlich % Steigung; in den vorhandenen Aufnahmen nur positive
    // Werte (1-26) beobachtet, Vorzeichen-Verhalten bei Gefaelle nicht verifiziert.
    varintAfterMarker(b)

private fun deliveredEnergyLifetimeWh(b: ByteArray): Long? =   // 0014809C "DELIVERED_WH_OVER_LIFETIME": Varint DIREKT,
    // keine Skalierung -> Wh. Monotoner Lifetime-Zaehler (in Aufnahmen steigend
    // beobachtet, z. B. 4441 -> 4443 -> 4446 innerhalb einer Fahrt).
    varintAfterMarker(b)

private fun reachableRange(b: ByteArray): List<Long>? {        // 9857 "REACHABLE_RANGE": NUR das untere Tag-Wort
    // ist konstant -- das obere Wort (0020/0024/0028/...) kodiert live die
    // Byte-Laenge des gepackten Varint-Arrays danach und wechselt automatisch,
    // sobald ein Wert die 128-Schwelle ueber-/unterschreitet (je 4 Byte mehr
    // Payload = ein Wert braucht ein Byte mehr). Deshalb wird dieses Signal ueber
    // das 2-Byte-Suffix gematcht statt ueber den vollen 4-Byte-Tag (s. LOW16).
    // Format: 0x0a <Laenge> <gepackte Varints>, exakt 4 Werte = Reichweite je
    // Fahrmodus 1-4 (ECO, TOUR+, eMTB, TURBO -- Modus 0/OFF hat keine definierte
    // Reichweite), km, keine Skalierung. Faellt im Gleichschritt mit dem
    // Ladezustand ueber eine Fahrt, absteigend sortiert.
    if (b.size < 2 || b[0] != 0x0A.toByte()) return null
    val length = b[1].toInt() and 0xFF
    val payload = b.copyOfRange(2, minOf(2 + length, b.size))
    val vals = mutableListOf<Long>()
    var i = 0
    while (i < payload.size) {
        val (v, next) = readVarint(payload, i)
        if (v == null) return null
        vals.add(v)
        i = next
    }
    return if (vals.size == 4) vals else null
}

private fun durationWithoutStopsS(b: ByteArray): Long? =       // a243 "DURATION_WITHOUT_STOPS_OF_ACTIVITY": Varint DIREKT,
    // keine Skalierung -> Sekunden seit Aktivitaetsbeginn ohne Stopp (Wert steigt
    // ueber eine Aufnahme sauber von 1 auf ca. Fahrtdauer in Sekunden). Tritt sowohl
    // unter Praefix 0010 als auch 0014 auf (Praefix waechst mit der Wertgroesse, wie
    // bei REACHABLE_RANGE) -- deshalb Match nur ueber das 2-Byte-Suffix.
    varintAfterMarker(b)

private fun averageSpeedKmh(b: ByteArray): Double? =           // 0014A246 "AVERAGE_SPEED": Varint/100 -> km/h, Durchschnitt
    // der laufenden Aktivitaet (Wertebereich liegt plausibel unterhalb der max.
    // Momentangeschwindigkeit).
    varintAfterMarker(b)?.let { it / 100.0 }

private fun averageRiderPowerW(b: ByteArray): Long? =          // a24a "AVERAGE_RIDER_POWER": Varint DIREKT, keine Skalierung
    // -> W. Tritt wie DURATION_WITHOUT_STOPS unter mehreren Praefixen auf, deshalb
    // Suffix-Match.
    varintAfterMarker(b)

private fun riderEnergySharePercent(b: ByteArray): Long? =     // 0010A254 "RIDER_ENERGY_SHARE": Varint DIREKT, keine
    // Skalierung -> % Fahreranteil an der Antriebsleistung (Wertebereich 0-100 passt).
    varintAfterMarker(b)

private fun ambientBrightnessLux(b: ByteArray): Double? =      // a141 "AMBIENT_BRIGHTNESS": Varint/1000 -> Lux. Tritt unter
    // mehreren Praefixen auf (0018/001C, waechst mit der Wertgroesse), deshalb
    // Suffix-Match.
    varintAfterMarker(b)?.let { it / 1000.0 }

private fun mobileappAltitudeM(b: ByteArray): Long? =          // 0014C085 "ALTITUDE": Varint DIREKT (signed), keine
    // Skalierung -> Meter. Domaene/CAN-ID teilt sich diese Adresse mit anderen
    // offensichtlich vom gekoppelten Smartphone stammenden Aktivitaets-Werten
    // (Durchschnittsgeschwindigkeit, Trittfrequenz, Herzfrequenz) -- vermutlich
    // also eine Handy-Hoehenschaetzung, kein Sensor der Antriebseinheit. Trotz
    // sauberer Dekodierung (Marker/Vorzeichen passen) mit Vorsicht behandeln: die
    // beobachteten Werte (356-424 m in einer Aufnahme) passten beim Abgleich mit
    // der tatsaechlichen Fahrtstrecke NICHT zur realen Hoehe -- Ursache ungeklaert.
    // (Wie im Original: keine Zigzag-/Zweierkomplement-Dekodierung trotz "signed"
    // im Namen -- reiner Varint, 1:1 wie decode_bes3.py._mobileapp_altitude_m.)
    varintAfterMarker(b)

// Fallback-Namen (Default-Config); die echte Zuordnung ist bike-spezifisch und
// wird zur Laufzeit aus der Modus-Liste in ID 401 gelesen (extractModeList).
val MODI_DEFAULT: Map<Int, String> = linkedMapOf(0 to "OFF", 1 to "ECO", 2 to "TOUR+", 3 to "eMTB", 4 to "TURBO")

private fun mode(b: ByteArray): Long? =                        // 00109809 "ASSIST_MODE": Varint direkt = Fahrmodus-Index
    varintAfterMarker(b)                                       // (Position in Liste)

private fun odo(b: ByteArray): Double? =                       // 00189818 "ODOMETER": Varint direkt in METERN. roh/1000 -> km.
    varintAfterMarker(b)?.let { it / 1000.0 }

/** Entry-ID (Hex) + Dekodierfunktion fuer ein Signal. */
data class SignalSpec(val tagHex: String, val decode: (ByteArray) -> Any?)

/** signalname -> (Entry-ID-Hex, Dekodierfunktion). Massgebliche, laufend
 * gepflegte Tabelle mit Herleitung/Belegen ist die Haupt-README; hier steckt
 * dieselbe Zuordnung nur als lauffaehiger Code. Reihenfolge = Python-Original. */
val SIGNALS: Map<String, SignalSpec> = linkedMapOf(
    "geschwindigkeit_kmh" to SignalSpec("001C982D", ::speed),
    "antriebsstrom_a" to SignalSpec("000061A8", ::current), // Gesamtstrom Antriebseinheit, nicht nur Motor
    "ladezustand_prozent" to SignalSpec("00108088", ::soc),
    "verbleibende_energie_wh" to SignalSpec("00148091", ::remainingEnergyWh),
    "motor_drehmoment_nm" to SignalSpec("00149815", ::torque),
    "fahrmodus" to SignalSpec("00109809", ::mode),
    "kilometerstand_km" to SignalSpec("00189818", ::odo),
    "fet_temperatur_c" to SignalSpec("001480d2", ::fetTemp),
    "pcb_temperatur_c" to SignalSpec("00149884", ::pcbTemp),
    "pack_temperatur_c" to SignalSpec("0014808b", ::packTemp),
    "trittfrequenz_rpm" to SignalSpec("0010985a", ::riderCadence),
    "motor_trittfrequenz_rpm" to SignalSpec("0010985c", ::motorCadence),
    "motor_leistung_w" to SignalSpec("0014985d", ::motorPower),
    "fahrer_leistung_w" to SignalSpec("0014985b", ::riderPower),
    "akku_spannung_v" to SignalSpec("0018808c", ::batteryVoltage),
    "kalorien_ROHWERT" to SignalSpec("0014a251", ::calories), // Skala unkalibriert
    "geschwindigkeit_roh_kmh" to SignalSpec("001C9808", ::bikeSpeedRaw),
    "fahrer_drehmoment_nm" to SignalSpec("00149814", ::riderTorque),
    "verbleibende_energie_gesamt_wh" to SignalSpec("00148092", ::remainingEnergyTotalWh),
    "motorunterstuetzung_aktiv" to SignalSpec("00109883", ::motorSupportActive),
    "akku_pack_dauerleistung_w" to SignalSpec("001480D5", ::continuousPackPower),
    "strassenneigung_ROHWERT" to SignalSpec("0010981D", ::roadSlope), // Einheit/Vorzeichen unverifiziert
    "abgegebene_energie_lifetime_wh" to SignalSpec("0014809C", ::deliveredEnergyLifetimeWh),
    "reichweite_km_je_modus" to SignalSpec("9857", ::reachableRange), // nur 2-Byte-Suffix, s. Kommentar bei der Funktion
    "aktivitaet_dauer_ohne_stopp_s" to SignalSpec("a243", ::durationWithoutStopsS), // nur 2-Byte-Suffix
    "aktivitaet_durchschnittsgeschwindigkeit_kmh" to SignalSpec("0014A246", ::averageSpeedKmh),
    "aktivitaet_durchschnittsleistung_fahrer_w" to SignalSpec("a24a", ::averageRiderPowerW), // nur 2-Byte-Suffix
    "fahreranteil_leistung_prozent" to SignalSpec("0010A254", ::riderEnergySharePercent),
    "umgebungshelligkeit_lux" to SignalSpec("a141", ::ambientBrightnessLux), // nur 2-Byte-Suffix
    "hoehe_smartphone_m" to SignalSpec("0014C085", ::mobileappAltitudeM), // s. Kommentar: vom Handy, nicht vom Bike
)

/**
 * Dekodiert EINE rohe CAN-FD-Frame-Payload (z. B. ein empfangenes CAN-FD-
 * Frame-Byte-Array) und gibt {signalname: wert} fuer alle in diesem einen
 * Frame gefundenen Signale zurueck (leere Map, wenn keins passt). Zustandslos
 * -- jeder Aufruf ist unabhaengig von vorherigen Frames, daher direkt fuer
 * Live-Dekodierung Frame-fuer-Frame verwendbar, nicht nur fuer Dateien.
 */
fun decodeFrame(data: ByteArray): Map<String, Any?> {
    if (data.size < 12) return emptyMap()
    val payload = data.copyOfRange(12, data.size)
    val out = LinkedHashMap<String, Any?>()
    for ((name, spec) in SIGNALS) {
        val tagBytes = hexToBytes(spec.tagHex)
        val i = payload.indexOfSubsequence(tagBytes)
        if (i < 0) continue
        val fieldBytes = payload.copyOfRange(i + tagBytes.size, payload.size)
        val value = spec.decode(fieldBytes)
        if (value != null) out[name] = value
    }
    return out
}
