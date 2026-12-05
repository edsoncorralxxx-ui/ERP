# Passagem de trabalho — depois da Sprint 16 (Estúdio)

Documento para quem continua o projeto (pessoa ou IA). Lê-se em 10 minutos e diz **onde o trabalho parou, o que foi
decidido, como o código está organizado, como verificar e o que vem a seguir**. Escrito em 05/12/2026.

Leia também, nesta ordem: `CLAUDE.md` (regras do projeto), `docs/scrum/sprints/sprint-16.md` (a sprint em detalhe),
`docs/scrum/product-backlog.md` (ordem das próximas) e `docs/backend/05-motor-dados-analise-decisao.md` §2 (o
contrato `FormDefinition` e a trava de metadados que o Estúdio respeita).

---

## 1. Onde o trabalho parou

| Item | Situação |
|---|---|
| Sprint 16 — Estúdio, editor de telas (campos e botões) | **Entregue para Review**; ainda **sem aprovação do PO** |
| Branch de desenvolvimento | `claude/gifted-lovelace-idyvqb` — commit `e30fcb6`, com a Sprint 16 |
| Branch principal | `edsx-renda-main` — commit `7e316ff`, **só até a Sprint 15**. A Sprint 16 **não foi** para a principal: o PO ainda não pediu |
| Instalador `.dmg` | O CI só gera a partir da principal e das etiquetas (`.github/workflows/ci.yml`, job `instalador`). Enquanto a Sprint 16 não estiver na principal, o `.dmg` não tem o Estúdio |
| Próxima sprint planejada | **Sprint 17 — Estúdio, parte 2: fluxograma entre telas** (seção 6) |

Antes de começar: confirme com o PO se a Sprint 16 vai para a principal e se ele aceita as decisões da seção 3.
**Não** envie para a principal sem o pedido dele (regra de git do projeto: só a branch de desenvolvimento).

### Perguntas do PO ainda em aberto

Na última conversa o PO perguntou **"aonde está Complementos"**. A resposta e uma proposta ficaram sem retorno dele:

1. Na ficha comum, a aba *Complementos* **só aparece quando há campo personalizado publicado** e visível
   (`temComplementos` em `PartnerWindow.tsx` e `ItemWindow.tsx`). Foi proposto deixá-la sempre visível, vazia até
   haver campos publicados.
2. No editor, a ficha do centro é estreita e o rótulo da aba sai cortado ("omplemento"). Foi proposto corrigir.

Se o PO disser sim, são mudanças pequenas no app. Sem resposta, não mexa.

---

## 2. O que o Estúdio faz (Sprint 16)

- **Aba nova "Estúdio"** no trilho lateral (`RailView 'estudio'` em `apps/desktop/src/shell/SideNav.tsx`), com a mesma
  árvore de módulos do `docs/backend/b01/menu.json`. Itens editáveis: as 7 telas de `TELAS_ESTUDIO`; os outros
  aparecem esmaecidos com o motivo. "Arrastar e relacionar" **continua reservada** ao recurso do mock (decisão do PO).
- **Editor** (`apps/desktop/src/estudio/StudioWindow.tsx`, janela `studio-form/<tela>`): paleta à esquerda, **a ficha
  real em modo edição** no centro (`PartnerWindow`/`ItemWindow` com um `WindowApi` falso), inspetor à direita. Rascunho
  → Gravar → Publicar; abas Revisões (restaurar) e Histórico.
- **Campo do sistema**: só rótulo e visibilidade. **Campo personalizado**: 8 tipos (TEXTO, INTEIRO, DECIMAL, DINHEIRO,
  DATA, SIM_NAO, LISTA, EMAIL), obrigatório, limites, opções, seção, dica. **Botão**: 3 funções que só abrem e
  propõem — ABRIR_TELA, ABRIR_LISTA (lista abre buscando o código do registro), ENVIAR_EMAIL (`mailto:`).
