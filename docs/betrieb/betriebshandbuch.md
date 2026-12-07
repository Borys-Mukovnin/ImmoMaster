# ImmoMaster: Betriebshandbuch

Installation, Konfiguration, Datensicherung und Update (Pflichtenheft 6.1). Zielgruppe: Administration des Servers.

## 1. Überblick

Drei Container, gesteuert mit Docker Compose:

| Dienst | Aufgabe | Daten (Docker-Volume) |
|---|---|---|
| `db` | PostgreSQL 17, nur im Docker-Netz erreichbar | `db-data` |
| `app` | die Anwendung (Java 21) | `pdf-storage` (Abrechnungsschreiben) |
| `caddy` | HTTPS, leitet HTTP um | `caddy-data`, `caddy-config` |

**Voraussetzungen:** Linux-Server (Ubuntu Server 24.04 LTS oder vergleichbar), Docker mit Compose-Plugin, Git,
`openssl`, ein getrenntes Speichermedium oder Netzlaufwerk für Backups (mindestens 100 GB, NF-04).

## 2. Installation

```bash
git clone https://github.com/Borys-Mukovnin/ImmoMaster.git
cd ImmoMaster
cp .env.example .env
chmod 600 .env
```

Dann `.env` anpassen (Abschnitt 3) und starten:

```bash
docker compose up -d --build
docker compose ps
```

Beim ersten Start legt Flyway das Datenbankschema an und die Anwendung erstellt den ersten Administrator.
Die Anwendung ist danach unter `https://<IMMOMASTER_DOMAIN>` erreichbar. Melden Sie sich an und ändern Sie sofort
das Passwort (Schloss-Symbol oben rechts).

## 3. Konfiguration (`.env`)

