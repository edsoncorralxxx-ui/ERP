# Renda+ ERP

ERP industrial orientado a projetos para a Fourtech/Renda+. App macOS em Electron + React; servidor em Java (Spring Boot) + PostgreSQL; Python para processamento (a partir da sprint de importação).

Situação: **Sprint 16 — Estúdio, o editor de telas (B03)** (entregue para Review). Funcionam de ponta a ponta (app → servidor → banco): entrar com usuário e senha, perfis Administrador e Consulta, *Clientes e unidades* (com CNPJ por unidade), *Fornecedores*, *Produtos e serviços* (NCM nos produtos, código da LC 116 nos serviços), *Unidades e categorias*, *Oportunidades e propostas* (revisões preservadas, conversão em pedido), *Pedidos e contratos* (parcelas, confirmação que cria o projeto, os equipamentos e as parcelas a receber uma única vez, cancelamento), *Carteira de projetos*, *Detalhe do projeto*, *Equipamentos*, *Contas a receber* (receber em partes, estornar, histórico), *Contas financeiras* (caixa e bancos, com extrato), *Notas a emitir* e *Documentos e faturamento* (regime de caixa: a nota do pedido fatura o recebido que ainda não tem nota, sem criar cobrança; nota de produto e nota de serviço separadas), *Fiscal* (*Painel fiscal*; *Apuração do Simples Nacional* com a receita e o DAS por anexo e por tributo, RBT12 do histórico de receita, transmissão do PGDAS-D, guia DAS com pagamento e fechamento por etapas; *Obrigações fiscais e acessórias* com calendário; *Classificação fiscal de itens*; *Tabelas e parâmetros do Simples Nacional*), *Contas a pagar* (títulos com parcelas, pagamento parcial com saída na conta, estorno, cancelamento e o DAS gerado pela guia da apuração), *Categorias financeiras*, *Fluxo de caixa* (realizado e previsto por mês, com a composição de cada valor) e transferência entre contas, *BOM — composição de custos* (BOM do modelo com submontagens, editável direto, com a árvore da estrutura e o diagrama em árvore; carga da BOM do arquivo JSON com prévia), *Modelos de equipamento*, a BOM do equipamento (cópia aplicada, ajustável e reaplicável com motivo) e o custo planejado com a margem prevista no *Detalhe do projeto*, *CRM* no desenho do SAP Business One (*Prospecção* com estrelas e carga da lista, interações com próxima ação, *Oportunidades* pelas etapas do funil com percentual de fechamento e valor ponderado, conversão em cliente, *Funil de vendas*, *Agenda do CRM* e *Etapas do funil*; toda proposta pertence a uma oportunidade), *Produção* (*Ordens de produção* por equipamento, liberadas com a BOM, com etapas de fabricação e apontamentos de horas), *Instalações* (programação, diário de execução, despesas de campo, pendências e o **aceite do cliente**, que inicia a garantia do equipamento), *Pós-venda* (*Chamados de assistência* com a garantia avaliada pelo aceite, atendimentos e peças) e *Manutenção* (*Manutenções preventivas* por equipamento, que geram os chamados), *Contabilidade / Controladoria* (*Regras de Distribuição* entre os sócios, *Distribuição de Lucros* com simulação, conferência, confirmação em títulos a pagar e DARF do IRRF, e *Painel de Lucros* do ano), o **Estúdio** (editor de telas: esconder e renomear campos, criar campos e botões nas fichas de parceiro e de item, publicar com revisões), *Usuários e permissões* e *Dados da empresa*, com controle de versão, auditoria e comando que não se duplica. Os demais módulos entram a cada sprint (`docs/scrum/product-backlog.md`).

## Rodar no seu Mac

### 1. Instalar as ferramentas (uma vez)

