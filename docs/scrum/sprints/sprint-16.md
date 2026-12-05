# Sprint 16 — Estúdio: o editor de telas (campos e botões)

Situação: **Entregue para Review** (05/12/2026). Pedido do PO na conversa de 05/12/2026: *"Vamos implementar Arrastar e Relacionar (esse menu terá os mesmos menus dos módulos, mas ele será um editor de tela, permitindo eu retirar ou adicionar novos campos, novos botões com funções predeterminadas, novas tabelas […] pense numa forma visual de fazer isso com fluxogramas e pense como o banco de dados irá reagir […] editar qual tela envia informação para outra, como funcionará o fluxo de trabalho entre as telas"*. É um épico de várias sprints; o PO respondeu às quatro perguntas do planning:

| Pergunta | Resposta do PO |
|---|---|
| Até onde o editor vai ao criar coisas novas | **Campos, botões e grades** nas telas que existem — sem tabela nova no banco |
| O fluxo entre telas, num passo que grava | **Propõe e pede confirmação**: nada que crie obrigação sai sozinho |
| Onde fica | **Aba nova "Estúdio"** no trilho; "Arrastar e relacionar" continua reservada ao recurso do mock |
| Primeira entrega | **Editor de campos e botões** (o fluxograma vem em seguida) |

## A decisão de arquitetura

O plano do projeto já previa este contrato — `FormDefinition` em `docs/backend/05-motor-dados-analise-decisao.md` — e já tinha uma trava escrita, na mesma página: *"o catálogo não é um mecanismo para criar entidades e regras financeiras arbitrárias por metadados; domínios Java conservam invariantes em código"*. Por isso o Estúdio:

- **nunca cria tabela nem coluna** em tempo de execução: as migrações continuam a única autoridade do esquema. O teste de integração confere que nenhuma coluna `x_…` aparece em `partner`;
- guarda a **definição versionada** em `form_definition` e `form_element` (migração V25);
- guarda o **valor do campo personalizado na coluna `profile` (jsonb) do próprio registro**, com a chave começada por `x_` — que nunca colide com campo do sistema;
- valida o valor no servidor, pela definição **publicada**, antes do domínio (`estudio.api.CustomFieldsApi`, chamada por `PartnerService` e `ItemService`). O `Ficha` (validação de campos por tipo) saiu de `cadastros` para o `kernel`, para os dois módulos usarem sem ciclo.

**Como o banco reage a cada mudança no Estúdio:**

| Mudança no Estúdio | O que acontece no banco |
|---|---|
| Criar campo personalizado | Uma linha em `form_element` do rascunho. Nada em `partner`/`item` até alguém preencher o campo numa ficha — aí a chave `x_…` entra no `profile` daquele registro |
| Renomear ou esconder campo do sistema | Uma linha `SISTEMA` em `form_element`. O dado e a regra do campo não mudam |
| Tirar um campo personalizado já publicado | A definição nova não o tem; **os valores gravados ficam** no `profile` (não se perde dado). A ficha deixa de mostrá-lo; regravar o registro mantém o valor, e mudar um valor que a tela não mostra é recusado |
| Trocar o tipo de um campo publicado | **Recusado** (422): os valores gravados são daquele tipo. Cria-se outro campo |
| Publicar | O rascunho vira `PUBLICADA` e a anterior `SUBSTITUIDA` (índices únicos parciais: um rascunho e uma publicada por tela). Evento `FormDefinitionPublished` no outbox; as fichas abertas se redesenham |
| Restaurar uma revisão | Rascunho novo copiado dela; a publicada continua valendo até publicar |

## O que entrou

