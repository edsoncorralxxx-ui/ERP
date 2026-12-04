package br.com.fourtech.rendamais.producao.application;

import br.com.fourtech.rendamais.acesso.api.CurrentUser;
import br.com.fourtech.rendamais.acesso.api.CurrentUserHolder;
import br.com.fourtech.rendamais.acesso.api.Permissions;
import br.com.fourtech.rendamais.auditoria.api.AuditEntry;
import br.com.fourtech.rendamais.auditoria.api.AuditQuery;
import br.com.fourtech.rendamais.auditoria.api.AuditTrail;
import br.com.fourtech.rendamais.cadastros.api.PartnerQueryApi;
import br.com.fourtech.rendamais.engenharia.api.EquipmentBomQueryApi;
import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.NotFoundException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;
import br.com.fourtech.rendamais.kernel.VersionConflictException;
import br.com.fourtech.rendamais.plataforma.comando.CommandReceipts;
import br.com.fourtech.rendamais.plataforma.eventos.Outbox;
import br.com.fourtech.rendamais.plataforma.web.CorrelationId;
import br.com.fourtech.rendamais.producao.domain.ProductionEntry;
import br.com.fourtech.rendamais.producao.domain.ProductionOrder;
import br.com.fourtech.rendamais.producao.domain.ProductionStep;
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

/**
 * Ordens de produção (Sprint 14, B09): abrir por equipamento (ou para todos os equipamentos do projeto), liberar com a
 * BOM aplicada, apontar horas por etapa, concluir etapas e a ordem, suspender, retomar e cancelar. Liberar leva o
 * projeto a Produção; concluir grava a data de produção no equipamento e, com todos produzidos, leva o projeto a
 * Instalação.
 */
@Service
public class ProductionService {

    static final String ORDER = "production_order";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private final ProductionRepository repository;
    private final ProjectExecutionApi projects;
    private final EquipmentBomQueryApi boms;
    private final PartnerQueryApi partners;
    private final AuditTrail audit;
    private final AuditQuery auditQuery;
    private final Outbox outbox;
    private final CommandReceipts receipts;
    private final Clock clock;

    public ProductionService(ProductionRepository repository, ProjectExecutionApi projects, EquipmentBomQueryApi boms,
                             PartnerQueryApi partners, AuditTrail audit, AuditQuery auditQuery, Outbox outbox, CommandReceipts receipts,
                             Clock clock) {
        this.repository = repository;
        this.projects = projects;
        this.boms = boms;
        this.partners = partners;
        this.audit = audit;
        this.auditQuery = auditQuery;
        this.outbox = outbox;
        this.receipts = receipts;
        this.clock = clock;
    }

    public record OpenRequest(UUID equipmentId, ProductionOrder.Data data) { }

    public record GenerateRequest(UUID projectId, ProductionOrder.Data data) { }

    public record Generated(List<ProductionRepository.OrderView> created, List<String> skipped) { }

    public record EntryRequest(int position, LocalDate workDate, String worker, BigDecimal hours, String losses, String notes) { }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    // ───────────── Consultas ─────────────