- **Telas personalizáveis**: clientes, fornecedores, transportadoras, socios, produtos, servicos, materiais (as fichas
  cujo registro tem a coluna `profile` jsonb).

---

## 3. Decisões que não se reabrem sem o PO

| Decisão | Origem |
|---|---|
| O Estúdio **nunca cria tabela nem coluna** em tempo de execução. Migrações Flyway são a única autoridade do esquema | Escolha do PO ("campos, botões e grades") + `05-motor-dados-analise-decisao.md` linha 21 |
| Valor de campo personalizado vai no `profile` (jsonb) **do próprio registro**, chave `x_[a-z0-9_]{1,40}` | Arquitetura da Sprint 16 |
| No fluxo entre telas, passo que grava (título, nota, ordem) **propõe e pede confirmação** — nunca executa sozinho | Escolha do PO (vale para a Sprint 17) |
| Aba própria "Estúdio"; "Arrastar e relacionar" fica para o drag & relate do mock | Escolha do PO |
| Primeiro o editor de campos e botões; o fluxograma depois | Escolha do PO |
| Campo publicado **não muda de tipo**; tirar campo publicado **não apaga** os valores gravados | Travas da Sprint 16 |
| Definição vale para a empresa toda (ainda não por perfil de usuário) | Escopo da Sprint 16 |

---

## 4. Mapa do código

### Servidor (`backend/java`, Java 21, Spring Boot 4.1.1, PostgreSQL 16)

| Arquivo | Papel |
|---|---|
| `src/main/resources/db/migration/V25__estudio_definicao_de_telas.sql` | `form_definition` (RASCUNHO / PUBLICADA / SUBSTITUIDA; índices únicos parciais: um rascunho e uma publicada por tela) e `form_element` (CAMPO/BOTAO, SISTEMA/PERSONALIZADO, com `check`s) |
| `estudio/domain/FormDefinition.java` | Regras: `editar()` valida a lista inteira (chaves, tipo travado após publicar, limites, opções, destino do botão, e-mail), `publicar()`, `substituir()`, `rascunho()` (cópia de revisão) |
| `estudio/domain/Tela.java` | Telas editáveis e campos **protegidos** (não se escondem). A chave protegida é a **do app** (`razao`, `descricao`…), não a da API |
| `estudio/application/StudioService.java` | Comandos (abrir/gravar/descartar/publicar/restaurar), leitura, e `validate()` da porta `CustomFieldsApi` |
| `estudio/api/CustomFieldsApi.java` | Porta usada por `cadastros` (`PartnerService.withCustom`, `ItemService.withCustom`) para validar os `x_…` antes do domínio |
| `estudio/infrastructure/StudioController.java` | Rotas (ver OpenAPI); tudo com `Cache-Control: no-store` |
| `estudio/infrastructure/JsonScreenCatalog.java` | Lê `b01/menu.json`, **empacotado no jar** pelo `pom.xml` (`<resources>`), para validar o destino dos botões |
| `kernel/Ficha.java` | Validação de campos por tipo; **movido de `cadastros`** nesta sprint. Deixa passar chaves `x_` (`PERSONALIZADO`) |
| `acesso/api/Permissions.java`, `Profile.java` | `form_definition.edit` e `form_definition.publish` (Administrador). Ler `/api/v1/forms/{tela}` não exige permissão |

Rotas: `GET /api/v1/forms/{tela}` (fichas); `GET /api/v1/studio/forms`, `GET /api/v1/studio/screens`,
`GET /api/v1/studio/forms/{tela}`, `POST|PUT|DELETE …/draft`, `POST …/publication`, `GET …/revisions`,
`GET …/revisions/{n}`, `POST …/revisions/{n}/restoration`, `GET …/history`. Versão desatualizada responde **412**
(padrão do projeto), estado inválido **409**, validação **422**.