| ID | História | Critério de aceite |
|---|---|---|
| S16-01 | Banco (migração V25) | `form_definition` (rascunho, publicada, substituída; revisão; baseada em) e `form_element` (campo do sistema, campo personalizado, botão) com as travas no próprio banco: chave `x_…` para personalizado, tipo só em personalizado, ação obrigatória em botão, mínimo ≤ máximo |
| S16-02 | Módulo `estudio` | `/api/v1/studio/forms` (lista), `/{tela}` (rascunho e publicada), `/draft` (abrir, gravar com If-Match, descartar), `/publication`, `/revisions`, `/revisions/{n}`, `/revisions/{n}/restoration`, `/history`, `/api/v1/studio/screens` (telas do menu); `/api/v1/forms/{tela}` para as fichas. Permissões `form_definition.edit` e `form_definition.publish` (Administrador; Consulta não entra no Estúdio) |
| S16-03 | Travas | Campo obrigatório no cadastro não se esconde (código, razão social, CNPJ; código, descrição, unidade, categoria); campo do sistema não muda tipo; tipo publicado não muda; lista precisa de opções; botão só abre tela que existe no menu (`b01/menu.json`, empacotado no servidor); e-mail só de campo de e-mail; até 60 campos e 10 botões por tela |
| S16-04 | Cadastros validam os personalizados | Parceiro (clientes, fornecedores, transportadoras, sócios) e item (produtos, serviços, materiais): tipo, limites, lista, obrigatório; campo que não está publicado é recusado |
| S16-05 | Aba Estúdio | Terceira aba do trilho, com a **mesma árvore de módulos**; as telas personalizáveis abrem o editor, as outras aparecem esmaecidas com o motivo |
| S16-06 | Editor | **A ficha real em modo edição** no centro: clicar num campo o escolhe; paleta com 8 tipos de campo e 3 funções de botão, **arrastar e soltar** (ou clicar) para a aba Complementos e o rodapé; arrastar reordena; inspetor com rótulo, tipo, seção, obrigatório, limites, opções, dica, esconder, tela de destino; gravar rascunho, publicar, descartar; abas Revisões (restaurar) e Histórico |
| S16-07 | Fichas usam a publicada | O componente `Linha` aplica rótulo e visibilidade pela chave do campo (nenhuma tela precisou mudar campo a campo); aba **Complementos** com os campos por seção; botões personalizados no rodapé |
| S16-08 | Botões com funções predeterminadas | *Abrir uma tela*; *Abrir uma lista filtrada por este registro* (a lista abre já buscando o código); *Escrever um e-mail* (para o e-mail do cadastro ou de um campo personalizado). Todos só abrem e propõem. Botão para tela que o perfil não abre fica desabilitado |
| S16-09 | Contratos e testes | OpenAPI (10 rotas, 12 operações), `modulos.json` (módulo `estudio`, `cadastros` depende dele), verificador B01, testes de servidor, de tela e roteiro de ponta a ponta |

## Fora do escopo desta sprint (próximas do épico)

- **Fluxograma entre telas** (decisão já tomada: propõe e pede confirmação). O modelo de dados desta sprint é a base: o passo do fluxo será um botão/evento de uma definição publicada.
- **Grades auxiliares** (lista de linhas dentro da ficha, como "visitas técnicas do cliente").
- Personalizar as **demais telas** (pedido, proposta, título, nota…): exigem o `profile` nos registros delas e passam pelo mesmo motor.
- Personalização por **perfil de usuário** (hoje a definição vale para a empresa toda).
- Campo personalizado em **listas, filtros e relatórios**.
- **Arrastar e relacionar** do mock (arrastar um registro numa pasta e ver os documentos ligados) continua reservado na aba própria.

## Como verificar

