# Sprint 15 — Distribuição de lucros aos sócios (B10/B14, formulário `repasses`): do resultado ao DARF

Situação: **Entregue para Review** (04/12/2026). Pedido do PO na conversa de 04/12/2026: *"implemente um módulo para pagamentos de lucros para os sócios / Dashboards e etc"*, com as respostas dele às três perguntas do planning:

| Pergunta | Resposta do PO |
|---|---|
| Retenção de 10% da Lei 15.270/2025 | **Parâmetro, padrão reter**: o ERP retém acima de R$ 50.000,00 por sócio no mês e permite desligar, porque a aplicação ao Simples Nacional é disputada |
| De onde vem o lucro | **Só o cálculo do ERP** (nada informado pelo contador): receita das notas menos as despesas lançadas |
| Telas | **Painel completo + cartão no cockpit** |

Com isto, o item *Repasses* sai da lista `semMenu` do B01 (o mock não desenhou a tela) e entra no menu **Contabilidade / Controladoria**, e o cockpit ganha o nono indicador: *Lucros distribuídos no período*.

## Objetivo

Pagar lucro a sócio deixa de ser uma transferência avulsa no caixa e passa a ter rastro:

- **regra**: quanto cabe a cada sócio e quanto fica de reserva na empresa, **versionada por vigência** — é pela revisão vigente que se confere uma competência já distribuída;
- **simulação**: o rateio da competência, com a memória de cálculo congelada (receita, despesas, DAS, presunção, limite isento), **sem criar obrigação nenhuma**;
- **retenção**: o IRRF da Lei 15.270/2025, 10% do pagamento quando o sócio passa de R$ 50.000,00 no mês na empresa, somando o que já saiu antes no mesmo mês;
- **confirmação**: um **título a pagar por sócio** (líquido) e o **DARF 1841** do IRRF, pelas portas do financeiro, com cancelamento que derruba os títulos em aberto;
- **painel**: o ano inteiro — resultado, distribuído, disponível, limite isento, IRRF — por mês e por sócio, com os avisos do que passa do limite de isenção.

## O que o B01 pede e o que foi feito

A referência é o formulário `repasses` do B01, com os comandos, eventos e permissões já catalogados (`ReviseDistributionRule`, `SimulateDistribution`, `ConfirmDistribution`, `AdjustDistribution`). As telas seguem os padrões das janelas que já existem, nas classes `rp-*` do design system.

| O que o B01 pede | O que entrou |
|---|---|
| Regras, beneficiários e percentuais (PD-012) | Regra `RD-0001` com nome, base e revisões por vigência; uma linha por sócio **ativo**, sem repetir; **Σ percentuais + reserva = 100%** (422 com o total na mensagem). Cada gravação cria uma revisão nova e as anteriores ficam |
| Σ distribuição + reserva = base; resíduos por política (PD-002) | A reserva sai do valor distribuído na proporção da revisão; o resto é rateado pelos percentuais e o **resíduo de centavos fica na primeira linha**, para Σ linhas + reserva = valor distribuído, ao centavo |
| Simulação não cria obrigação | `SIMULADA` não grava título nem evento financeiro; pode ser **descartada**. Só `CONFERIDA` reserva a competência (índice único no banco) e só `CONFIRMADA` gera títulos |
| Beneficiário é sócio | Papel novo do parceiro: **SOCIO**, com rota `/api/v1/socios`, código `S0001` e a lista *Cadastros → Sócios*. O mesmo parceiro pode ser cliente, fornecedor, transportadora e sócio |
| IND-008 / IND-010, AN-017 | Painel de lucros (ano, mês a mês, por sócio, avisos) e o cartão no cockpit com *Dados do indicador* |

## Decisões tributárias (para confirmar na Review)

Este é o ponto sensível da sprint: o ERP **não substitui a contabilidade**. O que ele faz está explícito na tela e aqui.

