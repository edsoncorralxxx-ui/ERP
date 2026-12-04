package br.com.fourtech.rendamais.posvenda.domain;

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
 * Plano de manutenção preventiva do equipamento (formulário "preventiva" do B01): versionado (cada revisão muda a
 * revisão), com a periodicidade em dias e a próxima data. Cada data programada gera no máximo um chamado preventivo —
 * a chave (plano, revisão, data) no banco garante. Encerrar o chamado preventivo leva a próxima data para o encerramento
 * mais a periodicidade; reprogramar guarda a data anterior no histórico.
 */
public record PreventivePlan(UUID id, String code, UUID equipmentId, String description, int intervalDays, LocalDate nextDue, LocalDate lastDone,
                             int revision, Status status, long version, Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {

    public enum Status { ATIVO, INATIVO }

    public record Data(String description, Integer intervalDays, LocalDate nextDue) {
        public Data validated() {
            List<FieldIssue> issues = new ArrayList<>();
            String d = ServiceTicket.text(description);
            if (d == null) issues.add(new FieldIssue("description", "Descreva o plano (o que se verifica e troca)."));
            else if (d.length() > 300) issues.add(new FieldIssue("description", "Máximo de 300 caracteres."));
            if (intervalDays == null || intervalDays < 1 || intervalDays > 3650) issues.add(new FieldIssue("intervalDays", "Periodicidade de 1 a 3650 dias."));
            if (nextDue == null) issues.add(new FieldIssue("nextDue", "Informe a próxima data."));
            if (!issues.isEmpty()) throw new RuleViolationException("PREVENTIVE_PLAN_INVALID", "Corrija os campos indicados.", issues);
            return new Data(d, intervalDays, nextDue);
        }
    }

    public PreventivePlan {
        Objects.requireNonNull(id);
        Objects.requireNonNull(code);
        Objects.requireNonNull(status);
    }

    public static PreventivePlan create(String code, UUID equipmentId, Data d, Instant now, String actor) {
        Data v = d.validated();
        return new PreventivePlan(UUID.randomUUID(), code, equipmentId, v.description(), v.intervalDays(), v.nextDue(), null, 1, Status.ATIVO, 1,
                now, actor, now, actor);
    }

    /** RevisePreventivePlan: nova revisão com a descrição, a periodicidade e a próxima data. */
    public PreventivePlan revise(Data d, Instant now, String actor) {
        if (status == Status.INATIVO) throw new InvalidStateException("O plano " + code + " está inativo.");
        Data v = d.validated();
        return new PreventivePlan(id, code, equipmentId, v.description(), v.intervalDays(), v.nextDue(), lastDone, revision + 1, status, version + 1,
                createdAt, createdBy, now, actor);
    }

    /** Preventiva feita: a próxima data passa a ser o dia feito mais a periodicidade. */
    public PreventivePlan done(LocalDate on, Instant now, String actor) {
        return new PreventivePlan(id, code, equipmentId, description, intervalDays, on.plusDays(intervalDays), on, revision, status, version + 1,
                createdAt, createdBy, now, actor);
    }

    public PreventivePlan status(Status s, Instant now, String actor) {
        if (s == status) return this;
        return new PreventivePlan(id, code, equipmentId, description, intervalDays, nextDue, lastDone, revision, s, version + 1, createdAt, createdBy,
                now, actor);
    }

    public Map<String, String[]> diff(PreventivePlan o) {
        Map<String, String[]> d = new LinkedHashMap<>();
        put(d, "description", description, o.description);
        put(d, "intervalDays", intervalDays, o.intervalDays);
        put(d, "nextDue", nextDue, o.nextDue);
        put(d, "lastDone", lastDone, o.lastDone);
        put(d, "revision", revision, o.revision);
        put(d, "status", status, o.status);
        return d;
    }

    private static void put(Map<String, String[]> d, String k, Object a, Object b) {
        if (!Objects.equals(a, b)) d.put(k, new String[]{a == null ? null : a.toString(), b == null ? null : b.toString()});
    }
}