| Variable | Bedeutung | Auf dem Server |
|---|---|---|
| `COMPOSE_FILE` | welche Compose-Dateien gelten | `docker-compose.yml` einkommentieren, sonst wird der Datenbank-Port veröffentlicht |
| `DB_NAME`, `DB_USER` | Datenbankname und -benutzer | Vorgabe behalten |
| `DB_PASSWORD` | Datenbankpasswort | `openssl rand -base64 24`; gilt ab dem ersten Start |
| `IMMOMASTER_ADMIN_INITIAL_USER_LOGIN` / `_PASSWORD` | erster Administrator, nur solange keiner existiert | eigenes Passwort, mindestens 12 Zeichen |
| `IMMOMASTER_COMMON_IBAN_ENCRYPTION_KEY` | Schlüssel für die IBAN-Felder (AES-256-GCM) | `openssl rand -base64 32` |
| `IMMOMASTER_DOMAIN` | Adresse der Anwendung | öffentliche Domain (Zertifikat von Let's Encrypt) |
| `HTTP_PORT`, `HTTPS_PORT` | Ports | 80 und 443 |

Die Werte aus `.env.example` sind öffentlich und dürfen auf dem Server nicht verwendet werden.

> **Wichtig:** Bewahren Sie eine Kopie der `.env` getrennt vom Server **und** getrennt von den Backups auf. Ohne den
> IBAN-Schlüssel sind die gespeicherten IBANs auch aus einem Backup nicht mehr lesbar. Ändern Sie ihn nie, sobald
> Daten erfasst sind.

## 4. Datensicherung

`ops/backup.sh` sichert die Datenbank (`pg_dump`) und die PDF-Ablage, verschlüsselt mit AES-256, und löscht Backups,
die älter als 30 Tage sind (S-09, Pflichtenheft 3.4 und 3.7).

**Einmalig einrichten:**

```bash
openssl rand -base64 32 > /root/immomaster-backup.pass
chmod 600 /root/immomaster-backup.pass
```

Heben Sie auch dieses Passwort getrennt vom Server auf: Ohne es ist kein Backup lesbar.

**Von Hand:**

```bash
BACKUP_DIR=/mnt/backup/immomaster BACKUP_PASSPHRASE_FILE=/root/immomaster-backup.pass bash ops/backup.sh
```

**Täglich um 02:00 Uhr** (`crontab -e` als root, Pfad zum Projekt anpassen):

```cron
0 2 * * * cd /opt/ImmoMaster && BACKUP_DIR=/mnt/backup/immomaster BACKUP_PASSPHRASE_FILE=/root/immomaster-backup.pass bash ops/backup.sh >> /var/log/immomaster-backup.log 2>&1
```

Prüfen Sie das Protokoll regelmäßig. Ein Backup besteht aus zwei Dateien mit demselben Zeitstempel
(`…-db.dump.enc` und `…-pdf.tar.enc`).

## 5. Wiederherstellung

> **Achtung:** Die Wiederherstellung ersetzt die Datenbank und die PDF-Ablage vollständig. Alles, was nach dem
> Backup erfasst wurde, geht verloren.

```bash
ls /mnt/backup/immomaster
BACKUP_DIR=/mnt/backup/immomaster BACKUP_PASSPHRASE_FILE=/root/immomaster-backup.pass bash ops/restore.sh 20261207-020000
```

Das Skript entschlüsselt zuerst beide Dateien und fragt nach, bevor es etwas ersetzt. Auf einem neuen Server:
erst installieren (Abschnitt 2) mit der **gesicherten** `.env`, dann wiederherstellen.

**Nach jeder Wiederherstellung:** Unter *Administration → Löschlauf* auf „Jetzt prüfen“ klicken. Personen, die nach
dem Backup anonymisiert wurden, sind wieder vorhanden und müssen erneut bestätigt werden.

**Monatlicher Wiederherstellungstest** (Pflichtenheft 3.4): auf einem zweiten Rechner oder in einem zweiten
Compose-Projekt mit eigenen Ports und Volumes (`COMPOSE_PROJECT_NAME=immomaster-test`), niemals im laufenden
Betrieb. Prüfen Sie Anmeldung, eine Liegenschaft und ein Abrechnungsschreiben, und notieren Sie Datum und Ergebnis.

## 6. Update

```bash
cd /opt/ImmoMaster
BACKUP_DIR=/mnt/backup/immomaster BACKUP_PASSPHRASE_FILE=/root/immomaster-backup.pass bash ops/backup.sh
git pull --ff-only
docker compose up -d --build
docker compose logs -f app
```

Flyway führt neue Datenbankänderungen beim Start aus. Ein Zurück auf eine ältere Version geht nur zusammen mit dem
Backup von vor dem Update: alten Stand auschecken, neu bauen, Backup wiederherstellen.

## 7. Laufender Betrieb

| Aufgabe | Befehl |
|---|---|
| Status | `docker compose ps` |
| Protokoll der Anwendung | `docker compose logs -f app` |
| Neustart | `docker compose restart app` |
| Anhalten (Daten bleiben) | `docker compose down` |

> `docker compose down -v` löscht Datenbank, PDF-Ablage und Zertifikate unwiderruflich.

| Problem | Lösung |
|---|---|
| Port 80 oder 443 belegt | `HTTP_PORT` / `HTTPS_PORT` in `.env` ändern |
| `password authentication failed` nach Änderung von `DB_PASSWORD` | Das Volume behält das erste Passwort; altes Passwort wieder eintragen |
| App startet immer neu: `Initial admin password must have at least 12 characters` | längeres Passwort in `.env` |
| Administrator ausgesperrt | Login und neues Passwort in `.env` eintragen, `docker compose up -d`; nur wenn kein nutzbarer Administrator mehr existiert |
| IBAN lässt sich nicht speichern | `IMMOMASTER_COMMON_IBAN_ENCRYPTION_KEY` fehlt in `.env` |

Regelmäßige fachliche Aufgaben (Pflichtenheft 3.3.2): monatlich Zahlungen erfassen, Rückstände prüfen und den
Löschlauf bestätigen; jährlich Brennstoffbestand ablesen und die Abrechnung bis zum Fristende versenden.
