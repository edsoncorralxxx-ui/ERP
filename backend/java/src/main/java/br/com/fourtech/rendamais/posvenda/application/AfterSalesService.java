package br.com.fourtech.rendamais.posvenda.application;

import br.com.fourtech.rendamais.acesso.api.CurrentUser;
import br.com.fourtech.rendamais.acesso.api.CurrentUserHolder;
import br.com.fourtech.rendamais.acesso.api.Permissions;
import br.com.fourtech.rendamais.auditoria.api.AuditEntry;
import br.com.fourtech.rendamais.auditoria.api.AuditQuery;
import br.com.fourtech.rendamais.auditoria.api.AuditTrail;
import br.com.fourtech.rendamais.cadastros.api.ItemQueryApi;
import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.NotFoundException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;
import br.com.fourtech.rendamais.kernel.VersionConflictException;
import br.com.fourtech.rendamais.plataforma.comando.CommandReceipts;
import br.com.fourtech.rendamais.plataforma.eventos.Outbox;
import br.com.fourtech.rendamais.plataforma.web.CorrelationId;
import br.com.fourtech.rendamais.posvenda.domain.PreventivePlan;
import br.com.fourtech.rendamais.posvenda.domain.ServiceRecords;
import br.com.fourtech.rendamais.posvenda.domain.ServiceTicket;
import br.com.fourtech.rendamais.projetos.api.ProjectExecutionApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Pós-venda (Sprint 14, B11): chamados de assistência com a garantia avaliada pelo aceite registrado do equipamento
 * (PD-015), atendimentos e peças, encerramento com causa e solução; planos de manutenção preventiva e a geração dos
 * chamados preventivos que vencem, sem duplicar.
 */
@Service
public class AfterSalesService {

    static final String TICKET = "service_ticket";
    static final String PLAN = "preventive_plan";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");
    /** Janela da geração de preventivas: planos que vencem até 30 dias à frente. */
    public static final int JANELA_PREVENTIVA = 30;

    private final AfterSalesRepository repository;
    private final ProjectExecutionApi projects;
    private final ItemQueryApi items;
    private final AuditTrail audit;
    private final AuditQuery auditQuery;
    private final Outbox outbox;
    private final CommandReceipts receipts;
    private final Clock clock;

    public AfterSalesService(AfterSalesRepository repository, ProjectExecutionApi projects, ItemQueryApi items, AuditTrail audit,
                             AuditQuery auditQuery, Outbox outbox, CommandReceipts receipts, Clock clock) {
        this.repository = repository;
        this.projects = projects;
        this.items = items;
        this.audit = audit;
        this.auditQuery = auditQuery;
        this.outbox = outbox;
        this.receipts = receipts;
        this.clock = clock;
    }

    public record OpenRequest(UUID equipmentId, ServiceTicket.Kind kind, ServiceTicket.Data data, LocalDate openedOn) { }

    public record VisitRequest(LocalDate visitDate, String technician, ServiceRecords.Mode mode, BigDecimal hours, String description) { }

    public record PartRequest(UUID itemId, String description, BigDecimal quantity) { }

    public record CloseRequest(ServiceTicket.FailureCode failureCode, String solution, LocalDate closedOn) { }

    public record PlanRequest(UUID equipmentId, PreventivePlan.Data data) { }

    public record Generation(List<AfterSalesRepository.TicketView> created, int alreadyOpen) { }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    // ───────────── Chamados: consultas ─────────────

