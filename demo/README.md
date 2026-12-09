# Demo-Daten für Tests und Abnahme

Nur synthetische Daten (AGENTS.md Regel 11): keine echten Personen, Adressen oder Bankdaten. Der Ordner enthält zwei Dinge:

| Was | Wo | Wofür |
|---|---|---|
| Eine komplette Demo-Datenbank | `demo-data.sql` | alle Funktionen mit realistischen Daten durchklicken |
| CSV-Beispieldateien | `import/gueltig/`, `import/fehlerhaft/` | die Import-Seite (F-83, UC-13, T-27) |

`DemoDataTests` und `DemoImportFilesTests` prüfen beides im Build. Die Daten können also nicht unbemerkt veralten.

## 1. Demo-Datenbank laden

Das Skript füllt nur eine **leere** Datenbank und bricht sonst ab. Die Anwendung muss einmal gestartet worden sein,
denn dabei legt Flyway die Tabellen an.

```bash
docker compose up -d --build
docker compose cp demo/demo-data.sql db:/tmp/demo-data.sql
docker compose exec db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -f /tmp/demo-data.sql'
```

Mit `./mvnw spring-boot:run` (Datenbank aus `docker compose up -d db`) nimmst du dieselben zwei `docker compose`-Befehle,
nachdem die Anwendung gestartet ist. `spring-boot:test-run` benutzt eine Wegwerf-Datenbank von Testcontainers; dort
lädst du mit `docker exec -i <Postgres-Container> psql -U test -d test < demo/demo-data.sql`.

Neu anfangen: Stack stoppen und das Datenbank-Volume löschen (`docker compose down -v`). **Das löscht alle Daten.**
Mach das nur auf einer Testinstallation. Lade die Demo-Daten nie in die produktive Datenbank.

Melde dich mit dem Administrator aus deiner `.env` an. Die Demo-Daten enthalten keine Benutzer (ein Passwort-Hash im
Repository wäre eine Hintertür). Lege unter *Administration → Benutzer* einen Sachbearbeiter und einen Nur-Lesen-Benutzer
an, um die Rollen zu testen. Es gibt auch keine Bankkonten (sie werden mit deinem Schlüssel verschlüsselt gespeichert):
trage eines im Liegenschaftsformular ein, wo du es brauchst.

## 2. Was enthalten ist

**Fachinformatikerstraße 31 (REF-31)** ist die Referenzliegenschaft der Excel-Lösung, Jahr 2025 (Pflichtenheft 7.3,
`src/test/resources/reference-2025/`): 7 Parteien, 15 Einheiten, alle 19 Kostenpositionen, Holzpellets mit FIFO-Bestand,
Wärmemengenwerte und Gradtagtabelle. Die Grundmieten sind synthetisch und ändern die Abrechnung nicht.

**Gartenweg 5 (DEMO-2)** hat einen Fall je Situation, Stand **08.12.2026**:

| Fall | Wo | Was du sehen solltest |
|---|---|---|
| Zahlt pünktlich | Mietkonten → Gartenweg 5, Anna Pünktlich (V-D-101, Wohnung + Garage) | Saldo 0,00 € |
| Teilzahlung | Ben Teilzahler (V-D-102) | im November 300,00 € gezahlt, im Dezember nichts: Rückstand 960,00 €, kritischer Hinweis auf dem Dashboard |
| Langer Rückstand | Carla und Cem Rückstand (V-D-103) | seit Oktober nichts gezahlt: Rückstand 2.850,00 € (3 Monatsmieten), kritischer Hinweis |
| Kündigung | Dora Kündigung (V-D-104) | Kündigung eingegangen am 28.10.2026, Ende 31.01.2027: Hinweis auf das Vertragsende |
| Ausgezogen | Emil Ausgezogen (V-D-105) | Ende 30.06.2026, Einheit DG-L seitdem frei |
| Künftiger Vertrag | Fiona Neueinzug (V-D-106) | Beginn 01.01.2027, noch keine Sollstellungen |
| Entwurf | Gregor Entwurf (V-D-107) | Entwurf für DG-L ab 01.02.2027 |
| Ehemalige Mieterin | Hilde Altmieterin (V-D-108) | Vertragsende 31.12.2019, Abrechnung 2019 freigegeben am 15.03.2020: *Administration → Löschlauf → Jetzt prüfen* schlägt sie vor (fällig seit 15.03.2022, E-11). Vorgeschlagen werden nur Mieter, deren letzte Abrechnung in ImmoMaster freigegeben wurde |
| Offene Zahlung | Mietkonten → Offene Zahlungen | 650,00 € am 04.12.2026 ohne Vertrag: einem Vertrag zuordnen (F-21) |
| Kautionen | jeder Vertrag | bar, Kautionskonto und Bürgschaft, eine nur teilweise gezahlt |
| Gesperrte Einheit | ST1 | gesperrt vom 01.11.2026 bis 31.03.2027 |
| Kosten 2026 | Kosten & Belege | einige Belege für beide Liegenschaften |