| Tema | Decisão |
|---|---|
| Resultado | O ERP calcula o **resultado gerencial** da competência: receita das notas de saída ativas menos as despesas dos títulos a pagar (fora as categorias da própria distribuição). **Não é lucro contábil**, e a tela diz isso na memória de cálculo e no painel |
| Limite de isenção | Presunção do **art. 14 da LC 123/2006**: 8% da receita de mercadoria (anexos I e II) e 32% da de serviço, **menos o DAS do período**. Acima disso, sem escrituração contábil, o excedente é rendimento tributável do sócio |
| Dedução do DAS | **O DAS inteiro** do período. Deduzir só o IRPJ (a leitura mais favorável) depende da repartição do DAS por tributo, que o módulo não acessa: a opção existe no parâmetro mas é **recusada com a explicação**, em vez de estimada. O ERP não inventa critério fiscal |
| Escrituração contábil completa (art. 14, § 2º) | Parâmetro da política. Marcada, o aviso do excedente passa de **Crítico** para **Atenção**, dizendo que o § 2º afasta o teto se o lucro apurado comportar. O valor isento maior **continua sendo decisão da contabilidade** — o ERP não o calcula |
| Retenção de 10% (Lei 15.270/2025) | Parâmetro, **ligada por padrão**: 10% sobre o **pagamento inteiro** quando o sócio passa de R$ 50.000,00 no mês na empresa (não sobre o excedente), somando o que já saiu antes no mês. DARF **1841**, vencimento no dia 20 do mês seguinte, como o DAS. A aplicação ao Simples é disputada (a RFB diz que sim; há ADI pendente), por isso é parâmetro auditável e não regra fixa |
| Disponível a distribuir | Resultado acumulado (até cinco anos) menos o já distribuído e o reservado. Negativo vira aviso **Crítico** de "antecipação de lucro que ainda não existe" — não bloqueia, porque a decisão é dos sócios |
| Ajuste | Em execução **confirmada**, com **motivo obrigatório** e sinal explícito (reduzir / aumentar). Fica registrado com código `AJ-00001`; **não mexe nos títulos já emitidos**, para não reescrever o que já foi pago |
| Cancelamento | Com motivo, em qualquer situação viva. Confirmada, **cancela os títulos em aberto** da execução (sócios e DARF) pela porta `TitleIssuanceApi.cancelOpen`; título já pago não é tocado |
| Competência | Não pode ser futura, e a regra precisa de **revisão vigente** nela (422 `DISTRIBUTION_NO_REVISION`) |

## Itens

| ID | História | Critério de aceite |
|---|---|---|
| S15-01 | Banco (migração V24) | Papel `SOCIO` no parceiro com sequência própria; política de distribuição (linha única); regra com revisões e linhas; execução com linhas, memória congelada e ajustes; categorias financeiras `DISTRIBUICAO_LUCROS` e `IRRF_LUCROS`; índice único de execução viva por regra e competência |
| S15-02 | Sócios | `/api/v1/socios` (lista, ficha, alterar, inativar, dar o papel a um parceiro existente, histórico), lista *Cadastros → Sócios* e o papel na ficha do parceiro |
| S15-03 | Política | `/distribution-policy`: retenção (ligada, percentual, limite, DARF, dia), presunção (8% / 32%), dedução do DAS, escrituração contábil; `distribution_policy.admin`, com ETag |
| S15-04 | Regra | `/distribution-rules`: cadastrar, revisar por vigência, inativar/reativar, revisões e histórico; Σ percentuais + reserva = 100%; sócio inativo recusado |
| S15-05 | Execução | `/distributions`: simular (resíduo na primeira linha, retenção por sócio no mês, memória congelada), conferir, confirmar (um título por sócio + DARF), ajustar, cancelar e descartar; eventos `DistributionSimulated`, `DistributionConfirmed`, `DistributionAdjusted`, `DistributionRuleRevised` |
| S15-06 | Resultado e painel | `/distributions/period` (resultado e limite isento de uma competência) e `/distributions/panel` (ano, mês a mês, por sócio, avisos), lendo a receita do módulo `documentos` e as despesas e o DAS do `financeiro` — sem depender do `fiscal` |
| S15-07 | Telas | `Distribuição de lucros` (lista), `Distribuição de lucros aos sócios` (ficha com Sócios, Memória de cálculo, Ajustes e Histórico), `Regras de distribuição`, `Regra de distribuição` e `Painel de lucros`, com os itens no menu Contabilidade / Controladoria; Consulta só vê |
| S15-08 | Cockpit | Cartão *Lucros distribuídos no período* com a série dos meses, o aviso de execuções a confirmar e *Dados do indicador* abrindo as execuções |
| S15-09 | Contratos e testes | OpenAPI das 21 rotas novas (29 operações) (`OpenApiContractTest`), permissões nos perfis, `menu.json` com a tela `repasses` fora de `semMenu`, verificador B01 OK, testes do servidor, de tela e roteiro de ponta a ponta |

