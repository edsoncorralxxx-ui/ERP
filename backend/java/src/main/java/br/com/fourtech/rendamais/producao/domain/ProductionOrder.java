package br.com.fourtech.rendamais.producao.domain;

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
 * Ordem de produção (formulário "producao" do B01): a fabricação de um equipamento, com executor próprio ou terceiro,
 * datas previstas, a BOM aplicada na liberação e as etapas de fabricação. Situações: Planejada → Liberada (exige a BOM
 * aplicada ao equipamento) → Em produção (no primeiro apontamento ou etapa concluída) → Concluída (todas as etapas
 * concluídas); Suspensa e retomada com motivo; Cancelada com motivo, enquanto não concluída.
 */
public record ProductionOrder(UUID id, String code, UUID equipmentId, UUID projectId, Executor executor, UUID supplierId,
                              String responsible, LocalDate plannedStart, LocalDate plannedEnd, String bomLabel, Status status,
                              LocalDate releasedOn, LocalDate startedOn, LocalDate completedOn, LocalDate cancelledOn,
                              String statusReason, String notes, long version, Instant createdAt, String createdBy,
                              Instant updatedAt, String updatedBy) {

    public enum Executor { PROPRIO, TERCEIRO }

    public enum Status { PLANEJADA, LIBERADA, EM_PRODUCAO, SUSPENSA, CONCLUIDA, CANCELADA }

    /** Etapas de fabricação padrão (menu Produção do mock); o roteiro por modelo entra com a engenharia (B07). */
    public static final List<String> ETAPAS = List.of("Corte e solda", "Montagem mecânica", "Montagem elétrica", "Automação", "Testes",
            "Inspeção final");

    /** Dados que o usuário informa ao abrir ou alterar a ordem. */
    public record Data(Executor executor, UUID supplierId, String responsible, LocalDate plannedStart, LocalDate plannedEnd, String notes) {

        /** Confere e normaliza; {@code issues} recebe os problemas por campo. */
        public Data validated() {
            List<FieldIssue> issues = new ArrayList<>();
            if (executor == null) issues.add(new FieldIssue("executor", "Informe se a fabricação é própria ou de terceiro."));
            if (executor == Executor.TERCEIRO && supplierId == null) issues.add(new FieldIssue("supplierId", "Informe o fornecedor que fabrica."));
            if (plannedStart == null) issues.add(new FieldIssue("plannedStart", "Informe o início previsto."));
            if (plannedEnd == null) issues.add(new FieldIssue("plannedEnd", "Informe o término previsto."));
            if (plannedStart != null && plannedEnd != null && plannedEnd.isBefore(plannedStart)) {
                issues.add(new FieldIssue("plannedEnd", "O término previsto não pode ser antes do início."));
            }
            String r = text(responsible);
            if (r != null && r.length() > 120) issues.add(new FieldIssue("responsible", "Máximo de 120 caracteres."));
            String n = text(notes);
            if (n != null && n.length() > 1000) issues.add(new FieldIssue("notes", "Máximo de 1000 caracteres."));
            if (!issues.isEmpty()) throw new RuleViolationException("PRODUCTION_ORDER_INVALID", "Corrija os campos indicados.", issues);
            return new Data(executor, executor == Executor.PROPRIO ? null : supplierId, r, plannedStart, plannedEnd, n);
        }
    }

    public ProductionOrder {
        Objects.requireNonNull(id);
        Objects.requireNonNull(code);
        Objects.requireNonNull(equipmentId);
        Objects.requireNonNull(status);
    }

    public static ProductionOrder open(String code, UUID equipmentId, UUID projectId, Data d, Instant now, String actor) {
        Data v = d.validated();
        return new ProductionOrder(UUID.randomUUID(), code, equipmentId, projectId, v.executor(), v.supplierId(), v.responsible(),
                v.plannedStart(), v.plannedEnd(), null, Status.PLANEJADA, null, null, null, null, null, v.notes(), 1, now, actor, now, actor);
    }

    public boolean open() {
        return status == Status.LIBERADA || status == Status.EM_PRODUCAO || status == Status.SUSPENSA;
    }

    public boolean closed() {
        return status == Status.CONCLUIDA || status == Status.CANCELADA;
    }

    /** Ordem aberta com o término previsto antes de hoje. */
    public boolean late(LocalDate today) {
        return !closed() && plannedEnd.isBefore(today);
    }

    public ProductionOrder update(Data d, Instant now, String actor) {
        if (closed()) throw new InvalidStateException("A ordem " + code + " está " + label(status) + " e não é mais alterada.");
        Data v = d.validated();
        return new ProductionOrder(id, code, equipmentId, projectId, v.executor(), v.supplierId(), v.responsible(), v.plannedStart(),
                v.plannedEnd(), bomLabel, status, releasedOn, startedOn, completedOn, cancelledOn, statusReason, v.notes(), version + 1,
                createdAt, createdBy, now, actor);
    }

    public ProductionOrder release(String bom, LocalDate on, Instant now, String actor) {
        if (status != Status.PLANEJADA) throw new InvalidStateException("Só a ordem planejada é liberada; a " + code + " está " + label(status) + ".");
        return with(Status.LIBERADA, bom, on, startedOn, completedOn, cancelledOn, null, now, actor);
    }

    /** Primeiro apontamento ou primeira etapa concluída: a ordem liberada passa a Em produção. */
    public ProductionOrder start(LocalDate on, Instant now, String actor) {
        requireWorkable();
        if (status == Status.EM_PRODUCAO) return this;
        return with(Status.EM_PRODUCAO, bomLabel, releasedOn, on, completedOn, cancelledOn, null, now, actor);
    }

    public void requireWorkable() {
        if (status == Status.SUSPENSA) throw new InvalidStateException("A ordem " + code + " está suspensa: retome-a antes de apontar.");
        if (status != Status.LIBERADA && status != Status.EM_PRODUCAO) {
            throw new InvalidStateException("Só a ordem liberada ou em produção recebe apontamentos; a " + code + " está " + label(status) + ".");
        }
    }

    public ProductionOrder suspend(String reason, Instant now, String actor) {
        if (status != Status.LIBERADA && status != Status.EM_PRODUCAO) {
            throw new InvalidStateException("Só a ordem liberada ou em produção é suspensa; a " + code + " está " + label(status) + ".");
        }
        return with(Status.SUSPENSA, bomLabel, releasedOn, startedOn, completedOn, cancelledOn, reason(reason), now, actor);
    }

    public ProductionOrder resume(Instant now, String actor) {
        if (status != Status.SUSPENSA) throw new InvalidStateException("A ordem " + code + " não está suspensa.");
        return with(startedOn == null ? Status.LIBERADA : Status.EM_PRODUCAO, bomLabel, releasedOn, startedOn, completedOn, cancelledOn,
                null, now, actor);
    }

    public ProductionOrder complete(LocalDate on, LocalDate today, boolean allStepsDone, Instant now, String actor) {
        if (status != Status.EM_PRODUCAO) {
            throw new InvalidStateException("Só a ordem em produção é concluída; a " + code + " está " + label(status) + ".");
        }
        if (!allStepsDone) {
            throw new RuleViolationException("PRODUCTION_STEPS_PENDING", "Conclua todas as etapas de fabricação antes de concluir a ordem.", List.of());
        }
        if (on.isAfter(today)) throw issue("completedOn", "A conclusão não pode ser no futuro.");
        if (startedOn != null && on.isBefore(startedOn)) throw issue("completedOn", "A conclusão não pode ser antes do início da produção.");
        return with(Status.CONCLUIDA, bomLabel, releasedOn, startedOn, on, cancelledOn, null, now, actor);
    }

    public ProductionOrder cancel(String reason, LocalDate on, Instant now, String actor) {
        if (closed()) throw new InvalidStateException("A ordem " + code + " está " + label(status) + " e não é cancelada.");
        return with(Status.CANCELADA, bomLabel, releasedOn, startedOn, completedOn, on, reason(reason), now, actor);
    }

    private ProductionOrder with(Status s, String bom, LocalDate released, LocalDate started, LocalDate completed, LocalDate cancelled,
                                 String why, Instant now, String actor) {
        return new ProductionOrder(id, code, equipmentId, projectId, executor, supplierId, responsible, plannedStart, plannedEnd, bom, s,
                released, started, completed, cancelled, why, notes, version + 1, createdAt, createdBy, now, actor);
    }

    public Map<String, String[]> diff(ProductionOrder o) {
        Map<String, String[]> d = new LinkedHashMap<>();
        put(d, "executor", executor, o.executor);
        put(d, "supplierId", supplierId, o.supplierId);
        put(d, "responsible", responsible, o.responsible);
        put(d, "plannedStart", plannedStart, o.plannedStart);
        put(d, "plannedEnd", plannedEnd, o.plannedEnd);
        put(d, "bom", bomLabel, o.bomLabel);
        put(d, "status", status, o.status);
        put(d, "releasedOn", releasedOn, o.releasedOn);
        put(d, "startedOn", startedOn, o.startedOn);
        put(d, "completedOn", completedOn, o.completedOn);
        put(d, "cancelledOn", cancelledOn, o.cancelledOn);
        put(d, "notes", notes, o.notes);
        return d;
    }

    private static void put(Map<String, String[]> d, String k, Object a, Object b) {
        if (!Objects.equals(a, b)) d.put(k, new String[]{a == null ? null : a.toString(), b == null ? null : b.toString()});
    }

    public static String label(Status s) {
        return switch (s) {
            case PLANEJADA -> "planejada";
            case LIBERADA -> "liberada";
            case EM_PRODUCAO -> "em produção";
            case SUSPENSA -> "suspensa";
            case CONCLUIDA -> "concluída";
            case CANCELADA -> "cancelada";
        };
    }

    /** Motivo obrigatório (até 500 caracteres). */
    public static String reason(String raw) {
        String r = text(raw);
        if (r == null) throw issue("reason", "Informe o motivo.");
        if (r.length() > 500) throw issue("reason", "Máximo de 500 caracteres.");
        return r;
    }

    static RuleViolationException issue(String field, String message) {
        return new RuleViolationException("PRODUCTION_ORDER_INVALID", "Corrija os campos indicados.", List.of(new FieldIssue(field, message)));
    }

    public static String text(String s) {
        if (s == null) return null;
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
