-- Sprint 14: produção e instalação (B09) e pós-venda (B11), pelo equipamento com identidade própria.
--
-- Ordem de produção (OF-000001): uma por equipamento enquanto não cancelada, com as etapas de fabricação e os
-- apontamentos de horas. Instalação (IN-000001): uma por equipamento enquanto não cancelada, com o diário de execução,
-- as despesas, as pendências e o aceite real do cliente, que dá a data de aceite e o início da garantia do equipamento
-- (PD-015). Chamado de assistência (CH-000001): corretivo ou preventivo, com atendimentos e peças. Plano de manutenção
-- preventiva (PM-00001): por equipamento, versionado; cada data programada gera no máximo um chamado.

-- Equipamento: data em que a produção foi concluída e prazo da garantia em meses (do aceite).
alter table equipment add column produced_on date;
alter table equipment add column warranty_months integer check (warranty_months between 0 and 120);

-- Ordens de produção ------------------------------------------------------------------------------------------------

create sequence production_order_code_seq;

create table production_order (
    id             uuid primary key,
    code           varchar(20)   not null unique,
    equipment_id   uuid          not null references equipment (id),
    project_id     uuid          not null references project (id),
    executor       varchar(10)   not null check (executor in ('PROPRIO', 'TERCEIRO')),
    supplier_id    uuid references partner (id),
    responsible    varchar(120),
    planned_start  date          not null,
    planned_end    date          not null,
    bom_label      varchar(260),
    status         varchar(12)   not null check (status in ('PLANEJADA', 'LIBERADA', 'EM_PRODUCAO', 'SUSPENSA', 'CONCLUIDA', 'CANCELADA')),
    released_on    date,
    started_on     date,
    completed_on   date,
    cancelled_on   date,
    status_reason  varchar(500),
    notes          varchar(1000),
    version        bigint        not null check (version >= 1),
    created_at     timestamptz   not null,
    created_by     varchar(100)  not null,
    updated_at     timestamptz,
    updated_by     varchar(100),
    check (planned_end >= planned_start),
    check (executor = 'PROPRIO' or supplier_id is not null)
);

-- Uma ordem viva por equipamento: a cancelada não conta.
create unique index production_order_equipment on production_order (equipment_id) where status <> 'CANCELADA';
create index production_order_project on production_order (project_id);

create table production_step (
    id           uuid primary key,
    order_id     uuid         not null references production_order (id) on delete cascade,
    position     integer      not null check (position >= 1),
    name         varchar(80)  not null,
    status       varchar(12)  not null check (status in ('PENDENTE', 'EM_ANDAMENTO', 'CONCLUIDA')),
    completed_on date,
    completed_by varchar(100),
    unique (order_id, position)
);

create table production_entry (
    id         uuid primary key,
    order_id   uuid          not null references production_order (id) on delete cascade,
    position   integer       not null,
    work_date  date          not null,
    worker     varchar(120)  not null,
    hours      numeric(7, 2) not null check (hours > 0 and hours <= 24),
    losses     varchar(300),
    notes      varchar(500),
    created_at timestamptz   not null,
    created_by varchar(100)  not null
);

create index production_entry_order on production_entry (order_id, work_date);

-- Instalações -------------------------------------------------------------------------------------------------------

create sequence installation_code_seq;

create table installation (
    id                  uuid primary key,
    code                varchar(20)   not null unique,
    equipment_id        uuid          not null references equipment (id),
    project_id          uuid          not null references project (id),
    planned_start       date          not null,
    planned_end         date          not null,
    team                varchar(500)  not null,
    status              varchar(12)   not null check (status in ('PROGRAMADA', 'EM_ANDAMENTO', 'CONCLUIDA', 'ACEITA', 'CANCELADA')),
    started_on          date,
    completed_on        date,
    accepted_on         date,
    accepted_by         varchar(120),
    acceptance_evidence varchar(500),
    warranty_months     integer check (warranty_months between 0 and 120),
    status_reason       varchar(500),
    notes               varchar(1000),
    version             bigint        not null check (version >= 1),
    created_at          timestamptz   not null,
    created_by          varchar(100)  not null,
    updated_at          timestamptz,
    updated_by          varchar(100),
    check (planned_end >= planned_start)
);

create unique index installation_equipment on installation (equipment_id) where status <> 'CANCELADA';
create index installation_project on installation (project_id);

create table installation_log (
    id              uuid primary key,
    installation_id uuid          not null references installation (id) on delete cascade,
    work_date       date          not null,
    stage           varchar(16)   not null check (stage in ('MECANICA', 'ELETRICA', 'COMISSIONAMENTO', 'TREINAMENTO', 'OUTRO')),
    hours           numeric(7, 2) not null check (hours > 0 and hours <= 24),
    team            varchar(300),
    description     varchar(1000) not null,
    created_at      timestamptz   not null,
    created_by      varchar(100)  not null
);

