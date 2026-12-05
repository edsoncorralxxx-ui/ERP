# Progresso do backend

Registro da execução real do roteiro B01–B16. Desde 25/09/2026 o trabalho segue Scrum (`docs/scrum/`); cada sprint tem seu arquivo em `docs/scrum/sprints/`. Situações: Planejado, Em execução, Entregue para revisão, Concluído, Bloqueado (com causa).

| Fase | Situação | Data | Evidência | Próximo passo |
|---|---|---|---|---|
| B01 — Fundação de domínio, semântica e OOP | Entregue para revisão | 2026-09-25 | `10-b01-fundacao.md`; `python3 tools/b01/verificar_b01.py` → OK; 12 testes do verificador passando | Revisão do usuário; aceite/ajuste de ADR-004, PD-002, PD-007 |
| B02 — Base executável, contratos e persistência | Em execução (Sprints 1 e 2: kernel, plataforma, arquitetura, CI, recibo de comando, outbox, fatos operacionais, OpenAPI) | 2026-09-25 | `docs/scrum/sprints/sprint-01.md`, `sprint-02.md` | Worker Python (US-207) na sprint de importação |
| B03 — Acesso, cadastros e metadados | Em execução (Sprints 2 e 3: sessões, perfis, permissões, clientes, fornecedores, materiais e serviços, unidades e categorias) | 2026-09-25 | `docs/scrum/sprints/sprint-02.md`, `sprint-03.md` | Contas e categorias financeiras (PD-010) |
| B05 — Comercial e primeiro fluxo transacional | Em execução (Sprint 4: propostas com revisões, pedidos, confirmação com projeto, equipamentos e títulos a receber, cancelamento; Sprint 5: baixa parcial e estorno) | 2026-09-27 | `docs/scrum/sprints/sprint-04.md`, `sprint-05.md` | Aditivo; documentos e faturamento (Sprint 6) |
| B06 — Financeiro, conciliação e caixa | Em execução (Sprint 5: recebimentos com alocações, estorno total, contas financeiras, movimentos de caixa e extrato; Sprint 6: documentos de saída vinculados às parcelas, faturado e a faturar) | 2026-09-28 | `docs/scrum/sprints/sprint-05.md`, `sprint-06.md` | Crédito do cliente (PD-004), ajustes, renegociação, contas a pagar e documentos de entrada, conciliação (PD-006), fluxo de caixa |
| B07 — Engenharia e planejamento | Em execução (Sprint 10: modelos de equipamento, BOM com submontagens e revisões, carga do arquivo, BOM do equipamento e custo planejado) | 2026-10-01 | `docs/scrum/sprints/sprint-10.md` | EAP e cronograma; ligação das linhas da BOM com atividades |
| B04, B08–B16 | Planejado | — | — | Conforme dependências do roteiro |

## Registro

### 2026-09-25 — B01

- Importado o pacote de planejamento de 25/09/2026 para `docs/` e `docs/backend/`. Cópias idênticas (`.txt` duplicados e o consolidado `PLANO-BACKEND-COMPLETO`) não foram incluídas.
- Entregues módulos (24), dicionário (57 conceitos), eventos (95), indicadores (20), contratos de 32 formulários, modelo de domínio com invariantes numeradas, especificação de 5 comandos/fluxos, exemplos numéricos, ADR-001 a ADR-016 e 24 pendências com premissas.
- Verificação executada: `verificar_b01.py` OK; `unittest` 12/12; formato dos JSON conferido.
- Não executado: nenhuma implementação de servidor (fora do escopo do B01); comparação dos contratos com o código do mock (mock ausente no repositório).
- Divergência registrada: os prompts antigos do Codex usam `docs/backlog-implementacao.md` e `docs/progresso-desenvolvimento.md`. Para o backend passam a valer `docs/backend/progresso.md` e `docs/backend/backlog-execucao.md`, conforme o documento 04.

