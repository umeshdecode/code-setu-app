#!/usr/bin/env bash
# Dump the MySQL database to backups/cargosetu-<date>.sql.gz and keep the last 14.
# Run daily from cron:  0 2 * * * bash ~/code-setu-app/deploy/oracle-cloud/backup-db.sh
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p backups
FILE="backups/cargosetu-$(date +%Y%m%d-%H%M).sql.gz"
docker compose exec -T mysql sh -c 'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers cargosetuapp' | gzip > "$FILE"
ls -1t backups/*.sql.gz | tail -n +15 | xargs -r rm --
echo "Saved $FILE"