    @Transactional(readOnly = true)
    public List<AfterSalesRepository.TicketView> list(String search, String status, String kind, UUID equipmentId, UUID customerId) {
        CurrentUserHolder.require(Permissions.SERVICE_TICKET_READ);
        String s = status == null || status.isBlank() ? "ABERTOS" : status.strip().toUpperCase();
        String k = kind == null || kind.isBlank() ? null : kind.strip().toUpperCase();
        try {
            if (!s.equals("ABERTOS") && !s.equals("TODOS")) ServiceTicket.Status.valueOf(s);
            if (k != null) ServiceTicket.Kind.valueOf(k);
        } catch (IllegalArgumentException e) {
            throw new RuleViolationException("SERVICE_TICKET_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("status", "Use ABERTOS, TODOS ou uma situação do chamado; tipo CORRETIVO ou PREVENTIVO.")));
        }
        return repository.list(blankToNull(search), s, k, equipmentId, customerId, 500);
    }

    @Transactional(readOnly = true)
    public AfterSalesRepository.TicketView ticket(UUID id) {
        CurrentUserHolder.require(Permissions.SERVICE_TICKET_READ);
        return repository.find(id).orElseThrow(AfterSalesService::ticketNotFound);
    }

    @Transactional(readOnly = true)
    public List<ServiceRecords.Visit> visits(UUID id) {
        ticket(id);
        return repository.visits(id);
    }

    @Transactional(readOnly = true)
    public List<AfterSalesRepository.PartView> parts(UUID id) {
        ticket(id);
        return repository.parts(id);
    }

    @Transactional(readOnly = true)
    public List<AuditQuery.AuditRecord> ticketHistory(UUID id) {
        ticket(id);
        return auditQuery.history(TICKET, id.toString());
    }

    // ───────────── Chamados: comandos ─────────────

    /** OpenServiceTicket: o chamado do equipamento ativo, com a garantia avaliada na data de abertura. */
    @Transactional
    public AfterSalesRepository.TicketView open(String idempotencyKey, OpenRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.SERVICE_TICKET_CREATE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "OpenServiceTicket", r);
        if (done.isPresent()) return repository.find(UUID.fromString(done.get())).orElseThrow();
        if (r.equipmentId() == null) {
            throw new RuleViolationException("SERVICE_TICKET_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("equipmentId", "Escolha o equipamento.")));
        }
        var eq = projects.equipmentInfo(r.equipmentId()).orElseThrow(() -> new NotFoundException("Equipamento não encontrado."));
        if (!eq.active()) throw new InvalidStateException("O equipamento " + eq.code() + " foi cancelado com o pedido.");
        LocalDate today = today();
        LocalDate opened = r.openedOn() == null ? today : r.openedOn();
        if (opened.isAfter(today)) {
            throw new RuleViolationException("SERVICE_TICKET_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("openedOn", "A abertura não pode ser no futuro.")));
        }
        ServiceTicket.Kind kind = r.kind() == null ? ServiceTicket.Kind.CORRETIVO : r.kind();
        ServiceTicket t = ServiceTicket.open(repository.nextTicketCode(), eq.id(), eq.customerId(), kind, r.data(),
                ServiceTicket.warrantyOn(opened, eq.warrantyStart(), eq.warrantyEnd()), opened, null, null, null, clock.instant(), user.username());
        repository.insert(t);
        recordOpened(t, eq.code(), user.username());
        receipts.complete(user.username(), key, t.id().toString());
        return repository.find(t.id()).orElseThrow();
    }

    private void recordOpened(ServiceTicket t, String equipmentCode, String actor) {
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("code", new AuditEntry.Change(null, t.code()));
        changes.put("equipment", new AuditEntry.Change(null, equipmentCode));
        changes.put("kind", new AuditEntry.Change(null, t.kind().name()));
        changes.put("priority", new AuditEntry.Change(null, t.priority().name()));
        changes.put("warranty", new AuditEntry.Change(null, t.warranty().name()));
        changes.put("dueDate", new AuditEntry.Change(null, t.dueDate().toString()));
        changes.put("symptom", new AuditEntry.Change(null, t.symptom()));
        audit.record(new AuditEntry(actor, "SERVICE_TICKET_OPENED", TICKET, t.id().toString(), t.version(), null, changes, CorrelationId.current()));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ticketId", t.id().toString());
        payload.put("equipmentId", t.equipmentId().toString());
        payload.put("kind", t.kind().name());
        payload.put("warranty", t.warranty().name());
        outbox.append("ServiceTicketOpened", TICKET, t.id().toString(), payload, actor);
    }

    @Transactional
    public AfterSalesRepository.TicketView update(UUID id, long expectedVersion, ServiceTicket.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.SERVICE_TICKET_CREATE);
        ServiceTicket current = locked(id, expectedVersion);
        return save(current, current.update(data, clock.instant(), user.username()), "SERVICE_TICKET_UPDATED", null, user.username());
    }

    /** RecordServiceExecution: um atendimento; o primeiro põe o chamado em atendimento. */
    @Transactional
    public ServiceRecords.Visit recordVisit(String idempotencyKey, UUID id, VisitRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.SERVICE_ORDER_EXECUTE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "RecordServiceExecution", r);
        if (done.isPresent()) return find(repository.visits(id), ServiceRecords.Visit::id, UUID.fromString(done.get()));
        ServiceTicket current = repository.findForUpdate(id).orElseThrow(AfterSalesService::ticketNotFound);
        current.requireOpen();
        Instant now = clock.instant();
        ServiceRecords.Visit v = ServiceRecords.Visit.record(id, r.visitDate(), r.technician(), r.mode(), r.hours(), r.description(),
                current.openedOn(), today(), now, user.username());
        repository.insert(v);
        ServiceTicket next = current.inService(now, user.username());
        if (next != current) save(current, next, "SERVICE_TICKET_IN_SERVICE", null, user.username());
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("visitDate", new AuditEntry.Change(null, v.visitDate().toString()));
        changes.put("technician", new AuditEntry.Change(null, v.technician()));
        changes.put("mode", new AuditEntry.Change(null, v.mode().name()));
        changes.put("hours", new AuditEntry.Change(null, v.hours().toPlainString()));
        changes.put("description", new AuditEntry.Change(null, v.description()));
        audit.record(new AuditEntry(user.username(), "SERVICE_VISIT_RECORDED", TICKET, id.toString(), next.version(), null, changes,
                CorrelationId.current()));
        outbox.append("ServiceOrderExecuted", TICKET, id.toString(), Map.of("ticketId", id.toString(), "visitDate", v.visitDate().toString(),
                "hours", v.hours().toPlainString()), user.username());
        receipts.complete(user.username(), key, v.id().toString());
        return v;
    }

