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
 * Chamado de assistência (formulário "assistencia" do B01): solicitação ligada ao equipamento e ao cliente, corretiva ou
 * preventiva, com prioridade e prazo de atendimento (SLA), a situação da garantia na abertura, os atendimentos e as peças
 * e a solução no encerramento. Aberto → Em atendimento (no primeiro atendimento) → Encerrado (com solução e causa);
 * Cancelado com motivo. "Fora do prazo" é calculado pela data, nunca gravado.
 */
public record ServiceTicket(UUID id, String code, UUID equipmentId, UUID customerId, Kind kind, Channel channel, String contactName,
                            String symptom, Priority priority, Warranty warranty, LocalDate openedOn, LocalDate dueDate, String responsible,
                            Status status, FailureCode failureCode, String solution, LocalDate closedOn, String statusReason, UUID planId,
                            Integer planRevision, LocalDate planDue, long version, Instant createdAt, String createdBy, Instant updatedAt,
                            String updatedBy) {

    public enum Kind { CORRETIVO, PREVENTIVO }

    public enum Channel { TELEFONE, EMAIL, WHATSAPP, VISITA, SISTEMA, OUTRO }

    /** Prioridade com o prazo de atendimento em dias corridos (premissa até o contrato de SLA, PD do B11). */
    public enum Priority {
        BAIXA(10), MEDIA(5), ALTA(2), CRITICA(1);

        public final int slaDays;

        Priority(int slaDays) {
            this.slaDays = slaDays;
        }
    }

    public enum Warranty { EM_GARANTIA, FORA_GARANTIA, A_AVALIAR }

    public enum Status { ABERTO, EM_ATENDIMENTO, ENCERRADO, CANCELADO }

    public enum FailureCode { MECANICA, ELETRICA, AUTOMACAO, OPERACAO, INSTALACAO, SEM_FALHA, OUTRO }

    /** O que o usuário informa ao abrir ou alterar. */
    public record Data(Channel channel, String contactName, String symptom, Priority priority, String responsible) {
        public Data validated() {
            List<FieldIssue> issues = new ArrayList<>();
            if (channel == null) issues.add(new FieldIssue("channel", "Escolha o canal."));
            String c = text(contactName);
            if (c != null && c.length() > 120) issues.add(new FieldIssue("contactName", "Máximo de 120 caracteres."));
            String s = text(symptom);
            if (s == null) issues.add(new FieldIssue("symptom", "Descreva o sintoma relatado pelo cliente."));
            else if (s.length() > 1000) issues.add(new FieldIssue("symptom", "Máximo de 1000 caracteres."));
            if (priority == null) issues.add(new FieldIssue("priority", "Escolha a prioridade."));
            String r = text(responsible);
            if (r != null && r.length() > 120) issues.add(new FieldIssue("responsible", "Máximo de 120 caracteres."));
            if (!issues.isEmpty()) throw new RuleViolationException("SERVICE_TICKET_INVALID", "Corrija os campos indicados.", issues);
            return new Data(channel, c, s, priority, r);
        }
    }

    public ServiceTicket {
        Objects.requireNonNull(id);
        Objects.requireNonNull(code);
        Objects.requireNonNull(status);
    }

    /** Garantia na abertura: em garantia até o último dia; sem aceite registrado, a avaliar. */
    public static Warranty warrantyOn(LocalDate openedOn, LocalDate warrantyStart, LocalDate warrantyEnd) {
        if (warrantyStart == null || warrantyEnd == null) return Warranty.A_AVALIAR;
        return openedOn.isBefore(warrantyStart) || openedOn.isAfter(warrantyEnd) ? Warranty.FORA_GARANTIA : Warranty.EM_GARANTIA;
    }

    public static ServiceTicket open(String code, UUID equipmentId, UUID customerId, Kind kind, Data d, Warranty warranty, LocalDate openedOn,
                                     UUID planId, Integer planRevision, LocalDate planDue, Instant now, String actor) {
        Data v = d.validated();
        LocalDate due = planDue != null && planDue.isAfter(openedOn) ? planDue : openedOn.plusDays(v.priority().slaDays);
        return new ServiceTicket(UUID.randomUUID(), code, equipmentId, customerId, kind, v.channel(), v.contactName(), v.symptom(), v.priority(),
                warranty, openedOn, due, v.responsible(), Status.ABERTO, null, null, null, null, planId, planRevision, planDue, 1, now, actor,
                now, actor);
    }

    public boolean open() {
        return status == Status.ABERTO || status == Status.EM_ATENDIMENTO;
    }

    /** Aberto com o prazo de atendimento vencido. */
    public boolean late(LocalDate today) {
        return open() && dueDate.isBefore(today);
    }

    public ServiceTicket update(Data d, Instant now, String actor) {
        requireOpen();
        Data v = d.validated();
        LocalDate due = kind == Kind.PREVENTIVO ? dueDate : openedOn.plusDays(v.priority().slaDays);
        return new ServiceTicket(id, code, equipmentId, customerId, kind, v.channel(), v.contactName(), v.symptom(), v.priority(), warranty, openedOn,
                due, v.responsible(), status, failureCode, solution, closedOn, statusReason, planId, planRevision, planDue, version + 1, createdAt,
                createdBy, now, actor);
    }

    /** Primeiro atendimento: o chamado passa a Em atendimento. */
    public ServiceTicket inService(Instant now, String actor) {
        requireOpen();
        if (status == Status.EM_ATENDIMENTO) return this;
        return with(Status.EM_ATENDIMENTO, null, null, null, null, now, actor);
    }

    /** CloseServiceTicket: com ao menos um atendimento, a causa da falha e a solução; data não futura nem antes da abertura. */
    public ServiceTicket close(FailureCode code, String solution, LocalDate on, LocalDate today, int visits, Instant now, String actor) {
        requireOpen();
        if (visits == 0) {
            throw new RuleViolationException("SERVICE_TICKET_NO_VISIT", "Registre ao menos um atendimento antes de encerrar o chamado.", List.of());
        }
        List<FieldIssue> issues = new ArrayList<>();
        if (code == null) issues.add(new FieldIssue("failureCode", "Escolha a causa."));
        String s = text(solution);
        if (s == null) issues.add(new FieldIssue("solution", "Descreva a solução."));
        else if (s.length() > 1000) issues.add(new FieldIssue("solution", "Máximo de 1000 caracteres."));
        if (on == null) issues.add(new FieldIssue("closedOn", "Informe a data."));
        else if (on.isAfter(today)) issues.add(new FieldIssue("closedOn", "O encerramento não pode ser no futuro."));
        else if (on.isBefore(openedOn)) issues.add(new FieldIssue("closedOn", "O encerramento não pode ser antes da abertura."));
        if (!issues.isEmpty()) throw new RuleViolationException("SERVICE_TICKET_INVALID", "Corrija os campos indicados.", issues);
        return with(Status.ENCERRADO, code, s, on, null, now, actor);
    }

    public ServiceTicket cancel(String reason, Instant now, String actor) {
        requireOpen();
        String r = text(reason);
        if (r == null || r.length() > 500) {
            throw new RuleViolationException("SERVICE_TICKET_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("reason", r == null ? "Informe o motivo." : "Máximo de 500 caracteres.")));
        }
        return with(Status.CANCELADO, null, null, null, r, now, actor);
    }

    public void requireOpen() {
        if (!open()) throw new InvalidStateException("O chamado " + code + " está " + (status == Status.ENCERRADO ? "encerrado" : "cancelado") + ".");
    }

    private ServiceTicket with(Status s, FailureCode f, String sol, LocalDate closed, String reason, Instant now, String actor) {
        return new ServiceTicket(id, code, equipmentId, customerId, kind, channel, contactName, symptom, priority, warranty, openedOn, dueDate,
                responsible, s, f, sol, closed, reason, planId, planRevision, planDue, version + 1, createdAt, createdBy, now, actor);
    }

    public Map<String, String[]> diff(ServiceTicket o) {
        Map<String, String[]> d = new LinkedHashMap<>();
        put(d, "channel", channel, o.channel);
        put(d, "contactName", contactName, o.contactName);
        put(d, "symptom", symptom, o.symptom);
        put(d, "priority", priority, o.priority);
        put(d, "dueDate", dueDate, o.dueDate);
        put(d, "responsible", responsible, o.responsible);
        put(d, "status", status, o.status);
        put(d, "failureCode", failureCode, o.failureCode);
        put(d, "solution", solution, o.solution);
        put(d, "closedOn", closedOn, o.closedOn);
        return d;
    }

    private static void put(Map<String, String[]> d, String k, Object a, Object b) {
        if (!Objects.equals(a, b)) d.put(k, new String[]{a == null ? null : a.toString(), b == null ? null : b.toString()});
    }

    public static String text(String s) {
        if (s == null) return null;
        String t = s.strip();
        return t.isEmpty() ? null : t;
    }
}
