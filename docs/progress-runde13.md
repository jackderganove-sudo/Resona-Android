# Runde 13 – ArchiveTune 16.1 einarbeiten, Wiedergabe unter Android 18, KI-Mixe

Gerät: Pixel 11 Pro mit Android 18 Beta 1 (Build DP21.261120.006, SDK 37). Ausgangsstand:
Resona v1.0.17, ArchiveTune dev 16.1.0 (Build 144, auf dem Pixel installiert, entspricht
`upstream/dev` vom 02.12.).

| Punkt | Inhalt | Stand |
|---|---|---|
| 1 | ArchiveTune dev 16.1.0 übernommen (207 Commits seit 02.11.) | Merge auf wip, Build und Unit-Tests grün; Pixel: Start, Player, Menü, Speicher geprüft |
| 2 | Wiedergabe unter Android 18 Beta 1 | zwei Ursachen (Fokus vor dem Vordergrunddienst; App-Op `TAKE_AUDIO_FOCUS=ignore`), behoben, auf dem Pixel geprüft |
| 3 | KI-Mixe zeigen die Rohantwort | Ursache gefunden, Parser + JSON-Modus, 8 Unit-Tests, auf dem Pixel mit Emils KI-Anbieter geprüft |

## 1. ArchiveTune 16.1.0 (Dev)

Quelle: `upstream/dev` (github.com/rukamori/ArchiveTune), gleich der APK auf dem Pixel
(16.1.0, Build 144). Zusammengeführt, keine einzelnen Commits gepickt. 78 Dateien hatten
Konflikte: 44 Übersetzungsdateien, Workflows, README und 28 Kotlin-Dateien.

### Übernommen

- **Player:** neues Design V11; Mini-Player-Cover wird beim Aufziehen zum Player-Cover
  (Morph); Morph Player → Lyrics; Lautstärkeregler und Wellen-Slider überarbeitet;
  Mini-Player-Wischen; Tempo/Tonhöhe als Bottom-Sheet mit Voreinstellungen; Schlaf-Timer als
  Drehregler-Sheet.
- **Crossfade:** Übergänge im Mix-Stil, Übergabe an einen zweiten Player (Metrolist-Art).
- **Lyrics:**
  - Bildschirm, Bewegung und Quellenangabe neu, Sänger-Spuren und -Blase;
  - TTML-Parser überarbeitet, Sync im Takt der Bildwiederholung, Versatz global oder pro Song;
  - LRC.red als weiterer Anbieter, synchronisierte YouTube-Music-Lyrics (ANDROID_MUSIC);
  - Suchdialoge mit Filter, Teilen-Dialog;
  - eigene Einstellung „Zeilen-Unschärfe“, jetzt auch im Standardmodus.
- **Wiedergabe-Technik:**
  - Musikvideos als offizielles Audio mit Video-Fallback;
  - IPv4-Fallback und DNS-Bevorzugung;
  - GVS-PO-Token-Prüfung, neue Stream-Session bei Ablehnung, 403-Schleife mit Konto-Session
    behoben;
  - Fehler ohne Wiederherstellung landen im Fehlerdialog;
  - Media-Benachrichtigung mit konfigurierbaren Aktionen, Benachrichtigungs- und
    Player-Einstellungen;
  - Queue-Wiederherstellung nach „Aufgabe entfernen“, Queue-Umsortierung, Statistik-Zeitzone.
- **Ausgabe:** USB-DAC Bit-Perfect mit eigenem USB-Treiber (libusb, neue native Bibliothek
  `archivetune_usb`).
- **Oberflächen:** neu gestaltet wurden
  - Equalizer (Frequenzkurve), Speicher (Übersicht, Kategorien, Speicherort verschieben),
    Downloads (Sammelverwaltung, offline);
  - Über, Onboarding, Einstellungs-Startseite, Konto, Updates/Neuigkeiten;
  - Fehlerdialog (mit Quelle Modul/YouTube Music), Absturzbericht;
  - Widgets, Kontextmenüs, Verlauf, Jahresrückblick (Jahr jetzt als Dropdown),
    Musik-Erkennung (schwebende Mikrofon-Blase statt Bildschirmaufnahme);
  - Palette/Theme-Editor (Werkzeugleiste mit Import und Export), Eckenradius als Sheet.
- **Theme:** Material You und Cover-Farben getrennt.
- **Module:** Lyrics, Metadaten und Canvas aus Modulen, eigene Fehlerbehandlung, voller
  Song-Kontext, Hardware-App-Attestierung (opt-in), GitHub-Repos als Katalog.