    /** Peça usada: do cadastro de itens ou descrita; em garantia quando o chamado foi aberto em garantia. */
    @Transactional
    public AfterSalesRepository.PartView addPart(String idempotencyKey, UUID id, PartRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.SERVICE_ORDER_EXECUTE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "RecordServicePart", r);
        if (done.isPresent()) return find(repository.parts(id), pv -> pv.part().id(), UUID.fromString(done.get()));
        ServiceTicket current = repository.findForUpdate(id).orElseThrow(AfterSalesService::ticketNotFound);
        current.requireOpen();
        String description = r.description();
        if (r.itemId() != null) {
            var item = items.item(r.itemId()).orElseThrow(() -> new RuleViolationException("SERVICE_PART_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("itemId", "Item não encontrado."))));
            if (description == null || description.isBlank()) description = item.description();
        }
        ServiceRecords.Part p = ServiceRecords.Part.record(id, r.itemId(), description, r.quantity(),
                current.warranty() == ServiceTicket.Warranty.EM_GARANTIA, clock.instant(), user.username());
        repository.insert(p);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("part", new AuditEntry.Change(null, p.description()));
        changes.put("quantity", new AuditEntry.Change(null, p.quantity().stripTrailingZeros().toPlainString()));
        changes.put("underWarranty", new AuditEntry.Change(null, Boolean.toString(p.underWarranty())));
        audit.record(new AuditEntry(user.username(), "SERVICE_PART_RECORDED", TICKET, id.toString(), current.version(), null, changes,
                CorrelationId.current()));
        receipts.complete(user.username(), key, p.id().toString());
        return find(repository.parts(id), pv -> pv.part().id(), p.id());
    }

    /** CloseServiceTicket; o preventivo encerrado leva a próxima data do plano para o encerramento mais a periodicidade. */
    @Transactional
    public AfterSalesRepository.TicketView close(UUID id, long expectedVersion, CloseRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.SERVICE_TICKET_CLOSE);
        ServiceTicket current = locked(id, expectedVersion);
        LocalDate on = r.closedOn() == null ? today() : r.closedOn();
        ServiceTicket next = current.close(r.failureCode(), r.solution(), on, today(), repository.visits(id).size(), clock.instant(),
                user.username());
        AfterSalesRepository.TicketView v = save(current, next, "SERVICE_TICKET_CLOSED", null, user.username());
        outbox.append("ServiceTicketClosed", TICKET, id.toString(), Map.of("ticketId", id.toString(), "failureCode", next.failureCode().name(),
                "closedOn", on.toString()), user.username());
        if (current.planId() != null) {
            repository.findPlanForUpdate(current.planId()).ifPresent(plan -> {
                PreventivePlan done = plan.done(on, clock.instant(), user.username());
                savePlan(plan, done, "PREVENTIVE_PLAN_DONE", "Chamado " + current.code() + " encerrado", user.username());
            });
        }
        return v;
    }

