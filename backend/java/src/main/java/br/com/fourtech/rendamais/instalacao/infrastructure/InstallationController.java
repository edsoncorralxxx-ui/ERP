package br.com.fourtech.rendamais.instalacao.infrastructure;

import br.com.fourtech.rendamais.instalacao.application.InstallationRepository;
import br.com.fourtech.rendamais.instalacao.application.InstallationService;
import br.com.fourtech.rendamais.instalacao.domain.Installation;
import br.com.fourtech.rendamais.instalacao.domain.InstallationRecords;
import br.com.fourtech.rendamais.plataforma.web.HistoryEntry;
import br.com.fourtech.rendamais.plataforma.web.Versions;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Instalações (Sprint 14): lista, ficha com diário, despesas e pendências, e os comandos até o aceite do cliente. */
@RestController
@RequestMapping("/api/v1/installations")
class InstallationController {

    private final InstallationService service;

    InstallationController(InstallationService service) {
        this.service = service;
    }

    record InstallationDto(String id, String code, String equipmentId, String equipmentCode, String model, String serialNumber,
                           String projectId, String projectCode, String customerCode, String customerName, String unitName, String city,
                           LocalDate plannedStart, LocalDate plannedEnd, String team, String status, LocalDate startedOn,
                           LocalDate completedOn, LocalDate acceptedOn, String acceptedBy, String acceptanceEvidence, Integer warrantyMonths,
                           LocalDate warrantyEnd, String statusReason, String notes, boolean late, String hours, String expenseCents,
                           int openPending, int pendingTotal, String version, Instant createdAt, String createdBy, Instant updatedAt,
                           String updatedBy) {
        static InstallationDto of(InstallationRepository.InstallationView v, LocalDate today) {
            Installation i = v.installation();
            LocalDate end = i.acceptedOn() == null || i.warrantyMonths() == null ? null
                    : i.acceptedOn().plusMonths(i.warrantyMonths()).minusDays(1);
            return new InstallationDto(i.id().toString(), i.code(), i.equipmentId().toString(), v.equipmentCode(), v.model(), v.serialNumber(),
                    i.projectId().toString(), v.projectCode(), v.customerCode(), v.customerName(), v.unitName(), v.city(), i.plannedStart(),
                    i.plannedEnd(), i.team(), i.status().name(), i.startedOn(), i.completedOn(), i.acceptedOn(), i.acceptedBy(),
                    i.acceptanceEvidence(), i.warrantyMonths(), end, i.statusReason(), i.notes(), i.late(today), v.hours().toPlainString(),
                    Long.toString(v.expenseCents()), v.openPending(), v.pendingTotal(), Long.toString(i.version()), i.createdAt(),
                    i.createdBy(), i.updatedAt(), i.updatedBy());
        }
    }

    record LogDto(String id, LocalDate workDate, String stage, String hours, String team, String description, Instant createdAt,
                  String createdBy) {
        static LogDto of(InstallationRecords.Log l) {
            return new LogDto(l.id().toString(), l.workDate(), l.stage().name(), l.hours().toPlainString(), l.team(), l.description(),
                    l.createdAt(), l.createdBy());
        }
    }

    record ExpenseDto(String id, LocalDate expenseDate, String category, String description, String amountCents, String receipt,
                      Instant createdAt, String createdBy) {
        static ExpenseDto of(InstallationRecords.Expense x) {
            return new ExpenseDto(x.id().toString(), x.expenseDate(), x.category().name(), x.description(), Long.toString(x.amountCents()),
                    x.receipt(), x.createdAt(), x.createdBy());
        }
    }

    record PendingDto(String id, String description, String responsible, LocalDate dueDate, LocalDate resolvedOn, String resolvedBy,
                      Instant createdAt, String createdBy) {
        static PendingDto of(InstallationRecords.Pending p) {
            return new PendingDto(p.id().toString(), p.description(), p.responsible(), p.dueDate(), p.resolvedOn(), p.resolvedBy(),
                    p.createdAt(), p.createdBy());
        }
    }

    record InstallationRequest(UUID equipmentId, LocalDate plannedStart, LocalDate plannedEnd, String team, String notes) {
        Installation.Data data() {
            return new Installation.Data(plannedStart, plannedEnd, team, notes);
        }
    }

    record LogRequest(LocalDate workDate, String stage, BigDecimal hours, String team, String description) { }

    record ExpenseRequest(LocalDate expenseDate, String category, String description, String amountCents, String receipt) { }

    record DateRequest(LocalDate date) { }

    record ReasonRequest(String reason) { }