- **Bibliothek und Lokales:** Bibliotheken/Speicher als MVVM, lokale Musik schneller gescannt
  (parallel), Auto-Scan-Schalter.
- **Suche:** Vorschläge mit Zuständen, Top-Treffer angereichert, eigene Sortierung.
- **Android Auto:** Einstellungen neu, Cover lokal, Spotify-Bibliothek, volle Befehle unter
  Media3 1.11.
- **Sonstiges:**
  - Discord: eigenes Bild für Rich Presence;
  - Music Together neu gestaltet;
  - KI-Übersetzung mit Songkontext und strengerer Zeilenregel;
  - Abhängigkeiten aktualisiert (Kotlin 2.4.21, Gradle 9.9.3 u. a.);
  - Submodule `core`, `lyrics`, `morideobfuscator` auf dem Upstream-Stand.

### Bewusst nicht übernommen (mit Grund)

| Upstream | Resona | Grund |
|---|---|---|
| Über: Website-, Telegram-, Spenden-, Discord- und Datenschutz-Links von ArchiveTune | Resona-Repo (jetzt mit Hervorhebung) + ArchiveTune-Repo als Ursprung, ArchiveTune in den Credits | Community und Spenden gehören zu ArchiveTune, nicht zur Fork (wie bisher) |
| Workflows `build.yml`, `release.yml`, `duplicate-check.yml` | eigene CI `resona-release.yml` | eigene Signatur, Versionen v1.0.x, ntfy |
| Player-Hintergrund nach Design (fester Hintergrund bei V8–V11) | immer der Farbverlauf | Resona-Entscheidung, gleich wie iPad |
| Zeilenwechsel `LyricsScrollAnimationSpec` | eine Feder (Dämpfung 0,78, Response 0,5 s) | gleich wie iPad |
| Eigene Bilder als Platzhalter (`ic_music_placeholder`, Anime-Bilder) | neutrale Fläche mit Resona-Zeichen | Branding (seit Runde 9) |
| Texte mit „ArchiveTune“ | „Resona“, außer wo das Original gemeint ist (Spendentext von rukamori, Gatekeeper-Hinweis, InnerTune-Credit) | Branding |
| Schalter „Zeilen-Unschärfe“ nur bei V2 | ein Schalter für alle Modi, Resonas „Lyrics-Unschärfe“ entfällt (Beschreibung übernommen) | doppelte Schalter vermeiden |
| Knopf „Wiederholen“ und Standardtext bei HTTP 403 im Fehlerdialog | „Erneut versuchen“ und 403-Wortlaut wie iPad | Angleichung iPad |

Resona-Eigenes, das in die neuen Upstream-Bildschirme eingebaut wurde:
- **Menüs und Dialoge:** Glas-Sheets, auch im neuen Preference-Sheet und den Speicher-Sheets;
  „Zum Drop springen“ als Aktion im neuen Player-Menü.
- **Equalizer:** EQ pro Ausgabegerät über dem neuen Equalizer.
- **Downloads und Speicher:** Download-Fortschritt in MB; im neuen Speicher-Bildschirm „Downloads
  als Dateien“, „PS5-Stick“ und „Smarte Downloads“.
- **Über:** Kachel „Fehlerprotokoll teilen“ im neuen Über-Bildschirm.
- **Player:** Canvas nur sichtbar abspielen, Player unter den Lyrics ausblenden.
- **Wiedergabefehler:** Decoder-Neustart (Fehler 4006) neben Upstreams neuem Fehlerpfad;
  Neuversuch über `retryAfterPlaybackError`.
- **Native Bibliotheken:** whisper.cpp und LAME neben libusb in einer CMake-Datei.

Nach dem Merge behoben:
- `localPlayer` war doppelt deklariert (unsere Variable gegen Upstreams umschaltbaren Player);
- der Lyrics-Tempo-Ausgleich arbeitet jetzt mit dem neuen `FetchedLyrics`;
- „Smarte Downloads“ war beim automatischen Merge mitten in eine Legenden-Komponente gerutscht.

### Fürs iPad notiert (noch nicht umgesetzt)

Neue ArchiveTune-Funktionen, die dem iPad fehlen und sich anbieten:
- **Lyrics:** Quellenangabe mit Link, Sync-Versatz pro Song, Sänger-Spuren.
- **Player:** Cover-Morph Mini-Player → Player, Tempo/Tonhöhe-Voreinstellungen, Schlaf-Timer
  als Drehregler.
- **Speicher:** Übersicht nach Kategorien, mit Grenzwerten.
- **Fehlerdialog:** zeigt die Quelle des Streams (Modul oder YouTube Music).