    @Transactional
    public AfterSalesRepository.TicketView cancel(UUID id, long expectedVersion, String reason) {
        CurrentUser user = CurrentUserHolder.require(Permissions.SERVICE_TICKET_CREATE);
        ServiceTicket current = locked(id, expectedVersion);
        ServiceTicket next = current.cancel(reason, clock.instant(), user.username());
        return save(current, next, "SERVICE_TICKET_CANCELLED", next.statusReason(), user.username());
    }

    // ───────────── Manutenção preventiva ─────────────

    @Transactional(readOnly = true)
    public List<AfterSalesRepository.PlanView> plans(String search, boolean includeInactive, UUID equipmentId) {
        CurrentUserHolder.require(Permissions.SERVICE_TICKET_READ);
        return repository.listPlans(blankToNull(search), includeInactive, equipmentId, 500);
    }

    @Transactional(readOnly = true)
    public AfterSalesRepository.PlanView plan(UUID id) {
        CurrentUserHolder.require(Permissions.SERVICE_TICKET_READ);
        return repository.findPlan(id).orElseThrow(AfterSalesService::planNotFound);
    }

    @Transactional(readOnly = true)
    public List<AuditQuery.AuditRecord> planHistory(UUID id) {
        plan(id);
        return auditQuery.history(PLAN, id.toString());
    }

    @Transactional
    public AfterSalesRepository.PlanView createPlan(String idempotencyKey, PlanRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PREVENTIVE_PLAN_REVISE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "CreatePreventivePlan", r);
        if (done.isPresent()) return repository.findPlan(UUID.fromString(done.get())).orElseThrow();
        if (r.equipmentId() == null) {
            throw new RuleViolationException("PREVENTIVE_PLAN_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("equipmentId", "Escolha o equipamento.")));
        }
        var eq = projects.equipmentInfo(r.equipmentId()).orElseThrow(() -> new NotFoundException("Equipamento não encontrado."));
        if (!eq.active()) throw new InvalidStateException("O equipamento " + eq.code() + " foi cancelado com o pedido.");
        PreventivePlan p = PreventivePlan.create(repository.nextPlanCode(), eq.id(), r.data(), clock.instant(), user.username());
        repository.insert(p);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("code", new AuditEntry.Change(null, p.code()));
        changes.put("equipment", new AuditEntry.Change(null, eq.code()));
        changes.put("description", new AuditEntry.Change(null, p.description()));
        changes.put("intervalDays", new AuditEntry.Change(null, Integer.toString(p.intervalDays())));
        changes.put("nextDue", new AuditEntry.Change(null, p.nextDue().toString()));
        audit.record(new AuditEntry(user.username(), "PREVENTIVE_PLAN_CREATED", PLAN, p.id().toString(), p.version(), null, changes,
                CorrelationId.current()));
        outbox.append("PreventivePlanRevised", PLAN, p.id().toString(), Map.of("planId", p.id().toString(), "revision", p.revision()), user.username());
        receipts.complete(user.username(), key, p.id().toString());
        return repository.findPlan(p.id()).orElseThrow();
    }