### 2026-09-25 — Sprint 1 (B02 parcial)

- Servidor Java 21 + Spring Boot 4.1.1, PostgreSQL 16, Flyway; kernel (Money, Quantity, CNPJ), plataforma (status, erros, correlação), auditoria, fatia Dados da empresa com ETag/If-Match.
- App Electron + React + TypeScript com o design system oficial (ADR-017).
- Verificação: 35 testes no servidor, 19 no app, verificador B01; roteiro de demonstração no navegador contra o servidor real.
- Pendente de B02: recibo de comando/idempotência, outbox, fatos operacionais, worker Python, OpenAPI (Sprint 2+).

### 2026-09-25 — Sprint 2 (B02 e B03 parciais)

- ADR-005 aceito (usuários do Renda+, Argon2id, sessão opaca 8 h/12 h, bloqueio); perfis Administrador e Consulta (PD-009).
- Servidor: módulos `acesso` e `cadastros`; recibo de comando, outbox e fatos operacionais na `plataforma`; histórico lido da `auditoria`; migrações V2–V4; contrato `docs/backend/api/openapi.yaml`.
- App: login real (token no processo principal), bloqueio e sessão expirada por cima das janelas, Clientes e unidades, Cliente, Usuários e permissões, Trocar senha.
- Verificação: 56 testes no servidor, 37 no app, verificador B01; roteiro no navegador contra o servidor real.

### 2026-09-25 — Sprint 3 (B03 parcial)

- Planning: equipamentos passam para a Sprint 4; código de material/serviço gerado pelo sistema; unidades e categorias com lista inicial e manutenção pelo Administrador.
- Servidor: papéis do parceiro (V5), fornecedores, unidades de medida, categorias, materiais e serviços com conversões (V6); permissões `item.*` e `catalog.admin`; OpenAPI.
- App: Fornecedores, Materiais e serviços, Unidades e categorias; componentes comuns de lista e ficha.
- Verificação: 66 testes no servidor, 47 no app, verificador B01; roteiro no navegador contra o servidor real.

### 2026-09-27 — Sprint 4 (B05 parcial, B03 projetos/equipamentos)

- Planning: objetivo do roteiro; premissas B01 para PD-001 (um projeto por pedido, um equipamento por unidade), PD-002 (meio-par por linha, resíduo na primeira parcela) e PD-003 (cancelamento sem efeitos), a confirmar na Review.
- Servidor: módulos `comercial` (propostas com revisões, pedidos, confirmação e cancelamento), `projetos` (projeto e equipamentos, `ProjectProvisioningApi`) e `financeiro` (títulos a receber, `TitleIssuanceApi`); APIs públicas de cadastros para cliente/unidade e itens; migração V7; OpenAPI.
- App: Oportunidades e propostas, Pedidos e contratos, Carteira de projetos, Detalhe do projeto, Equipamentos; componentes Seleção (lista suspensa do design system, em todas as telas) e Campo de data.
- Verificação: 74 testes no servidor, 58 no app, verificador B01; roteiro Playwright versionado (`apps/desktop/e2e/`) contra o servidor real.

### 2026-09-28 — Sprint 5 (B05/B06 recebimentos)

- Planning: objetivo do roteiro; premissas B01 para PD-004 (recusar excedente), PD-005 (estorno total) e PD-006 (sem conciliação ainda); PD-009: receber, estornar e manter contas só no Administrador, a confirmar na Review.
- Servidor: liquidação (`Settlement`) com alocações, bloqueio dos títulos em ordem de id, saldo do título sob bloqueio, estorno total idempotente pela liquidação, contas financeiras (caixa semeado) e movimentos de caixa com extrato; migração V9; OpenAPI.
- App: Contas a receber, Título a receber (Receber, Estornar, Recebimentos, Histórico), Contas financeiras (Contas e Extrato); seta para o título nas parcelas do pedido e do projeto.
- Verificação: 81 testes no servidor (inclui as duas baixas concorrentes do B01), 64 no app, verificador B01; roteiros Playwright das Sprints 4 e 5 contra o servidor real e agora também no CI (job `e2e`).

