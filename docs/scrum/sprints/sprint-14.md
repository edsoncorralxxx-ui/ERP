# Sprint 14 — Produção e instalação (B09) e pós-venda (B11): do equipamento fabricado ao chamado atendido

Situação: **Aprovada pelo PO na Review** (04/12/2026: *"sprint é a 14 aprovada"*), com as decisões abaixo aceitas como escritas. Entregue para Review em 03/12/2026. Pedido do PO na conversa de 03/12/2026: *"Produção e instalação (B09) ou Pós-venda (B11) faça"* — escolhidos **os dois**, com as respostas dele às três perguntas do planning:

| Pergunta | Resposta do PO |
|---|---|
| Escopo | **Os dois módulos** na mesma sprint (produção e instalação, B09; pós-venda, B11) |
| Limpeza do banco | **Apagar tudo, inclusive usuários**, na primeira inicialização depois da atualização |
| Instalador | **Gerar o `.dmg` do Mac no GitHub**, sem assinatura da Apple |

Com isto, os dois cartões que o cockpit mostrava como "Módulo previsto" passam a ter números: *Ordens de produção em andamento* e *Chamados de pós-venda abertos*.

## Objetivo

Levar o equipamento vendido do pedido confirmado até o atendimento em campo, de ponta a ponta (app → servidor → banco):

- **fabricar**: a ordem de produção por equipamento, liberada só com a BOM aplicada, com etapas de fabricação e apontamentos de horas e perdas;
- **entregar**: a instalação na planta do cliente, com equipe, diário de execução, despesas de campo, pendências e o **aceite real do cliente**, que é o marco que inicia a garantia (PD-015);
- **atender**: o chamado de assistência ligado ao equipamento, com a **garantia avaliada pelo aceite registrado**, atendimentos, peças e encerramento com causa e solução; e o **plano de manutenção preventiva**, que gera no máximo um chamado por data programada.

O estágio do projeto deixa de ser decorativo: ele anda com a execução (Produção → Instalação → Aceito).

## O que o B01 pede e o que foi feito

O mock *Renda+ ERP MOCK* não desenhou estas telas (os itens dos menus Produção, Instalações, Qualidade, Manutenção e Pós-venda apareciam esmaecidos). A referência foi o B01: os formulários `producao`, `instalacao`, `assistencia` e `preventiva`, com os comandos, eventos e permissões já catalogados. As telas seguem os mesmos padrões das janelas que já existem (lista com filtros e selo de situação; ficha com cabeçalho, abas e caixas de ação), nas classes `rp-*` do design system.

| Formulário do B01 | O que o B01 pede | O que entrou |
|---|---|---|
| **producao** — Ordens de produção | Execução liberada com roteiro, consumo, horas, perdas e retrabalho; liberar exige revisão de BOM aplicada; situações PLANNED → RELEASED → IN_PROGRESS → SUSPENDED → COMPLETED → CANCELLED | Ordem `OF-000001` por equipamento (uma viva por vez), executor próprio ou terceiro (com fornecedor ativo), datas previstas, **6 etapas de fabricação** padrão, apontamentos de horas por etapa com perdas. Liberar grava a **BOM aplicada** na ordem e leva o projeto a Produção; concluir exige todas as etapas e grava a produção no equipamento. Consumo de material fica para o estoque (B08) |
| **instalacao** — Instalação e entrega | Agenda, equipe, execução, despesas, pendências e aceite real; data de aceite distinta da prevista, com evidência; início da garantia (PD-015) | Instalação `IN-000001` por equipamento, com equipe e datas; **diário** por dia e etapa (mecânica, elétrica, comissionamento, treinamento), **despesas** por categoria com comprovante, **pendências** com responsável e prazo. O aceite pede data real (não futura), quem aceitou, a **evidência** e o prazo de garantia em meses; é recusado com pendência aberta ou sem a produção concluída |
| **assistencia** — Assistência técnica | Chamado → diagnóstico → OS → peças/horas → solução, ligados ao equipamento; garantia avaliada por termos; peças pelo estoque, custo uma vez | Chamado `CH-000001` corretivo ou preventivo, canal, sintoma, prioridade com **prazo de atendimento** (10, 5, 2 ou 1 dia), **garantia derivada do aceite** do equipamento na data da abertura, atendimentos remotos e presenciais com horas, **peças** marcadas em garantia ou cobradas, encerramento com causa e solução. A baixa de estoque da peça entra com o B08 |
| **preventiva** — Manutenção preventiva | Plano versionado por equipamento; cada ocorrência gera no máximo uma OS; reagendamento preserva a data anterior | Plano `PM-00001` por equipamento, periodicidade em dias, próxima data, revisões. **Gerar chamados** abre um chamado preventivo para cada plano que vence em até 30 dias; a chave (plano, revisão, data) no banco impede duplicar, e encerrar o chamado adia a próxima data |