    /** RevisePreventivePlan: nova revisão; a data anterior fica no histórico. */
    @Transactional
    public AfterSalesRepository.PlanView revisePlan(UUID id, long expectedVersion, PreventivePlan.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PREVENTIVE_PLAN_REVISE);
        PreventivePlan current = lockedPlan(id, expectedVersion);
        PreventivePlan next = current.revise(data, clock.instant(), user.username());
        AfterSalesRepository.PlanView v = savePlan(current, next, "PREVENTIVE_PLAN_REVISED", null, user.username());
        outbox.append("PreventivePlanRevised", PLAN, id.toString(), Map.of("planId", id.toString(), "revision", next.revision()), user.username());
        return v;
    }

    @Transactional
    public AfterSalesRepository.PlanView setPlanStatus(UUID id, long expectedVersion, PreventivePlan.Status status) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PREVENTIVE_PLAN_REVISE);
        PreventivePlan current = lockedPlan(id, expectedVersion);
        return savePlan(current, current.status(status, clock.instant(), user.username()),
                status == PreventivePlan.Status.ATIVO ? "PREVENTIVE_PLAN_REACTIVATED" : "PREVENTIVE_PLAN_DEACTIVATED", null, user.username());
    }

    /**
     * GeneratePreventiveOrders: um chamado preventivo para cada plano ativo que vence em até 30 dias e ainda não tem chamado
     * aberto. A chave (plano, revisão, data) impede duplicar: gerar de novo não cria nada.
     */
    @Transactional
    public Generation generatePreventive() {
        CurrentUser user = CurrentUserHolder.require(Permissions.PREVENTIVE_PLAN_GENERATE);
        LocalDate today = today();
        List<AfterSalesRepository.TicketView> created = new ArrayList<>();
        // Planos que vencem mas já estão sendo atendidos: ficam de fora e são contados, para a tela dizer por que não gerou.
        int already = repository.duePlansWithOpenTicket(today.plusDays(JANELA_PREVENTIVA));
        for (PreventivePlan p : repository.duePlans(today.plusDays(JANELA_PREVENTIVA))) {
            var eq = projects.equipmentInfo(p.equipmentId()).orElseThrow();
            ServiceTicket.Data data = new ServiceTicket.Data(ServiceTicket.Channel.SISTEMA, null, "Manutenção preventiva (" + p.code() + "): "
                    + p.description(), ServiceTicket.Priority.MEDIA, null);
            ServiceTicket t = ServiceTicket.open(repository.nextTicketCode(), eq.id(), eq.customerId(), ServiceTicket.Kind.PREVENTIVO, data,
                    ServiceTicket.warrantyOn(today, eq.warrantyStart(), eq.warrantyEnd()), today, p.id(), p.revision(), p.nextDue(),
                    clock.instant(), user.username());
            if (!repository.insert(t)) {
                already++;
                continue;
            }
            recordOpened(t, eq.code(), user.username());
            outbox.append("PreventiveOrderCreated", PLAN, p.id().toString(), Map.of("planId", p.id().toString(), "ticketId", t.id().toString(),
                    "due", p.nextDue().toString()), user.username());
            created.add(repository.find(t.id()).orElseThrow());
        }
        return new Generation(created, already);
    }

    // ───────────── Auxiliares ─────────────

    private ServiceTicket locked(UUID id, long expectedVersion) {
        ServiceTicket current = repository.findForUpdate(id).orElseThrow(AfterSalesService::ticketNotFound);
        if (current.version() != expectedVersion) throw new VersionConflictException(TICKET, expectedVersion, current.version());
        return current;
    }

    private PreventivePlan lockedPlan(UUID id, long expectedVersion) {
        PreventivePlan current = repository.findPlanForUpdate(id).orElseThrow(AfterSalesService::planNotFound);
        if (current.version() != expectedVersion) throw new VersionConflictException(PLAN, expectedVersion, current.version());
        return current;
    }

    private AfterSalesRepository.TicketView save(ServiceTicket current, ServiceTicket next, String action, String reason, String actor) {
        if (next == current) return repository.find(current.id()).orElseThrow();
        if (!repository.update(next, current.version())) throw new VersionConflictException(TICKET, current.version(), current.version() + 1);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        current.diff(next).forEach((f, v) -> changes.put(f, new AuditEntry.Change(v[0], v[1])));
        audit.record(new AuditEntry(actor, action, TICKET, next.id().toString(), next.version(), reason, changes, CorrelationId.current()));
        return repository.find(next.id()).orElseThrow();
    }

    private AfterSalesRepository.PlanView savePlan(PreventivePlan current, PreventivePlan next, String action, String reason, String actor) {
        if (next == current) return repository.findPlan(current.id()).orElseThrow();
        if (!repository.update(next, current.version())) throw new VersionConflictException(PLAN, current.version(), current.version() + 1);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        current.diff(next).forEach((f, v) -> changes.put(f, new AuditEntry.Change(v[0], v[1])));
        audit.record(new AuditEntry(actor, action, PLAN, next.id().toString(), next.version(), reason, changes, CorrelationId.current()));
        return repository.findPlan(next.id()).orElseThrow();
    }

    private static <T> T find(List<T> list, Function<T, UUID> idOf, UUID id) {
        return list.stream().filter(x -> id.equals(idOf.apply(x))).findFirst().orElseThrow();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static NotFoundException ticketNotFound() {
        return new NotFoundException("Chamado não encontrado.");
    }

    private static NotFoundException planNotFound() {
        return new NotFoundException("Plano de manutenção não encontrado.");
    }
}
