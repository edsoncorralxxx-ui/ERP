package br.com.fourtech.rendamais.posvenda.infrastructure;

import br.com.fourtech.rendamais.plataforma.web.HistoryEntry;
import br.com.fourtech.rendamais.plataforma.web.Versions;
import br.com.fourtech.rendamais.posvenda.application.AfterSalesRepository;
import br.com.fourtech.rendamais.posvenda.application.AfterSalesService;
import br.com.fourtech.rendamais.posvenda.domain.PreventivePlan;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Planos de manutenção preventiva (Sprint 14) e a geração dos chamados preventivos. */
@RestController
@RequestMapping("/api/v1/preventive-plans")
class PreventivePlanController {

    private final AfterSalesService service;

    PreventivePlanController(AfterSalesService service) {
        this.service = service;
    }

    record PlanDto(String id, String code, String equipmentId, String equipmentCode, String model, String serialNumber, String customerCode,
                   String customerName, String unitName, String description, int intervalDays, LocalDate nextDue, LocalDate lastDone,
                   int revision, String status, String openTicketCode, boolean overdue, String version, Instant createdAt, String createdBy,
                   Instant updatedAt, String updatedBy) {
        static PlanDto of(AfterSalesRepository.PlanView v, LocalDate today) {
            PreventivePlan p = v.plan();
            return new PlanDto(p.id().toString(), p.code(), p.equipmentId().toString(), v.equipmentCode(), v.model(), v.serialNumber(),
                    v.customerCode(), v.customerName(), v.unitName(), p.description(), p.intervalDays(), p.nextDue(), p.lastDone(), p.revision(),
                    p.status().name(), v.openTicketCode(), p.status() == PreventivePlan.Status.ATIVO && p.nextDue().isBefore(today),
                    Long.toString(p.version()), p.createdAt(), p.createdBy(), p.updatedAt(), p.updatedBy());
        }
    }

    record PlanRequest(UUID equipmentId, String description, Integer intervalDays, LocalDate nextDue) {
        PreventivePlan.Data data() {
            return new PreventivePlan.Data(description, intervalDays, nextDue);
        }
    }

    record GenerationDto(List<ServiceTicketController.TicketDto> created, int alreadyOpen) { }

    @GetMapping
    List<PlanDto> list(@RequestParam(value = "search", required = false) String search,
                       @RequestParam(value = "includeInactive", defaultValue = "false") boolean includeInactive,
                       @RequestParam(value = "equipmentId", required = false) UUID equipmentId) {
        LocalDate today = service.today();
        return service.plans(search, includeInactive, equipmentId).stream().map(v -> PlanDto.of(v, today)).toList();
    }

    @PostMapping
    ResponseEntity<PlanDto> create(@RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody PlanRequest body) {
        return respond(HttpStatus.CREATED, service.createPlan(key, new AfterSalesService.PlanRequest(body.equipmentId(), body.data())));
    }

    /** GeneratePreventiveOrders: idempotente pela chave (plano, revisão, data); gerar de novo não cria chamados. */
    @PostMapping("/generation")
    GenerationDto generate() {
        LocalDate today = service.today();
        var g = service.generatePreventive();
        return new GenerationDto(g.created().stream().map(v -> ServiceTicketController.TicketDto.of(v, today)).toList(), g.alreadyOpen());
    }

    @GetMapping("/{id}")
    ResponseEntity<PlanDto> get(@PathVariable UUID id) {
        return respond(HttpStatus.OK, service.plan(id));
    }

    @PutMapping("/{id}")
    ResponseEntity<PlanDto> revise(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                   @RequestBody PlanRequest body) {
        return respond(HttpStatus.OK, service.revisePlan(id, Versions.required(ifMatch), body.data()));
    }

    @PostMapping("/{id}/deactivate")
    ResponseEntity<PlanDto> deactivate(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return respond(HttpStatus.OK, service.setPlanStatus(id, Versions.required(ifMatch), PreventivePlan.Status.INATIVO));
    }

    @PostMapping("/{id}/reactivate")
    ResponseEntity<PlanDto> reactivate(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return respond(HttpStatus.OK, service.setPlanStatus(id, Versions.required(ifMatch), PreventivePlan.Status.ATIVO));
    }

    @GetMapping("/{id}/history")
    List<HistoryEntry> history(@PathVariable UUID id) {
        return service.planHistory(id).stream().map(HistoryEntry::of).toList();
    }

    private ResponseEntity<PlanDto> respond(HttpStatus status, AfterSalesRepository.PlanView v) {
        return ResponseEntity.status(status).eTag("\"" + v.plan().version() + "\"").cacheControl(CacheControl.noStore())
                .body(PlanDto.of(v, service.today()));
    }
}