Com o [Homebrew](https://brew.sh):

```bash
brew install openjdk@21 node@22 postgresql@16
brew services start postgresql@16
```

Essas três versões não entram no PATH automaticamente. Rode uma vez e abra um novo Terminal:

```bash
echo 'export PATH="$(brew --prefix)/opt/openjdk@21/bin:$(brew --prefix)/opt/node@22/bin:$(brew --prefix)/opt/postgresql@16/bin:$PATH"' >> ~/.zshrc
```

Confira com `java -version` (21), `node -v` (22) e `psql --version` (16).

Não é preciso instalar Maven: o projeto usa o Maven Wrapper (`./mvnw`).

> Alternativa ao PostgreSQL do Homebrew: com o Docker Desktop, `docker compose -f infra/local/docker-compose.yml up -d` sobe o banco já configurado e pula o passo 2.

### 2. Criar o banco (uma vez)

Antes, confirme que o PostgreSQL está rodando:

```bash
pg_isready          # esperado: "/tmp:5432 - accepting connections"
```

Se não estiver, veja **Problemas comuns** no fim desta seção. Depois:

```bash
createuser renda --pwprompt        # digite a senha: renda
createdb renda --owner renda
createdb renda_test --owner renda  # usado pelos testes automáticos
```

### 3. Baixar o projeto

```bash
cd ~/Documents
git clone https://github.com/edsoncorralxxx-ui/ERP.git
cd ERP
```

O clone já traz a branch principal do repositório, com a sprint mais recente. Para receber atualizações depois: `git pull` dentro da pasta `ERP`.

### 4. Iniciar o servidor (Terminal 1)

Na **primeira vez**, informe o primeiro administrador (troque o usuário e a senha pelos seus; a senha precisa de pelo menos 10 caracteres):

```bash
cd ~/Documents/ERP/backend/java
RENDA_BOOTSTRAP_ADMIN_USER=edson RENDA_BOOTSTRAP_ADMIN_PASSWORD='uma-senha-forte' ./mvnw spring-boot:run
```

Pronto quando aparecer `Started RendaErpApplication` e `Primeiro administrador criado: edson`. Isso só acontece enquanto o banco não tem nenhum usuário; não existe senha padrão. **Nas próximas vezes**, basta:

```bash
cd ~/Documents/ERP/backend/java
./mvnw spring-boot:run
```

Teste em outro Terminal: `curl http://localhost:8080/api/v1/status`. O servidor cria e atualiza as tabelas sozinho.

#### Dados de demonstração (os mesmos do mock)

Para **apagar todos os dados de negócio** e carregar os do mock (clientes C00012…C00045, itens, CRM, pedidos, notas de 13 meses, contas, títulos, histórico fiscal), inicie o servidor uma vez com `RENDA_DEMO=recarregar`. Usuários, etapas do funil, parâmetros fiscais e dados da empresa ficam. Com `RENDA_DEMO_DATE` o relógio do servidor começa no "hoje" do mock (24/09/2026 às 09:31), para *Hoje*, *Atrasada*, prazos e o mês do cockpit aparecerem iguais:

```bash
cd ~/Documents/ERP/backend/java
RENDA_DEMO=recarregar RENDA_DEMO_DATE=2026-09-24T09:31 ./mvnw spring-boot:run
```

#### Banco limpo para começar com dados reais

Para **apagar todos os dados de negócio sem carregar o mock** (clientes, fornecedores, itens, CRM, pedidos, notas, títulos, estoque, histórico fiscal…), inicie o servidor uma vez com `RENDA_DEMO=limpar` e **sem** `RENDA_DEMO_DATE`:

```bash
cd ~/Documents/ERP/backend/java
RENDA_DEMO=limpar ./mvnw spring-boot:run
```

Ficam os usuários e senhas, os dados da empresa, as etapas do funil, as categorias financeiras, os parâmetros e modelos fiscais e as tabelas auxiliares; voltam os registros de sistema (fornecedor *Receita Federal — DAS*, conta *Caixa* e o prazo da opção por IBS e CBS). Os códigos recomeçam (C00001, F00002, PV-000001…). Quando aparecer `Banco limpo para dados reais`, pare o servidor e inicie de novo **sem** `RENDA_DEMO`.

#### Dados reais da planilha de lançamentos mensais

Para **apagar todos os dados de negócio e carregar os lançamentos reais** (planilha *GESTÃO IMPOSTOS — Lançamentos Mensais*, de 03/2025 a 12/2026), inicie o servidor uma vez com `RENDA_DEMO=lancamentos` e **sem** `RENDA_DEMO_DATE`:

```bash
cd ~/Documents/ERP/backend/java
RENDA_DEMO=lancamentos ./mvnw spring-boot:run
```

Primeiro faz a mesma limpeza do `RENDA_DEMO=limpar`; depois cria, a partir de `tools/demo/lancamentos-mensais.csv` (a planilha corrigida, que abre no Excel):

- 17 clientes (C00001…C00017); as plantas viram unidades do cliente (ex.: Amafil → Pérola 1, Pérola 2, Altônia, Terra Boa, São Lourenço);
- itens: Balança Renda+ (custo de referência R$ 70.000,00), esteira transportadora, painel elétrico, unidade coletora de raízes, materiais elétricos e os serviços de montagem e instalação mecânica e elétrica;
- 24 pedidos confirmados (um por cliente e unidade, com uma linha e uma parcela por lançamento) e os 24 projetos — aceitos até 08/2026, em instalação em 09/2026, em produção ou engenharia depois;
- 41 equipamentos com **número de série provisório** (BR-AA-NNN balança, ES- esteira, PE- painel, UC- unidade coletora), para trocar pelo da plaqueta;
- um título a receber por parcela: até 09/2026 **recebido** no Caixa no último dia do mês; de 10/2026 em diante, a receber;
- uma nota por lançamento até 09/2026 (número PL-NNNN e emissão no último dia do mês, para trocar pelos reais), **vinculada à parcela recebida**; 10/2026 em diante fica nos pedidos para faturar;
- o histórico de receita do Simples por anexo (II produto, III serviço) de 03/2025 a 08/2026, com a alíquota efetiva e o imposto da planilha na observação de cada mês;
- a apuração de 03/2025 a 09/2026: PGDAS-D transmitido (recibo "A informar") e **DAS** com o imposto da planilha, vencendo no dia 20 do mês seguinte. Os DAS vencidos até 10/10/2026 entram pagos pelo Caixa e as competências ficam encerradas; o DAS de 09/2026 (vence em 20/10/2026) fica a pagar, com a competência em apuração.

Ficam para completar no sistema: razão social e CNPJ dos clientes, endereços, contatos, NCM dos produtos, os números e datas reais das notas, os recibos do PGDAS-D e as contas bancárias (os recebimentos e os DAS pagos entram no Caixa; use *Transferir* para levar o saldo ao banco). Quando aparecer `Banco limpo e carregado com a planilha de lançamentos mensais`, pare o servidor e inicie de novo sem `RENDA_DEMO`. Para mudar a planilha, edite o CSV e rode `python3 tools/demo/carga_lancamentos.py` (ele confere as contas de cada linha: custo total, resultado e imposto).

#### Atualizando da Sprint 13 para a 14: o banco é apagado uma vez

A pedido do PO (03/12/2026), **a primeira inicialização do servidor atualizado apaga todo o banco de dados, inclusive os usuários**: clientes, fornecedores, itens, CRM, pedidos, projetos, equipamentos, notas, títulos, movimentos, fiscal, produção, instalações e chamados, mais os usuários e as sessões. Ficam os dados da empresa e as tabelas de parâmetros (etapas do funil, parâmetros e modelos fiscais, categorias financeiras, tabelas auxiliares), e voltam os registros de sistema (unidades de medida, moeda Real, calendário padrão, fornecedor *Receita Federal — DAS*, conta *Caixa* e o prazo da opção por IBS e CBS). Isso acontece **uma única vez**, numa transação: se falhar, o banco fica como estava.

Como não sobra nenhum usuário, inicie o servidor atualizado **já com o primeiro administrador**:

```bash
cd ~/Documents/ERP/backend/java
RENDA_BOOTSTRAP_ADMIN_USER=edson RENDA_BOOTSTRAP_ADMIN_PASSWORD='uma-senha-forte' ./mvnw spring-boot:run
```

No log aparecem `Limpeza total concluída: N tabelas apagadas, inclusive usuários e sessões` e `Primeiro administrador criado: edson`. Nas próximas vezes, `./mvnw spring-boot:run` sem nada: a limpeza não repete. Para já começar com dados, use depois dela `RENDA_DEMO=lancamentos` (a planilha) ou `RENDA_DEMO=recarregar` (o mock).

**Atenção:** `RENDA_DEMO=recarregar`, `RENDA_DEMO=limpar` e `RENDA_DEMO=lancamentos` apagam os dados a cada início. Depois da carga, pare o servidor e inicie de novo sem `RENDA_DEMO` (mantenha `RENDA_DEMO_DATE` se quiser continuar no dia do mock). A carga do mock vem de `backend/java/src/main/resources/demo/carga-mock.sql`, gerada por `python3 tools/demo/carga_mock.py`.

### 5. Abrir o app (Terminal 2)

```bash
cd ~/Documents/ERP/apps/desktop
npm install          # só na primeira vez
npm run dev
```

A janela do Renda+ ERP abre na tela de login: entre com o administrador criado no passo 4. No rodapé aparecem o seu nome e perfil e **Servidor conectado**. Pelo menu lateral:

- *Cadastros → Clientes e unidades*: lista, **Novo**, ficha com Unidades, Contatos e Histórico, Inativar.
- *Administração → Usuários e permissões*: crie outros usuários (Administrador ou Consulta) e redefina senhas.
- *Configurações → Dados da empresa*: dados cadastrais da empresa.
- *CRM → Prospecção*: empresas-alvo com estrelas (vazio = desconhecido), etapa e próxima ação; **Importar lista** (JSON, com prévia: erro não entra, nome repetido ou parecido só avisa; exemplo em `docs/scrum/sprints/exemplos/prospeccao-exemplo.json`). Na ficha: **Registrar interação** (tipo, resumo e próxima ação), **Abrir oportunidade**, **Converter em cliente** e **Descartar** com motivo.
- *CRM → Oportunidades*: a oportunidade de venda como no SAP B1 — abas Potencial (valor, previsão, interesse e **valor ponderado** = potencial × % da etapa), Etapas, Interações, Propostas, Concorrentes, Resumo e Histórico. A próxima ação é obrigatória enquanto aberta. **Mudar etapa**, **Registrar interação**, **Nova proposta** (precisa do cliente) e **Marcar como perdida** com o motivo da lista. Emitir a proposta leva à etapa Proposta; converter em pedido deixa a oportunidade **Ganha**.
- *CRM → Funil de vendas*: abertas por etapa com potencial e ponderado, ganhas e perdidas no período (com os motivos) e a conversão por etapa ("Não calculável" quando ninguém entrou). *CRM → Agenda do CRM*: próximas ações vencidas, de hoje, dos próximos 7 dias e depois. *CRM → Etapas do funil*: o Administrador muda o nome e o % de fechamento.
- *Vendas → Propostas*: proposta com linhas, **Emitir revisão**, **Nova revisão**, **Converter em pedido**, **Registrar perda** (com o motivo da lista, que também perde a oportunidade quando ela não tem outra proposta aberta). Toda proposta mostra a oportunidade dela.
- *Vendas → Pedidos e contratos*: pedido com linhas e parcelas (**Dividir o total**), **Confirmar pedido** (cria projeto, equipamentos e parcelas a receber) e **Cancelar pedido**.
- *Projetos → Carteira de projetos* e *Equipamentos → Equipamentos*: projetos gerados pelos pedidos e equipamentos com número de série. Na ficha do projeto e na do equipamento, a aba **Execução** reúne as ordens de produção, as instalações, os chamados e as preventivas daquele registro.
- *Produção → Ordens de Produção*: a fabricação de cada equipamento vendido. A ordem nasce na aba **Execução** do projeto (**Gerar ordens**, uma por equipamento sem ordem) ou uma a uma; **Liberar** exige a **BOM aplicada ao equipamento** e leva o projeto a Produção; **Apontar horas** registra dia, quem trabalhou, horas e perdas por etapa; as seis etapas de fabricação são concluídas uma a uma e, com todas prontas, **Concluir produção** grava a data no equipamento. **Suspender**, **Retomar** e **Cancelar ordem** pedem motivo.
- *Instalações → Instalações Programadas*: a entrega técnica na planta do cliente. **Iniciar**, **Registrar dia** (etapa, horas, equipe e o que foi feito), **Registrar despesa** (categoria, valor e comprovante), **Abrir pendência** e **Resolver**; **Concluir execução** e **Confirmar aceite** (data real, quem aceitou, a evidência e o prazo de garantia em meses — padrão 12). O aceite é recusado com pendência aberta ou sem a produção concluída, e é ele que **inicia a garantia** do equipamento.
- *Pós-venda → Chamados*: o atendimento de cada equipamento. O chamado nasce com a **garantia avaliada pelo aceite registrado** (Em garantia, Fora da garantia ou A avaliar) e com o prazo pela prioridade (Baixa 10 dias, Média 5, Alta 2, Crítica 1). **Registrar atendimento** (remoto ou presencial, com horas e diagnóstico), **Registrar peça** (em garantia é custo da empresa; fora, cobrada do cliente) e **Encerrar** com a causa e a solução, depois de ao menos um atendimento.
- *Manutenção → Manutenções Preventivas*: o plano de cada equipamento (o que se verifica, de quantos em quantos dias e a próxima data), com revisões. **Gerar chamados** abre um chamado preventivo para cada plano que vence em até 30 dias; gerar de novo não cria outro, e encerrar o chamado adia a próxima data pela periodicidade.
- **Estúdio** (aba do trilho lateral, abaixo de *Arrastar e relacionar*): a mesma árvore de módulos; *Clientes, Fornecedores, Transportadoras, Sócios, Produtos, Serviços* e *Materiais e componentes* abrem o editor. **Abrir edição** mostra a ficha de verdade em modo edição: clique num campo para renomear ou esconder; arraste da paleta um campo novo (texto, número, decimal, dinheiro, data, sim/não, lista, e-mail) para a aba *Complementos* e um botão (abrir tela, abrir lista filtrada por este registro, escrever e-mail) para o rodapé. **Gravar rascunho** não muda nada nas fichas; **Publicar** vale na hora para todos, e a aba *Revisões* restaura uma versão anterior. O Estúdio não cria tabela no banco: o valor do campo novo fica no próprio registro e é validado pelo servidor. Campo obrigatório do cadastro não se esconde, e o tipo de um campo publicado não muda.
- *Cadastros → Sócios*: os sócios da empresa (o mesmo parceiro pode ser cliente, fornecedor, transportadora e sócio). É deles que a distribuição de lucros sai.
- *Contabilidade / Controladoria → Regras de Distribuição*: quanto do lucro cabe a cada sócio e quanto fica de **reserva** na empresa. A soma dos percentuais com a reserva tem de fechar **100%**. Gravar de novo cria uma **revisão** válida de uma data em diante; as anteriores ficam, porque é por elas que se confere uma competência já distribuída.
- *Contabilidade / Controladoria → Distribuição de Lucros*: escolha a regra e a competência e veja o **resultado gerencial** (receita das notas menos as despesas lançadas) e o **limite isento de IRPF** antes de distribuir. **Simular** rateia o valor sem criar obrigação nenhuma, mostra o IRRF de quem passa de R$ 50.000,00 no mês (Lei 15.270/2025, 10% do pagamento, DARF 1841) e congela a **memória de cálculo**. **Conferir** reserva a competência; **Confirmar** gera um **título a pagar por sócio** (líquido) e o **DARF do IRRF**, que aparecem em Contas a pagar. **Registrar ajuste** e **Cancelar distribuição** pedem motivo; cancelar derruba os títulos ainda em aberto.
- *Contabilidade / Controladoria → Painel de Lucros*: o ano inteiro — resultado, distribuído, disponível, limite isento e IRRF retido —, o mês a mês, a parte de cada sócio e os avisos do que passa do limite de isenção. O ERP calcula o **resultado gerencial** e o limite pela presunção do art. 14 da LC 123/2006; o lucro contábil e o lucro isento com escrituração completa continuam sendo da contabilidade.
- *Financeiro → Contas a receber*: parcelas dos pedidos confirmados; na ficha do título, **Receber** (conta, data e valor; parcial ou total) e **Estornar** com motivo na aba Recebimentos.
- *Financeiro → Contas a pagar*: **Novo** (beneficiário, categoria de despesa, competência, documento do fornecedor, total e parcelas com **Dividir o total**; cada parcela vira um título CP); na ficha, **Pagar** (conta, data e valor; parcial ou total — a janela avisa se a conta vai ficar negativa), **Estornar** na aba Pagamentos e **Cancelar título** (só o manual sem pagamento). O DAS aparece aqui quando a conferência do contador é registrada.
- *Financeiro → Fluxo de caixa*: um mês por coluna — realizado nos meses passados, realizado até hoje, **Em atraso** e previsto no mês corrente, previsto nos futuros — com o saldo final levado ao mês seguinte; filtros de conta, categoria e período (MM/AAAA). Clique num valor para ver os títulos ou movimentos que o formam, com a seta para cada um. Pendências (ex.: imposto de competência não conferida) aparecem embaixo.
- *Financeiro → Contas financeiras*: **Transferir** entre as suas contas (o total não muda); no extrato, **Estornar** a transferência com motivo.
- *Financeiro → Categorias financeiras*: as categorias de despesa e receita; o Administrador cadastra, renomeia e inativa.
- *Financeiro → Contas financeiras*: o Caixa já vem cadastrado; cadastre as contas bancárias com o saldo inicial e veja o **Extrato** de cada conta.
- *Faturamento → Notas a emitir*: os pedidos com recebimento que ainda não tem nota, com quanto é produto (NF-e) e quanto é serviço (NFS-e). Pela seta, a nota abre com o pedido; escolha o **Tipo da nota** (produto ou serviço) e o sistema monta as linhas desse tipo e as parcelas; emita a nota no portal da SEFAZ (produto) ou da prefeitura (serviço) e registre aqui número, série e emissão. O valor pode ser menor que o a emitir do tipo (nota parcial), nunca maior.
- *Faturamento → Documentos e faturamento*: as notas registradas, com o pedido; **Cancelar documento** (com motivo) devolve o valor às notas a emitir. O pedido, o projeto e o título mostram o faturado e o que falta emitir.
- *Fiscal → Impostos gerenciais*: as competências do ano com a receita das notas (produto e serviço), a simulação, o valor do contador e a diferença. Na competência: **Simular** (Simples Nacional, Anexo II para produto e III para serviço, com a memória do cálculo), aba *RBT12* para **Informar RBT12** (o que o contador usou no PGDAS-D, enquanto o Renda+ não tem 12 meses de notas), aba *Conferência* para **Registrar conferência** (valor e vencimento do contador; cria o título do DAS em Contas a pagar, e reconferir substitui o DAS ainda não pago), **Fechar competência** (as notas dela deixam de poder ser registradas ou canceladas) e **Reabrir competência** com motivo. A seta de *Parâmetros* abre as faixas e a **Nova revisão**.

Atalhos: **Esc** fecha a janela ativa (pergunta antes se houver alterações não salvas); **⌘S** grava; **Alt + letra sublinhada** aciona abas e botões; **⌥⌘ + setas** (ou as ferramentas da barra superior e o menu *Dados*) vão ao primeiro, anterior, próximo e último registro, pela lista de onde a ficha foi aberta.

*Arquivo → Bloquear tela* pede a senha de novo sem fechar as janelas; *Arquivo → Trocar senha* troca a sua senha.

**Esqueceu a senha do único administrador?** Peça a outro administrador para redefinir. Se não houver outro, no Terminal: `psql renda -c "delete from user_session; delete from app_user;"` e reinicie o servidor com as variáveis do passo 4 — isso apaga todos os usuários e sessões; clientes, fornecedores, itens, empresa e auditoria continuam.

### Problemas comuns

**`createuser: erro: a conexão com o servidor no soquete "/tmp/.s.PGSQL.5432" falhou`** — o PostgreSQL não está rodando.

1. `brew services list` — veja a situação de `postgresql@16`.
2. `brew services restart postgresql@16`, espere alguns segundos e rode `pg_isready`.
3. Se continuar, leia o log: `tail -20 "$(brew --prefix)/var/log/postgresql@16.log"`
   - `Address already in use`: outro PostgreSQL (ex.: Postgres.app) já usa a porta 5432; feche-o.
   - `does not exist` / `is not a database cluster`: inicialize com `initdb --locale=C -E UTF-8 "$(brew --prefix)/var/postgresql@16"` e repita o passo 2.
   - `lock file "postmaster.pid" already exists`: `rm "$(brew --prefix)/var/postgresql@16/postmaster.pid"` e repita o passo 2.

**`java: command not found` ou versão errada** — refaça o comando do PATH do passo 1 e abra um novo Terminal.

### Pôr o servidor on-line (Google Cloud)

Enquanto o servidor roda no seu Mac, só esse Mac usa o sistema. Para a Fourtech acessar de qualquer lugar, o servidor
vai para uma máquina do Google Cloud: `infra/gcp/README.md` tem o roteiro completo (criar a máquina, domínio, HTTPS,
backup e o que custa — cerca de US$ 4/mês, porque o IP externo é cobrado mesmo na camada gratuita).

Em resumo, depois de criar a máquina:

```bash
gcloud compute scp --recurse infra/gcp renda-erp:~ --zone=us-central1-a
```

```bash
gcloud compute ssh renda-erp --zone=us-central1-a --command='sudo RENDA_DOMINIO=SEU-NOME.duckdns.org bash ~/gcp/setup-vm.sh'
```

```bash
bash infra/gcp/deploy.sh
```

O `deploy.sh` é também o comando de toda atualização futura. No app do Mac, aponte para o servidor criando
`~/Library/Application Support/Renda+ ERP/config.json` com `{"serverUrl": "https://SEU-NOME.duckdns.org"}`.

### Instalador do Mac (.dmg)

A cada push na branch principal, o job **Instalador do Mac (.dmg)** do CI gera o `Renda+ ERP.dmg` (Apple Silicon e Intel) num runner macOS e o guarda como artefato `renda-erp-dmg` em *Actions*. Baixe, abra o `.dmg` e arraste o **Renda+ ERP** para a pasta Aplicativos.

O instalador **não é assinado nem notarizado pela Apple** (decisão desta sprint): na primeira vez, abra com **botão direito → Abrir** e confirme. O app procura o servidor em `http://localhost:8080`; para outro endereço, crie `~/Library/Application Support/Renda+ ERP/config.json` com `{"serverUrl": "http://IP-DO-SERVIDOR:8080"}`.

Para gerar no seu Mac, sem o GitHub:

```bash
cd ~/Documents/ERP/apps/desktop
npm run dist
```

O `.dmg` sai em `apps/desktop/release/`.

### Rodar os testes

```bash
# servidor (usa o banco renda_test local; com Docker, basta ./mvnw verify)
cd backend/java
RENDA_TEST_JDBC_URL=jdbc:postgresql://localhost:5432/renda_test ./mvnw verify

# app
cd apps/desktop && npm test

# especificação B01
python3 tools/b01/verificar_b01.py

# roteiro de ponta a ponta no navegador (com o servidor do passo 4 rodando; usa o administrador informado)
cd apps/desktop && RENDA_E2E_USER=edson RENDA_E2E_PASSWORD='uma-senha-forte' npm run e2e
```

Na primeira vez, o roteiro de ponta a ponta precisa do navegador do Playwright: `npx playwright install chromium`. Ele cria clientes, itens, propostas, pedidos, contas e recebimentos de teste no banco em uso — prefira rodá-lo num banco de testes. No GitHub, o job `e2e` do CI roda os mesmos roteiros num banco vazio a cada push e guarda as capturas de tela.

### Configurações do servidor

| Variável | Padrão | Uso |
|---|---|---|
| `RENDA_DB_URL` | `jdbc:postgresql://localhost:5432/renda` | endereço do banco |
| `RENDA_DB_USER` / `RENDA_DB_PASSWORD` | `renda` / `renda` | credenciais do banco |
| `RENDA_SERVER_ADDRESS` | `127.0.0.1` | só a própria máquina; use `0.0.0.0` para outros computadores da rede |
| `RENDA_SERVER_PORT` | `8080` | porta da API |
| `RENDA_BOOTSTRAP_ADMIN_USER` / `RENDA_BOOTSTRAP_ADMIN_PASSWORD` | — | primeiro administrador, usado só enquanto não há nenhum usuário |
| `RENDA_DEMO` | — | ao iniciar, apaga os dados de negócio: `recarregar` carrega os dados de demonstração do mock; `limpar` deixa o banco vazio para dados reais; `lancamentos` carrega os dados reais da planilha de lançamentos mensais |
| `RENDA_DEMO_DATE` | — | data e hora de início do relógio do servidor (ex.: `2026-09-24T09:31`); o relógio anda a partir dela |
| `RENDA_FISCAL_REVENUE_START` | `2026-09` | primeira competência com toda a receita no Renda+; antes dela o RBT12 é o informado pelo contador |
| `RENDA_DB_POOL_MAX` / `RENDA_DB_POOL_MIN` | `10` / `2` | conexões com o banco; diminua em máquina pequena (a VM gratuita do Google Cloud tem 1 GB de RAM) |

O app procura o servidor em `http://localhost:8080` (pode ser alterado com `RENDA_SERVER_URL`).

## Estrutura

```text
apps/desktop/      app do Mac (Electron + React + TypeScript)
backend/java/      servidor (Spring Boot, módulos por pacote, migrações Flyway)
infra/local/       banco via Docker (opcional)
design-system/     design system Renda+ ERP (fonte única da interface)
docs/              plano funcional, backend (B01–B16), ADRs, Scrum; contrato da API em docs/backend/api/openapi.yaml
decisoes/          planilha das decisões pendentes
tools/b01/         verificador da especificação
```

## Design system

Toda a interface segue `design-system/` (guia em `design-system/README.md`, tokens, componentes `rp-*` e ícones). Antes de criar uma tela, leia o guia e o `README.md` do componente. Não crie cores, fontes ou sombras fora dos tokens. Veja também `CLAUDE.md` e o ADR-017.

## Documentação

- `docs/scrum/` — processo, backlog e sprints (a Sprint 1 está em `docs/scrum/sprints/sprint-01.md`).
- `docs/backend/10-b01-fundacao.md` — especificação de domínio.
- `docs/adr/` — decisões de arquitetura.

Precedência: instruções do usuário → ADRs aceitos → plano funcional → detalhamento do backend → mock e arquivos históricos.
