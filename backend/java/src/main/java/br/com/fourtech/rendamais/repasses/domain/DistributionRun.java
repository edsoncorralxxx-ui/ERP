package br.com.fourtech.rendamais.repasses.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Execução da distribuição (conceito REPASSE do B01): o rateio de um valor por uma revisão da regra, numa competência.
 *
 * <p>Situações: <b>Simulada</b> (não cria obrigação nenhuma — pode ser apagada e refeita à vontade), <b>Conferida</b>
 * (o valor foi aceito e a execução segura a competência contra outra execução), <b>Confirmada</b> (a memória é
 * congelada e os títulos a pagar existem) e <b>Cancelada</b> (com motivo; os títulos em aberto são cancelados).
 *
 * <p>O rateio distribui centavos: o resíduo da divisão vai para a <b>primeira</b> linha, como já se faz nas parcelas do
 * pedido (premissa B01 de PD-002), para a soma das linhas fechar com o valor distribuído.
 */
public record DistributionRun(UUID id, String code, UUID ruleId, UUID revisionId, YearMonth competence, DistributionRule.Base base,
                              long baseCents, long availableCents, long exemptLimitCents, long reserveCents, long grossCents,
                              long withholdingCents, long netCents, long taxableCents, Status status, Map<String, Object> memory,
                              Long policyVersion, LocalDate confirmedOn, LocalDate cancelledOn, String statusReason, String notes,
                              UUID withholdingTitleId, List<Line> lines, long version, Instant createdAt, String createdBy,
                              Instant updatedAt, String updatedBy) {

    public enum Status { SIMULADA, CONFERIDA, CONFIRMADA, CANCELADA }

    /** Linha do rateio: o sócio, o percentual, o bruto, o IRRF retido e o líquido que ele recebe. */
    public record Line(UUID id, UUID partnerId, BigDecimal percent, long grossCents, long withholdingCents, long netCents,
                       long monthBeforeCents, UUID titleId, int position) { }

    public record Data(UUID ruleId, YearMonth competence, Long amountCents, String notes) { }

    public DistributionRun {
        Objects.requireNonNull(id);
        Objects.requireNonNull(code);
        Objects.requireNonNull(status);
        lines = List.copyOf(lines);
        memory = memory == null ? Map.of() : Map.copyOf(memory);
    }

    /**
     * Monta a execução: rateia {@code amountCents} pelas linhas da revisão, calcula a reserva e o IRRF de cada sócio
     * pelo que ele já recebeu no mês ({@code monthBefore}), e registra quanto passou do limite de isenção.
     */
    public static DistributionRun simulate(String code, DistributionRule rule, DistributionRule.Revision revision, YearMonth competence,
                                           long amountCents, long availableCents, long exemptLimitCents, long exemptUsedCents,
                                           DistributionPolicy policy, Map<UUID, Long> monthBefore, Map<String, Object> origem,
                                           String notes, Instant now, String actor) {
        List<FieldIssue> issues = new ArrayList<>();
        if (competence == null) issues.add(new FieldIssue("competence", "Informe a competência."));
        if (amountCents <= 0) issues.add(new FieldIssue("amountCents", "Informe o valor a distribuir."));
        if (!issues.isEmpty()) throw new RuleViolationException("DISTRIBUTION_INVALID", "Corrija os campos indicados.", issues);

        // A reserva sai do valor distribuído, na proporção da revisão; o resto é rateado entre os sócios.
        BigDecimal cem = BigDecimal.valueOf(100);
        long reserva = BigDecimal.valueOf(amountCents).multiply(revision.reservePercent()).divide(cem, 0, RoundingMode.HALF_UP)
                .longValueExact();
        long aRatear = amountCents - reserva;
        BigDecimal somaPercentuais = revision.distributedPercent();

        List<Line> linhas = new ArrayList<>();
        long distribuido = 0;
        long retido = 0;
        for (int i = 0; i < revision.lines().size(); i++) {
            DistributionRule.Line l = revision.lines().get(i);
            long bruto = somaPercentuais.signum() == 0 ? 0
                    : BigDecimal.valueOf(aRatear).multiply(l.percent()).divide(somaPercentuais, 0, RoundingMode.DOWN).longValueExact();
            linhas.add(new Line(UUID.randomUUID(), l.partnerId(), l.percent(), bruto, 0, bruto,
                    monthBefore.getOrDefault(l.partnerId(), 0L), null, i));
            distribuido += bruto;
        }
        // Resíduo de centavos na primeira linha, para Σ linhas + reserva = valor distribuído.
        long residuo = aRatear - distribuido;
        if (residuo != 0 && !linhas.isEmpty()) {
            Line primeira = linhas.get(0);
            linhas.set(0, new Line(primeira.id(), primeira.partnerId(), primeira.percent(), primeira.grossCents() + residuo, 0,
                    primeira.grossCents() + residuo, primeira.monthBeforeCents(), null, 0));
        }
        // IRRF por sócio, somando o que ele já recebeu no mês (Lei 15.270/2025, se a política mandar reter).
        for (int i = 0; i < linhas.size(); i++) {
            Line l = linhas.get(i);
            long irrf = policy.withholding(l.grossCents(), l.monthBeforeCents());
            linhas.set(i, new Line(l.id(), l.partnerId(), l.percent(), l.grossCents(), irrf, l.grossCents() - irrf,
                    l.monthBeforeCents(), null, l.position()));
            retido += irrf;
        }
        long bruto = linhas.stream().mapToLong(Line::grossCents).sum();
        // Quanto desta distribuição passa do que ainda cabe no limite de isenção do art. 14 da LC 123.
        long saldoIsento = Math.max(0, exemptLimitCents - exemptUsedCents);
        long tributavel = Math.max(0, bruto - saldoIsento);

        Map<String, Object> memoria = new LinkedHashMap<>();
        memoria.put("competencia", competence.toString());
        memoria.put("regra", rule.code() + " — " + rule.name());
        memoria.put("revisao", revision.revision());
        memoria.put("base", rule.base().name());
        // De onde vem o resultado da competência: as parcelas que o módulo somou (notas, títulos e o DAS).
        if (origem != null) memoria.putAll(origem);
        memoria.put("valorDistribuido", amountCents);
        memoria.put("reservaPercentual", revision.reservePercent().toPlainString());
        memoria.put("reserva", reserva);
        memoria.put("resultadoDisponivel", availableCents);
        memoria.put("limiteIsencao", exemptLimitCents);
        memoria.put("isencaoJaUsada", exemptUsedCents);
        memoria.put("tributavel", tributavel);
        memoria.put("retencaoLigada", policy.withholdingEnabled());
        memoria.put("retencaoPercentual", policy.withholdingPercent().toPlainString());
        memoria.put("retencaoLimiteMensal", policy.withholdingThresholdCents());
        memoria.put("escrituracaoContabil", policy.bookkeeping());

        return new DistributionRun(UUID.randomUUID(), code, rule.id(), revision.id(), competence, rule.base(), amountCents,
                availableCents, exemptLimitCents, reserva, bruto, retido, bruto - retido, tributavel, Status.SIMULADA, memoria,
                policy.version(), null, null, null, text(notes), null, linhas, 1, now, actor, now, actor);
    }

    public boolean open() {
        return status == Status.SIMULADA || status == Status.CONFERIDA;
    }

    /** Aprova o valor: a competência fica reservada para esta execução até confirmar ou cancelar. */
    public DistributionRun review(Instant now, String actor) {
        if (status != Status.SIMULADA) throw new InvalidStateException("Só a simulação é conferida; a " + code + " está " + label(status) + ".");
        return with(Status.CONFERIDA, confirmedOn, cancelledOn, null, withholdingTitleId, lines, now, actor);
    }

    /** ConfirmDistribution: congela a memória e recebe os títulos já criados (um por sócio e, se houver IRRF, o DARF). */
    public DistributionRun confirm(LocalDate on, List<Line> comTitulos, UUID darfTitleId, Instant now, String actor) {
        if (!open()) throw new InvalidStateException("A execução " + code + " está " + label(status) + ".");
        return with(Status.CONFIRMADA, on, cancelledOn, null, darfTitleId, comTitulos, now, actor);
    }

    public DistributionRun cancel(String reason, LocalDate on, Instant now, String actor) {
        if (status == Status.CANCELADA) throw new InvalidStateException("A execução " + code + " já está cancelada.");
        String r = text(reason);
        if (r == null || r.length() > 500) {
            throw new RuleViolationException("DISTRIBUTION_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("reason", r == null ? "Informe o motivo." : "Máximo de 500 caracteres.")));
        }
        return with(Status.CANCELADA, confirmedOn, on, r, withholdingTitleId, lines, now, actor);
    }

    private DistributionRun with(Status s, LocalDate confirmada, LocalDate cancelada, String reason, UUID darf, List<Line> ls,
                                 Instant now, String actor) {
        return new DistributionRun(id, code, ruleId, revisionId, competence, base, baseCents, availableCents, exemptLimitCents,
                reserveCents, grossCents, withholdingCents, netCents, taxableCents, s, memory, policyVersion, confirmada, cancelada,
                reason, notes, darf, ls, version + 1, createdAt, createdBy, now, actor);
    }

    public static String label(Status s) {
        return switch (s) {
            case SIMULADA -> "simulada";
            case CONFERIDA -> "conferida";
            case CONFIRMADA -> "confirmada";
            case CANCELADA -> "cancelada";
        };
    }

    private static String text(String s) {
        if (s == null) return null;
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
