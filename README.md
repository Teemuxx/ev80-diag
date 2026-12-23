# EV80-diag

**Deutsch:** Die deutsche Fassung steht weiter unten: [zur deutschen Version](#ev80-diag-deutsch).

Android app that reads the CAN bus of a **Maxus EV80** van through the OBD port and shows battery,
charging and driving data. It records charge sessions (and optionally drives) as raw CAN logs that
can be shared and analysed on a PC.

**Listen-only:** the app never sends anything on the CAN bus (no OBD requests). STN adapters run in
silent monitor mode, gs_usb adapters in listen-only mode; plain ELM327 clones are refused.

## Supported adapters

- OBDLink LX/MX (STN chip) over Bluetooth
- gs_usb / candleLight USB-CAN adapters over USB OTG

## Screens

Live (with six tiles you choose) · Battery (cell heatmap and history) · Charging · Details (every decoded
signal with its CAN source) · Connect · Export & Debug · Experimental · Settings. English and German.

## Permissions

- Bluetooth (connect) or USB: the adapter.
- Notifications: the recording notification.
- Internet: only for the optional update hint (off by default; one request a day at most).
- Microphone: only for the optional voice notes on marks (Experimental, off by default). Asked for the first
  time you tap Record; recordings stay on the phone unless you share a session or a backup.

## Changes

### 0.6.0 (2026-12-23)

**Before updating:** use "Back up all data" (Export). The database is upgraded and cannot go back to 0.5.
In Edit van, check the battery capacity: the default is now 160 Ah; a van used with 0.5 keeps its stored value, often the old 168 Ah.

- **SOC and range:** the BMS SOC is now the main value; the app's own SOC is shown small beside it. The range
  is calculated from the BMS SOC and your recorded consumption, with a likely band next to it. It also
  works while parked.
- **Live:** the Tiles screen is gone. Live has six tiles; long-press one to choose what it shows. All six
  fit on the screen.
- **Consumption tiles:** now, this drive (the last drive when parked), last … minutes (you type the
  number), since the last charge, and all recorded. The date picker is gone.
- **Charging:** time to full in h:mm, from the actual charge power (shown after 3 minutes). Battery
  temperature in clear colour bands, with each sensor's value in its box. Below 8 °C, a DC charge shows why the
  current is lower. The BMS insulation warning level (0 to 4) is shown.
- **Battery:** the cell heatmap is one block, so there is less scrolling.
- **Connect** opens by itself when the adapter is no longer connected and the app is not reconnecting.
- **Voice notes on marks** (Experimental, off by default): record up to 5 minutes with a mark. The notes
  are included in shared sessions and backups.
- **Sessions:**
  - A dropped adapter is saved as "recording lost" instead of "ended".
  - After a BMS stop the log runs 30 s longer, so the current cut is recorded.
  - An HV-on session is no longer marked "stopped by BMS".
  - A mark made without a recording running is kept.
- **Smaller fixes:** session numbers in the Export list; photo and audio file names in a session's mark list;
  the raw monitor's baseline and screen handling; faster reading of backups.

### 0.5.0 (2026-11-18)

First version on GitHub:
- Live, Battery, Charging and Details screens.
- Charge sessions and HV-on sessions are recorded as raw CAN logs.
- Marks with an optional dash photo.
- Back up a van and restore it.
- Optional update hint.
- "Record all CAN traffic" in Experimental.

## Build

Android Studio or `./gradlew :app:assembleDebug` (JDK 17+, Android SDK 36). The debug build installs
next to a release build as `io.github.ev80diag.dev`. The APK is named after the version, for example
`app/build/outputs/apk/debug/EV80-diag_0.6.0-dev.apk`.

## Tests

`./gradlew :app:testDebugUnitTest`. Many tests replay short excerpts of real CAN logs from two EV80 vans
(`app/src/test/resources/fixtures`, cut by `tools/make_fixtures.sh` from the full logs, which are not in this repo).

Note: `connectedDebugAndroidTest` uninstalls the debug app afterwards and so deletes its recordings.

## Licence

GNU General Public License v3.0 or later (GPL-3.0-or-later), see [LICENSE](LICENSE).

---

# EV80-diag (Deutsch)

Android-App, die über die OBD-Buchse den CAN-Bus eines **Maxus EV80** liest und Daten zu Batterie,
Laden und Fahren anzeigt. Sie zeichnet Ladevorgänge (auf Wunsch auch Fahrten) als rohe CAN-Logs auf,
die man weitergeben und am PC auswerten kann.

**Nur mithören:** Die App sendet nie etwas auf den CAN-Bus (keine OBD-Anfragen). STN-Adapter laufen im
stillen Monitor-Modus, gs_usb-Adapter im Listen-only-Modus; einfache ELM327-Klone werden abgelehnt.

## Unterstützte Adapter

- OBDLink LX/MX (STN-Chip) über Bluetooth
- gs_usb- / candleLight-USB-CAN-Adapter über USB OTG

## Bildschirme

Live (mit sechs frei wählbaren Kacheln) · Batterie (Zell-Heatmap und Verlauf) · Laden · Details (jeder
dekodierte Wert mit seiner CAN-Quelle) · Verbinden · Export & Debug · Experimentell · Einstellungen.
Deutsch und Englisch.

## Berechtigungen

- Bluetooth (Verbinden) oder USB: der Adapter.
- Benachrichtigungen: die Aufzeichnungs-Benachrichtigung.
- Internet: nur für den optionalen Update-Hinweis (standardmäßig aus; höchstens eine Anfrage am Tag).
- Mikrofon: nur für die optionalen Sprachnotizen bei Markierungen (Experimentell, standardmäßig aus).
  Wird beim ersten Tippen auf Aufnehmen abgefragt; die Aufnahmen bleiben auf dem Handy, außer du teilst
  einen Ladevorgang oder eine Sicherung.

## Änderungen

### 0.6.0 (2026-12-23)

**Vor dem Update:** „Alle Daten sichern“ (Export) ausführen. Die Datenbank wird umgestellt und kann nicht
zurück auf 0.5. Unter „Fahrzeug bearbeiten“ die Batteriekapazität prüfen: Standard ist jetzt 160 Ah; ein mit 0.5
genutztes Fahrzeug behält seinen gespeicherten Wert, oft die alten 168 Ah.

- **SOC und Reichweite:** Der SOC des BMS ist jetzt der Hauptwert, der app-eigene SOC steht klein daneben. Die
  Reichweite wird aus dem BMS-SOC und dem aufgezeichneten Verbrauch berechnet, mit einer wahrscheinlichen
  Spanne daneben. Sie funktioniert auch im Stand.
- **Live:** Der Kachel-Bildschirm entfällt. Live hat sechs Kacheln; lange auf eine drücken, um zu wählen,
  was sie zeigt. Alle sechs passen auf den Bildschirm.
- **Verbrauchskacheln:** jetzt, diese Fahrt (im Stand die letzte Fahrt), letzte … Minuten (Zahl frei
  eingeben), seit der letzten Ladung und alle Aufzeichnungen. Die Datumsauswahl entfällt.
- **Laden:** Restzeit bis voll als h:mm, aus der tatsächlichen Ladeleistung (angezeigt nach 3 Minuten).
  Batterietemperatur in klaren Farbstufen, mit dem Wert jedes Sensors in seinem Feld. Unter 8 °C zeigt
  eine DC-Ladung, warum der Strom niedriger ist. Die Isolations-Warnstufe des BMS (0 bis 4) wird angezeigt.
- **Batterie:** Die Zell-Heatmap ist ein Block, dadurch weniger Scrollen.
- **Verbinden** öffnet sich von selbst, wenn der Adapter nicht mehr verbunden ist und die App sich nicht
  gerade neu verbindet.
- **Sprachnotizen bei Markierungen** (Experimentell, standardmäßig aus): bis zu 5 Minuten zu einer Markierung
  aufnehmen. Die Notizen gehen mit, wenn man einen Ladevorgang teilt oder eine Sicherung erstellt.
- **Ladevorgänge:**
  - Ein abgerissener Adapter wird als „Aufzeichnung verloren“ gespeichert statt als „beendet“.
  - Nach einem BMS-Stopp läuft das Log 30 s weiter, damit der Stromabfall mit aufgezeichnet wird.
  - Eine HV-an-Sitzung wird nicht mehr als „vom BMS gestoppt“ markiert.
  - Eine Markierung ohne laufende Aufzeichnung bleibt erhalten.
- **Kleinere Korrekturen:** Sitzungsnummern in der Export-Liste; Foto- und Audio-Dateinamen in der
  Markierungsliste eines Ladevorgangs; Baseline und Bildschirmverhalten des Rohdaten-Monitors; schnelleres Lesen
  von Sicherungen.

### 0.5.0 (2026-11-18)

Erste Version auf GitHub:
- Bildschirme Live, Batterie, Laden und Details.
- Ladevorgänge und HV-an-Sitzungen werden als rohe CAN-Logs aufgezeichnet.
- Markierungen mit optionalem Foto vom Armaturenbrett.
- Ein Fahrzeug sichern und wiederherstellen.
- Optionaler Update-Hinweis.
- „Gesamten CAN-Verkehr aufzeichnen“ unter Experimentell.

## Bauen

Android Studio oder `./gradlew :app:assembleDebug` (JDK 17+, Android SDK 36). Der Debug-Build wird als
`io.github.ev80diag.dev` neben einem Release-Build installiert. Die APK trägt die Versionsnummer im Namen,
zum Beispiel `app/build/outputs/apk/debug/EV80-diag_0.6.0-dev.apk`.

## Tests

`./gradlew :app:testDebugUnitTest`. Viele Tests spielen kurze Ausschnitte echter CAN-Logs von zwei EV80
ab (`app/src/test/resources/fixtures`, mit `tools/make_fixtures.sh` aus den vollständigen Logs
geschnitten, die nicht in diesem Repository liegen).

Hinweis: `connectedDebugAndroidTest` deinstalliert danach die Debug-App und löscht damit ihre Aufzeichnungen.

## Lizenz

GNU General Public License v3.0 oder später (GPL-3.0-or-later), siehe [LICENSE](LICENSE).
