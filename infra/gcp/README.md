# Pôr o servidor do Renda+ on-line no Google Cloud

Roteiro de uma vez só: uma máquina virtual do Google Cloud roda o servidor Java, o PostgreSQL e o HTTPS; o app do Mac
passa a falar com ela pela internet, de qualquer lugar.

A escolha desta configuração (03/12/2026, pedido do PO): a **máquina `e2-micro` da camada sempre gratuita**, em região
dos Estados Unidos, com um **domínio gratuito** (DuckDNS) para o certificado HTTPS.

## O que custa, de verdade

| Item | Custo |
|---|---|
| Máquina `e2-micro` (1 GB de RAM), em `us-west1`, `us-central1` ou `us-east1` | **grátis**, sem prazo — 1 máquina por mês, por conta |
| Disco padrão de 30 GB | **grátis** (o limite da camada é 30 GB) |
| **Endereço IP externo** | **~US$ 3,65/mês** (US$ 0,005/hora) — a camada gratuita **não** cobre o IP |
| Tráfego de saída | 1 GB/mês grátis; o app do Mac usa muito menos |
| Backup no Cloud Storage (opcional) | grátis até 5 GB em região dos EUA |

Ou seja: **cerca de US$ 4 por mês**, não zero. É o IP que cobra. A Google pode mudar os limites com 30 dias de aviso.

Duas consequências de escolher a máquina gratuita:

- **1 GB de RAM** é apertado: o PostgreSQL fica em ~250 MB, o servidor Java em ~330 MB (medido) e o resto é do sistema.
  O `setup-vm.sh` cria 2 GB de arquivo de troca e limita os dois. Serve bem para os poucos usuários da Fourtech; não
  serve para muita gente ao mesmo tempo.
- **Região nos EUA** acrescenta ~150 ms em cada requisição. Abrir uma tela fica perceptivelmente mais lento que no
  servidor local, mas longe de incomodar. Se um dia quiser São Paulo, é trocar a zona: a máquina `e2-small` lá custa
  ~US$ 19/mês e os mesmos scripts servem.

## Antes de começar

