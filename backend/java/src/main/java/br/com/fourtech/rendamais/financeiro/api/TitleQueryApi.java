package br.com.fourtech.rendamais.financeiro.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Consulta pública de títulos pela origem ou pelo id (porta {@code TitleQueryApi} do B01). */
public interface TitleQueryApi {

    /**
     * {@code status}: OPEN, PARTIAL, SETTLED, RENEGOTIATED ou CANCELLED; saldo em centavos. {@code direction}:
     * RECEIVABLE ou PAYABLE.
     */
    record TitleView(UUID id, String code, String originId, String label, LocalDate dueDate, String competence,
                     long originalCents, long receivedCents, long balanceCents, String status, String direction,
                     UUID counterpartyId, UUID projectId) { }

    List<TitleView> byOrigin(String originType, List<String> originIds);

    /** Títulos pelos ids, na ordem de vencimento; ids inexistentes ficam de fora. Lê na transação do chamador. */
    List<TitleView> byIds(List<UUID> ids);

    /** Data do último pagamento ou recebimento não estornado de cada título (títulos sem nenhum ficam de fora). */
    java.util.Map<UUID, LocalDate> lastSettlementDates(List<UUID> ids);

    /** Títulos a receber do parceiro, não cancelados, na ordem de vencimento. */
    List<TitleView> activeReceivablesOf(UUID counterpartyId);

    /**
     * Soma dos títulos a pagar não cancelados por competência, para o resultado do período (Sprint 15):
     * {@code byCompetence} tem a competência (AAAA-MM) e o total em centavos, e {@code byCategory} o total por
     * categoria dentro do intervalo. As categorias de {@code excludedCategories} ficam fora das duas somas — a
     * distribuição de lucros e o IRRF retido não são despesa da empresa.
     */
    record PayableTotals(java.util.Map<java.time.YearMonth, Long> byCompetence, java.util.Map<String, Long> byCategory) { }

    PayableTotals payableTotals(java.time.YearMonth from, java.time.YearMonth to, List<String> excludedCategories);

    /** Soma dos títulos a pagar não cancelados de uma origem e competência (ex.: o DAS do mês). */
    long payablesByOrigin(String originType, java.time.YearMonth from, java.time.YearMonth to);
}
