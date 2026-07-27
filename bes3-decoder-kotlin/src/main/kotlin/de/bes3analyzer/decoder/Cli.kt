package de.bes3analyzer.decoder

import java.util.Locale
import kotlin.system.exitProcess

/**
 * CLI-Textzusammenfassung einer aufgezeichneten Datei (Format wird
 * automatisch erkannt) -- Pendant zu decode_bes3.py's main()/CLI, nuetzlich
 * zum schnellen Gegenpruefen dieses Ports gegen die Python-Referenz und zum
 * Testen auf dem Desktop-JVM, bevor Code in die Android-App wandert.
 */
fun main(args: Array<String>) {
    if (args.isEmpty()) {
        println("Verwendung: bes3-decoder-kotlin <datei> [weitere...]")
        exitProcess(1)
    }
    for (path in args) {
        if (isBleLog(path)) printBleSummary(path) else printCanSummary(path)
    }
}

private fun anyToDouble(v: Any?): Double = when (v) {
    is Boolean -> if (v) 1.0 else 0.0
    is Number -> v.toDouble()
    else -> 0.0
}

private fun printSeriesLine(name: String, series: List<Pair<Any, Any?>>, modes: Map<Int, String>) {
    if (series.isEmpty()) {
        println("  ${name.padEnd(22)}: (keine Daten)")
        return
    }
    val vals = series.map { it.second }
    when (name) {
        "fahrmodus" -> {
            val seq = mutableListOf<String>()
            for (v in vals) {
                val idx = (v as Number).toInt()
                val lbl = "$idx(${modes[idx] ?: "?"})"
                if (seq.isEmpty() || seq.last() != lbl) seq.add(lbl)
            }
            println("  ${name.padEnd(22)}: n=${series.size.toString().padStart(6)}  Verlauf: ${seq.joinToString(" -> ")}")
        }
        "reichweite_km_je_modus" -> {
            println("  ${name.padEnd(22)}: n=${series.size.toString().padStart(6)}  erst=${vals.first()}  letzt=${vals.last()}")
        }
        else -> {
            val nums = vals.map(::anyToDouble)
            println(
                "  ${name.padEnd(22)}: n=${series.size.toString().padStart(6)}  " +
                    "min=${"%8.2f".format(Locale.ROOT, nums.min())}  max=${"%8.2f".format(Locale.ROOT, nums.max())}  " +
                    "erst=${"%8.2f".format(Locale.ROOT, nums.first())}  letzt=${"%8.2f".format(Locale.ROOT, nums.last())}"
            )
        }
    }
}

private fun printCanSummary(path: String) {
    val res = decodeFile(path)
    val modes = extractModeList(path)
    println()
    println("=== $path (CAN-FD) ===")
    println("  Fahrmodus-Liste: " + modes.entries.joinToString(", ") { "${it.key}=${it.value}" })
    for ((name, series) in res) {
        @Suppress("UNCHECKED_CAST")
        printSeriesLine(name, series as List<Pair<Any, Any?>>, modes)
    }

    val strings = extractAsciiStrings(path)
    println("  Bauteil-Typcodes:")
    for ((code, label) in KNOWN_COMPONENT_CODES) {
        if (code in strings) println("    $code  $label")
    }
    val rest = strings.filterKeys { it !in KNOWN_COMPONENT_CODES }
    if (rest.isNotEmpty()) {
        println("  Weitere wiederkehrende Text-Strings (>=3x, mit CAN-ID(s)):")
        for ((s, v) in rest.entries.sortedByDescending { it.value.count }) {
            println("    ${v.count.toString().padStart(5)}x  ${s.padEnd(30)}  [${describeCanIds(v.canIds)}]")
        }
    }
}

private fun printBleSummary(path: String) {
    val res = decodeBleFile(path)
    println()
    println("=== $path (BLE) ===")
    for ((name, series) in res) {
        printSeriesLine(name, series, MODI_DEFAULT)
    }
}
