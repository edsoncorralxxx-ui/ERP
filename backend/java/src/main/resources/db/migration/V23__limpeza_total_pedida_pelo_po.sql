-- Sprint 14: limpeza total do banco pedida pelo PO em 03/12/2026 ("limpe todo o banco de dados", inclusive usuários).
--
-- A migração só registra a tarefa; quem apaga é o servidor ao iniciar (plataforma.manutencao.LimpezaTotal), uma única
-- vez, numa transação: todos os dados de negócio, os usuários e as sessões. Ficam os dados da empresa e as tabelas de
-- parâmetros (etapas do funil, parâmetros e modelos fiscais, categorias financeiras, tabelas auxiliares); voltam os
-- registros de sistema (demo/base-sistema.sql). O primeiro administrador é criado de novo por RENDA_BOOTSTRAP_ADMIN_USER
-- e RENDA_BOOTSTRAP_ADMIN_PASSWORD.
--
-- Banco recém-criado (sem nenhum usuário) não tem o que limpar: a tarefa já nasce concluída.
create table maintenance_task (
    code         varchar(60)  primary key,
    description  varchar(300) not null,
    requested_at timestamptz  not null,
    done_at      timestamptz
);

insert into maintenance_task (code, description, requested_at, done_at)
select 'LIMPEZA_TOTAL_2026_12', 'Limpeza total do banco, inclusive usuários (pedido do PO em 03/12/2026)', now(),
       case when exists (select 1 from app_user) then null else now() end;