- Conta no Google Cloud com faturamento ativo (pede cartão; a camada gratuita continua grátis, menos o IP).
- `gcloud` instalado no Mac: `brew install --cask google-cloud-sdk`, depois `gcloud auth login`.
- Um nome no [DuckDNS](https://www.duckdns.org): entre com a conta Google, crie algo como `renda-fourtech` e guarde o
  **token**. O endereço final fica `renda-fourtech.duckdns.org`.

## 1. Criar a máquina

```bash
gcloud config set project SEU-PROJETO
```

```bash
gcloud compute instances create renda-erp \
  --zone=us-central1-a \
  --machine-type=e2-micro \
  --image-family=debian-12 --image-project=debian-cloud \
  --boot-disk-size=30GB --boot-disk-type=pd-standard \
  --tags=renda-web
```

```bash
gcloud compute firewall-rules create renda-web \
  --allow=tcp:80,tcp:443 --target-tags=renda-web --source-ranges=0.0.0.0/0 \
  --description="HTTP e HTTPS do Renda+ ERP (o 80 é só para o certificado)"
```

Guarde o IP que aparece em `EXTERNAL_IP`. Para não perdê-lo quando a máquina reiniciar, reserve-o:

```bash
gcloud compute addresses create renda-erp-ip --region=us-central1
```

## 2. Apontar o domínio para o IP

No DuckDNS, ponha o IP da máquina no seu nome. Para o endereço acompanhar trocas de IP, deixe a própria máquina
avisando (dentro da VM, uma vez):

```bash
echo 'url="https://www.duckdns.org/update?domains=SEU-NOME&token=SEU-TOKEN&ip="' | sudo tee /etc/duckdns.conf
```

```bash
sudo bash -c 'echo "*/5 * * * * root curl -fsS -K /etc/duckdns.conf -o /dev/null" > /etc/cron.d/duckdns'
```

Confira com `nslookup SEU-NOME.duckdns.org` antes de seguir: sem o DNS apontando, o certificado não é emitido.

## 3. Preparar a máquina

```bash
gcloud compute scp --recurse infra/gcp renda-erp:~ --zone=us-central1-a
```

```bash
gcloud compute ssh renda-erp --zone=us-central1-a --command='sudo RENDA_DOMINIO=SEU-NOME.duckdns.org bash ~/gcp/setup-vm.sh'
```

O script instala o PostgreSQL 16 (ajustado para 1 GB), o Java 21, o Caddy com certificado automático, o serviço do
servidor e o backup diário das 3h. No fim ele mostra a **senha do banco** que sorteou — guarde.

## 4. Enviar o servidor

Na raiz do projeto, no Mac:

```bash
bash infra/gcp/deploy.sh
```

Ele compila o jar, copia para a máquina, reinicia o serviço e espera a resposta do `/api/v1/status`. É o mesmo comando
para toda atualização futura.

## 5. Criar o primeiro administrador

O banco nasce vazio, sem nenhum usuário. Dentro da máquina, informe o primeiro administrador e reinicie:

```bash
gcloud compute ssh renda-erp --zone=us-central1-a
```

```bash
sudo nano /etc/renda-erp.env   # preencha RENDA_BOOTSTRAP_ADMIN_USER e RENDA_BOOTSTRAP_ADMIN_PASSWORD
```

```bash
sudo systemctl restart renda-erp && sudo journalctl -u renda-erp -n 20 --no-pager | grep administrador
```

Depois de entrar no sistema pela primeira vez, **apague as duas linhas** do administrador do arquivo e reinicie o
serviço: elas não são mais necessárias e ficariam guardadas em texto.

## 6. Apontar o app do Mac para o servidor

```bash
mkdir -p ~/Library/Application\ Support/Renda+\ ERP
```

```bash
echo '{"serverUrl": "https://SEU-NOME.duckdns.org"}' > ~/Library/Application\ Support/Renda+\ ERP/config.json
```

Feche e abra o Renda+ ERP. No rodapé deve aparecer **Servidor conectado**. Para conferir pelo navegador:
`https://SEU-NOME.duckdns.org/api/v1/status`.

## Depois: o dia a dia

| O que | Comando |
|---|---|
| Ver o que o servidor está fazendo | `gcloud compute ssh renda-erp --zone=us-central1-a --command='sudo journalctl -u renda-erp -f'` |
| Atualizar para a versão nova | `bash infra/gcp/deploy.sh` |
| Backup agora, fora da hora marcada | `... --command='sudo renda-backup'` |
| Ver os backups | `... --command='ls -lh /var/backups/renda-erp'` |
| Trazer um backup para o Mac | `gcloud compute scp renda-erp:/var/backups/renda-erp/ARQUIVO.sql.gz . --zone=us-central1-a` |
| Restaurar um backup | `gunzip -c ARQUIVO.sql.gz \| sudo -u postgres psql renda` (com o serviço parado) |
| Memória e disco | `... --command='free -m; df -h /'` |

O backup diário fica na própria máquina, com 14 dias de histórico. **Isso não é backup de verdade**: se a máquina for
embora, os backups vão com ela. Para tirar de lá, crie um bucket e acrescente uma linha no `/etc/renda-erp.env`:

```bash
gcloud storage buckets create gs://renda-erp-backup-SEU-PROJETO --location=us-central1
```

```bash
echo 'RENDA_BACKUP_BUCKET=renda-erp-backup-SEU-PROJETO' | sudo tee -a /etc/renda-erp.env
```

A máquina precisa ter permissão de escrita no bucket (dê o papel *Storage Object Creator* à conta de serviço dela).
Até 5 GB em região dos EUA, não custa nada.

## Segurança: o que está feito e o que falta

Feito nesta configuração:

- **HTTPS obrigatório** (Caddy com Let's Encrypt). O servidor Java escuta só em `127.0.0.1`: ninguém fala com ele
  direto, só pelo Caddy.
- **PostgreSQL só na própria máquina** (`listen_addresses = localhost`), com senha sorteada de 24 caracteres.
- O Caddy responde apenas `/api/*`; qualquer outro caminho devolve uma frase e nada mais.
- O serviço roda como usuário `renda`, sem privilégios, sem acesso ao resto do disco.
- Senhas e o arquivo de ambiente com permissão `600`, só para o root.

O que **continua pendente** e você deve pesar antes de pôr dados reais:

- **Não há limite de tentativas por IP.** O bloqueio de conta existe (ADR-005: erra a senha várias vezes e a conta
  tranca), mas um atacante pode tentar à vontade de fora. Mitigação possível, se quiser: restringir o `/api` ao IP da
  Fourtech no Caddy, ou pôr o servidor atrás de uma VPN.
- **Sem segundo fator** na entrada.
- **O backup é local** até você criar o bucket.
- **Uma máquina só**: se ela cair, o sistema fica fora do ar até voltar. Não há réplica nem recuperação pontual (isso o
  Cloud SQL daria, por ~US$ 25–40/mês a mais).

## Nunca faça nisto

- **Não defina `RENDA_DEMO`** no `/etc/renda-erp.env`. Qualquer valor dele apaga os dados de negócio a cada início do
  servidor.
- Não rode outras coisas nesta máquina: 1 GB de RAM não sobra para mais nada.
- Não abra a porta 5432 no firewall. O banco não precisa ser visto de fora.