Nicht übertragbar: USB-DAC Bit-Perfect (iPadOS hat keinen direkten USB-Audio-Zugriff),
Android Auto, Widgets im Android-Stil. Musik-Erkennung per Mikrofon-Blase wäre auf dem iPad
eine eigene Funktion.

## 2. Wiedergabe unter Android 18 Beta 1

**Befund (05.12., Pixel, v1.0.17):** Play im Mini-Player, der Song läuft etwa 0,5 s und steht
dann auf Pause. Die Media-Session meldet keinen Fehler, sondern `PAUSED`.

```
W AudioSvc.Hardening: AudioHardening focus request for req 1 ignored for dev.jackderganove.resona
  (10451), …MusicService$$ExternalSyntheticLambda10…, level: partial usage: 1 exemption: 2
W AudioSvc: Audio focus request blocked by hardening
```

`dumpsys audio` → „Hardening enforcement“ listet seit 17:08 Dutzende solcher Einträge.

**Ursache.** Android 17 hat eine Härtung für Audio im Hintergrund eingeführt
(developer.android.com/about/versions/17/changes/bg-audio); Android 18 Beta 1 setzt sie für
Apps mit Target-SDK 37 durch. `requestAudioFocus()` liefert `AUDIOFOCUS_REQUEST_FAILED`,
solange die App keinen Vordergrunddienst hat (`level: partial` = gar keiner).

Resona und ArchiveTune haben Target-SDK 37. OpenTune hat 36 und ist deshalb nicht betroffen;
dessen Quellcode ist auf GitHub wegen DMCA gesperrt (HTTP 451), das Target-SDK stammt aus dem
installierten Paket.

Unser `MusicService` verwaltet den Fokus selbst. Bei Play fragt er erst den Fokus an und pausiert,
wenn das scheitert. Erst danach startet er den `mediaPlayback`-Vordergrunddienst. Die Anfrage kam
also vor dem Dienst, wurde abgelehnt und führte zur Pause. Weil pausiert war, startete der Dienst
nie. Das wiederholte sich bei jedem Play.

**Fix.**
1. Erst `ensureForegroundPlaybackService()`, dann den Fokus anfragen.
2. Lehnt Android ab, während die Bedingungen der Härtung zutreffen, pausiert die App nicht,
   sondern fragt bis zu 2 s lang alle 200 ms neu. Die Bedingungen: SDK ≥ 37, noch kein
   Vordergrunddienst, Audio-Modus normal.
3. Wird auch dann noch abgelehnt, pausiert sie wie bisher.

Bei einem Telefonat (Audio-Modus nicht normal) pausiert sie weiterhin sofort. Ältere
Android-Versionen laufen über den alten Weg: Unter SDK 37 greift der neue Zweig nie, und die
Umstellung startet den Dienst nur ein paar Zeilen früher.

**Zweite Ursache, beim Test der signierten 1.0.18 gefunden (06.12.).** Deine installierte Resona-App
pausierte trotz des Fixes weiter bei 2,6 s. Der Grund: Die App-Op `TAKE_AUDIO_FOCUS` des Pakets
stand auf `ignore`, zuletzt erlaubt am 04.12. gegen 11:50, also nach dem Update auf Android 18.
ArchiveTune, OpenTune und der Debug-Build standen auf `foreground`. Damit scheitert jede
Fokus-Anfrage, auch mit laufendem Vordergrunddienst. Nur die erste erscheint als
Härtungs-Eintrag, alle weiteren werden still über App-Ops abgelehnt.

ArchiveTune Dev war am 05.12. um 09:34 frisch installiert worden. Eine Neuinstallation setzt
App-Ops zurück, das erklärt, warum ArchiveTune den Fehler vorher auch hatte und inzwischen
nicht mehr. Wer die App-Op gesetzt hat, ließ sich nicht klären; vermutlich das System nach
wiederholten Fokus-Anfragen ohne Vordergrunddienst.

- **Code:** Ab SDK 37 wird bei normalem Audio-Modus (kein Anruf) ein abgelehnter Fokus 2 s lang
  neu angefragt. Danach spielt Resona ohne Fokus weiter, statt zu pausieren; andere Apps werden
  dann nicht leiser gestellt. Beim nächsten Play wird neu gefragt. Bei einem Anruf pausiert die
  App weiterhin sofort.
- **Getestet:** Debug-Build mit `TAKE_AUDIO_FOCUS=ignore`. Die Ablehnungen und Neuversuche stehen
  im Log, „playing without it“, die Wiedergabe lief weiter.
