#!/usr/bin/env bash
# Encrypted backup of the database and the PDF store (S-09, spec 3.4 and 3.7).
# Needs the running stack. See docs/betrieb/betriebshandbuch.md.
#
#   BACKUP_DIR=/mnt/backup BACKUP_PASSPHRASE_FILE=/root/immomaster.pass ops/backup.sh
set -euo pipefail
umask 077

: "${BACKUP_DIR:?BACKUP_DIR fehlt (Zielordner auf einem getrennten Medium)}"
: "${BACKUP_PASSPHRASE_FILE:?BACKUP_PASSPHRASE_FILE fehlt (Datei mit dem Backup-Passwort)}"
KEEP_DAYS="${BACKUP_KEEP_DAYS:-30}"
[ -s "$BACKUP_PASSPHRASE_FILE" ] || { echo "Passwortdatei ist leer oder fehlt." >&2; exit 1; }

# Read the password and resolve the paths before changing the directory, so relative paths work.
BACKUP_PASS="$(head -n 1 "$BACKUP_PASSPHRASE_FILE" | tr -d '\r')"
export BACKUP_PASS
mkdir -p "$BACKUP_DIR"
BACKUP_DIR="$(cd "$BACKUP_DIR" && pwd)"
cd "$(dirname "$0")/.."
stamp="$(date +%Y%m%d-%H%M%S)"
db_file="$BACKUP_DIR/immomaster-$stamp-db.dump.enc"
pdf_file="$BACKUP_DIR/immomaster-$stamp-pdf.tar.enc"
trap 'rm -f "$db_file.tmp" "$pdf_file.tmp"' EXIT

encrypt() {
  openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASS
}

# The database first: a letter created in between is then at most one file too many.
docker compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc' | encrypt >"$db_file.tmp"
docker compose exec -T app tar -C /app/pdf-storage -cf - . | encrypt >"$pdf_file.tmp"
mv "$db_file.tmp" "$db_file"
mv "$pdf_file.tmp" "$pdf_file"

# Old backups go only after a new one was written completely.
find "$BACKUP_DIR" -maxdepth 1 -name 'immomaster-*.enc' -mtime "+$KEEP_DAYS" -delete
echo "Backup $stamp gespeichert in $BACKUP_DIR"
