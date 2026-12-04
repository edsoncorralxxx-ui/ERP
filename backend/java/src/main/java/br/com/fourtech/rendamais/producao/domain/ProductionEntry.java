package br.com.fourtech.rendamais.producao.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Apontamento (ReportProduction): horas de uma pessoa numa etapa, num dia, com as perdas observadas. Fica como foi
 * registrado; correção é outro apontamento.
 */
public record ProductionEntry(UUID id, UUID orderId, int position, LocalDate workDate, String worker, BigDecimal hours, String losses,
                              String notes, Instant createdAt, String createdBy) {

    public static ProductionEntry record(UUID orderId, int position, LocalDate workDate, String worker, BigDecimal hours, String losses,
                                         String notes, LocalDate today, Instant now, String actor) {
        List<FieldIssue> issues = new ArrayList<>();
        if (workDate == null) issues.add(new FieldIssue("workDate", "Informe o dia."));
        else if (workDate.isAfter(today)) issues.add(new FieldIssue("workDate", "O apontamento não pode ser no futuro."));
        String w = ProductionOrder.text(worker);
        if (w == null) issues.add(new FieldIssue("worker", "Informe quem trabalhou."));
        else if (w.length() > 120) issues.add(new FieldIssue("worker", "Máximo de 120 caracteres."));
        if (hours == null || hours.signum() <= 0 || hours.compareTo(BigDecimal.valueOf(24)) > 0) {
            issues.add(new FieldIssue("hours", "Informe as horas, de 0,01 a 24."));
        } else if (hours.scale() > 2 && hours.stripTrailingZeros().scale() > 2) {
            issues.add(new FieldIssue("hours", "Use até duas casas decimais."));
        }
        String l = ProductionOrder.text(losses);
        if (l != null && l.length() > 300) issues.add(new FieldIssue("losses", "Máximo de 300 caracteres."));
        String n = ProductionOrder.text(notes);
        if (n != null && n.length() > 500) issues.add(new FieldIssue("notes", "Máximo de 500 caracteres."));
        if (!issues.isEmpty()) throw new RuleViolationException("PRODUCTION_ENTRY_INVALID", "Corrija os campos indicados.", issues);
        return new ProductionEntry(UUID.randomUUID(), orderId, position, workDate, w, hours.setScale(2, java.math.RoundingMode.UNNECESSARY), l, n,
                now, actor);
    }
}