- **Gerät:** Auf Emils Wunsch die App-Op zurückgesetzt. Achtung: `default` bedeutet bei dieser
  App-Op „keine Freigabe“, das lehnte ebenfalls ab. Richtig ist `foreground`, gesetzt mit
  `adb shell cmd appops set dev.jackderganove.resona TAKE_AUDIO_FOCUS foreground`.
  Danach spielte die App durch (8,4 s → 14,2 s), ohne Härtungs-Eintrag.

**Messung auf dem Pixel**, gleicher Ablauf (App frisch gestartet, Play im Mini-Player):

| Build | Ergebnis | AudioHardening-Einträge |
|---|---|---|
| v1.0.17 (Release) | Pause bei 2,3 s | 1 |
| wip mit Fix (Debug) | spielt durch (32,9 s → 38,9 s) | 0 |
| wip nach dem Merge (Debug) | spielt durch (54,8 s → 60,8 s) | 0 |
| 1.0.18 signiert (CI), App-Op `ignore` | Pause bei 2,6 s (Fokus nie erteilt) | 1, danach still abgelehnt |
| Debug mit Fallback, App-Op `ignore` | spielt weiter ohne Fokus | 5+ |
| 1.0.18 signiert, App-Op `foreground` | spielt durch (8,4 s → 14,2 s) | 0 |

Beschreibung für den ArchiveTune-Entwickler: `docs/fuer-archivetune-dev.md`.

## 3. KI-Mixe zeigen die Rohantwort

„KI-Playlists“ sind auf Android die KI-Mixe der Bibliothek (`RefreshLibraryTopMixesUseCase`);
eine andere KI-Playlist-Funktion gibt es nicht. Das iPad hat keine KI-Mixe.

**Ursache.** `parseGeneratedMixes` rief `JSONObject(…)` auf der Antwort auf. Bei allem außer
sauberem JSON warf `org.json` eine Ausnahme, und deren Text enthält die komplette Eingabe („…
at character N of {…}“). Die App hängte diesen Text an „Erstellung der Top-Mixe
fehlgeschlagen:“ an: die Songs in kryptischer Schreibweise. Auslöser:

- **Abgeschnittene Antworten.** Verlangt waren bis zu 5 Mixe × 50 Songs plus 3–5 Empfehlungen
  je Song, bei 4096 Tokens. Bei Gemini zählen die Denk-Tokens mit.
- **Gemini:** Es wurde nur `parts[0]` gelesen, ein Abbruch durch das Token-Limit
  (`MAX_TOKENS`) wurde nicht erkannt.
- **Markdown-Codeblock oder `<think>`-Block** mit geschweiften Klammern vor dem JSON.

**Fix.**
- **Strukturierte Ausgabe anfordern:** `response_format: json_object` für OpenAI-kompatible
  Anbieter. Lehnt ein eigener Endpunkt das mit HTTP 400 ab, gibt es einen zweiten Versuch ohne.
  Für Gemini `responseMimeType: application/json`.
- **Gemini richtig lesen:** alle Antwort-Teile außer Denk-Teilen; `MAX_TOKENS` wird erkannt,
  ein abgeschnittenes JSON geht zur Reparatur weiter.
- **Kürzere Antworten:** Kandidaten mit Nummer („n“) statt 11-stelliger ID, höchstens 15
  Empfehlungen je Mix, 8192 Tokens.
- **`AiMixResponseParser`** (reines Kotlin):
  - entfernt Codeblöcke, `<think>` und Zusatztext;
  - repariert ein abgeschnittenes JSON bis zum letzten vollständigen Mix;
  - akzeptiert andere Schlüssel (`playlists`, `songIds`, `tracks`, `suggestions` …), Zahlen als
    Text und „Titel - Künstler“-Strings;
  - liest als letzte Möglichkeit eine Textliste („1. Titel – Künstler“, „"Titel" by Künstler“,
    Überschriften als Mix-Namen).
- **Jeden Song auflösen:** über die Kandidatennummer, die ID, einen Titel-Abgleich mit den
  Kandidaten oder die YouTube-Suche. Daraus entsteht der Mix in der Bibliothek.
- **Fehlermeldungen:** nur noch eigene Kurztexte (API-Status, Token-Limit, keine Verbindung) oder
  „Die KI hat geantwortet, aber daraus ließ sich kein Mix lesen …“, nie die Rohantwort. Ins Log
  kommen nur Zeichenanzahl, Hash und die Zahl der Mixe und Songs.

