import type { ExpenseCategory, FailureCode, InstallationStage, InstallationStatus, LeadStage, OpportunityStatus, OrderStatus, ProductionStatus,
  ProjectStage, ProposalStatus, SituacaoDistribuicao, TicketChannel, TicketPriority, TicketStatus, TicketWarranty,
  TitleStatus } from '../../api/types';

/** Selos de situação (componente Selo de status): sempre com a palavra, nunca só a cor. */
const selo = (classe: string, texto: string) => <span className={`rp-badge${classe ? ` rp-badge--${classe}` : ''}`}>{texto}</span>;

export const PROPOSTA: Record<ProposalStatus, string> = { ABERTA: 'Aberta', GANHA: 'Ganha', PERDIDA: 'Perdida' };
export const seloProposta = (s: ProposalStatus) => selo(s === 'ABERTA' ? 'aberto' : s === 'GANHA' ? 'aprovado' : 'cancelado', PROPOSTA[s]);

export const REVISAO = { RASCUNHO: 'Rascunho', EMITIDA: 'Emitida' } as const;
export const seloRevisao = (s: 'RASCUNHO' | 'EMITIDA') => selo(s === 'RASCUNHO' ? '' : 'fechado', REVISAO[s]);

export const PEDIDO: Record<OrderStatus, string> = {
  DRAFT: 'Rascunho', CONFIRMED: 'Confirmado', IN_EXECUTION: 'Em execução', COMPLETED: 'Concluído', CANCELLED: 'Cancelado',
};
export const seloPedido = (s: OrderStatus) =>
  selo(s === 'DRAFT' ? '' : s === 'CANCELLED' ? 'cancelado' : s === 'COMPLETED' ? 'fechado' : s === 'IN_EXECUTION' ? 'pendente' : 'aprovado', PEDIDO[s]);

export const ESTAGIO: Record<ProjectStage, string> = {
  PLANEJADO: 'Planejado', ENGENHARIA: 'Engenharia', SUPRIMENTOS: 'Suprimentos', PRODUCAO: 'Produção', INSTALACAO: 'Instalação',
  ACEITO: 'Aceito', ENCERRADO: 'Encerrado',
};
export const seloEstagio = (s: ProjectStage) => selo(s === 'ENCERRADO' ? 'cancelado' : s === 'ACEITO' ? 'aprovado' : s === 'PLANEJADO' ? 'aberto' : 'pendente', ESTAGIO[s]);

export const TITULO: Record<TitleStatus, string> = { OPEN: 'Em aberto', PARTIAL: 'Parcial', SETTLED: 'Liquidado', RENEGOTIATED: 'Renegociado', CANCELLED: 'Cancelado' };
export const seloTitulo = (s: TitleStatus) => selo(s === 'OPEN' ? 'aberto' : s === 'PARTIAL' ? 'pendente' : s === 'SETTLED' ? 'aprovado' : s === 'CANCELLED' ? 'cancelado' : 'fechado', TITULO[s]);

export const seloEquipamento = (s: 'ATIVO' | 'CANCELADO') => selo(s === 'ATIVO' ? 'aprovado' : 'cancelado', s === 'ATIVO' ? 'Ativo' : 'Cancelado');

export const ETAPA_PROSPECCAO: Record<LeadStage, string> = { IDENTIFICADO: 'Identificado', CONTATADO: 'Contatado', INTERESSADO: 'Interessado', DESCARTADO: 'Descartado' };
export const seloProspeccao = (s: LeadStage) =>
  selo(s === 'IDENTIFICADO' ? '' : s === 'CONTATADO' ? 'aberto' : s === 'INTERESSADO' ? 'pendente' : 'cancelado', ETAPA_PROSPECCAO[s]);

export const OPORTUNIDADE: Record<OpportunityStatus, string> = { ABERTA: 'Aberta', GANHA: 'Ganha', PERDIDA: 'Perdida' };
export const seloOportunidade = (s: OpportunityStatus) => selo(s === 'ABERTA' ? 'aberto' : s === 'GANHA' ? 'aprovado' : 'cancelado', OPORTUNIDADE[s]);

// ───────────── Sprint 14: produção, instalação e pós-venda ─────────────

export const SITUACAO_ORDEM: Record<ProductionStatus, string> = {
  PLANEJADA: 'Planejada', LIBERADA: 'Liberada', EM_PRODUCAO: 'Em produção', SUSPENSA: 'Suspensa', CONCLUIDA: 'Concluída',
  CANCELADA: 'Cancelada',
};
/** Ordem aberta com o término previsto vencido aparece como Atrasada, calculado pela data. */
export const seloOrdem = (o: { status: ProductionStatus; late: boolean }) =>
  o.late
    ? selo('cancelado', 'Atrasada')
    : selo(o.status === 'PLANEJADA' ? '' : o.status === 'LIBERADA' ? 'aberto' : o.status === 'EM_PRODUCAO' ? 'pendente'
        : o.status === 'SUSPENSA' ? 'cancelado' : o.status === 'CONCLUIDA' ? 'aprovado' : 'cancelado', SITUACAO_ORDEM[o.status]);

