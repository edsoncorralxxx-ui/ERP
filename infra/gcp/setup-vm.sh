#!/usr/bin/env bash
# Prepara a VM do Google Cloud (Debian 12) para rodar o Renda+ ERP: PostgreSQL 16, Java 21, Caddy com HTTPS,
# o serviço do servidor e o backup diário. Pode rodar de novo quantas vezes quiser: cada passo confere antes de agir.
#
# Uso, dentro da VM:
#   sudo RENDA_DOMINIO=seu-nome.duckdns.org bash setup-vm.sh
#
# A VM gratuita tem 1 GB de RAM, dividido entre o banco, o Java e o sistema — por isso o arquivo de troca (swap)
# e os limites de memória dos dois. Não rode outras coisas nesta máquina.
set -euo pipefail

DOMINIO="${RENDA_DOMINIO:?Defina RENDA_DOMINIO, ex.: RENDA_DOMINIO=renda-fourtech.duckdns.org}"
ENV_FILE=/etc/renda-erp.env
APP_DIR=/opt/renda-erp
BACKUP_DIR=/var/backups/renda-erp

if [ "$(id -u)" -ne 0 ]; then
  echo "Rode com sudo." >&2
  exit 1
fi

echo "==> 1/9 Pacotes do sistema"
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq curl ca-certificates gnupg lsb-release debian-archive-keyring apt-transport-https >/dev/null

echo "==> 2/9 Arquivo de troca de 2 GB (a VM tem só 1 GB de memória)"
if [ ! -f /swapfile ]; then
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile >/dev/null
  swapon /swapfile
  grep -q '^/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  # Com pouca RAM, usar a troca mais cedo evita o sistema matar o Java de repente.
  sysctl -q -w vm.swappiness=20
  grep -q '^vm.swappiness' /etc/sysctl.conf || echo 'vm.swappiness=20' >> /etc/sysctl.conf
fi

echo "==> 3/9 PostgreSQL 16 (repositório oficial PGDG)"
if ! command -v psql >/dev/null || ! psql --version | grep -q " 16"; then
  install -d /usr/share/postgresql-common/pgdg
  curl -fsSL https://www.postgresql.org/media/keys/ACCC4CF8.asc -o /usr/share/postgresql-common/pgdg/apt.postgresql.org.asc
  echo "deb [signed-by=/usr/share/postgresql-common/pgdg/apt.postgresql.org.asc] https://apt.postgresql.org/pub/repos/apt $(lsb_release -cs)-pgdg main" \
    > /etc/apt/sources.list.d/pgdg.list
  apt-get update -qq
  apt-get install -y -qq postgresql-16 >/dev/null
fi

