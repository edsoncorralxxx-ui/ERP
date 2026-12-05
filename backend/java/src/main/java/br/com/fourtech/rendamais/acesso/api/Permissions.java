package br.com.fourtech.rendamais.acesso.api;

/** Permissões por ação, conferidas no servidor em cada comando e consulta (ADR-005). */
public final class Permissions {
    public static final String COMPANY_READ = "company.read";
    public static final String COMPANY_UPDATE = "company.update";
    public static final String PARTNER_READ = "partner.read";
    public static final String PARTNER_CREATE = "partner.create";
    public static final String PARTNER_UPDATE = "partner.update";
    public static final String PARTNER_DEACTIVATE = "partner.deactivate";
    public static final String ITEM_READ = "item.read";
    public static final String ITEM_CREATE = "item.create";
    public static final String ITEM_UPDATE = "item.update";
    public static final String ITEM_DEACTIVATE = "item.deactivate";
    /** Manter unidades de medida e categorias de item (decisão do PO no planning da Sprint 3: só o Administrador). */
    public static final String CATALOG_ADMIN = "catalog.admin";
    public static final String PROPOSAL_READ = "proposal.read";
    public static final String PROPOSAL_CREATE = "proposal.create";
    public static final String PROPOSAL_UPDATE = "proposal.update";
    public static final String PROPOSAL_ISSUE = "proposal.issue";
    public static final String SALES_ORDER_READ = "sales_order.read";
    public static final String SALES_ORDER_CREATE = "sales_order.create";
    public static final String SALES_ORDER_UPDATE = "sales_order.update";
    public static final String SALES_ORDER_CONFIRM = "sales_order.confirm";
    public static final String SALES_ORDER_CANCEL = "sales_order.cancel";
    public static final String PROJECT_READ = "project.read";
    public static final String EQUIPMENT_READ = "equipment.read";
    public static final String EQUIPMENT_UPDATE = "equipment.update";
    public static final String FINANCIAL_TITLE_READ = "financial_title.read";
    /** Registrar título a pagar (RegisterPayableTitle, Sprint 8). */
    public static final String FINANCIAL_TITLE_CREATE = "financial_title.create";
    /** Registrar recebimento ou pagamento (PostSettlement). */
    public static final String FINANCIAL_TITLE_SETTLE = "financial_title.settle";
    /** Cancelar título a pagar manual sem pagamento (CancelTitle). */
    public static final String FINANCIAL_TITLE_CANCEL = "financial_title.cancel";
    /** Cadastrar, renomear e inativar categorias financeiras (PD-010). */
    public static final String FINANCIAL_CATEGORY_ADMIN = "financial_category.admin";
    /** Estornar recebimento ou pagamento (ReverseSettlement). */
    public static final String SETTLEMENT_REVERSE = "settlement.reverse";
    /** Transferir entre contas próprias e estornar a transferência (TransferBetweenAccounts, Sprint 9). */
    public static final String TRANSFER_POST = "transfer.post";
    /** Cadastrar e alterar contas financeiras (caixa e bancos). */
    public static final String BANK_ACCOUNT_ADMIN = "bank_account.admin";
    public static final String DOCUMENT_READ = "document.read";
    /** Registrar documento (RegisterDocument). */
    public static final String DOCUMENT_REGISTER = "document.register";
    /** Vincular documento a parcelas e desfazer vínculo (LinkDocumentToTitles, RemoveDocumentLink). */
    public static final String DOCUMENT_LINK = "document.link";
    public static final String DOCUMENT_CLASSIFY = "document.classify";
    public static final String DOCUMENT_CANCEL = "document.cancel";
    /** Ver o painel, a apuração, as obrigações, a classificação e os parâmetros fiscais (Sprints 7 e 12). */
    public static final String TAX_READ = "tax.read";
    /** Criar revisão dos parâmetros do Simples Nacional. */
    public static final String TAX_PARAMETER_ADMIN = "tax_parameter.admin";
    /** Calcular o DAS da competência (RecordTaxSimulation). */
    public static final String TAX_PERIOD_SIMULATE = "tax_period.simulate";
    /** Registrar a transmissão do PGDAS-D e informar o RBT12 (Sprint 12). */
    public static final String TAX_PERIOD_DECLARE = "tax_period.declare";
    /** Gerar a guia DAS, com o título a pagar (Sprint 12; era a conferência do contador). */
    public static final String TAX_DAS_ISSUE = "tax_das.issue";
    /** Concluir ou desfazer as etapas manuais do fechamento (Sprint 12). */
    public static final String TAX_PERIOD_CLOSE_STEP = "tax_period.close_step";
    public static final String TAX_PERIOD_CLOSE = "tax_period.close";
    /** Reabrir competência encerrada, com motivo. */
    public static final String TAX_PERIOD_REOPEN = "tax_period.reopen";
    /** Incluir, alterar e entregar obrigações fiscais e acessórias (Sprint 12). */
    public static final String TAX_OBLIGATION_UPDATE = "tax_obligation.update";
    /** Gravar a classificação fiscal dos itens (Sprint 12). */
    public static final String TAX_CLASSIFICATION_UPDATE = "tax_classification.update";
    /** Dados da empresa no Simples, limites, atividades, opção IBS/CBS e histórico de receita (Sprint 12). */
    public static final String TAX_PROFILE_ADMIN = "tax_profile.admin";
    /** Ver modelos de equipamento, BOMs, revisões e o custo planejado (Sprint 10). */
    public static final String BOM_READ = "bom.read";
    /** Cadastrar modelos e BOMs, editar a BOM e carregar a BOM do arquivo (só o Administrador). */
    public static final String BOM_UPDATE = "bom.update";
    /** Aplicar BOM ao equipamento, trocar a revisão e ajustar a BOM do equipamento (ApplyBomToProject). */
    public static final String PROJECT_BOM_APPLY = "project_bom.apply";
    /** Ver prospecções, interações e a agenda do CRM (Sprint 11). */
    public static final String LEAD_READ = "lead.read";
    /** Cadastrar prospecção e carregar a lista de prospecção (RegisterLead). */
    public static final String LEAD_CREATE = "lead.create";
    /** Alterar e descartar prospecção, registrar interação (RecordInteraction) e convertê-la em cliente. */
    public static final String LEAD_UPDATE = "lead.update";
    /** Ver oportunidades, o histórico de etapas e o funil de vendas. */
    public static final String OPPORTUNITY_READ = "opportunity.read";
    /** Abrir oportunidade (OpenOpportunity). */
    public static final String OPPORTUNITY_CREATE = "opportunity.create";
    /** Alterar, mudar de etapa, registrar interação e marcar a oportunidade como perdida. */
    public static final String OPPORTUNITY_UPDATE = "opportunity.update";
    /** Alterar nome e percentual de fechamento das etapas do funil. */
    public static final String CRM_STAGE_ADMIN = "crm_stage.admin";
    public static final String USER_ADMIN = "user.admin";
    /** Ver as tabelas auxiliares dos cadastros (marcas, bancos, condições e formas de pagamento, moedas, tipos de documento). */
    public static final String CATALOG_READ = "catalog.read";
    /** Ver colaboradores (Sprint 13). */
    public static final String EMPLOYEE_READ = "employee.read";
    /** Cadastrar, alterar e inativar colaboradores. */
    public static final String EMPLOYEE_ADMIN = "employee.admin";
    /** Ver depósitos, localizações e saldos de estoque (Sprint 13). */
    public static final String STOCK_READ = "stock.read";
    /** Manter depósitos, localizações e os saldos informados. */
    public static final String STOCK_ADMIN = "stock.admin";
    /** Ver calendários e feriados (Sprint 13). */
    public static final String CALENDAR_READ = "calendar.read";
    /** Manter calendários, feriados e jornada. */
    public static final String CALENDAR_ADMIN = "calendar.admin";
    /** Ver as tabelas de preço (Sprint 13). */
    public static final String PRICE_LIST_READ = "price_list.read";
    /** Manter tabelas de preço e os preços dos itens. */
    public static final String PRICE_LIST_ADMIN = "price_list.admin";
    /** Ver e baixar anexos (aba Documentos, Sprint 13). */
    public static final String ATTACHMENT_READ = "attachment.read";
    /** Anexar e remover arquivos. */
    public static final String ATTACHMENT_UPDATE = "attachment.update";
    /** Ver ordens de produção, etapas e apontamentos (Sprint 14). */
    public static final String PRODUCTION_ORDER_READ = "production_order.read";
    /** Abrir, alterar, suspender, retomar e cancelar ordem de produção (CreateProductionOrder). */
    public static final String PRODUCTION_ORDER_CREATE = "production_order.create";
    /** Liberar a ordem para a fábrica (ReleaseProductionOrder). */
    public static final String PRODUCTION_ORDER_RELEASE = "production_order.release";
    /** Apontar horas e concluir etapas (ReportProduction). */
    public static final String PRODUCTION_ENTRY_POST = "production_entry.post";
    /** Concluir a ordem de produção (CompleteProductionOrder). */
    public static final String PRODUCTION_ORDER_COMPLETE = "production_order.complete";
    /** Ver instalações, diário, despesas, pendências e aceite (Sprint 14). */
    public static final String INSTALLATION_READ = "installation.read";
    /** Programar, reprogramar e cancelar instalação (ScheduleInstallation). */
    public static final String INSTALLATION_SCHEDULE = "installation.schedule";
    /** Iniciar, registrar o diário, pendências e concluir a execução (RecordInstallationExecution). */
    public static final String INSTALLATION_RECORD = "installation.record";
    /** Registrar despesa da instalação (RecognizeInstallationExpense). */
    public static final String INSTALLATION_EXPENSE = "installation.expense";
    /** Confirmar o aceite do cliente (ConfirmAcceptance), que inicia a garantia. */
    public static final String ACCEPTANCE_CONFIRM = "acceptance.confirm";
    /** Ver chamados de assistência e planos de manutenção preventiva (Sprint 14). */
    public static final String SERVICE_TICKET_READ = "service_ticket.read";
    /** Abrir, alterar e cancelar chamado (OpenServiceTicket). */
    public static final String SERVICE_TICKET_CREATE = "service_ticket.create";
    /** Registrar atendimento e peças do chamado (RecordServiceExecution). */
    public static final String SERVICE_ORDER_EXECUTE = "service_order.execute";
    /** Encerrar chamado com a solução (CloseServiceTicket). */
    public static final String SERVICE_TICKET_CLOSE = "service_ticket.close";
    /** Cadastrar, revisar e inativar plano de manutenção preventiva (RevisePreventivePlan). */
    public static final String PREVENTIVE_PLAN_REVISE = "preventive_plan.revise";
    /** Gerar os chamados das preventivas que vencem (GeneratePreventiveOrders). */
    public static final String PREVENTIVE_PLAN_GENERATE = "preventive_plan.generate";
    /** Ver a distribuição de lucros: regras, execuções, painel e a política (Sprint 15). */
    public static final String DISTRIBUTION_READ = "distribution.read";
    /** Criar e revisar a regra: quem são os sócios e os percentuais (ReviseDistributionRule). */
    public static final String DISTRIBUTION_RULE_REVISE = "distribution_rule.revise";
    /** Simular, conferir e descartar a simulação (SimulateDistribution). */
    public static final String DISTRIBUTION_SIMULATE = "distribution.simulate";
    /** Confirmar a distribuição, gerando os títulos a pagar, e cancelá-la (ConfirmDistribution). */
    public static final String DISTRIBUTION_CONFIRM = "distribution.confirm";
    /** Registrar ajuste numa distribuição confirmada (AdjustDistribution). */
    public static final String DISTRIBUTION_ADJUST = "distribution.adjust";
    /** Mudar a política de distribuição: retenção da Lei 15.270/2025, presunção e escrituração. */
    public static final String DISTRIBUTION_POLICY_ADMIN = "distribution_policy.admin";

    private Permissions() { }

    // Estúdio (Sprint 16): editar a definição das telas e publicá-la. Ler a definição publicada não exige permissão:
    // toda ficha precisa dela para se desenhar.
    /** Abrir o Estúdio e editar o rascunho de uma tela. */
    public static final String FORM_DEFINITION_EDIT = "form_definition.edit";
    /** Publicar o rascunho (passa a valer em todas as fichas) e restaurar revisões. */
    public static final String FORM_DEFINITION_PUBLISH = "form_definition.publish";
}
