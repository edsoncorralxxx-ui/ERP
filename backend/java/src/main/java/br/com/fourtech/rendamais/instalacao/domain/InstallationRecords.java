package br.com.fourtech.rendamais.instalacao.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Registros da instalação: diário de execução, despesas e pendências. Ficam como foram registrados. */
public final class InstallationRecords {

    private InstallationRecords() { }

    public enum Stage { MECANICA, ELETRICA, COMISSIONAMENTO, TREINAMENTO, OUTRO }

    public enum ExpenseCategory { HOSPEDAGEM, ALIMENTACAO, COMBUSTIVEL, PASSAGEM, PEDAGIO, MATERIAL, OUTROS }

    /** Dia de diário (RecordInstallationExecution): etapa, horas, equipe do dia e o que foi feito. */
    public record Log(UUID id, UUID installationId, LocalDate workDate, Stage stage, BigDecimal hours, String team, String description,
                      Instant createdAt, String createdBy) {

        public static Log record(UUID installationId, LocalDate workDate, Stage stage, BigDecimal hours, String team, String description,
                                 LocalDate today, Instant now, String actor) {
            List<FieldIssue> issues = new ArrayList<>();
            if (workDate == null) issues.add(new FieldIssue("workDate", "Informe o dia."));
            else if (workDate.isAfter(today)) issues.add(new FieldIssue("workDate", "O diário não pode ser no futuro."));
            if (stage == null) issues.add(new FieldIssue("stage", "Escolha a etapa."));
            checkHours(hours, issues);
            String t = Installation.text(team);
            if (t != null && t.length() > 300) issues.add(new FieldIssue("team", "Máximo de 300 caracteres."));
            String d = Installation.text(description);
            if (d == null) issues.add(new FieldIssue("description", "Descreva o que foi feito."));
            else if (d.length() > 1000) issues.add(new FieldIssue("description", "Máximo de 1000 caracteres."));
            if (!issues.isEmpty()) throw new RuleViolationException("INSTALLATION_LOG_INVALID", "Corrija os campos indicados.", issues);
            return new Log(UUID.randomUUID(), installationId, workDate, stage, hours.setScale(2, java.math.RoundingMode.HALF_UP), t, d, now, actor);
        }
    }

    /** Despesa de campo (RecognizeInstallationExpense): custo apropriado ao projeto uma única vez. */
    public record Expense(UUID id, UUID installationId, LocalDate expenseDate, ExpenseCategory category, String description, long amountCents,
                          String receipt, Instant createdAt, String createdBy) {

        public static Expense record(UUID installationId, LocalDate expenseDate, ExpenseCategory category, String description, Long amountCents,
                                     String receipt, LocalDate today, Instant now, String actor) {
            List<FieldIssue> issues = new ArrayList<>();
            if (expenseDate == null) issues.add(new FieldIssue("expenseDate", "Informe a data."));
            else if (expenseDate.isAfter(today)) issues.add(new FieldIssue("expenseDate", "A despesa não pode ser no futuro."));
            if (category == null) issues.add(new FieldIssue("category", "Escolha a categoria."));
            String d = Installation.text(description);
            if (d == null) issues.add(new FieldIssue("description", "Descreva a despesa."));
            else if (d.length() > 300) issues.add(new FieldIssue("description", "Máximo de 300 caracteres."));
            if (amountCents == null || amountCents <= 0) issues.add(new FieldIssue("amountCents", "Informe o valor."));
            String r = Installation.text(receipt);
            if (r != null && r.length() > 120) issues.add(new FieldIssue("receipt", "Máximo de 120 caracteres."));
            if (!issues.isEmpty()) throw new RuleViolationException("INSTALLATION_EXPENSE_INVALID", "Corrija os campos indicados.", issues);
            return new Expense(UUID.randomUUID(), installationId, expenseDate, category, d, amountCents, r, now, actor);
        }
    }

    /** Pendência levantada na instalação; o aceite exige todas resolvidas. */
    public record Pending(UUID id, UUID installationId, String description, String responsible, LocalDate dueDate, LocalDate resolvedOn,
                          String resolvedBy, Instant createdAt, String createdBy) {

        public static Pending open(UUID installationId, String description, String responsible, LocalDate dueDate, Instant now, String actor) {
            List<FieldIssue> issues = new ArrayList<>();
            String d = Installation.text(description);
            if (d == null) issues.add(new FieldIssue("description", "Descreva a pendência."));
            else if (d.length() > 300) issues.add(new FieldIssue("description", "Máximo de 300 caracteres."));
            String r = Installation.text(responsible);
            if (r != null && r.length() > 120) issues.add(new FieldIssue("responsible", "Máximo de 120 caracteres."));
            if (!issues.isEmpty()) throw new RuleViolationException("INSTALLATION_PENDING_INVALID", "Corrija os campos indicados.", issues);
            return new Pending(UUID.randomUUID(), installationId, d, r, dueDate, null, null, now, actor);
        }

        public boolean open() {
            return resolvedOn == null;
        }
    }

    static void checkHours(BigDecimal hours, List<FieldIssue> issues) {
        if (hours == null || hours.signum() <= 0 || hours.compareTo(BigDecimal.valueOf(24)) > 0) {
            issues.add(new FieldIssue("hours", "Informe as horas, de 0,01 a 24."));
        } else if (hours.stripTrailingZeros().scale() > 2) {
            issues.add(new FieldIssue("hours", "Use até duas casas decimais."));
        }
    }
}
