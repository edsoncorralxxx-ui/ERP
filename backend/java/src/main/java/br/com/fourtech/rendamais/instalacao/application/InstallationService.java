package br.com.fourtech.rendamais.instalacao.application;

import br.com.fourtech.rendamais.acesso.api.CurrentUser;
import br.com.fourtech.rendamais.acesso.api.CurrentUserHolder;
import br.com.fourtech.rendamais.acesso.api.Permissions;
import br.com.fourtech.rendamais.auditoria.api.AuditEntry;
import br.com.fourtech.rendamais.auditoria.api.AuditQuery;
import br.com.fourtech.rendamais.auditoria.api.AuditTrail;
import br.com.fourtech.rendamais.instalacao.domain.Installation;
import br.com.fourtech.rendamais.instalacao.domain.InstallationRecords;
import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.NotFoundException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;
import br.com.fourtech.rendamais.kernel.VersionConflictException;
import br.com.fourtech.rendamais.plataforma.comando.CommandReceipts;
import br.com.fourtech.rendamais.plataforma.eventos.Outbox;
import br.com.fourtech.rendamais.plataforma.web.CorrelationId;
import br.com.fourtech.rendamais.projetos.api.ProjectExecutionApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Instalações (Sprint 14, B09): programar e reprogramar, iniciar e registrar o diário, despesas e pendências, concluir a
 * execução, confirmar o aceite do cliente e cancelar. Iniciar leva o projeto a Instalação; o aceite grava a data de aceite
 * e o início da garantia no equipamento e, com todos aceitos, leva o projeto a Aceito.
 */
@Service
public class InstallationService {

    static final String INSTALLATION = "installation";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private final InstallationRepository repository;
    private final ProjectExecutionApi projects;
    private final AuditTrail audit;
    private final AuditQuery auditQuery;
    private final Outbox outbox;
    private final CommandReceipts receipts;
    private final Clock clock;

    public InstallationService(InstallationRepository repository, ProjectExecutionApi projects, AuditTrail audit, AuditQuery auditQuery,
                               Outbox outbox, CommandReceipts receipts, Clock clock) {
        this.repository = repository;
        this.projects = projects;
        this.audit = audit;
        this.auditQuery = auditQuery;
        this.outbox = outbox;
        this.receipts = receipts;
        this.clock = clock;
    }

    public record ScheduleRequest(UUID equipmentId, Installation.Data data) { }

    public record LogRequest(LocalDate workDate, InstallationRecords.Stage stage, BigDecimal hours, String team, String description) { }

    public record ExpenseRequest(LocalDate expenseDate, InstallationRecords.ExpenseCategory category, String description, Long amountCents,
                                 String receipt) { }

    public record PendingRequest(String description, String responsible, LocalDate dueDate) { }

    public record AcceptanceRequest(LocalDate acceptedOn, String acceptedBy, String acceptanceEvidence, Integer warrantyMonths) { }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    // ───────────── Consultas ─────────────

    @Transactional(readOnly = true)
    public List<InstallationRepository.InstallationView> list(String search, String status, UUID projectId, UUID equipmentId) {
        CurrentUserHolder.require(Permissions.INSTALLATION_READ);
        String s = status == null || status.isBlank() ? "ABERTAS" : status.strip().toUpperCase();
        if (!s.equals("ABERTAS") && !s.equals("TODAS")) {
            try {
                Installation.Status.valueOf(s);
            } catch (IllegalArgumentException e) {
                throw new RuleViolationException("INSTALLATION_INVALID", "Corrija os campos indicados.",
                        List.of(new FieldIssue("status", "Use ABERTAS, TODAS ou uma situação da instalação.")));
            }
        }
        return repository.list(blankToNull(search), s, projectId, equipmentId, 500);
    }

    @Transactional(readOnly = true)
    public InstallationRepository.InstallationView get(UUID id) {
        CurrentUserHolder.require(Permissions.INSTALLATION_READ);
        return repository.find(id).orElseThrow(InstallationService::notFound);
    }

    @Transactional(readOnly = true)
    public List<InstallationRecords.Log> logs(UUID id) {
        get(id);
        return repository.logs(id);
    }

    @Transactional(readOnly = true)
    public List<InstallationRecords.Expense> expenses(UUID id) {
        get(id);
        return repository.expenses(id);
    }

