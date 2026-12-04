-- Sprint 15: repasses (B10) — distribuição de lucros aos sócios.
--
-- O B01 já previa o módulo: regra versionada com beneficiários e percentuais, simulação que não cria obrigação,
-- confirmação que congela a memória e gera títulos a pagar, e ajustes (PD-012). Aqui a regra é a distribuição de
-- lucros da Fourtech aos sócios, com a base RESULTADO.

-- Sócio é um papel do parceiro, como cliente, fornecedor e transportadora: reaproveita CPF/CNPJ, endereços, contatos
-- e dados de pagamento, e o título a pagar já aponta para o parceiro como beneficiário.
alter table partner_role drop constraint partner_role_role_check;
alter table partner_role add constraint partner_role_role_check
    check (role in ('CLIENTE', 'FORNECEDOR', 'TRANSPORTADORA', 'SOCIO'));

-- Código do sócio: S0001, como C00001 do cliente e T0001 da transportadora.
create sequence socio_code_seq;

-- Categorias de sistema dos títulos gerados pela distribuição. Não são despesa da empresa (o lucro distribuído sai do
-- resultado já apurado, e o IRRF é retido do sócio): o cálculo do resultado exclui as duas.
insert into financial_category (id, code, name, direction, status, system, version, created_at, created_by) values
    (gen_random_uuid(), 'DISTRIBUICAO_LUCROS', 'Distribuição de lucros aos sócios', 'DESPESA', 'ATIVO', true, 1, now(), 'sistema'),
    (gen_random_uuid(), 'IRRF_LUCROS',         'IRRF sobre lucros distribuídos',    'DESPESA', 'ATIVO', true, 1, now(), 'sistema');

-- Política de distribuição (uma linha, versionada como o perfil fiscal): o que a lei manda e o que está em disputa
-- fica aqui, com data de vigência, em vez de escondido no código.
create table distribution_policy (
    id                        integer      primary key default 1 check (id = 1),
    -- Lei 15.270/2025: 10% retidos quando o pagamento a uma mesma pessoa física passa de R$ 50 mil no mês. A aplicação
    -- ao Simples Nacional está em disputa (ADI 7.917); por decisão do PO em 04/12/2026, o padrão é reter.
    withholding_enabled       boolean      not null default true,
    withholding_percent       numeric(5, 2) not null default 10.00 check (withholding_percent >= 0 and withholding_percent <= 100),
    withholding_threshold_cents bigint     not null default 5000000 check (withholding_threshold_cents >= 0),
    withholding_darf_code     varchar(10)  not null default '1841',
    -- Dia do mês seguinte em que o DARF vence.
    withholding_due_day       integer      not null default 20 check (withholding_due_day between 1 and 28),
    -- Limite de isenção do art. 14 da LC 123/2006: presunção do lucro presumido (art. 15 da Lei 9.249/1995) sobre a
    -- receita, menos o devido no Simples no período.
    presumption_goods_percent   numeric(5, 2) not null default 8.00 check (presumption_goods_percent > 0),
    presumption_services_percent numeric(5, 2) not null default 32.00 check (presumption_services_percent > 0),
    -- O que subtrair da presunção: o DAS inteiro (conservador) ou só a parcela de IRPJ. Divergência entre contadores.
    exempt_deduction          varchar(10)  not null default 'DAS_TOTAL' check (exempt_deduction in ('DAS_TOTAL', 'IRPJ')),
    -- Com escrituração contábil, o §2º do art. 14 afasta o teto: o aviso da tela muda de tom.
    bookkeeping               boolean      not null default false,
    notes                     varchar(1000),
    version                   bigint       not null default 1 check (version >= 1),
    updated_at                timestamptz,
    updated_by                varchar(100)
);

insert into distribution_policy (id) values (1);

-- Regra de distribuição: quem recebe e quanto, versionada. A revisão vigente é a de maior data de vigência já começada.
create sequence distribution_rule_code_seq;

create table distribution_rule (
    id         uuid         primary key,
    code       varchar(20)  not null unique,
    name       varchar(200) not null,
    base       varchar(12)  not null check (base in ('RESULTADO', 'FATURAMENTO', 'RECEBIMENTO')),
    status     varchar(10)  not null check (status in ('ATIVO', 'INATIVO')),
    version    bigint       not null check (version >= 1),
    created_at timestamptz  not null,
    created_by varchar(100) not null,
    updated_at timestamptz,
    updated_by varchar(100)
);