### App (`apps/desktop`, Electron + React 19 + Vite)

| Arquivo | Papel |
|---|---|
| `src/estudio/definicao.tsx` | Tipos, `DefinicaoContext`/`ProvedorDefinicao`, `useDefinicaoPublicada(tela)` (lê de forma defensiva e recarrega no evento `DEFINICAO_PUBLICADA`), conversão de valores por tipo (`valorParaTela`/`valorParaApi`) |
| `src/estudio/Personalizados.tsx` | `CamposPersonalizados` (aba Complementos) e `BotoesPersonalizados` (rodapé); no Estúdio, alvos de arrastar e soltar |
| `src/estudio/StudioWindow.tsx` | O editor |
| `src/screens/comum/Ficha.tsx` → `Linha` | **Ponto-chave**: aplica rótulo/visibilidade do campo do sistema pela chave tirada do `id` (`<janela>-<chave>`). Nenhuma tela precisa mudar campo a campo |
| `src/screens/PartnerWindow.tsx`, `ItemWindow.tsx` | Carregam a definição **antes** do registro (os `x_` convertem pelo tipo publicado); aba `comp`; botões no rodapé; erro `profile.x_…` abre a aba Complementos |
| `src/windows/buscaPendente.ts` | "Abrir lista filtrada": quem abre pede a busca; `JanelaLista` e `CadastroListaWindow` a consomem (`WindowApi` ganhou `kind` e `recordKey`) |
| `electron/main.ts` | `mailto:` liberado em `setWindowOpenHandler` (além de `https:`) |
| `src/styles/app.css` | Classes `rp-estudio__*`, só com tokens do design system |

---

## 5. Como rodar e verificar

```bash
# banco
brew services start postgresql@16        # no Mac; no Linux: sudo service postgresql start

# servidor (testes contra o banco local renda_test)
cd backend/java
RENDA_TEST_JDBC_URL=jdbc:postgresql://localhost:5432/renda_test RENDA_TEST_DB_USER=renda RENDA_TEST_DB_PASSWORD=renda ./mvnw verify

# app
cd apps/desktop && npm test

# catálogos do B01
python3 tools/b01/verificar_b01.py

# ponta a ponta: servidor num banco novo com administrador de bootstrap, depois
cd apps/desktop && RENDA_E2E_USER=admin RENDA_E2E_PASSWORD='senha-e2e-renda' npx playwright test
```

Para subir o servidor do e2e: `RENDA_DB_URL=jdbc:postgresql://localhost:5432/renda_e2e RENDA_BOOTSTRAP_ADMIN_USER=admin
RENDA_BOOTSTRAP_ADMIN_PASSWORD='senha-e2e-renda' java -jar target/renda-erp-server-0.1.0-SNAPSHOT.jar`. **Não** mude
`RENDA_FISCAL_REVENUE_START` (o roteiro da Sprint 12 depende do padrão).

Números de referência no fim da Sprint 16: **141** testes no servidor, **185** no app, **11** roteiros de ponta a ponta
(Sprints 4–12, 14, 15, 16), verificador do B01 OK. Se algum número cair, algo quebrou.

---

## 6. Próximo passo: Sprint 17 — fluxograma entre telas

Pedido original do PO (05/12/2026): *"editar qual tela envia informação para outra, como funcionará o fluxo de trabalho
entre as telas… pense numa forma visual de fazer isso com fluxogramas e pense como o banco de dados irá reagir"*.
Decisão já tomada: **o passo que grava propõe e pede confirmação**.

Desenho sugerido, coerente com o que existe (confirmar com o PO no planning):

- **Banco** (migração V26): `workflow_definition` (versionada como `form_definition`: rascunho/publicada/substituída),
  `workflow_node` (tipo TELA, COMANDO, CONDICAO, APROVACAO; posição x/y no canvas), `workflow_edge` (origem, destino,
  condição, **mapeamento de campos** em jsonb: campo da tela A → campo da tela B), `workflow_run` (instância com
  contexto jsonb e estado, para acompanhar).