**Tests.** `AiMixResponseParserTest`, 8 Fälle mit erfundenen Songnamen: sauberes JSON,
Codeblock mit Text, `<think>`-Block, abgeschnittene Antwort, alte Form mit IDs und anderen
Schlüsseln, Array mit Zahlen als Text, Textliste, nichts Erkennbares. Alle grün.

**iPad:** keine KI-Mixe vorhanden. Die KI-Übersetzung der Lyrics zeigt schon klare
Fehlermeldungen ohne Rohtext („Die KI-Antwort war keine Zeilenliste“).

**Gerätetest (06.12., signierte 1.0.18 über Emils App installiert, sein eingerichteter
KI-Anbieter):** Bibliothek → „Top-Mixe für dich“ → Aktualisieren. Antwort 2700 Zeichen
(Hash 2e5e9436), gelesen als 5 Mixe mit 100 Songs. Daraus entstanden neue Mixe in der
Bibliothek (z. B. 28 und 21 Songs), etwa 65 s ab dem Tippen, keine Rohtext-Meldung.

**Zweiter Lauf, Zeitlimit.** Beim zweiten Aktualisieren kam nach 60 s „keine Verbindung“: Das
Denk-Modell brauchte länger als das Lese-Zeitlimit von OkHttp (60 s). Jetzt 180 s, und ein
Timeout heißt „Die KI hat zu lange gebraucht“ statt „keine Verbindung“
(`resona_top_mixes_timeout`). Nachtest am 06.12. um 16:38 mit Build 1098: Antwort nach 77 s,
2277 Zeichen (Hash 9b1d10b7), 5 Mixe mit 80 Songs, neue Mixe in der Bibliothek, keine
Fehlermeldung.

## 4. Release-Test v1.0.18 auf dem Pixel

Signierte CI-Builds (gleiche Signatur wie Emils App) über die installierte App gespielt,
Lautstärke niedrig. Emils Einstellungen danach zurückgestellt (Player-Stil „Kinematisch“,
Smart Mix aus).

| Prüfpunkt | Ergebnis |
|---|---|
| Mehrere Songs, Pause, Fortsetzen, Songwechsel vor/zurück | in Ordnung |
| Bildschirm 5 min aus, dann weiter | lief über 3 Songs durch, 0 Fehler, 0 AudioHardening-Einträge |
| Überblenden (Smart Mix) | Übergang sauber |
| Player V11 mit Verlauf und Glas | V11 hatte ein eigenes helles Feld; jetzt auf dem Resona-Farbverlauf wie die anderen Designs (Feld transparent, Text und Tasten weiß, Bögen und Icon-Hintergründe wie beim Verlauf) |
| Lyrics mit Unschärfe | flüssig, 0,34 % ruckelnde Frames |
| KI-Playlist erstellen | zwei Läufe, siehe Abschnitt 3 (Zeitlimit behoben) |
| Downloads als Dateien | Download 1,2 s, Export als Datei 0,4 s (Remux), 261 → 262 Dateien |
| PS5-Stick-Sync | inkrementell, ≈ 3 s (1 neuer Song in 3 Playlists) |
| EQ pro Gerät | Kopfzeile „Gilt für“ mit dem aktuellen Ausgabegerät |
| Start nach „Aufgabe entfernen“ | Wiedergabe lief weiter, Neustart der App in Ordnung |

**Ältere Android-Versionen (CI-Emulator):** Starttest auf dem aktuellen stabilen Android
(`smoke`) und auf API 30 (`glass-fallback`, Glas fällt dort auf die einfache Fläche zurück)
für jeden Release-Kandidaten grün, zuletzt für d0efe1b79 (Lauf 47640636976, zweiter Versuch
nach einem abgebrochenen Runner).

## Stand am Ende der Runde

**Erledigt (Android):** ArchiveTune 16.1.0 übernommen; Wiedergabe unter Android 18 Beta 1
behoben (Fokus nach dem Vordergrunddienst, Fallback bei abgelehnter App-Op); KI-Mixe mit
robustem Parser, JSON-Modus, 180-s-Zeitlimit und klaren Meldungen; Player V11 auf dem
Farbverlauf; Release v1.0.18.

**Offen:**
- Wer die App-Op `TAKE_AUDIO_FOCUS` auf `ignore` gesetzt hat, ließ sich nicht klären. Der
  Fallback fängt es ab; eine Meldung an Google wäre möglich, falls es nach einer
  Neuinstallation wieder auftritt.
- ArchiveTune-Funktionen bewusst ausgelassen (siehe Abschnitt 1): USB-DAC/libusb-Bedienung,
  Erkennungs-Blase.
- iPad-Stand dieser Runde: `docs/angleichung.md` und die iPad-Fassung dieser Datei.