Die Sollstellungen laufen für jeden Vertrag von 01/2025 bis 12/2026, fällig am 3.; die Zahlungen folgen der Tabelle oben.

### Die Abrechnung 2025

Es gibt noch keine Abrechnung, du kannst also alle sechs Schritte selbst durchlaufen: *Abrechnung → Fachinformatikerstraße 31
→ 2025 → Periode anlegen*. Die Vorprüfung zeigt vier Hinweise (Belege über 0,00 €); bestätige sie. Das Ergebnis muss
centgenau mit der Excel-Referenz (T-10) übereinstimmen:

| Vertrag und Partei | Kostenanteil | Vorauszahlungen | Ergebnis |
|---|---|---|---|
| V-REF-1 Test Mieter15 | 696,95 € | 900,00 € | Guthaben 203,05 € |
| V-REF-2 Test Mieter13a/b | 1.036,00 € | 1.470,00 € | Guthaben 434,00 € |
| V-REF-3 Test Mieter4 | 2.411,12 € | 2.760,00 € | Guthaben 348,88 € |
| V-REF-4 Test Mieter10 | 1.500,19 € | 1.800,00 € | Guthaben 299,81 € |
| V-REF-5 Cécile/Damiano Mieter14a/b | 2.035,32 € | 2.640,00 € | Guthaben 604,68 € |
| V-REF-6 Test Mieter12 | 1.442,87 € | 2.350,00 € | Guthaben 907,13 € |
| V-REF-7 Test Mieter2a/b | 2.172,50 € | 2.640,00 € | Guthaben 467,50 € |
| **Summe** | 11.294,96 € | 14.560,00 € | Guthaben 3.265,04 € |

Die Freigabeseite zeigt als Saldo gesamt 3.265,04 € und als Summe der sieben Guthaben 3.265,05 €: der Unterschied von einem Cent kommt von der Rundung je Mietpartei.

Gartenweg 5 hat nur Kosten für 2026. Eine Abrechnung 2025 hat dort keine Kostenpositionen und läuft ohne Besonderheiten durch.

## 3. CSV-Import testen

Seite: *Administration → CSV-Import* (nur Administratoren). Format: UTF-8, Semikolon, Kopfzeile, Datum `TT.MM.JJJJ`,
Dezimalkomma (Pflichtenheft 5.1). Wähle die Dateien in der Reihenfolge der Seite; nicht benötigte Felder bleiben leer.

| Satz | Inhalt | Erwartung |
|---|---|---|
| `import/gueltig/` | 2 Liegenschaften (IMP-1, IMP-2), 7 Einheiten, 4 Personen, 3 Verträge mit 4 Konditionszeiträumen | Prüfung ohne Fehler, dann *Importieren*: alles neu. Importierst du dieselben Dateien noch einmal, stehen die Stammdaten als „unverändert“ da und die Verträge werden abgelehnt („Vertragsnummer … schon vergeben“): der Import ändert keine Verträge (Entscheidung 2026-12-04) |
| `import/fehlerhaft/` | dieselben Dateiarten mit je einem Fehler pro Zeile | 14 Fehler mit Datei, Zeile, Spalte und Ursache (T-27); der Importieren-Knopf bleibt verborgen |

Der fehlerhafte Satz deckt ab: fehlende Hausnummer, Heizkostenanteil außerhalb 50 bis 70 %, fehlende Wohnfläche bei
einer Wohnung, unbekannter Einheitentyp, unbekannte Liegenschaft, unmögliches Datum, falsches Datumsformat, doppelte
Personennummer, unbekannte Vertragsart, unbekannte Person und Einheit, fehlende Haushaltsgröße, Dezimalpunkt statt
Komma, Konditionszeitraum für einen unbekannten Vertrag.

Gute Zusatztests: eine Zeile aus `gueltig/einheiten.csv` löschen, sodass ein Vertrag auf eine fehlende Einheit zeigt;
eine Wohnfläche in `gueltig/einheiten.csv` ändern und erneut importieren (Spalte „geändert“); nur eine Datei hochladen;
eine Datei hochladen, die nicht UTF-8 ist.

Die Beispieldateien benutzen eigene Kürzel (`IMP-…`) und lassen sich daher zusätzlich zur Demo-Datenbank importieren.