    @Transactional(readOnly = true)
    public List<ProductionRepository.OrderView> list(String search, String status, UUID projectId, UUID equipmentId) {
        CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_READ);
        String s = status == null || status.isBlank() ? "ABERTAS" : status.strip().toUpperCase();
        if (!s.equals("ABERTAS") && !s.equals("TODAS")) {
            try {
                ProductionOrder.Status.valueOf(s);
            } catch (IllegalArgumentException e) {
                throw new RuleViolationException("PRODUCTION_ORDER_INVALID", "Corrija os campos indicados.",
                        List.of(new FieldIssue("status", "Use ABERTAS, TODAS ou uma situação da ordem.")));
            }
        }
        return repository.list(blankToNull(search), s, projectId, equipmentId, 500);
    }

    @Transactional(readOnly = true)
    public ProductionRepository.OrderView get(UUID id) {
        CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_READ);
        return repository.find(id).orElseThrow(ProductionService::notFound);
    }

    @Transactional(readOnly = true)
    public List<ProductionRepository.StepView> steps(UUID id) {
        get(id);
        return repository.steps(id);
    }

    @Transactional(readOnly = true)
    public List<ProductionRepository.EntryView> entries(UUID id) {
        get(id);
        return repository.entries(id);
    }

    @Transactional(readOnly = true)
    public List<AuditQuery.AuditRecord> history(UUID id) {
        get(id);
        return auditQuery.history(ORDER, id.toString());
    }

    // ───────────── Comandos ─────────────

    /** CreateProductionOrder: uma ordem viva por equipamento ativo ainda não produzido; repetir a chave devolve a mesma. */
    @Transactional
    public ProductionRepository.OrderView open(String idempotencyKey, OpenRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_CREATE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "CreateProductionOrder", r);
        if (done.isPresent()) return repository.find(UUID.fromString(done.get())).orElseThrow();
        if (r.equipmentId() == null) {
            throw new RuleViolationException("PRODUCTION_ORDER_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("equipmentId", "Escolha o equipamento.")));
        }
        ProjectExecutionApi.EquipmentInfo eq = projects.equipmentInfo(r.equipmentId())
                .orElseThrow(() -> new NotFoundException("Equipamento não encontrado."));
        String refusal = refusal(eq);
        if (refusal != null) throw new InvalidStateException(refusal);
        ProductionOrder order = create(eq, r.data(), user.username());
        receipts.complete(user.username(), key, order.id().toString());
        return repository.find(order.id()).orElseThrow();
    }

    /**
     * Gera as ordens dos equipamentos do projeto que ainda não têm ordem viva nem produção concluída, com as mesmas datas e o
     * mesmo executor. Os demais equipamentos vêm em {@code skipped} com o motivo. Repetir a chave não cria nada e devolve as
     * ordens vivas do projeto.
     */
    @Transactional
    public Generated generate(String idempotencyKey, GenerateRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_CREATE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "GenerateProductionOrders", r);
        if (r.projectId() == null) {
            throw new RuleViolationException("PRODUCTION_ORDER_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("projectId", "Escolha o projeto.")));
        }
        List<ProjectExecutionApi.EquipmentInfo> equipment = projects.projectEquipment(r.projectId());
        if (done.isPresent()) {
            // Repetição: devolve as ordens vivas do projeto, sem criar outras.
            return new Generated(repository.list(null, "TODAS", r.projectId(), null, 1000).stream()
                    .filter(v -> v.order().status() != ProductionOrder.Status.CANCELADA).toList(), List.of());
        }
        if (equipment.isEmpty()) throw new NotFoundException("Projeto sem equipamentos ou não encontrado.");
        ProductionOrder.Data data = r.data().validated();
        List<ProductionRepository.OrderView> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (ProjectExecutionApi.EquipmentInfo eq : equipment) {
            String refusal = refusal(eq);
            if (refusal != null) {
                if (eq.active()) skipped.add(refusal);
                continue;
            }
            created.add(repository.find(create(eq, data, user.username()).id()).orElseThrow());
        }
        receipts.complete(user.username(), key, r.projectId().toString());
        return new Generated(created, skipped);
    }

    private String refusal(ProjectExecutionApi.EquipmentInfo eq) {
        if (!eq.active()) return "O equipamento " + eq.code() + " foi cancelado com o pedido.";
        if ("ENCERRADO".equals(eq.projectStage())) return "O projeto " + eq.projectCode() + " está encerrado.";
        var live = repository.liveOrderCode(eq.id());
        if (live.isPresent()) return "O equipamento " + eq.code() + " já tem a ordem " + live.get() + ".";
        if (eq.producedOn() != null) return "A produção do equipamento " + eq.code() + " já foi concluída.";
        return null;
    }

    private ProductionOrder create(ProjectExecutionApi.EquipmentInfo eq, ProductionOrder.Data data, String actor) {
        if (data == null) {
            throw new RuleViolationException("PRODUCTION_ORDER_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("plannedStart", "Informe o início previsto.")));
        }
        checkSupplier(data);
        Instant now = clock.instant();
        ProductionOrder order = ProductionOrder.open(repository.nextCode(), eq.id(), eq.projectId(), data, now, actor);
        repository.insert(order);
        List<ProductionStep> steps = new ArrayList<>();
        for (int i = 0; i < ProductionOrder.ETAPAS.size(); i++) {
            steps.add(new ProductionStep(UUID.randomUUID(), order.id(), i + 1, ProductionOrder.ETAPAS.get(i), ProductionStep.Status.PENDENTE,
                    null, null));
        }
        repository.insertSteps(steps);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("code", new AuditEntry.Change(null, order.code()));
        changes.put("equipment", new AuditEntry.Change(null, eq.code()));
        changes.put("project", new AuditEntry.Change(null, eq.projectCode()));
        changes.put("plannedStart", new AuditEntry.Change(null, order.plannedStart().toString()));
        changes.put("plannedEnd", new AuditEntry.Change(null, order.plannedEnd().toString()));
        changes.put("executor", new AuditEntry.Change(null, order.executor().name()));
        changes.put("status", new AuditEntry.Change(null, order.status().name()));
        audit.record(new AuditEntry(actor, "PRODUCTION_ORDER_CREATED", ORDER, order.id().toString(), order.version(), null, changes,
                CorrelationId.current()));
        outbox.append("ProductionOrderCreated", ORDER, order.id().toString(), Map.of("orderId", order.id().toString(),
                "equipmentId", eq.id().toString(), "projectId", eq.projectId().toString()), actor);
        return order;
    }

    /** Altera datas, executor, responsável e observações com a versão lida (If-Match). */
    @Transactional
    public ProductionRepository.OrderView update(UUID id, long expectedVersion, ProductionOrder.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_CREATE);
        ProductionOrder current = locked(id, expectedVersion);
        ProductionOrder.Data v = data.validated();
        checkSupplier(v);
        ProductionOrder next = current.update(v, clock.instant(), user.username());
        return save(current, next, "PRODUCTION_ORDER_UPDATED", null, user.username());
    }

    /** ReleaseProductionOrder: exige a BOM aplicada ao equipamento; leva o projeto a Produção. */
    @Transactional
    public ProductionRepository.OrderView release(UUID id, long expectedVersion) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_RELEASE);
        ProductionOrder current = locked(id, expectedVersion);
        var bom = boms.applied(current.equipmentId()).orElseThrow(() -> new RuleViolationException("PRODUCTION_BOM_MISSING",
                "Aplique a BOM ao equipamento antes de liberar a ordem (aba BOM da ficha do equipamento).", List.of()));
        ProductionOrder next = current.release(bom.label(), today(), clock.instant(), user.username());
        ProductionRepository.OrderView v = save(current, next, "PRODUCTION_ORDER_RELEASED", null, user.username());
        projects.productionReleased(current.equipmentId());
        outbox.append("ProductionOrderReleased", ORDER, id.toString(), Map.of("orderId", id.toString(),
                "equipmentId", current.equipmentId().toString(), "bom", bom.label()), user.username());
        return v;
    }

    /** ReportProduction: horas de uma pessoa numa etapa; o primeiro apontamento põe a ordem em produção. */
    @Transactional
    public ProductionRepository.EntryView report(String idempotencyKey, UUID id, EntryRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ENTRY_POST);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "ReportProduction", r);
        if (done.isPresent()) {
            UUID entry = UUID.fromString(done.get());
            return repository.entries(id).stream().filter(e -> e.entry().id().equals(entry)).findFirst().orElseThrow();
        }
        ProductionOrder current = repository.findForUpdate(id).orElseThrow(ProductionService::notFound);
        current.requireWorkable();
        ProductionStep step = step(id, r.position());
        if (step.status() == ProductionStep.Status.CONCLUIDA) {
            throw new InvalidStateException("A etapa " + step.name() + " já foi concluída; o apontamento vai em outra etapa.");
        }
        Instant now = clock.instant();
        ProductionEntry entry = ProductionEntry.record(id, r.position(), r.workDate(), r.worker(), r.hours(), r.losses(), r.notes(), today(),
                now, user.username());
        repository.insert(entry);
        if (step.status() == ProductionStep.Status.PENDENTE) repository.updateStep(step.inProgress());
        ProductionOrder started = current.start(entry.workDate(), now, user.username());
        if (started != current) save(current, started, "PRODUCTION_STARTED", null, user.username());
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("step", new AuditEntry.Change(null, step.name()));
        changes.put("workDate", new AuditEntry.Change(null, entry.workDate().toString()));
        changes.put("worker", new AuditEntry.Change(null, entry.worker()));
        changes.put("hours", new AuditEntry.Change(null, entry.hours().toPlainString()));
        if (entry.losses() != null) changes.put("losses", new AuditEntry.Change(null, entry.losses()));
        audit.record(new AuditEntry(user.username(), "PRODUCTION_REPORTED", ORDER, id.toString(), started.version(), null, changes,
                CorrelationId.current()));
        outbox.append("ProductionReported", ORDER, id.toString(), Map.of("orderId", id.toString(), "position", r.position(),
                "hours", entry.hours().toPlainString(), "workDate", entry.workDate().toString()), user.username());
        receipts.complete(user.username(), key, entry.id().toString());
        return repository.entries(id).stream().filter(e -> e.entry().id().equals(entry.id())).findFirst().orElseThrow();
    }

    /** Conclui uma etapa (com a versão da ordem); a ordem liberada passa a Em produção. */
    @Transactional
    public ProductionRepository.OrderView completeStep(UUID id, long expectedVersion, int position) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ENTRY_POST);
        ProductionOrder current = locked(id, expectedVersion);
        current.requireWorkable();
        ProductionStep step = step(id, position);
        if (step.status() == ProductionStep.Status.CONCLUIDA) throw new InvalidStateException("A etapa " + step.name() + " já foi concluída.");
        Instant now = clock.instant();
        LocalDate today = today();
        repository.updateStep(step.completed(today, user.username()));
        ProductionOrder started = current.start(today, now, user.username());
        ProductionOrder next = started == current ? touch(current, now, user.username()) : started;
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("step", new AuditEntry.Change(step.name(), step.name() + " — concluída"));
        current.diff(next).forEach((f, v) -> changes.put(f, new AuditEntry.Change(v[0], v[1])));
        persist(current, next);
        audit.record(new AuditEntry(user.username(), "PRODUCTION_STEP_COMPLETED", ORDER, id.toString(), next.version(), null, changes,
                CorrelationId.current()));
        return repository.find(id).orElseThrow();
    }

    /** CompleteProductionOrder: todas as etapas concluídas; grava a produção no equipamento e pode levar o projeto a Instalação. */
    @Transactional
    public ProductionRepository.OrderView complete(UUID id, long expectedVersion, LocalDate on) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_COMPLETE);
        ProductionOrder current = locked(id, expectedVersion);
        boolean allDone = repository.stepsForUpdate(id).stream().allMatch(s -> s.status() == ProductionStep.Status.CONCLUIDA);
        LocalDate day = on == null ? today() : on;
        ProductionOrder next = current.complete(day, today(), allDone, clock.instant(), user.username());
        ProductionRepository.OrderView v = save(current, next, "PRODUCTION_ORDER_COMPLETED", null, user.username());
        projects.produced(current.equipmentId(), day);
        outbox.append("ProductionOrderCompleted", ORDER, id.toString(), Map.of("orderId", id.toString(),
                "equipmentId", current.equipmentId().toString(), "completedOn", day.toString()), user.username());
        return v;
    }

    @Transactional
    public ProductionRepository.OrderView suspend(UUID id, long expectedVersion, String reason) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_CREATE);
        ProductionOrder current = locked(id, expectedVersion);
        ProductionOrder next = current.suspend(reason, clock.instant(), user.username());
        return save(current, next, "PRODUCTION_ORDER_SUSPENDED", next.statusReason(), user.username());
    }

    @Transactional
    public ProductionRepository.OrderView resume(UUID id, long expectedVersion) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_CREATE);
        ProductionOrder current = locked(id, expectedVersion);
        ProductionOrder next = current.resume(clock.instant(), user.username());
        return save(current, next, "PRODUCTION_ORDER_RESUMED", null, user.username());
    }

    /** Cancela com motivo enquanto não concluída; os apontamentos ficam; o equipamento pode receber outra ordem. */
    @Transactional
    public ProductionRepository.OrderView cancel(UUID id, long expectedVersion, String reason) {
        CurrentUser user = CurrentUserHolder.require(Permissions.PRODUCTION_ORDER_CREATE);
        ProductionOrder current = locked(id, expectedVersion);
        ProductionOrder next = current.cancel(reason, today(), clock.instant(), user.username());
        return save(current, next, "PRODUCTION_ORDER_CANCELLED", next.statusReason(), user.username());
    }

    // ───────────── Auxiliares ─────────────

    private ProductionOrder locked(UUID id, long expectedVersion) {
        ProductionOrder current = repository.findForUpdate(id).orElseThrow(ProductionService::notFound);
        if (current.version() != expectedVersion) throw new VersionConflictException(ORDER, expectedVersion, current.version());
        return current;
    }

    private ProductionStep step(UUID orderId, int position) {
        return repository.stepsForUpdate(orderId).stream().filter(s -> s.position() == position).findFirst()
                .orElseThrow(() -> new RuleViolationException("PRODUCTION_ENTRY_INVALID", "Corrija os campos indicados.",
                        List.of(new FieldIssue("position", "Escolha uma etapa da ordem."))));
    }

    private void checkSupplier(ProductionOrder.Data d) {
        if (d.supplierId() == null) return;
        var s = partners.supplier(d.supplierId()).orElseThrow(() -> new RuleViolationException("PRODUCTION_ORDER_INVALID",
                "Corrija os campos indicados.", List.of(new FieldIssue("supplierId", "Fornecedor não encontrado."))));
        if (!s.active()) {
            throw new RuleViolationException("PRODUCTION_ORDER_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("supplierId", "O fornecedor " + s.code() + " está inativo.")));
        }
    }

    private static ProductionOrder touch(ProductionOrder o, Instant now, String actor) {
        return new ProductionOrder(o.id(), o.code(), o.equipmentId(), o.projectId(), o.executor(), o.supplierId(), o.responsible(),
                o.plannedStart(), o.plannedEnd(), o.bomLabel(), o.status(), o.releasedOn(), o.startedOn(), o.completedOn(), o.cancelledOn(),
                o.statusReason(), o.notes(), o.version() + 1, o.createdAt(), o.createdBy(), now, actor);
    }

    private void persist(ProductionOrder current, ProductionOrder next) {
        if (!repository.update(next, current.version())) throw new VersionConflictException(ORDER, current.version(), current.version() + 1);
    }

    private ProductionRepository.OrderView save(ProductionOrder current, ProductionOrder next, String action, String reason, String actor) {
        persist(current, next);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        current.diff(next).forEach((f, v) -> changes.put(f, new AuditEntry.Change(v[0], v[1])));
        audit.record(new AuditEntry(actor, action, ORDER, next.id().toString(), next.version(), reason, changes, CorrelationId.current()));
        if (current.status() != next.status()) {
            outbox.append("ProductionOrderStatusChanged", ORDER, next.id().toString(), Map.of("orderId", next.id().toString(),
                    "from", current.status().name(), "to", next.status().name()), actor);
        }
        return repository.find(next.id()).orElseThrow();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Ordem de produção não encontrada.");
    }
}