## Fora do escopo

Lançamentos contábeis da distribuição (B10/B14: plano de contas, partidas, DRE e balanço); apuração contábil do lucro e do lucro isento maior com escrituração completa (é da contabilidade); repartição do DAS por tributo para deduzir só o IRPJ; DIRF / DCTFWeb e a declaração do IRRF retido; pró-labore, folha e INSS do sócio; distribuição desproporcional com ata por competência (a regra é versionada, mas a ata é um anexo — ADR-008); pagamento em si (o título a pagar é liquidado pelo financeiro, como qualquer outro); juros e correção sobre lucro a pagar; distribuição a sócio pessoa jurídica com regime próprio.

## Como verificar (ao final)

1. *Cadastros → Sócios* → **Novo**: cadastre dois sócios (`S0001`, `S0002`). O mesmo parceiro pode ganhar o papel por *Tornar sócio* na ficha.
2. *Contabilidade / Controladoria → Regras de Distribuição* → **Novo**: nome, vigência e os sócios. Com 90% e reserva 0, a tela avisa "somam 90%" e o servidor recusa com 422 (`DISTRIBUTION_RULE_INVALID`); fechando 100% (90 + 10, ou 60 + 30 + 10 de reserva), a regra nasce `RD-0001`, revisão 1.
3. Gravar de novo a mesma regra com outra vigência cria a **revisão 2**; a aba *Revisões* mostra as duas. Com um sócio inativo na lista, a revisão é recusada ("está inativo").
4. *Distribuição de Lucros* → **Novo**: escolha a regra e a competência; a tela mostra o **resultado gerencial** e o **limite isento** antes de qualquer coisa. *Usar o resultado inteiro* preenche o valor.
5. **Simular**: a grade mostra bruto, quanto o sócio já recebeu no mês, IRRF e líquido. Com 90% de R$ 400.000,00 (R$ 360.000,00), o sócio passa de R$ 50 mil no mês e o IRRF é **10% do pagamento inteiro** (R$ 36.000,00); os R$ 40.000,00 do outro saem **sem retenção**.
6. Aba **Memória de cálculo**: receita, despesas, DAS, resultado, limite isento do mês e do ano, reserva, parâmetros da retenção e o que fica **acima do limite isento**, com o aviso de que o ERP calcula resultado gerencial, não lucro contábil.
7. **Conferir** e **Confirmar** (data de vencimento dos sócios): a caixa diz quantos títulos e o DARF que serão criados. Em *Financeiro → Contas a Pagar* aparecem o título de cada sócio (líquido, categoria *Distribuição de lucros*) e o **DARF 1841** (categoria *IRRF sobre lucros*), vencendo no dia 20 do mês seguinte à competência.
8. Simular outra vez a mesma competência com a execução conferida: recusado (409, "já tem a execução"). **Descartar** a simulação libera a competência.
9. **Registrar ajuste** numa confirmada sem motivo: recusado. Com motivo, entra na aba *Ajustes* com código `AJ-`. **Cancelar distribuição** avisa que os títulos em aberto caem, e depois do cancelamento eles não estão mais ativos.
10. Em *Política* (`PUT /distribution-policy`), desligar a retenção: a simulação seguinte sai sem IRRF e o painel avisa. Escolher dedução **IRPJ**: recusado com a explicação.
11. *Painel de Lucros*: resultado do ano, distribuído, disponível, limite isento, IRRF retido, o gráfico mês a mês, a pizza por sócio, a tabela dos sócios e o aviso **Crítico** do excedente (ou **Atenção**, com escrituração contábil marcada).
12. *Meu cockpit*: o cartão **Lucros distribuídos no período**, com o aviso de execuções a confirmar, abrindo *Dados do indicador* com as execuções.
13. Entrar como **Consulta**: vê a lista, a ficha, as regras, a política e o painel, sem nenhum botão de comando (nem *Simular*, nem *Conferir*, nem *Confirmar*).

