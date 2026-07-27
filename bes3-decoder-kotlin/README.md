# bes3-decoder-kotlin

Kotlin-Port der Dekodier-Logik aus [`bes3-decoder`](../bes3-decoder/README.md)
(Python) -- dieselben BES3-Signale, dieselbe Herleitung/Skalierung, derselbe
Funktionsumfang (CAN-FD **und** BLE), nur als Kotlin/JVM-Bibliothek statt
Python-Modul. Gedacht als Basis fuer eine native Android-App.

**Kein Ersatz fuer die Python-Version**, sondern eine bewusst parallele
Implementierung. Massgeblich fuer Herleitung/Belege jeder Skala bleibt die
[Haupt-README](../README.md); wird dort ein neues Signal verifiziert, muss es
**hier manuell nachgezogen werden** -- es gibt keine automatische
Code-Generierung zwischen den beiden Sprachen.

Stand: 2026-07-27 -- Portierungsstand entspricht `decode_bes3.py` vom
2026-07-21 (siehe „Aktualität" in der [Python-README](../bes3-decoder/README.md#aktualität)).
Verifiziert durch direkten Ausgabevergleich (`diff`) zwischen dieser
Kotlin-CLI und `decode_bes3.py` auf synthetischen CAN-FD- und BLE-Testdaten --
Ergebnis byteidentisch.

## Enthält

Eine 1:1-Aufteilung der einen Python-Datei auf mehrere Kotlin-Dateien
(idiomatischer in Kotlin als ein Mono-File), alle im Package
`de.bes3analyzer.decoder`:

- **`ByteUtils.kt`**: `hexToBytes`, `ByteArray.toHexUpper`,
  `ByteArray.indexOfSubsequence` -- kleine Hilfsfunktionen, die Python durch
  `bytes.fromhex`/`bytes.find` eingebaut mitliefert.
- **`Signals.kt`**: `readVarint`/`varintAfterMarker` (Protobuf-Varint-Decoder),
  alle Per-Signal-Dekodierfunktionen, die `SIGNALS`-Registry
  (`signalname -> SignalSpec(tagHex, decodeFn)`) und `decodeFrame(data:
  ByteArray)` -- Pendant zu `SIGNALS`/`decode_frame` in der Python-Version.
- **`CanFile.kt`**: `decodeFile`, `extractModeList`, `extractAsciiStrings`,
  `describeCanIds`, `KNOWN_COMPONENT_CODES`, `CAN_ID_HINTS`, `isBleLog`.
- **`Ble.kt`**: `LOW16`-Lookup (untere 16 Bit der Entry-ID -> Signal),
  `decodeBleFrame`, `parseBleLine`, `decodeBleFile` -- Pendant zum
  „BLE-Unterstützung"-Abschnitt in `decode_bes3.py`.
- **`Cli.kt`**: `main()` + Text-Zusammenfassung, analog zur Python-CLI. Nicht
  fuer die Android-App gedacht, sondern zum schnellen Gegenpruefen dieses
  Ports auf dem Desktop-JVM (`diff` gegen die Python-Ausgabe).

`decodeFrame`/`decodeBleFrame` sind wie im Original **zustandslos** -- jeder
Aufruf ist unabhaengig vom vorherigen, direkt geeignet fuer Frame-fuer-Frame-
Live-Dekodierung (z. B. aus Androids BLE- oder CAN-Stack heraus), nicht nur
fuer Dateien.

## Nutzung 1: Datei auswerten

```kotlin
import de.bes3analyzer.decoder.decodeFile
import de.bes3analyzer.decoder.extractModeList

val res = decodeFile("testfahrt3_completely_full.csv")   // {signalname: [(ts, wert), ...]}
val modes = extractModeList("testfahrt3_completely_full.csv")
println(res["geschwindigkeit_kmh"]?.last())               // letzter Wert: (timestamp, km/h)
```

Oder als CLI-Textzusammenfassung (Format CAN-FD/BLE wird automatisch erkannt,
siehe `isBleLog`):

```bash
./gradlew run --args="testfahrt3_completely_full.csv"
```

## Nutzung 2: einzelne Live-Nachrichten dekodieren (Android)

Kein Android-spezifischer Code in diesem Modul -- `decodeFrame`/
`decodeBleFrame` nehmen einfach ein `ByteArray` entgegen, unabhaengig davon,
ob die Bytes aus einer Datei, einem CAN-USB-Adapter oder einer
`BluetoothGattCallback.onCharacteristicChanged`-Notification stammen:

```kotlin
import de.bes3analyzer.decoder.decodeBleFrame

// 'data' sind die rohen Bytes einer eingetroffenen BLE-Notification
override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
    val data = characteristic.value
    for ((name, wert) in decodeBleFrame(data)) {
        Log.d("BES3", "$name = $wert")
    }
}
```

Fuer CAN-FD analog mit `decodeFrame(data)`, z. B. wenn eine Android-App per
USB-Host-API an einen CAN-FD-Adapter angebunden wird.

**Achtung bei Datei-basierten Funktionen auf Android:** `decodeFile`,
`extractModeList`, `extractAsciiStrings` und `isBleLog` nehmen einen simplen
Dateisystempfad (`String`) entgegen -- das passt direkt fuer Desktop-JVM-
Nutzung, aber **nicht** ohne Weiteres fuer eine Android-App: waehlt der
Nutzer eine Datei ueber den System-Datei-Picker aus, liefert Android (ab
API 29 durch Scoped Storage meist verbindlich) eine `content://`-URI, keinen
Pfad. In dem Fall die Datei zunaechst ueber
`ContentResolver.openInputStream(uri)` in eine temporaere Datei im
App-eigenen Cache-Verzeichnis kopieren und **diesen** Pfad an die
Funktionen uebergeben. Fuer reine Live-Dekodierung (`decodeFrame`/
`decodeBleFrame`) betrifft das nicht -- die nehmen ohnehin nur ein
`ByteArray` entgegen, keinen Pfad.

## Einbindung in ein anderes Projekt

Dieses Modul ist ein eigenstaendiges Gradle-Root-Projekt (eigene
`settings.gradle.kts`) -- gedacht, um per **Composite Build** in ein anderes
Gradle-Projekt (z. B. die spaetere Android-App) eingebunden zu werden, ohne
Code zu duplizieren oder einen Publish-Schritt zu brauchen. In der
`settings.gradle.kts` der Android-App:

```kotlin
includeBuild("../bes3-decoder-kotlin")
```

Im App-Modul dann ganz normal als Abhaengigkeit deklarieren:

```kotlin
dependencies {
    implementation("de.bes3analyzer:bes3-decoder-kotlin")
}
```

Aenderungen an diesem Repo sind damit beim naechsten Build der App sofort
sichtbar, ohne Versionsnummer oder Repository pflegen zu muessen. Alternativen
(Git-Submodul + `include()` im selben Build, oder Publish nach `mavenLocal`/
GitHub Packages) sind moeglich, lohnen sich aber erst bei mehreren
Konsumenten oder einer CI-Pipeline, die das Artefakt braucht.

## Bauen & Testen

Voraussetzung: JDK 17 (siehe `jvmToolchain(17)` in `build.gradle.kts`) und
Gradle 8.x. Es liegt bewusst **kein Gradle-Wrapper** bei -- beim Import in
Android Studio wird ohnehin ein projekteigener Wrapper angeboten; fuer
eigenstaendiges Bauen ausserhalb Android Studios lokales Gradle nutzen:

```bash
gradle build   # kompiliert + fuehrt Tests aus
gradle test    # nur Tests
```

`src/test/kotlin/.../Bes3DecoderTest.kt` deckt Varint-Rundreise,
`decodeFrame`/`decodeBleFrame` fuer mehrere Signaltypen (Skalar, Bool,
gepacktes Array), `parseBleLine`, `isBleLog` und `extractAsciiStrings` ab.
Zusaetzlich wurde die CLI-Ausgabe manuell per `diff` gegen `decode_bes3.py`
auf identischen synthetischen Test-Frames verglichen (s. o.).

## Bekannte Abweichungen vom Python-Original

Reine Sprach-Port-Details, keine Aenderung an Signal-Bedeutung/Skalierung:

- **`extractModeList`**: Python nutzt an einer Stelle negative Listen-
  Indizierung (`b[i]` mit `i < 0` wrappt in Python ans Listenende) als
  Nebeneffekt der `start = b.find(...) - 2`-Berechnung, falls der Treffer
  ganz am Anfang der Bytes liegt. Dieser Fall tritt in der Praxis nicht auf
  (die Modus-Liste steht nie an Byte-Position 0/1). Der Kotlin-Port bricht in
  diesem theoretischen Fall stattdessen sauber ab (`i >= 0`-Guard), statt das
  Wraparound nachzubilden.
- **Zahlenformatierung in `Cli.kt`**: `String.format` nutzt explizit
  `Locale.ROOT`, da das JVM-Default-Locale (z. B. Deutsch) sonst ein Komma
  statt Punkt als Dezimaltrennzeichen liefert -- Python-Strings sind
  locale-unabhaengig immer mit Punkt.

## Lizenz

MIT -- siehe [LICENSE](../LICENSE) im übergeordneten Ordner.