create unique index distribution_rule_name on distribution_rule (lower(name));

create table distribution_rule_revision (
    id              uuid         primary key,
    rule_id         uuid         not null references distribution_rule (id),
    revision        integer      not null check (revision >= 1),
    valid_from      date         not null,
    -- Parte que fica na empresa (reserva interna de caixa): não é paga a ninguém.
    reserve_percent numeric(7, 4) not null default 0 check (reserve_percent >= 0 and reserve_percent <= 100),
    notes           varchar(1000),
    created_at      timestamptz  not null,
    created_by      varchar(100) not null,
    unique (rule_id, revision)
);

create table distribution_rule_line (
    id          uuid          primary key,
    revision_id uuid          not null references distribution_rule_revision (id) on delete cascade,
    partner_id  uuid          not null references partner (id),
    percent     numeric(7, 4) not null check (percent > 0 and percent <= 100),
    position    integer       not null,
    unique (revision_id, partner_id)
);

-- Execução da distribuição: simulada, conferida, confirmada (gera os títulos) ou cancelada.
create sequence distribution_run_code_seq;

create table distribution_run (
    id                 uuid         primary key,
    code               varchar(20)  not null unique,
    rule_id            uuid         not null references distribution_rule (id),
    revision_id        uuid         not null references distribution_rule_revision (id),
    competence         date         not null check (extract(day from competence) = 1),
    base               varchar(12)  not null,
    -- Valor que a empresa decidiu distribuir nesta execução, e de onde ele saiu.
    base_cents         bigint       not null check (base_cents >= 0),
    available_cents    bigint       not null,
    exempt_limit_cents bigint       not null,
    reserve_cents      bigint       not null default 0 check (reserve_cents >= 0),
    gross_cents        bigint       not null default 0 check (gross_cents >= 0),
    withholding_cents  bigint       not null default 0 check (withholding_cents >= 0),
    net_cents          bigint       not null default 0 check (net_cents >= 0),
    -- Quanto do valor distribuído passou do limite de isenção (art. 14 da LC 123): informativo, nunca bloqueia.
    taxable_cents      bigint       not null default 0 check (taxable_cents >= 0),
    status             varchar(12)  not null check (status in ('SIMULADA', 'CONFERIDA', 'CONFIRMADA', 'CANCELADA')),
    -- Memória congelada na confirmação: receita, despesas, presunção, DAS e os parâmetros usados.
    memory             jsonb,
    policy_version     bigint,
    confirmed_on       date,
    cancelled_on       date,
    status_reason      varchar(500),
    notes              varchar(1000),
    withholding_title_id uuid,
    version            bigint       not null check (version >= 1),
    created_at         timestamptz  not null,
    created_by         varchar(100) not null,
    updated_at         timestamptz,
    updated_by         varchar(100)
);

create index distribution_run_competence on distribution_run (competence);

-- Uma execução confirmada por competência e regra: evita distribuir o mesmo lucro duas vezes por engano.
create unique index distribution_run_confirmada on distribution_run (rule_id, competence)
    where status in ('CONFERIDA', 'CONFIRMADA');

create table distribution_run_line (
    id                uuid          primary key,
    run_id            uuid          not null references distribution_run (id) on delete cascade,
    partner_id        uuid          not null references partner (id),
    percent           numeric(7, 4) not null check (percent >= 0),
    gross_cents       bigint        not null check (gross_cents >= 0),
    withholding_cents bigint        not null default 0 check (withholding_cents >= 0),
    net_cents         bigint        not null check (net_cents >= 0),
    -- Quanto este sócio já tinha recebido no mês antes desta execução: é o que decide a retenção dos R$ 50 mil.
    month_before_cents bigint       not null default 0,
    title_id          uuid,
    position          integer       not null,
    unique (run_id, partner_id)
);

-- Ajuste de uma execução confirmada (AdjustDistribution): fica como registro próprio, sem apagar a execução.
create sequence distribution_adjustment_code_seq;

create table distribution_adjustment (
    id          uuid         primary key,
    code        varchar(20)  not null unique,
    run_id      uuid         not null references distribution_run (id),
    partner_id  uuid         references partner (id),
    delta_cents bigint       not null,
    reason      varchar(500) not null,
    created_at  timestamptz  not null,
    created_by  varchar(100) not null
);