echo "==> 4/9 PostgreSQL ajustado para 1 GB de RAM, escutando só na própria máquina"
CONF_DIR=$(ls -d /etc/postgresql/16/* | head -1)
cat > "$CONF_DIR/conf.d/renda.conf" <<'CONF'
# Ajuste para a VM gratuita (1 GB de RAM): o PostgreSQL fica em ~250 MB e deixa o resto para o Java e o sistema.
listen_addresses = 'localhost'
max_connections = 20
shared_buffers = 128MB
effective_cache_size = 256MB
work_mem = 4MB
maintenance_work_mem = 48MB
wal_buffers = 4MB
# Disco padrão (HDD) da camada gratuita: leitura aleatória é caras, então o planejador prefere varredura sequencial.
random_page_cost = 4.0
timezone = 'America/Sao_Paulo'
log_min_duration_statement = 2000
CONF
systemctl enable --now postgresql >/dev/null
systemctl restart postgresql

echo "==> 5/9 Banco e usuário do Renda+"
SENHA_NOVA=""
if ! su postgres -c "psql -tAc \"select 1 from pg_roles where rolname='renda'\"" | grep -q 1; then
  SENHA_NOVA=$(head -c 24 /dev/urandom | base64 | tr -d '/+=' | head -c 24)
  su postgres -c "psql -q -c \"create user renda with password '$SENHA_NOVA'\""
fi
su postgres -c "psql -tAc \"select 1 from pg_database where datname='renda'\"" | grep -q 1 \
  || su postgres -c "createdb -O renda renda"

echo "==> 6/9 Java 21 (Temurin)"
if ! command -v java >/dev/null || ! java -version 2>&1 | grep -q '"21'; then
  curl -fsSL https://packages.adoptium.net/artifactory/api/gpg/key/public -o /etc/apt/keyrings/adoptium.asc
  echo "deb [signed-by=/etc/apt/keyrings/adoptium.asc] https://packages.adoptium.net/artifactory/deb $(lsb_release -cs) main" \
    > /etc/apt/sources.list.d/adoptium.list
  apt-get update -qq
  apt-get install -y -qq temurin-21-jre >/dev/null
fi

echo "==> 7/9 Usuário, diretórios e configuração do serviço"
id renda >/dev/null 2>&1 || useradd --system --home "$APP_DIR" --shell /usr/sbin/nologin renda
install -d -o renda -g renda "$APP_DIR"
install -d -o renda -g renda "$BACKUP_DIR"
if [ ! -f "$ENV_FILE" ]; then
  install -m 600 -o root -g root "$(dirname "$0")/renda-erp.env.example" "$ENV_FILE"
  [ -n "$SENHA_NOVA" ] && sed -i "s|^RENDA_DB_PASSWORD=.*|RENDA_DB_PASSWORD=$SENHA_NOVA|" "$ENV_FILE"
fi
install -m 644 "$(dirname "$0")/renda-erp.service" /etc/systemd/system/renda-erp.service
install -m 644 "$(dirname "$0")/renda-backup.service" /etc/systemd/system/renda-backup.service
install -m 644 "$(dirname "$0")/renda-backup.timer" /etc/systemd/system/renda-backup.timer
install -m 755 "$(dirname "$0")/backup.sh" /usr/local/bin/renda-backup
systemctl daemon-reload
systemctl enable renda-erp >/dev/null
systemctl enable --now renda-backup.timer >/dev/null

echo "==> 8/9 Caddy com HTTPS automático em $DOMINIO"
if ! command -v caddy >/dev/null; then
  curl -fsSL https://dl.cloudsmith.io/public/caddy/stable/gpg.key | gpg --dearmor -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
  curl -fsSL https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt > /etc/apt/sources.list.d/caddy-stable.list
  apt-get update -qq
  apt-get install -y -qq caddy >/dev/null
fi
install -d /var/log/caddy -o caddy -g caddy
install -m 644 "$(dirname "$0")/Caddyfile" /etc/caddy/Caddyfile
echo "RENDA_DOMINIO=$DOMINIO" > /etc/default/caddy
# O Caddy lê {$RENDA_DOMINIO} do próprio ambiente: o arquivo acima entra pelo serviço.
mkdir -p /etc/systemd/system/caddy.service.d
cat > /etc/systemd/system/caddy.service.d/dominio.conf <<CONF
[Service]
EnvironmentFile=/etc/default/caddy
CONF
systemctl daemon-reload
systemctl enable --now caddy >/dev/null
systemctl reload caddy 2>/dev/null || systemctl restart caddy

echo "==> 9/9 Pronto"
echo
echo "Máquina preparada. O que falta:"
echo
echo "  1. Envie o jar do servidor (do seu Mac, na pasta do projeto):"
echo "       bash infra/gcp/deploy.sh"
echo
echo "  2. Na primeira vez, informe o administrador em $ENV_FILE"
echo "     (RENDA_BOOTSTRAP_ADMIN_USER e RENDA_BOOTSTRAP_ADMIN_PASSWORD) e rode:"
echo "       sudo systemctl restart renda-erp"
echo
if [ -n "$SENHA_NOVA" ]; then
  echo "  Senha do banco gravada em $ENV_FILE: $SENHA_NOVA"
  echo "  (guarde-a; ela não aparece de novo)"
  echo
fi
echo "  Conferir depois: curl -s https://$DOMINIO/api/v1/status"
