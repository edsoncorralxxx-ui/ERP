package br.com.fourtech.rendamais.instalacao.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Instalação do equipamento na planta do cliente (formulário "instalacao" do B01): programada com equipe e datas
 * previstas, em andamento a partir do primeiro dia de diário (ou de Iniciar), concluída quando a equipe termina e aceita
 * quando o cliente assina o aceite. A data real de aceite é distinta da prevista, exige quem aceitou e a evidência, e
 * dá o início da garantia (PD-015). Reprogramar guarda as datas anteriores no histórico.
 */
public record Installation(UUID id, String code, UUID equipmentId, UUID projectId, LocalDate plannedStart, LocalDate plannedEnd, String team,
                           Status status, LocalDate startedOn, LocalDate completedOn, LocalDate acceptedOn, String acceptedBy,
                           String acceptanceEvidence, Integer warrantyMonths, String statusReason, String notes, long version,
                           Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {

    public enum Status { PROGRAMADA, EM_ANDAMENTO, CONCLUIDA, ACEITA, CANCELADA }

    /** Prazo de garantia padrão, em meses, quando o contrato não diz outro (premissa B01 de PD-015). */
    public static final int GARANTIA_PADRAO = 12;

    public record Data(LocalDate plannedStart, LocalDate plannedEnd, String team, String notes) {
        public Data validated() {
            List<FieldIssue> issues = new ArrayList<>();
            if (plannedStart == null) issues.add(new FieldIssue("plannedStart", "Informe o início previsto."));
            if (plannedEnd == null) issues.add(new FieldIssue("plannedEnd", "Informe o término previsto."));
            if (plannedStart != null && plannedEnd != null && plannedEnd.isBefore(plannedStart)) {
                issues.add(new FieldIssue("plannedEnd", "O término previsto não pode ser antes do início."));
            }
            String t = text(team);
            if (t == null) issues.add(new FieldIssue("team", "Informe a equipe (pessoas ou prestador)."));
            else if (t.length() > 500) issues.add(new FieldIssue("team", "Máximo de 500 caracteres."));
            String n = text(notes);
            if (n != null && n.length() > 1000) issues.add(new FieldIssue("notes", "Máximo de 1000 caracteres."));
            if (!issues.isEmpty()) throw new RuleViolationException("INSTALLATION_INVALID", "Corrija os campos indicados.", issues);
            return new Data(plannedStart, plannedEnd, t, n);
        }
    }

    public Installation {
        Objects.requireNonNull(id);
        Objects.requireNonNull(code);
        Objects.requireNonNull(status);
    }

    public static Installation schedule(String code, UUID equipmentId, UUID projectId, Data d, Instant now, String actor) {
        Data v = d.validated();
        return new Installation(UUID.randomUUID(), code, equipmentId, projectId, v.plannedStart(), v.plannedEnd(), v.team(), Status.PROGRAMADA,
                null, null, null, null, null, null, null, v.notes(), 1, now, actor, now, actor);
    }

    public boolean closed() {
        return status == Status.ACEITA || status == Status.CANCELADA;
    }

    /** Aberta com o término previsto antes de hoje. */
    public boolean late(LocalDate today) {
        return (status == Status.PROGRAMADA || status == Status.EM_ANDAMENTO) && plannedEnd.isBefore(today);
    }

    public Installation reschedule(Data d, Instant now, String actor) {
        if (closed()) throw new InvalidStateException("A instalação " + code + " está " + label(status) + " e não é mais reprogramada.");
        Data v = d.validated();
        return new Installation(id, code, equipmentId, projectId, v.plannedStart(), v.plannedEnd(), v.team(), status, startedOn, completedOn,
                acceptedOn, acceptedBy, acceptanceEvidence, warrantyMonths, statusReason, v.notes(), version + 1, createdAt, createdBy, now, actor);
    }

    /** Início da execução na planta (Iniciar ou o primeiro dia de diário). */
    public Installation start(LocalDate on, LocalDate today, Instant now, String actor) {
        if (status == Status.EM_ANDAMENTO) return this;
        if (status != Status.PROGRAMADA) throw new InvalidStateException("Só a instalação programada é iniciada; a " + code + " está " + label(status) + ".");
        if (on == null || on.isAfter(today)) throw issue("startedOn", "O início não pode ser no futuro.");
        return with(Status.EM_ANDAMENTO, on, completedOn, null, null, null, null, null, now, actor);
    }

    public void requireExecuting() {
        if (status != Status.PROGRAMADA && status != Status.EM_ANDAMENTO) {
            throw new InvalidStateException("Só a instalação programada ou em andamento recebe diário; a " + code + " está " + label(status) + ".");
        }
    }

    public void requireOpen() {
        if (closed()) throw new InvalidStateException("A instalação " + code + " está " + label(status) + ".");
    }

    public Installation finish(LocalDate on, LocalDate today, Instant now, String actor) {
        if (status != Status.EM_ANDAMENTO) {
            throw new InvalidStateException("Só a instalação em andamento é concluída; a " + code + " está " + label(status) + ".");
        }
        if (on.isAfter(today)) throw issue("completedOn", "A conclusão não pode ser no futuro.");
        if (on.isBefore(startedOn)) throw issue("completedOn", "A conclusão não pode ser antes do início.");
        return with(Status.CONCLUIDA, startedOn, on, null, null, null, null, null, now, actor);
    }

    /**
     * ConfirmAcceptance: data real (não futura, não antes do início), quem aceitou pelo cliente, a evidência (termo assinado,
     * relatório) e o prazo de garantia em meses. Exige a produção do equipamento concluída e nenhuma pendência aberta.
     */
    public Installation accept(LocalDate on, String by, String evidence, Integer months, LocalDate today, boolean produced, int openPending,
                               Instant now, String actor) {
        if (status != Status.EM_ANDAMENTO && status != Status.CONCLUIDA) {
            throw new InvalidStateException("O aceite é registrado na instalação em andamento ou concluída; a " + code + " está " + label(status) + ".");
        }
        if (openPending > 0) {
            throw new RuleViolationException("ACCEPTANCE_PENDING_ITEMS", "Resolva " + (openPending == 1 ? "a pendência aberta" : "as " + openPending
                    + " pendências abertas") + " da instalação antes do aceite.", List.of());
        }
        if (!produced) {
            throw new RuleViolationException("ACCEPTANCE_PRODUCTION_PENDING",
                    "Conclua a ordem de produção do equipamento antes do aceite: a garantia só começa com o equipamento produzido.", List.of());
        }
        List<FieldIssue> issues = new ArrayList<>();
        if (on == null) issues.add(new FieldIssue("acceptedOn", "Informe a data do aceite."));
        else if (on.isAfter(today)) issues.add(new FieldIssue("acceptedOn", "O aceite não pode ser no futuro."));
        else if (startedOn != null && on.isBefore(startedOn)) issues.add(new FieldIssue("acceptedOn", "O aceite não pode ser antes do início da instalação."));
        String b = text(by);
        if (b == null) issues.add(new FieldIssue("acceptedBy", "Informe quem aceitou pelo cliente."));
        else if (b.length() > 120) issues.add(new FieldIssue("acceptedBy", "Máximo de 120 caracteres."));
        String ev = text(evidence);
        if (ev == null) issues.add(new FieldIssue("acceptanceEvidence", "Informe a evidência do aceite (termo assinado, relatório de comissionamento)."));
        else if (ev.length() > 500) issues.add(new FieldIssue("acceptanceEvidence", "Máximo de 500 caracteres."));
        int m = months == null ? GARANTIA_PADRAO : months;
        if (m < 0 || m > 120) issues.add(new FieldIssue("warrantyMonths", "Garantia de 0 a 120 meses."));
        if (!issues.isEmpty()) throw new RuleViolationException("ACCEPTANCE_INVALID", "Corrija os campos indicados.", issues);
        return with(Status.ACEITA, startedOn == null ? on : startedOn, completedOn == null ? on : completedOn, on, b, ev, m, null, now, actor);
    }

    public Installation cancel(String reason, Instant now, String actor) {
        if (closed() || status == Status.CONCLUIDA) {
            throw new InvalidStateException("Só a instalação programada ou em andamento é cancelada; a " + code + " está " + label(status) + ".");
        }
        String r = text(reason);
        if (r == null) throw issue("reason", "Informe o motivo.");
        if (r.length() > 500) throw issue("reason", "Máximo de 500 caracteres.");
        return with(Status.CANCELADA, startedOn, completedOn, null, null, null, null, r, now, actor);
    }

    private Installation with(Status s, LocalDate started, LocalDate completed, LocalDate accepted, String by, String evidence, Integer months,
                              String reason, Instant now, String actor) {
        return new Installation(id, code, equipmentId, projectId, plannedStart, plannedEnd, team, s, started, completed, accepted, by, evidence,
                months, reason, notes, version + 1, createdAt, createdBy, now, actor);
    }

    public Map<String, String[]> diff(Installation o) {
        Map<String, String[]> d = new LinkedHashMap<>();
        put(d, "plannedStart", plannedStart, o.plannedStart);
        put(d, "plannedEnd", plannedEnd, o.plannedEnd);
        put(d, "team", team, o.team);
        put(d, "status", status, o.status);
        put(d, "startedOn", startedOn, o.startedOn);
        put(d, "completedOn", completedOn, o.completedOn);
        put(d, "acceptedOn", acceptedOn, o.acceptedOn);
        put(d, "acceptedBy", acceptedBy, o.acceptedBy);
        put(d, "acceptanceEvidence", acceptanceEvidence, o.acceptanceEvidence);
        put(d, "warrantyMonths", warrantyMonths, o.warrantyMonths);
        put(d, "notes", notes, o.notes);
        return d;
    }

    private static void put(Map<String, String[]> d, String k, Object a, Object b) {
        if (!Objects.equals(a, b)) d.put(k, new String[]{a == null ? null : a.toString(), b == null ? null : b.toString()});
    }

    public static String label(Status s) {
        return switch (s) {
            case PROGRAMADA -> "programada";
            case EM_ANDAMENTO -> "em andamento";
            case CONCLUIDA -> "concluída, aguardando o aceite";
            case ACEITA -> "aceita";
            case CANCELADA -> "cancelada";
        };
    }

    static RuleViolationException issue(String field, String message) {
        return new RuleViolationException("INSTALLATION_INVALID", "Corrija os campos indicados.", List.of(new FieldIssue(field, message)));
    }

    public static String text(String s) {
        if (s == null) return null;
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