## Decisões (aceitas pelo PO na Review de 04/12/2026)

| Tema | Decisão |
|---|---|
| Uma ordem e uma instalação por equipamento | Enquanto não canceladas. A ordem cancelada libera o equipamento para outra; os apontamentos ficam |
| Etapas de fabricação | As seis do menu do mock (Corte e solda, Montagem mecânica, Montagem elétrica, Automação, Testes, Inspeção final), iguais para todo modelo. O **roteiro por modelo** entra com a engenharia (B07) |
| Liberar a ordem | Exige a **BOM aplicada ao equipamento** (Sprint 10). Sem ela, 422 `PRODUCTION_BOM_MISSING`. A inspeção como condição de liberação (PD-014) fica para a Qualidade |
| Início da garantia (PD-015) | Premissa do B01 mantida: a garantia começa no **aceite registrado**, nunca na previsão, com o prazo em meses informado no aceite (**padrão 12**, editável). O equipamento guarda aceite, início e prazo, e a ficha mostra a data final |
| Aceite recusado | Com **pendência aberta** (422 `ACCEPTANCE_PENDING_ITEMS`) ou sem a **produção concluída** (422 `ACCEPTANCE_PRODUCTION_PENDING`): a garantia não começa antes de o equipamento existir pronto |
| Estágio do projeto | Anda com a execução e **nunca volta**: ordem liberada → Produção; produção de todos os equipamentos concluída, ou instalação iniciada → Instalação; aceite de todos → Aceito. Projeto encerrado não muda |
| Despesas de instalação | Entram como **custo da instalação**, apropriado uma vez (evento `ExpenseRecognized`). Não geram título a pagar: o reembolso e o adiantamento de viagem entram no financeiro quando houver o pedido do PO |
| Prazo de atendimento (SLA) | Premissa até o contrato de SLA: **Baixa 10 dias, Média 5, Alta 2, Crítica 1**, a partir da abertura. "Atrasado" é calculado pela data, nunca gravado |
| Peças do chamado | A peça do chamado aberto **em garantia** é custo da empresa; fora da garantia, cobrada do cliente. A **baixa no estoque** e o custo em reais entram com o B08 |
| Encerrar o chamado | Exige ao menos um atendimento (422 `SERVICE_TICKET_NO_VISIT`), a causa da falha e a solução |
| Janela da preventiva | **30 dias**: gerar abre os chamados dos planos que vencem até lá. Plano com chamado preventivo aberto não gera outro, e a tela diz quantos estão nessa situação |
| Qualidade (B09) | Fica fora: a inspeção final é uma **etapa da ordem** e o aceite exige a evidência. Inspeções com checklist versionado, não conformidades e retrabalho entram com o módulo Qualidade (PD-014) |
| Limpeza total | Pedido do PO: na primeira inicialização depois da atualização, o servidor apaga **todos os dados de negócio, os usuários e as sessões**, uma única vez, e repõe os registros de sistema. O primeiro administrador é criado de novo por `RENDA_BOOTSTRAP_ADMIN_USER` / `RENDA_BOOTSTRAP_ADMIN_PASSWORD` |
| Instalador | `.dmg` gerado pelo **electron-builder** num runner macOS do GitHub, para arm64 e Intel, **sem assinatura nem notarização da Apple** (abre com botão direito → Abrir). O ícone é o logotipo oficial centrado num quadrado transparente, sem esticar e sem retângulo de cor |

## Itens

