#!/usr/bin/env bash
# Restores one backup of ops/backup.sh. It REPLACES the database and the PDF store.
# See docs/betrieb/betriebshandbuch.md.
#
#   BACKUP_DIR=/mnt/backup BACKUP_PASSPHRASE_FILE=/root/immomaster.pass ops/restore.sh 20261207-020000
set -euo pipefail
umask 077

: "${BACKUP_DIR:?BACKUP_DIR fehlt}"
: "${BACKUP_PASSPHRASE_FILE:?BACKUP_PASSPHRASE_FILE fehlt}"
stamp="${1:?Zeitstempel fehlt, z. B. 20261207-020000}"
db_file="$(cd "$BACKUP_DIR" && pwd)/immomaster-$stamp-db.dump.enc"
pdf_file="$(cd "$BACKUP_DIR" && pwd)/immomaster-$stamp-pdf.tar.enc"
# Read the password and resolve the paths before changing the directory, so relative paths work.
BACKUP_PASS="$(head -n 1 "$BACKUP_PASSPHRASE_FILE" | tr -d '\r')"
export BACKUP_PASS
[ -f "$db_file" ] && [ -f "$pdf_file" ] || { echo "Backup $stamp ist nicht vollständig vorhanden." >&2; exit 1; }

cd "$(dirname "$0")/.."

# Decrypt both files completely before anything is deleted: a wrong password stops here.
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
decrypt() {
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASS <"$1" >"$2"
}
decrypt "$db_file" "$work/db.dump"
decrypt "$pdf_file" "$work/pdf.tar"
tar -tf "$work/pdf.tar" >/dev/null

if [ "${RESTORE_CONFIRM:-}" != "ja" ]; then
  read -r -p "Datenbank und PDF-Ablage werden ersetzt. Zum Fortfahren 'ja' eingeben: " answer
  [ "$answer" = "ja" ] || { echo "Abgebrochen."; exit 1; }
fi

docker compose stop app
docker compose exec -T db sh -c 'dropdb -U "$POSTGRES_USER" --force "$POSTGRES_DB" && createdb -U "$POSTGRES_USER" "$POSTGRES_DB"'
docker compose exec -T db sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner --exit-on-error' <"$work/db.dump"
docker compose run --rm --no-deps -T --entrypoint sh app -c 'find /app/pdf-storage -mindepth 1 -delete && tar -C /app/pdf-storage -xf -' <"$work/pdf.tar"
docker compose start app
echo "Backup $stamp wurde wiederhergestellt."