### 2026-09-28 — Sprint 6 (B06 documentos e faturamento)

- Planning aprovado pelo PO: premissa B01 para PD-023 (vínculo com valor por parcela, limitado ao valor da parcela e independente do recebimento); cancelar nota e desfazer vínculo; PD-009: registrar, vincular, classificar e cancelar só no Administrador, a confirmar na Review.
- Servidor: módulo `documentos` (nota de saída, linhas, vínculos às parcelas com o documento e as parcelas bloqueados em ordem de id, cancelamento, classificação, faturado por parcela); porta `TitleCancellationGuard` no financeiro, implementada por documentos, para o pedido faturado não cancelar; `/status` com o dia de negócio; migração V10; OpenAPI.
- App: Documentos e faturamento (lista e ficha com Linhas, Vínculos, Classificação e Histórico; Vincular parcelas); Faturado e A faturar no pedido, no projeto e no título a receber.
- Verificação: 86 testes no servidor (inclui dois vínculos simultâneos numa parcela), 72 no app, verificador B01; roteiros Playwright das Sprints 4, 5 e 6 contra o servidor real, o da Sprint 6 conferindo pela API cada nota criada pela tela.
- Review (mesmo dia): o PO trocou a premissa do PD-023 pelo regime de caixa. A nota é registrada a partir do pedido e fatura só o recebido sem nota; linhas proporcionais ao pedido e vínculos por vencimento montados pelo servidor; lista Notas a emitir; comercial ganhou a porta `SalesOrderQueryApi` (documentos → comercial); migração V11. Verificação: servidor 86, app 73, roteiros das Sprints 4, 5 e 6.

### 2026-12-03 — Sprint 14 (B09 produção e instalação, B11 pós-venda)

- Pedido do PO: os dois módulos na mesma sprint, limpeza total do banco (inclusive usuários) e o instalador .dmg do Mac pelo GitHub.
- Servidor: módulos `producao` (ordem por equipamento, etapas de fabricação, apontamentos de horas e perdas; liberar exige a BOM aplicada), `instalacao` (programação, diário, despesas, pendências e o aceite do cliente que inicia a garantia, PD-015) e `posvenda` (chamados com a garantia avaliada pelo aceite, atendimentos, peças e planos de preventiva sem chamado duplicado); porta `ProjectExecutionApi` fazendo o estágio do projeto andar (Produção → Instalação → Aceito) e gravando produção, aceite e garantia no equipamento; `EquipmentBomQueryApi` na engenharia; migrações V22 e V23; `plataforma.manutencao` com a limpeza do banco; OpenAPI (36 rotas novas, 50 operações).
- App: Ordens de produção, Ordem de produção, Instalações, Instalação e entrega, Chamados de assistência, Chamado de assistência, Manutenções preventivas e Plano de manutenção preventiva; abas Execução no projeto e no equipamento; cockpit com os indicadores de produção e de chamados e o gráfico de produção por semana; instalador com electron-builder (`npm run dist`) e o job `instalador` no CI.
- Verificação: 130 testes no servidor, 166 no app, verificador B01, 9 roteiros de ponta a ponta contra o servidor real; limpeza total conferida num banco carregado com a planilha.
- Defeitos corrigidos na verificação: respostas com ETag sem `no-store` (a tela reaproveitava a resposta antiga do navegador); laço de atualização na lista de preventivas; contagem dos planos que já têm chamado aberto; ordem das conferências do aceite.

### 2026-12-04 — Sprint 15 (B10/B14 distribuição de lucros aos sócios)