    @Transactional(readOnly = true)
    public List<InstallationRecords.Pending> pendings(UUID id) {
        get(id);
        return repository.pendings(id);
    }

    @Transactional(readOnly = true)
    public List<AuditQuery.AuditRecord> history(UUID id) {
        get(id);
        return auditQuery.history(INSTALLATION, id.toString());
    }

    // ───────────── Comandos ─────────────

    /** ScheduleInstallation: uma instalação viva por equipamento ativo ainda não aceito; repetir a chave devolve a mesma. */
    @Transactional
    public InstallationRepository.InstallationView schedule(String idempotencyKey, UUID equipmentId, Installation.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_SCHEDULE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "ScheduleInstallation", new ScheduleRequest(equipmentId, data));
        if (done.isPresent()) return repository.find(UUID.fromString(done.get())).orElseThrow();
        if (equipmentId == null) {
            throw new RuleViolationException("INSTALLATION_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("equipmentId", "Escolha o equipamento.")));
        }
        var eq = projects.equipmentInfo(equipmentId).orElseThrow(() -> new NotFoundException("Equipamento não encontrado."));
        if (!eq.active()) throw new InvalidStateException("O equipamento " + eq.code() + " foi cancelado com o pedido.");
        if ("ENCERRADO".equals(eq.projectStage())) throw new InvalidStateException("O projeto " + eq.projectCode() + " está encerrado.");
        if (eq.acceptedOn() != null) throw new InvalidStateException("O equipamento " + eq.code() + " já foi aceito pelo cliente.");
        repository.liveInstallationCode(equipmentId).ifPresent(c -> {
            throw new InvalidStateException("O equipamento " + eq.code() + " já tem a instalação " + c + ".");
        });
        Installation i = Installation.schedule(repository.nextCode(), equipmentId, eq.projectId(), data, clock.instant(), user.username());
        repository.insert(i);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("code", new AuditEntry.Change(null, i.code()));
        changes.put("equipment", new AuditEntry.Change(null, eq.code()));
        changes.put("plannedStart", new AuditEntry.Change(null, i.plannedStart().toString()));
        changes.put("plannedEnd", new AuditEntry.Change(null, i.plannedEnd().toString()));
        changes.put("team", new AuditEntry.Change(null, i.team()));
        changes.put("status", new AuditEntry.Change(null, i.status().name()));
        audit.record(new AuditEntry(user.username(), "INSTALLATION_SCHEDULED", INSTALLATION, i.id().toString(), i.version(), null, changes,
                CorrelationId.current()));
        outbox.append("InstallationScheduled", INSTALLATION, i.id().toString(), Map.of("installationId", i.id().toString(),
                "equipmentId", equipmentId.toString(), "plannedStart", i.plannedStart().toString()), user.username());
        receipts.complete(user.username(), key, i.id().toString());
        return repository.find(i.id()).orElseThrow();
    }