create table installation_expense (
    id              uuid primary key,
    installation_id uuid          not null references installation (id) on delete cascade,
    expense_date    date          not null,
    category        varchar(20)   not null check (category in ('HOSPEDAGEM', 'ALIMENTACAO', 'COMBUSTIVEL', 'PASSAGEM', 'PEDAGIO',
                                                               'MATERIAL', 'OUTROS')),
    description     varchar(300)  not null,
    amount_cents    bigint        not null check (amount_cents > 0),
    receipt         varchar(120),
    created_at      timestamptz   not null,
    created_by      varchar(100)  not null
);

create table installation_pending (
    id              uuid primary key,
    installation_id uuid          not null references installation (id) on delete cascade,
    description     varchar(300)  not null,
    responsible     varchar(120),
    due_date        date,
    resolved_on     date,
    resolved_by     varchar(100),
    created_at      timestamptz   not null,
    created_by      varchar(100)  not null
);

-- Pós-venda ---------------------------------------------------------------------------------------------------------

create sequence preventive_plan_code_seq;

create table preventive_plan (
    id            uuid primary key,
    code          varchar(20)   not null unique,
    equipment_id  uuid          not null references equipment (id),
    description   varchar(300)  not null,
    interval_days integer       not null check (interval_days between 1 and 3650),
    next_due      date          not null,
    last_done     date,
    revision      integer       not null check (revision >= 1),
    status        varchar(10)   not null check (status in ('ATIVO', 'INATIVO')),
    version       bigint        not null check (version >= 1),
    created_at    timestamptz   not null,
    created_by    varchar(100)  not null,
    updated_at    timestamptz,
    updated_by    varchar(100)
);

create sequence service_ticket_code_seq;

create table service_ticket (
    id                uuid primary key,
    code              varchar(20)   not null unique,
    equipment_id      uuid          not null references equipment (id),
    customer_id       uuid          not null references partner (id),
    kind              varchar(10)   not null check (kind in ('CORRETIVO', 'PREVENTIVO')),
    channel           varchar(10)   not null check (channel in ('TELEFONE', 'EMAIL', 'WHATSAPP', 'VISITA', 'SISTEMA', 'OUTRO')),
    contact_name      varchar(120),
    symptom           varchar(1000) not null,
    priority          varchar(8)    not null check (priority in ('BAIXA', 'MEDIA', 'ALTA', 'CRITICA')),
    warranty          varchar(14)   not null check (warranty in ('EM_GARANTIA', 'FORA_GARANTIA', 'A_AVALIAR')),
    opened_on         date          not null,
    due_date          date          not null,
    responsible       varchar(120),
    status            varchar(16)   not null check (status in ('ABERTO', 'EM_ATENDIMENTO', 'ENCERRADO', 'CANCELADO')),
    failure_code      varchar(16) check (failure_code in ('MECANICA', 'ELETRICA', 'AUTOMACAO', 'OPERACAO', 'INSTALACAO', 'SEM_FALHA', 'OUTRO')),
    solution          varchar(1000),
    closed_on         date,
    status_reason     varchar(500),
    plan_id           uuid references preventive_plan (id),
    plan_revision     integer,
    plan_due          date,
    version           bigint        not null check (version >= 1),
    created_at        timestamptz   not null,
    created_by        varchar(100)  not null,
    updated_at        timestamptz,
    updated_by        varchar(100),
    check (due_date >= opened_on)
);

-- Chave da preventiva (plano, revisão, data programada): gerar de novo não cria outro chamado.
create unique index service_ticket_preventive on service_ticket (plan_id, plan_revision, plan_due) where plan_id is not null;
create index service_ticket_equipment on service_ticket (equipment_id);

create table service_visit (
    id         uuid primary key,
    ticket_id  uuid          not null references service_ticket (id) on delete cascade,
    visit_date date          not null,
    technician varchar(120)  not null,
    mode       varchar(10)   not null check (mode in ('REMOTO', 'PRESENCIAL')),
    hours      numeric(7, 2) not null check (hours > 0 and hours <= 24),
    description varchar(1000) not null,
    created_at timestamptz   not null,
    created_by varchar(100)  not null
);

create table service_part (
    id          uuid primary key,
    ticket_id   uuid           not null references service_ticket (id) on delete cascade,
    item_id     uuid references item (id),
    description varchar(200)   not null,
    quantity    numeric(14, 3) not null check (quantity > 0),
    under_warranty boolean     not null,
    created_at  timestamptz    not null,
    created_by  varchar(100)   not null
);