export const SITUACAO_ETAPA = { PENDENTE: 'Pendente', EM_ANDAMENTO: 'Em andamento', CONCLUIDA: 'Concluída' } as const;
export const seloEtapa = (s: 'PENDENTE' | 'EM_ANDAMENTO' | 'CONCLUIDA') =>
  selo(s === 'PENDENTE' ? '' : s === 'EM_ANDAMENTO' ? 'pendente' : 'aprovado', SITUACAO_ETAPA[s]);

export const SITUACAO_INSTALACAO: Record<InstallationStatus, string> = {
  PROGRAMADA: 'Programada', EM_ANDAMENTO: 'Em instalação', CONCLUIDA: 'Aguardando aceite', ACEITA: 'Aceita', CANCELADA: 'Cancelada',
};
export const seloInstalacao = (i: { status: InstallationStatus; late: boolean }) =>
  i.late
    ? selo('cancelado', 'Atrasada')
    : selo(i.status === 'PROGRAMADA' ? 'aberto' : i.status === 'EM_ANDAMENTO' ? 'pendente' : i.status === 'CONCLUIDA' ? 'pendente'
        : i.status === 'ACEITA' ? 'aprovado' : 'cancelado', SITUACAO_INSTALACAO[i.status]);

export const ETAPA_INSTALACAO: Record<InstallationStage, string> = {
  MECANICA: 'Mecânica', ELETRICA: 'Elétrica', COMISSIONAMENTO: 'Comissionamento', TREINAMENTO: 'Treinamento', OUTRO: 'Outro',
};

export const CATEGORIA_DESPESA: Record<ExpenseCategory, string> = {
  HOSPEDAGEM: 'Hospedagem', ALIMENTACAO: 'Alimentação', COMBUSTIVEL: 'Combustível', PASSAGEM: 'Passagem', PEDAGIO: 'Pedágio',
  MATERIAL: 'Material', OUTROS: 'Outros',
};

export const SITUACAO_CHAMADO: Record<TicketStatus, string> = {
  ABERTO: 'Aberto', EM_ATENDIMENTO: 'Em atendimento', ENCERRADO: 'Encerrado', CANCELADO: 'Cancelado',
};
/** Chamado aberto com o prazo de atendimento vencido aparece como Atrasado. */
export const seloChamado = (t: { status: TicketStatus; late: boolean }) =>
  t.late
    ? selo('cancelado', 'Atrasado')
    : selo(t.status === 'ABERTO' ? 'aberto' : t.status === 'EM_ATENDIMENTO' ? 'pendente' : t.status === 'ENCERRADO' ? 'aprovado' : 'cancelado',
        SITUACAO_CHAMADO[t.status]);

export const PRIORIDADE: Record<TicketPriority, string> = { BAIXA: 'Baixa', MEDIA: 'Média', ALTA: 'Alta', CRITICA: 'Crítica' };
export const seloPrioridade = (p: TicketPriority) =>
  selo(p === 'CRITICA' ? 'cancelado' : p === 'ALTA' ? 'pendente' : p === 'MEDIA' ? 'aberto' : '', PRIORIDADE[p]);

export const GARANTIA: Record<TicketWarranty, string> = {
  EM_GARANTIA: 'Em garantia', FORA_GARANTIA: 'Fora da garantia', A_AVALIAR: 'A avaliar',
};
export const seloGarantia = (g: TicketWarranty) =>
  selo(g === 'EM_GARANTIA' ? 'aprovado' : g === 'FORA_GARANTIA' ? '' : 'pendente', GARANTIA[g]);

export const CAUSA: Record<FailureCode, string> = {
  MECANICA: 'Mecânica', ELETRICA: 'Elétrica', AUTOMACAO: 'Automação', OPERACAO: 'Operação', INSTALACAO: 'Instalação',
  SEM_FALHA: 'Sem falha', OUTRO: 'Outro',
};

export const CANAL: Record<TicketChannel, string> = {
  TELEFONE: 'Telefone', EMAIL: 'E-mail', WHATSAPP: 'WhatsApp', VISITA: 'Visita', SISTEMA: 'Sistema', OUTRO: 'Outro',
};

// ───────────── Sprint 15: distribuição de lucros ─────────────

export const SITUACAO_DISTRIBUICAO: Record<SituacaoDistribuicao, string> = {
  SIMULADA: 'Simulada', CONFERIDA: 'Conferida', CONFIRMADA: 'Confirmada', CANCELADA: 'Cancelada',
};
export const seloDistribuicao = (s: SituacaoDistribuicao) =>
  selo(s === 'SIMULADA' ? '' : s === 'CONFERIDA' ? 'pendente' : s === 'CONFIRMADA' ? 'aprovado' : 'cancelado', SITUACAO_DISTRIBUICAO[s]);

export const BASE_DISTRIBUICAO = { RESULTADO: 'Resultado', FATURAMENTO: 'Faturamento', RECEBIMENTO: 'Recebimento' } as const;