| ID | História | Critério de aceite |
|---|---|---|
| S14-01 | Banco (migração V22) | Ordem de produção com etapas e apontamentos; instalação com diário, despesas e pendências; chamado com atendimentos e peças; plano de preventiva; `produced_on` e `warranty_months` no equipamento. Uma ordem e uma instalação vivas por equipamento (índices parciais) e a chave única da preventiva |
| S14-02 | Produção | `/production-orders`: abrir (uma por equipamento), gerar as do projeto, alterar, liberar com a BOM, apontar horas, concluir etapas, concluir, suspender, retomar e cancelar com motivo; eventos `ProductionOrderReleased`, `ProductionReported`, `ProductionOrderCompleted` |
| S14-03 | Instalação | `/installations`: programar, reprogramar, iniciar, diário, despesas, pendências (abrir e resolver), concluir a execução, **confirmar aceite** e cancelar; eventos `InstallationScheduled`, `InstallationExecutionRecorded`, `ExpenseRecognized`, `InstallationAccepted` |
| S14-04 | Pós-venda | `/service-tickets`: abrir com a garantia avaliada, alterar, atendimentos, peças, encerrar e cancelar; `/preventive-plans`: cadastrar, revisar, inativar/reativar e **gerar chamados** sem duplicar; eventos `ServiceTicketOpened`, `ServiceOrderExecuted`, `ServiceTicketClosed`, `PreventivePlanRevised`, `PreventiveOrderCreated` |
| S14-05 | Projeto e equipamento | Porta `ProjectExecutionApi`: o estágio do projeto anda com a execução; o equipamento guarda produção, aceite e garantia; abas **Execução** na ficha do projeto e na do equipamento |
| S14-06 | Cockpit | Indicadores de produção e de chamados com os números dos módulos, o gráfico *Produção — equipamentos concluídos por semana*, *Dados do indicador* para os dois, instalações programadas pela data da instalação e alertas de ordem atrasada, chamado fora do prazo e instalação concluída sem aceite |
| S14-07 | Telas | `Ordens de produção`, `Ordem de produção`, `Instalações`, `Instalação e entrega`, `Chamados de assistência`, `Chamado de assistência`, `Manutenções preventivas` e `Plano de manutenção preventiva`; itens dos menus Produção, Instalações, Equipamentos, Manutenção e Pós-venda ligados; Consulta só vê |
| S14-08 | Limpeza total do banco | Migração V23 com a tarefa e `plataforma.manutencao.LimpezaTotal`: apaga tudo uma vez, inclusive usuários, repõe os registros de sistema e não repete na segunda inicialização |
| S14-09 | Instalador do Mac | `npm run dist` (electron-builder) e o job `instalador` do CI gerando `Renda+ ERP.dmg` (arm64 e Intel) como artefato, na branch principal e nas etiquetas |
| S14-10 | Contratos e testes | OpenAPI das 36 rotas novas (50 operações) (`OpenApiContractTest`), permissões nos perfis, `menu.json` com as telas novas, verificador B01 OK, testes do servidor, testes de tela e roteiro de ponta a ponta |

## Fora do escopo

Consumo e reserva de material na produção, baixa de estoque das peças do chamado e custo em reais da assistência (B08); roteiro de fabricação por modelo, apontamento por recurso e máquina, retrabalho como ordem própria (B07/B09); inspeções com checklist versionado, não conformidades e ações corretivas (Qualidade, PD-014); reembolso e adiantamento de despesa de viagem no financeiro; equipe de instalação como cadastro próprio (a equipe é texto, dos colaboradores); checklist de comissionamento e relatório de instalação em PDF; SLA por contrato (os prazos são por prioridade); satisfação do cliente e base de conhecimento (B11/B14); aferições e matéria seca do módulo Renda+ (B11/B14); assinatura e notarização do instalador pela Apple; anexos do aceite e do recibo (ADR-008).

## Como verificar (ao final)

1. *Projetos → Carteira de Projetos*, abrir um projeto de pedido confirmado → aba **Execução** → **Gerar ordens**: uma ordem por equipamento sem ordem; quem já tem é pulado com o motivo.
2. Na ficha da ordem, **Liberar** antes de aplicar a BOM ao equipamento: recusado com "Aplique a BOM ao equipamento antes de liberar". Com a BOM aplicada (aba BOM do equipamento), **Liberar** grava a BOM na ordem e o projeto passa a **Produção**.
3. **Apontar horas** numa etapa (dia, quem trabalhou, horas, perdas): a ordem passa a **Em produção** e as horas somam no cabeçalho. Repetir o mesmo comando não duplica o apontamento.
4. **Concluir produção** com etapas pendentes: desabilitado. Concluídas as seis etapas, concluir grava a **produção no equipamento** e, com todos os equipamentos produzidos, o projeto passa a **Instalação**.
5. *Instalações → Instalações Programadas*: a instalação do equipamento; **Iniciar** e **Registrar dia** (etapa, horas, o que foi feito) somam as horas em campo; **Registrar despesa** soma no total; **Abrir pendência**.
6. **Confirmar aceite** com a pendência aberta: recusado. Resolvida a pendência, o aceite com data, quem aceitou, evidência e 18 meses deixa a instalação **Aceita**, o projeto **Aceito** e o equipamento com **garantia até** o último dia (ficha do equipamento, aba Geral).
7. *Pós-venda → Chamados*: abrir um chamado do equipamento aceito → nasce **Em garantia**, com o prazo pela prioridade. **Encerrar** sem atendimento: desabilitado. Registrar atendimento (passa a *Em atendimento*), registrar peça (entra **em garantia**) e **Encerrar** com causa e solução.
8. Chamado de equipamento sem aceite: garantia **A avaliar**, com o aviso de que ela é avaliada no aceite. Chamado aberto depois do fim da garantia: **Fora da garantia**, e a peça é cobrada do cliente.
9. *Manutenção → Manutenções Preventivas*: **Gerar chamados** abre um chamado preventivo por plano vencendo em 30 dias; gerar de novo não cria outro e a mensagem diz quantos planos já têm chamado aberto. Encerrar o chamado preventivo adia a próxima data pela periodicidade.
10. *Meu cockpit*: *Ordens de produção em andamento* e *Chamados de pós-venda abertos* com números (e o aviso de atrasadas / fora do prazo), o gráfico de produção por semana e *Dados do indicador* abrindo a lista de cada um.
11. Entrar como **Consulta**: vê as quatro telas e as abas Execução, sem nenhum botão de comando.
12. **Limpeza total**: ao subir o servidor atualizado num banco com dados, o log mostra "Limpeza total concluída: N tabelas apagadas, inclusive usuários e sessões"; subir de novo não repete e o administrador é recriado pelas variáveis de bootstrap.