    @GetMapping
    List<InstallationDto> list(@RequestParam(value = "search", required = false) String search,
                               @RequestParam(value = "status", required = false) String status,
                               @RequestParam(value = "projectId", required = false) UUID projectId,
                               @RequestParam(value = "equipmentId", required = false) UUID equipmentId) {
        LocalDate today = service.today();
        return service.list(search, status, projectId, equipmentId).stream().map(v -> InstallationDto.of(v, today)).toList();
    }

    @PostMapping
    ResponseEntity<InstallationDto> schedule(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                             @RequestBody InstallationRequest body) {
        return respond(HttpStatus.CREATED, service.schedule(key, body.equipmentId(), body.data()));
    }

    @GetMapping("/{id}")
    ResponseEntity<InstallationDto> get(@PathVariable UUID id) {
        return respond(HttpStatus.OK, service.get(id));
    }

    @PutMapping("/{id}")
    ResponseEntity<InstallationDto> reschedule(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                               @RequestBody InstallationRequest body) {
        return respond(HttpStatus.OK, service.reschedule(id, Versions.required(ifMatch), body.data()));
    }

    @PostMapping("/{id}/start")
    ResponseEntity<InstallationDto> start(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                          @RequestBody(required = false) DateRequest body) {
        return respond(HttpStatus.OK, service.start(id, Versions.required(ifMatch), body == null ? null : body.date()));
    }

    @GetMapping("/{id}/logs")
    List<LogDto> logs(@PathVariable UUID id) {
        return service.logs(id).stream().map(LogDto::of).toList();
    }

    @PostMapping("/{id}/logs")
    ResponseEntity<LogDto> recordLog(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                     @RequestBody LogRequest body) {
        var l = service.recordLog(key, id, new InstallationService.LogRequest(body.workDate(), parse(InstallationRecords.Stage.class, body.stage()),
                body.hours(), body.team(), body.description()));
        return ResponseEntity.status(HttpStatus.CREATED).body(LogDto.of(l));
    }

    @GetMapping("/{id}/expenses")
    List<ExpenseDto> expenses(@PathVariable UUID id) {
        return service.expenses(id).stream().map(ExpenseDto::of).toList();
    }

    @PostMapping("/{id}/expenses")
    ResponseEntity<ExpenseDto> addExpense(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @RequestBody ExpenseRequest body) {
        Long cents;
        try {
            cents = body.amountCents() == null || body.amountCents().isBlank() ? null : Long.parseLong(body.amountCents().strip());
        } catch (NumberFormatException e) {
            cents = null;
        }
        var x = service.addExpense(key, id, new InstallationService.ExpenseRequest(body.expenseDate(),
                parse(InstallationRecords.ExpenseCategory.class, body.category()), body.description(), cents, body.receipt()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ExpenseDto.of(x));
    }

    @GetMapping("/{id}/pendings")
    List<PendingDto> pendings(@PathVariable UUID id) {
        return service.pendings(id).stream().map(PendingDto::of).toList();
    }

    @PostMapping("/{id}/pendings")
    ResponseEntity<PendingDto> addPending(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                          @RequestBody InstallationService.PendingRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(PendingDto.of(service.addPending(key, id, body)));
    }

    @PostMapping("/{id}/pendings/{pendingId}/resolution")
    PendingDto resolvePending(@PathVariable UUID id, @PathVariable UUID pendingId) {
        return PendingDto.of(service.resolvePending(id, pendingId));
    }

    @PostMapping("/{id}/completion")
    ResponseEntity<InstallationDto> finish(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                           @RequestBody(required = false) DateRequest body) {
        return respond(HttpStatus.OK, service.finish(id, Versions.required(ifMatch), body == null ? null : body.date()));
    }

    @PostMapping("/{id}/acceptance")
    ResponseEntity<InstallationDto> accept(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                           @RequestBody InstallationService.AcceptanceRequest body) {
        return respond(HttpStatus.OK, service.accept(id, Versions.required(ifMatch), body));
    }

    @PostMapping("/{id}/cancellation")
    ResponseEntity<InstallationDto> cancel(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                           @RequestBody ReasonRequest body) {
        return respond(HttpStatus.OK, service.cancel(id, Versions.required(ifMatch), body.reason()));
    }

    @GetMapping("/{id}/history")
    List<HistoryEntry> history(@PathVariable UUID id) {
        return service.history(id).stream().map(HistoryEntry::of).toList();
    }

    private ResponseEntity<InstallationDto> respond(HttpStatus status, InstallationRepository.InstallationView v) {
        return ResponseEntity.status(status).eTag("\"" + v.installation().version() + "\"").cacheControl(CacheControl.noStore())
                .body(InstallationDto.of(v, service.today()));
    }

    /** Valor de lista; o que não é da lista vira vazio, e o domínio diz o campo a corrigir. */
    static <E extends Enum<E>> E parse(Class<E> type, String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Enum.valueOf(type, raw.strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