    /** Reprogramar datas, equipe e observações; as datas anteriores ficam no histórico. */
    @Transactional
    public InstallationRepository.InstallationView reschedule(UUID id, long expectedVersion, Installation.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_SCHEDULE);
        Installation current = locked(id, expectedVersion);
        return save(current, current.reschedule(data, clock.instant(), user.username()), "INSTALLATION_RESCHEDULED", null, user.username());
    }

    @Transactional
    public InstallationRepository.InstallationView start(UUID id, long expectedVersion, LocalDate on) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_RECORD);
        Installation current = locked(id, expectedVersion);
        Installation next = current.start(on == null ? today() : on, today(), clock.instant(), user.username());
        InstallationRepository.InstallationView v = save(current, next, "INSTALLATION_STARTED", null, user.username());
        if (next != current) projects.installationStarted(current.equipmentId());
        return v;
    }

    /** RecordInstallationExecution: um dia de diário; o primeiro, na instalação programada, inicia a execução nesse dia. */
    @Transactional
    public InstallationRecords.Log recordLog(String idempotencyKey, UUID id, LogRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_RECORD);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "RecordInstallationExecution", r);
        if (done.isPresent()) return find(repository.logs(id), InstallationRecords.Log::id, UUID.fromString(done.get()));
        Installation current = repository.findForUpdate(id).orElseThrow(InstallationService::notFound);
        current.requireExecuting();
        Instant now = clock.instant();
        InstallationRecords.Log log = InstallationRecords.Log.record(id, r.workDate(), r.stage(), r.hours(), r.team(), r.description(), today(),
                now, user.username());
        repository.insert(log);
        Installation next = current.start(log.workDate(), today(), now, user.username());
        if (next != current) {
            save(current, next, "INSTALLATION_STARTED", null, user.username());
            projects.installationStarted(current.equipmentId());
        }
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("workDate", new AuditEntry.Change(null, log.workDate().toString()));
        changes.put("stage", new AuditEntry.Change(null, log.stage().name()));
        changes.put("hours", new AuditEntry.Change(null, log.hours().toPlainString()));
        changes.put("description", new AuditEntry.Change(null, log.description()));
        audit.record(new AuditEntry(user.username(), "INSTALLATION_LOG_RECORDED", INSTALLATION, id.toString(), next.version(), null, changes,
                CorrelationId.current()));
        outbox.append("InstallationExecutionRecorded", INSTALLATION, id.toString(), Map.of("installationId", id.toString(),
                "workDate", log.workDate().toString(), "hours", log.hours().toPlainString()), user.username());
        receipts.complete(user.username(), key, log.id().toString());
        return log;
    }

    /** RecognizeInstallationExpense: despesa de campo, apropriada uma vez (não gera título a pagar). */
    @Transactional
    public InstallationRecords.Expense addExpense(String idempotencyKey, UUID id, ExpenseRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_EXPENSE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "RecognizeInstallationExpense", r);
        if (done.isPresent()) return find(repository.expenses(id), InstallationRecords.Expense::id, UUID.fromString(done.get()));
        Installation current = repository.findForUpdate(id).orElseThrow(InstallationService::notFound);
        if (current.status() == Installation.Status.CANCELADA) throw new InvalidStateException("A instalação " + current.code() + " foi cancelada.");
        InstallationRecords.Expense x = InstallationRecords.Expense.record(id, r.expenseDate(), r.category(), r.description(), r.amountCents(),
                r.receipt(), today(), clock.instant(), user.username());
        repository.insert(x);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("expenseDate", new AuditEntry.Change(null, x.expenseDate().toString()));
        changes.put("category", new AuditEntry.Change(null, x.category().name()));
        changes.put("description", new AuditEntry.Change(null, x.description()));
        changes.put("amountCents", new AuditEntry.Change(null, Long.toString(x.amountCents())));
        audit.record(new AuditEntry(user.username(), "INSTALLATION_EXPENSE_RECOGNIZED", INSTALLATION, id.toString(), current.version(), null,
                changes, CorrelationId.current()));
        outbox.append("ExpenseRecognized", INSTALLATION, id.toString(), Map.of("installationId", id.toString(), "projectId",
                current.projectId().toString(), "amountCents", x.amountCents(), "category", x.category().name()), user.username());
        receipts.complete(user.username(), key, x.id().toString());
        return x;
    }

    @Transactional
    public InstallationRecords.Pending addPending(String idempotencyKey, UUID id, PendingRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_RECORD);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "RecordInstallationPending", r);
        if (done.isPresent()) return find(repository.pendings(id), InstallationRecords.Pending::id, UUID.fromString(done.get()));
        Installation current = repository.findForUpdate(id).orElseThrow(InstallationService::notFound);
        current.requireOpen();
        InstallationRecords.Pending p = InstallationRecords.Pending.open(id, r.description(), r.responsible(), r.dueDate(), clock.instant(),
                user.username());
        repository.insert(p);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("pending", new AuditEntry.Change(null, p.description()));
        if (p.responsible() != null) changes.put("responsible", new AuditEntry.Change(null, p.responsible()));
        if (p.dueDate() != null) changes.put("dueDate", new AuditEntry.Change(null, p.dueDate().toString()));
        audit.record(new AuditEntry(user.username(), "INSTALLATION_PENDING_OPENED", INSTALLATION, id.toString(), current.version(), null, changes,
                CorrelationId.current()));
        receipts.complete(user.username(), key, p.id().toString());
        return p;
    }

    @Transactional
    public InstallationRecords.Pending resolvePending(UUID id, UUID pendingId) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_RECORD);
        Installation current = repository.findForUpdate(id).orElseThrow(InstallationService::notFound);
        current.requireOpen();
        InstallationRecords.Pending p = repository.pendingForUpdate(id, pendingId)
                .orElseThrow(() -> new NotFoundException("Pendência não encontrada."));
        if (!p.open()) return p;
        repository.resolve(pendingId, today(), user.username());
        audit.record(new AuditEntry(user.username(), "INSTALLATION_PENDING_RESOLVED", INSTALLATION, id.toString(), current.version(), null,
                Map.of("pending", new AuditEntry.Change(p.description(), p.description() + " — resolvida")), CorrelationId.current()));
        return find(repository.pendings(id), InstallationRecords.Pending::id, pendingId);
    }

    @Transactional
    public InstallationRepository.InstallationView finish(UUID id, long expectedVersion, LocalDate on) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_RECORD);
        Installation current = locked(id, expectedVersion);
        return save(current, current.finish(on == null ? today() : on, today(), clock.instant(), user.username()), "INSTALLATION_FINISHED", null,
                user.username());
    }

    /** ConfirmAcceptance: grava o aceite e o início da garantia no equipamento (PD-015). */
    @Transactional
    public InstallationRepository.InstallationView accept(UUID id, long expectedVersion, AcceptanceRequest r) {
        CurrentUser user = CurrentUserHolder.require(Permissions.ACCEPTANCE_CONFIRM);
        Installation current = locked(id, expectedVersion);
        var eq = projects.equipmentInfo(current.equipmentId()).orElseThrow();
        int open = (int) repository.pendings(id).stream().filter(InstallationRecords.Pending::open).count();
        Installation next = current.accept(r.acceptedOn(), r.acceptedBy(), r.acceptanceEvidence(), r.warrantyMonths(), today(),
                eq.producedOn() != null, open, clock.instant(), user.username());
        InstallationRepository.InstallationView v = save(current, next, "INSTALLATION_ACCEPTED", null, user.username());
        projects.accepted(current.equipmentId(), next.acceptedOn(), next.warrantyMonths());
        outbox.append("InstallationAccepted", INSTALLATION, id.toString(), Map.of("installationId", id.toString(),
                "equipmentId", current.equipmentId().toString(), "acceptedOn", next.acceptedOn().toString(),
                "warrantyMonths", next.warrantyMonths()), user.username());
        return v;
    }

    @Transactional
    public InstallationRepository.InstallationView cancel(UUID id, long expectedVersion, String reason) {
        CurrentUser user = CurrentUserHolder.require(Permissions.INSTALLATION_SCHEDULE);
        Installation current = locked(id, expectedVersion);
        Installation next = current.cancel(reason, clock.instant(), user.username());
        return save(current, next, "INSTALLATION_CANCELLED", next.statusReason(), user.username());
    }

    // ───────────── Auxiliares ─────────────

    private Installation locked(UUID id, long expectedVersion) {
        Installation current = repository.findForUpdate(id).orElseThrow(InstallationService::notFound);
        if (current.version() != expectedVersion) throw new VersionConflictException(INSTALLATION, expectedVersion, current.version());
        return current;
    }

    private InstallationRepository.InstallationView save(Installation current, Installation next, String action, String reason, String actor) {
        if (next == current) return repository.find(current.id()).orElseThrow();
        if (!repository.update(next, current.version())) {
            throw new VersionConflictException(INSTALLATION, current.version(), current.version() + 1);
        }
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        current.diff(next).forEach((f, v) -> changes.put(f, new AuditEntry.Change(v[0], v[1])));
        audit.record(new AuditEntry(actor, action, INSTALLATION, next.id().toString(), next.version(), reason, changes, CorrelationId.current()));
        if (current.status() != next.status()) {
            outbox.append("InstallationStatusChanged", INSTALLATION, next.id().toString(), Map.of("installationId", next.id().toString(),
                    "from", current.status().name(), "to", next.status().name()), actor);
        }
        return repository.find(next.id()).orElseThrow();
    }

    private static <T> T find(List<T> list, java.util.function.Function<T, UUID> idOf, UUID id) {
        return list.stream().filter(x -> id.equals(idOf.apply(x))).findFirst().orElseThrow();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Instalação não encontrada.");
    }
}
