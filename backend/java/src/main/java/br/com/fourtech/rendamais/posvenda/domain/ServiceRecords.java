package br.com.fourtech.rendamais.posvenda.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Atendimentos e peças do chamado (RecordServiceExecution). Ficam como foram registrados. */
public final class ServiceRecords {

    private ServiceRecords() { }

    public enum Mode { REMOTO, PRESENCIAL }

    public record Visit(UUID id, UUID ticketId, LocalDate visitDate, String technician, Mode mode, BigDecimal hours, String description,
                        Instant createdAt, String createdBy) {

        public static Visit record(UUID ticketId, LocalDate visitDate, String technician, Mode mode, BigDecimal hours, String description,
                                   LocalDate openedOn, LocalDate today, Instant now, String actor) {
            List<FieldIssue> issues = new ArrayList<>();
            if (visitDate == null) issues.add(new FieldIssue("visitDate", "Informe o dia."));
            else if (visitDate.isAfter(today)) issues.add(new FieldIssue("visitDate", "O atendimento não pode ser no futuro."));
            else if (visitDate.isBefore(openedOn)) issues.add(new FieldIssue("visitDate", "O atendimento não pode ser antes da abertura."));
            String t = ServiceTicket.text(technician);
            if (t == null) issues.add(new FieldIssue("technician", "Informe o técnico."));
            else if (t.length() > 120) issues.add(new FieldIssue("technician", "Máximo de 120 caracteres."));
            if (mode == null) issues.add(new FieldIssue("mode", "Escolha remoto ou presencial."));
            if (hours == null || hours.signum() <= 0 || hours.compareTo(BigDecimal.valueOf(24)) > 0) {
                issues.add(new FieldIssue("hours", "Informe as horas, de 0,01 a 24."));
            } else if (hours.stripTrailingZeros().scale() > 2) {
                issues.add(new FieldIssue("hours", "Use até duas casas decimais."));
            }
            String d = ServiceTicket.text(description);
            if (d == null) issues.add(new FieldIssue("description", "Descreva o diagnóstico e o que foi feito."));
            else if (d.length() > 1000) issues.add(new FieldIssue("description", "Máximo de 1000 caracteres."));
            if (!issues.isEmpty()) throw new RuleViolationException("SERVICE_VISIT_INVALID", "Corrija os campos indicados.", issues);
            return new Visit(UUID.randomUUID(), ticketId, visitDate, t, mode, hours.setScale(2, java.math.RoundingMode.HALF_UP), d, now, actor);
        }
    }

    /** Peça usada no atendimento; em garantia quando o chamado foi aberto em garantia (custo da empresa). */
    public record Part(UUID id, UUID ticketId, UUID itemId, String description, BigDecimal quantity, boolean underWarranty, Instant createdAt,
                       String createdBy) {

        public static Part record(UUID ticketId, UUID itemId, String description, BigDecimal quantity, boolean underWarranty, Instant now,
                                  String actor) {
            List<FieldIssue> issues = new ArrayList<>();
            String d = ServiceTicket.text(description);
            if (d == null) issues.add(new FieldIssue(itemId == null ? "description" : "itemId", "Escolha o item ou descreva a peça."));
            else if (d.length() > 200) issues.add(new FieldIssue("description", "Máximo de 200 caracteres."));
            if (quantity == null || quantity.signum() <= 0) issues.add(new FieldIssue("quantity", "Informe a quantidade."));
            else if (quantity.stripTrailingZeros().scale() > 3) issues.add(new FieldIssue("quantity", "Use até três casas decimais."));
            if (!issues.isEmpty()) throw new RuleViolationException("SERVICE_PART_INVALID", "Corrija os campos indicados.", issues);
            return new Part(UUID.randomUUID(), ticketId, itemId, d, quantity.setScale(3, java.math.RoundingMode.HALF_UP), underWarranty, now, actor);
        }
    }
}