## Review — evidências (04/12/2026)

Tudo abaixo foi executado neste ambiente (PostgreSQL 16 real, servidor empacotado e navegador Chromium).

| Conjunto | Resultado |
|---|---|
| Servidor (`mvn verify`, PostgreSQL 16) | **138 testes**, todos passando (eram 130), incluindo os 8 de `DistribuicaoApiTest` e o contrato OpenAPI com as 21 rotas novas (29 operações) |
| App (Vitest) | **176 testes**, todos passando (eram 166), com os 10 de `Sprint15Windows.test.tsx` |
| Ponta a ponta (Playwright, servidor real) | **10 roteiros** (Sprints 4 a 12, 14 e 15), todos passando num banco novo |
| Verificador do B01 e formatação dos JSON | OK — 32/32 telas (a `repasses` agora no menu) e 38/38 recursos analíticos |
| Arquitetura (ArchUnit) | OK — o módulo `repasses` só depende do que está declarado em `modulos.json` (kernel, acesso, auditoria, plataforma, cadastros, financeiro, documentos, custos) |

Números do roteiro de ponta a ponta: dois sócios (`S0001`, `S0002`); regra `RD-0001` recusada em 90% e aceita em 90 + 10; competência com R$ 600.000,00 de receita e R$ 100.000,00 de despesa; distribuição de R$ 400.000,00 → R$ 360.000,00 e R$ 40.000,00, **IRRF de R$ 36.000,00 só do primeiro**, líquido total de R$ 364.000,00; confirmação gerando os dois títulos (R$ 324.000,00 e R$ 40.000,00) e o DARF de R$ 36.000,00; ajuste com motivo; painel com o sócio e o aviso do limite; cartão no cockpit.

Defeitos achados e corrigidos na verificação:

- **a memória de cálculo não dizia de onde vinha o resultado**: ela guardava os totais, mas não as parcelas. Passou a gravar receita (mercadoria e serviço), despesas, DAS e o resultado da competência — é o que permite conferir o número depois sem recalcular;
- **o painel mostrava IRRF zero por sócio**: a consulta somava só o bruto. Agora soma bruto e retenção por sócio (`totalsByPartner`);
- **a ficha da distribuição simulada na própria janela não recarregava**: ela recarregava pela chave de abertura (`nova`), então o ajuste registrado não aparecia. Passou a recarregar pelo **id da execução**;
- **o cockpit quebrava com erro 500** ao somar o distribuído: a competência da execução é `date` no banco e a consulta comparava texto;
- **os códigos de permissão da tela estavam errados** (`distribution.rule_revise` em vez de `distribution_rule.revise`): o botão *Novo* das regras não aparecia nem para o administrador. Achado pelo roteiro de ponta a ponta, não pelos testes de tela — que usavam os mesmos códigos errados;
- **o cálculo do IRPJ a deduzir estava sendo estimado em 5,5%**: número inventado, retirado antes da entrega. A opção passou a ser recusada com a explicação do que falta.

## Retrospectiva

- **Manter**: tratar regra tributária disputada como **parâmetro auditável** com padrão explícito, em vez de escolher um lado no código. A Lei 15.270/2025 vale para o Simples? O ERP retém por padrão, registra a política na execução e permite desligar — e a memória de cálculo guarda qual política valia.
- **Melhorar**: os testes de tela usaram os mesmos códigos de permissão errados do código, então passaram verdes com a tela quebrada. Teste de tela que confere permissão é tão bom quanto a constante que ele repete.
- **Ação**: os códigos de permissão da tela passam a ser conferidos no roteiro de ponta a ponta de cada sprint, com um passo que entra como **Consulta** e outro que usa o botão de comando como administrador (foi assim que este defeito apareceu). Levar os códigos para um módulo único compartilhado entre servidor e app entra no backlog técnico.