## Review — evidências (03/12/2026)

Tudo abaixo foi executado neste ambiente (PostgreSQL 16 real, servidor empacotado e navegador Chromium).

| Conjunto | Resultado |
|---|---|
| Servidor (`mvn verify`, PostgreSQL 16) | **130 testes**, todos passando (eram 121), incluindo os 8 de `ExecucaoApiTest` e o contrato OpenAPI com as 36 rotas novas (50 operações) |
| App (Vitest) | **166 testes**, todos passando (eram 152), com os 14 de `Sprint14Windows.test.tsx` |
| Ponta a ponta (Playwright, servidor real) | **9 roteiros** (Sprints 4 a 12 e 14), todos passando, **duas vezes seguidas no mesmo banco** (ação da retrospectiva da Sprint 8) |
| Verificador do B01 e formatação dos JSON | OK — 32/32 telas e 38/38 recursos analíticos com lugar no menu |
| Carga da planilha (`carga_lancamentos.py --verificar`) | Em dia |
| Limpeza total | Conferida num banco carregado com a planilha (1 usuário, 18 parceiros, 24 pedidos, 78 títulos): depois da atualização, 85 tabelas apagadas, usuários e sessões incluídos, registros de sistema repostos e a tarefa marcada como feita; na segunda inicialização não repetiu e o administrador foi recriado |
| Instalador | Configuração do electron-builder conferida com um empacotamento completo (`app.asar` com `dist`, `dist-electron` e o `main` certo). O **`.dmg` em si sai do runner macOS do CI** — não há como gerá-lo neste ambiente Linux |

Números do roteiro de ponta a ponta: ordem `OF-` liberada com a BOM `rev. 0`, 7,50 h apontadas com perdas, 6 etapas concluídas, produção gravada no equipamento; instalação com 8,00 h e R$ 480,00 de despesa, aceite recusado pela pendência e, resolvida ela, aceite com **18 meses** de garantia; chamado **Em garantia** com atendimento de 6 h, peça em garantia e encerramento por causa **Mecânica**; preventiva gerando um chamado e, na segunda vez, nenhum.

Defeitos achados e corrigidos na verificação:

- as fichas novas não se atualizavam depois de um comando: o navegador reaproveitava a resposta anterior (ETag sem `Cache-Control`). As respostas das quatro telas passaram a sair com `no-store`, como as da BOM (Sprint 10);
- a lista de preventivas entrava em laço de atualização (o botão *Novo* era uma função nova a cada render, e a barra de ferramentas registrava o comando outra vez). Agora é estável, como nas outras listas;
- *Gerar chamados* dizia "nenhuma preventiva vence nos próximos 30 dias" quando os planos vencidos já tinham chamado aberto; passou a contar e a dizer quantos estão sendo atendidos;
- o aceite conferia a produção antes das pendências, e a mensagem escondia a pendência aberta; a ordem das conferências foi trocada;
- o roteiro de ponta a ponta comparava a data do servidor (fuso de São Paulo) com a do processo que o roda (UTC): passava de dia e falhava depois das 21h. O roteiro passou a calcular "hoje" no fuso do servidor.

## Retrospectiva

- **Manter**: escrever o roteiro de ponta a ponta junto das telas; foi ele que achou o cache do navegador e o laço de atualização, que nenhum teste de unidade pegou.
- **Melhorar**: o padrão "resposta com ETag sai com `no-store`" existia só na BOM e não estava escrito em lugar nenhum — cada tela nova repete o erro.
- **Ação**: feito nesta sprint — a regra está escrita no cabeçalho de `docs/backend/api/openapi.yaml`: toda rota com ETag cujo estado muda por comandos sai com `Cache-Control: no-store`. A conferência fica no roteiro de ponta a ponta, não só nos testes de tela.
