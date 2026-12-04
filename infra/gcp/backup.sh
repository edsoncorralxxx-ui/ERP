#!/usr/bin/env bash
# Backup do banco do Renda+: um arquivo comprimido por dia em /var/backups/renda-erp, com 14 dias de histórico.
# Se RENDA_BACKUP_BUCKET estiver definido em /etc/renda-erp.env, o arquivo também vai para o Cloud Storage
# (a camada gratuita do Google dá 5 GB nas regiões dos EUA, o que cobre anos de backup deste banco).
set -euo pipefail

DIR=/var/backups/renda-erp
DIAS=${RENDA_BACKUP_DIAS:-14}
ARQUIVO="$DIR/renda-$(date +%Y-%m-%d-%H%M).sql.gz"

# shellcheck disable=SC1091
[ -f /etc/renda-erp.env ] && set -a && . /etc/renda-erp.env && set +a

install -d -o renda -g renda "$DIR"
su postgres -c "pg_dump --no-owner --no-privileges renda" | gzip -9 > "$ARQUIVO"
chmod 600 "$ARQUIVO"

# Um dump vazio significa que algo falhou: melhor apagar do que guardar um backup inútil.
if [ "$(gzip -dc "$ARQUIVO" | head -c 100 | wc -c)" -lt 50 ]; then
  echo "Backup saiu vazio; apagando $ARQUIVO" >&2
  rm -f "$ARQUIVO"
  exit 1
fi

if [ -n "${RENDA_BACKUP_BUCKET:-}" ] && command -v gcloud >/dev/null; then
  gcloud storage cp "$ARQUIVO" "gs://$RENDA_BACKUP_BUCKET/$(basename "$ARQUIVO")" --quiet
fi

find "$DIR" -name 'renda-*.sql.gz' -mtime "+$DIAS" -delete
echo "Backup em $ARQUIVO ($(du -h "$ARQUIVO" | cut -f1))"
