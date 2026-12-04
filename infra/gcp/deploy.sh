#!/usr/bin/env bash
# Envia o servidor para a VM do Google Cloud: compila o jar, copia e reinicia o serviço.
# Rode no seu Mac, na raiz do projeto, com o gcloud já autenticado (gcloud auth login).
#
#   bash infra/gcp/deploy.sh
#
# A VM e a zona vêm do ambiente ou dos padrões abaixo.
set -euo pipefail

VM=${RENDA_GCP_VM:-renda-erp}
ZONA=${RENDA_GCP_ZONA:-us-central1-a}
JAR=backend/java/target/renda-erp-server-0.1.0-SNAPSHOT.jar

[ -d backend/java ] || { echo "Rode na raiz do projeto (a pasta que tem backend/ e apps/)." >&2; exit 1; }

echo "==> Compilando o servidor (os testes rodam no CI, não aqui)"
(cd backend/java && ./mvnw -B -q -DskipTests package)
[ -f "$JAR" ] || { echo "Jar não encontrado em $JAR" >&2; exit 1; }

echo "==> Enviando $(du -h "$JAR" | cut -f1) para a VM $VM"
gcloud compute scp "$JAR" "$VM:/tmp/renda-erp-server.jar" --zone "$ZONA"

echo "==> Trocando o jar e reiniciando o serviço"
gcloud compute ssh "$VM" --zone "$ZONA" --command '
  set -e
  sudo install -o renda -g renda -m 644 /tmp/renda-erp-server.jar /opt/renda-erp/renda-erp-server.jar
  rm -f /tmp/renda-erp-server.jar
  sudo systemctl restart renda-erp
  # O Flyway pode demorar alguns segundos na primeira subida depois de uma migração nova.
  for i in $(seq 1 60); do
    if curl -sf http://127.0.0.1:8080/api/v1/status >/dev/null; then
      echo "Servidor no ar:"; curl -s http://127.0.0.1:8080/api/v1/status; echo; exit 0
    fi
    sleep 2
  done
  echo "O servidor não respondeu em 2 minutos. Últimas linhas do log:" >&2
  sudo journalctl -u renda-erp -n 40 --no-pager >&2
  exit 1
'