1. Trilho lateral → **Estúdio**: a árvore de módulos. Em Cadastros, *Clientes, Fornecedores, Transportadoras, Sócios, Produtos, Serviços, Materiais e componentes* abrem o editor; *Contatos* e as demais aparecem esmaecidas.
2. *Clientes* → **Abrir edição**. A ficha do cliente aparece no centro, em modo edição.
3. Clicar em *Inscrição estadual* → no inspetor, **Rótulo** "Inscrição estadual (IE)". Clicar em *Telefone 2* → **Esconder** (fica esmaecido). Clicar em *Razão social*: **Esconder** desabilitado ("obrigatório no cadastro").
4. Aba *Complementos* da ficha → arrastar **Data** da paleta para a área tracejada; rótulo "Data da visita", seção "Visita técnica", **Obrigatório**. Arrastar **Lista de opções**: rótulo "Porte", opções "Pequeno / Médio / Grande".
5. Arrastar **Abrir uma lista filtrada por este registro** para o rodapé; rótulo "Títulos do cliente"; tela *Financeiro → Contas a Receber*.
6. **Gravar rascunho**: a chave de "Porte" vira `x_porte`. As fichas de verdade ainda não mudaram.
7. **Publicar**. Aba **Revisões**: a revisão publicada com as observações.
8. *Cadastros → Clientes → Novo*: "Inscrição estadual (IE)", sem "Telefone 2", aba **Complementos**. *Adicionar* sem a data: "Informe Data da visita". Com a data e o porte: cliente gravado.
9. **Títulos do cliente** no rodapé: *Contas a receber* abre já buscando o código do cliente.
10. De volta ao Estúdio: abrir edição, tirar "Porte" e publicar. O valor do cliente continua no banco; a ficha não o mostra.
11. Entrar como **Consulta**: a aba Estúdio diz que o perfil não edita telas; a ficha do cliente mostra a definição publicada.

## Review — evidências (05/12/2026)

Tudo abaixo foi executado neste ambiente (PostgreSQL 16 real, servidor empacotado e navegador Chromium).

| Conjunto | Resultado |
|---|---|
| Servidor (`mvn verify`, PostgreSQL 16) | **141 testes**, todos passando (eram 138), incluindo os 3 de `EstudioApiTest`, o contrato OpenAPI e a arquitetura com o módulo novo |
| App (Vitest) | **185 testes**, todos passando (eram 176), com os 9 de `Sprint16Estudio.test.tsx` |
| Ponta a ponta (Playwright, servidor real) | **11 roteiros** (Sprints 4 a 12, 14, 15 e 16), todos passando num banco novo; o da Sprint 16 também roda de novo no mesmo banco |
| Verificador do B01 | OK |

Defeitos achados e corrigidos na verificação — todos pelo roteiro no navegador, nenhum pelos testes de unidade:

- **soltar da paleta não fazia nada**: a paleta declarava o arrasto como "copiar" e a área de soltar respondia "mover"; o navegador cancela a soltura quando os dois não combinam. Afetaria o mouse do usuário, não só o teste;
- **laço infinito de atualização** no editor: ele registrava o comando *Salvar* (Cmd+S) com uma função nova a cada desenho, o que redesenhava o app, que redesenhava o editor;
- **clicar num campo de lista não o escolhia**: no modo edição o controle fica desabilitado, e o navegador não entrega o clique de um elemento desabilitado nem à linha em volta. No Estúdio o controle agora ignora o ponteiro e o clique vai sempre para a linha;
- **o erro do campo personalizado ia para a aba errada**: a ficha abria a aba Geral, onde a mensagem "Informe Data da visita" não aparece; agora abre Complementos;
- **a trava de "não esconder obrigatório" usava a chave da API** (`legalName`), mas a ficha chama o campo de `razao`; o servidor passou a conhecer as chaves das linhas da ficha;
- **uma resposta fora do formato derrubava a ficha**: a definição é lida de forma defensiva — sem ela, a ficha fica como o sistema desenhou. Personalização nunca impede o trabalho.

Defeito anterior encontrado de passagem e corrigido: o teste de tela da agenda do CRM (Sprint 11) marcava a atividade para "hoje" e falhava em **todo sábado e domingo**, porque a agenda mostra de segunda a sexta. O teste passou a usar o dia útil da semana.

## Retrospectiva

- **Manter**: usar a tela de verdade no editor, não uma cópia. A mesma `Linha` serve à ficha e ao Estúdio — não há duas versões da tela para divergir.
- **Melhorar**: arrastar e soltar só se prova no navegador. Os testes de unidade (jsdom) não têm o comportamento do arrasto nativo, e os três primeiros defeitos acima passaram por eles.
- **Ação**: todo recurso de interação por mouse (arrastar, soltar, clique em controle desabilitado) entra no roteiro de ponta a ponta da sprint em que nasce, como foi feito aqui.