- **Gatilhos**: eventos que já existem no outbox (`docs/backend/b01/eventos.json`, `OutboxDispatcher`/`OperationalFacts`)
  e um novo tipo de botão do Estúdio, ABRIR_PROXIMO_PASSO.
- **Execução**: o fluxo abre a próxima tela **já preenchida** pelo mapeamento e espera a pessoa confirmar. Nada de
  executar comando de domínio sozinho. Comandos e permissões vêm do catálogo `formularios.json` (cada formulário lista
  os seus comandos, eventos e permissões).
- **App**: canvas de fluxograma (SVG com os tokens do design system; o desenho de árvore da BOM, Sprint 10, é
  referência), nós arrastáveis, setas por arrastar de uma saída a uma entrada, inspetor do mapeamento.
- **Antes**: personalizar as demais telas (pedido, proposta, título…) exige `profile` nos registros delas — avaliar
  se entra na 17 ou antes.

Também no backlog do Estúdio: grades auxiliares (linhas dentro da ficha), campo personalizado em listas e filtros,
definição por perfil de usuário.

---

## 7. Armadilhas conhecidas (aprendidas na Sprint 16)

- **Arrastar e soltar só se prova no navegador.** jsdom não tem drag nativo: os defeitos de arrasto passaram pelo
  Vitest e só o Playwright os pegou. `effectAllowed` da origem e `dropEffect` do alvo precisam combinar
  (`copyMove` / `move`), senão o navegador cancela a soltura.
- **Comando registrado em `registerCommands` precisa ser estável** (`useCallback` + ref). Função nova a cada render =
  laço infinito de atualização (já aconteceu na Sprint 14 e na 16).
- **Controle desabilitado não recebe clique** — nem o elemento em volta. No Estúdio, `.rp-estudio__alvo
  .rp-ficha-linha__campo` tem `pointer-events: none`.
- **Chave da tela ≠ chave da API** (`razao` × `legalName`). O Estúdio trabalha com a chave do `id` da `Linha`.
- **Resposta com ETag precisa de `Cache-Control: no-store`**, senão o navegador reaproveita a resposta antiga (regra
  escrita no topo de `docs/backend/api/openapi.yaml`).
- Versão desatualizada é **412**, não 409.
- Datas de teste: use o fuso `America/Sao_Paulo` e cuidado com fim de semana (o teste da agenda do CRM falhava aos
  sábados e domingos; corrigido).
- `kernel.Ficha` mudou de pacote: a migração V19 ainda cita `cadastros.domain.Ficha` num comentário — **não edite
  migração aplicada** (o Flyway confere o checksum).

---

## 8. Regras do projeto que valem sempre

- Toda tela segue `design-system/` (classes `rp-*`, tokens de `design-system/tokens.css`; nada de cor, fonte,
  espaçamento ou sombra fora dos tokens). `tokens.css` é gerado de `tokens.json`.
- Textos em português do Brasil; dinheiro `R$ 23.579,23`; datas `DD/MM/AAAA`.
- Módulos do servidor só dependem do que está em `docs/backend/b01/modulos.json` (`ArchitectureTest`).
- Toda rota nova vai para `docs/backend/api/openapi.yaml` (`OpenApiContractTest`).
- Comando com `Idempotency-Key` (8–100 caracteres); edição com `If-Match`; auditoria e outbox em todo comando.
- Cada sprint termina com: `docs/scrum/sprints/sprint-NN.md` (decisões, itens, como verificar, evidências,
  retrospectiva), backlog, `docs/backend/progresso.md`, README, roteiro `apps/desktop/e2e/sprint-NN.e2e.ts`.
- Regra que o Estúdio não pode furar: **personalização não cria regra de negócio nem número financeiro** — isso fica no
  domínio Java.
