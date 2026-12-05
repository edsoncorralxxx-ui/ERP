-- Sprint 16 — Estúdio: o editor de telas (decisões do PO na conversa de 05/12/2026).
--
-- A definição de uma tela é um contrato versionado (FormDefinition, docs/backend/05-motor-dados-analise-decisao.md):
-- os campos do sistema que a empresa renomeia ou esconde, os campos personalizados e os botões com funções
-- predeterminadas. O Estúdio NUNCA cria tabela nem coluna em tempo de execução: as migrações continuam a única
-- autoridade do esquema, e o valor de um campo personalizado fica na coluna profile (jsonb) do próprio registro, com a
-- chave começada por "x_" (kernel.Ficha). Assim nenhuma personalização contorna as regras do domínio Java.

-- Uma tela tem no máximo um rascunho (o que o Estúdio edita) e uma publicada (o que as fichas usam). Publicar o
-- rascunho aposenta a publicada anterior, que fica como SUBSTITUIDA para consulta e para restaurar.
create table form_definition (
    id            uuid primary key,
    form_key      varchar(40)  not null,
    revision      integer      not null check (revision >= 1),
    status        varchar(12)  not null check (status in ('RASCUNHO', 'PUBLICADA', 'SUBSTITUIDA')),
    notes         varchar(500),
    based_on      integer,
    published_at  timestamptz,
    published_by  varchar(100),
    version       bigint       not null check (version >= 1),
    created_at    timestamptz  not null,
    created_by    varchar(100) not null,
    updated_at    timestamptz,
    updated_by    varchar(100),
    unique (form_key, revision),
    constraint form_definition_publicada_tem_data check (status = 'RASCUNHO' or published_at is not null)
);
create unique index form_definition_um_rascunho on form_definition (form_key) where status = 'RASCUNHO';
create unique index form_definition_uma_publicada on form_definition (form_key) where status = 'PUBLICADA';

-- Elementos da definição: campos (do sistema ou personalizados) e botões. O campo do sistema só muda rótulo e
-- visibilidade; o tipo e a validação dele continuam no domínio Java. O personalizado traz o tipo e os limites.
create table form_element (
    id             uuid primary key,
    definition_id  uuid         not null references form_definition (id) on delete cascade,
    kind           varchar(6)   not null check (kind in ('CAMPO', 'BOTAO')),
    origin         varchar(14)  not null check (origin in ('SISTEMA', 'PERSONALIZADO')),
    element_key    varchar(60)  not null,
    label          varchar(60),
    hidden         boolean      not null default false,
    position       integer      not null check (position >= 0),
    section        varchar(40),
    field_type     varchar(10)  check (field_type in ('TEXTO', 'INTEIRO', 'DECIMAL', 'DINHEIRO', 'DATA', 'SIM_NAO', 'LISTA', 'EMAIL')),
    required       boolean      not null default false,
    max_length     integer      check (max_length between 1 and 2000),
    min_value      numeric(18, 6),
    max_value      numeric(18, 6),
    decimals       integer      check (decimals between 0 and 6),
    options        jsonb,
    hint           varchar(200),
    action         varchar(20)  check (action in ('ABRIR_TELA', 'ABRIR_LISTA', 'ENVIAR_EMAIL')),
    target         varchar(60),
    source_field   varchar(60),
    unique (definition_id, kind, element_key),
    -- Personalizado tem chave própria e tipo; botão tem ação; campo do sistema não muda tipo.
    constraint form_element_chave_personalizada check (origin = 'SISTEMA' or kind = 'BOTAO' or element_key ~ '^x_[a-z0-9_]{1,40}$'),
    constraint form_element_campo_tipo check (kind <> 'CAMPO' or origin = 'SISTEMA' or field_type is not null),
    constraint form_element_sistema_sem_tipo check (origin = 'PERSONALIZADO' or field_type is null),
    constraint form_element_botao_acao check (kind <> 'BOTAO' or action is not null),
    constraint form_element_limites check (min_value is null or max_value is null or min_value <= max_value)
);
create index form_element_definicao on form_element (definition_id, kind, position);