- Pedido do PO: módulo de pagamento de lucros aos sócios com dashboards; retenção de 10% como parâmetro com padrão reter; lucro só pelo cálculo do ERP; painel completo mais cartão no cockpit.
- Servidor: módulo `repasses` (política de distribuição, regra versionada por vigência com reserva, execução simulada → conferida → confirmada → cancelada, memória de cálculo congelada, ajustes com motivo); resultado gerencial da competência lido do `documentos` (receita por anexo) e do `financeiro` (despesas e DAS), sem depender do `fiscal`; limite de isenção pela presunção do art. 14 da LC 123/2006 menos o DAS; retenção da Lei 15.270/2025 (10% acima de R$ 50 mil por sócio no mês, DARF 1841, dia 20); confirmação emitindo um título a pagar por sócio e o DARF pela porta `TitleIssuanceApi`; papel `SOCIO` no parceiro com rota `/api/v1/socios`; migração V24; OpenAPI (21 rotas novas, 29 operações).
- App: Distribuição de lucros (lista), Distribuição de lucros aos sócios (Sócios, Memória de cálculo, Ajustes e Histórico), Regras de distribuição, Regra de distribuição e Painel de lucros; lista Cadastros → Sócios e o papel na ficha do parceiro; cartão *Lucros distribuídos no período* no cockpit, com *Dados do indicador*.
- Verificação: 138 testes no servidor, 176 no app, verificador B01, 10 roteiros de ponta a ponta contra o servidor real num banco novo.
- Defeitos corrigidos na verificação: memória de cálculo sem as parcelas que formam o resultado; IRRF por sócio zerado no painel; a ficha simulada na própria janela não recarregava (recarregava pela chave de abertura, não pelo id); erro 500 no cockpit (competência `date` comparada como texto); códigos de permissão errados na tela (`distribution_rule.revise`), que escondiam o botão Novo das regras até do administrador; e uma estimativa de 5,5% para o IRPJ dentro do DAS, retirada antes da entrega — a opção passou a ser recusada com a explicação.

### 2026-12-05 — Sprint 16 (B03 Estúdio: editor de telas)

- Pedido do PO: um editor de telas na barra lateral, com os mesmos menus dos módulos, para tirar e pôr campos, botões com funções predeterminadas e, depois, o fluxo entre telas. Decisões do planning: campos, botões e grades sem tabela nova; o fluxo propõe e pede confirmação; aba nova "Estúdio"; primeiro o editor de campos e botões.
- Servidor: módulo `estudio` (definição versionada da tela — rascunho, publicada, substituída — com campos do sistema renomeados ou escondidos, campos personalizados com tipo e limites e botões; travas no domínio e no banco); porta `CustomFieldsApi` validando os campos `x_…` para `cadastros` (parceiro e item), antes do domínio; `kernel.Ficha` (movido de `cadastros`) deixa os personalizados passarem; `b01/menu.json` empacotado no servidor para conferir o destino dos botões; migração V25; permissões `form_definition.edit` e `form_definition.publish`; OpenAPI (10 rotas, 12 operações). Nenhuma tabela ou coluna é criada em tempo de execução.
- App: aba Estúdio no trilho (mesma árvore de módulos); editor com a ficha real em modo edição, paleta de arrastar e soltar, inspetor, rascunho, publicação, revisões e histórico; `Linha` aplicando rótulo e visibilidade pela chave do campo; aba Complementos e botões personalizados nas fichas de parceiro e de item; listas que abrem já filtradas pelo botão; `mailto:` liberado no Electron.
- Verificação: 141 testes no servidor, 185 no app, verificador B01, 11 roteiros de ponta a ponta contra o servidor real num banco novo.
- Defeitos corrigidos na verificação: soltura cancelada pelo navegador (copiar × mover), laço de atualização ao registrar o comando Salvar, clique perdido em controle desabilitado no modo edição, erro de campo personalizado na aba errada, trava de campo obrigatório pela chave da API e não da ficha, ficha derrubada por resposta fora do formato; e o teste da agenda do CRM, que falhava em todo fim de semana.
