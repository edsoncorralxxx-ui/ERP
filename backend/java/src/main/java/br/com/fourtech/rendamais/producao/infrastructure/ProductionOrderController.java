package br.com.fourtech.rendamais.producao.infrastructure;

import br.com.fourtech.rendamais.plataforma.web.HistoryEntry;
import br.com.fourtech.rendamais.plataforma.web.Versions;
import br.com.fourtech.rendamais.producao.application.ProductionRepository;
import br.com.fourtech.rendamais.producao.application.ProductionService;
import br.com.fourtech.rendamais.producao.domain.ProductionOrder;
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

/** Ordens de produção (Sprint 14): lista, ficha com etapas e apontamentos, e os comandos da ordem. */
@RestController
@RequestMapping("/api/v1/production-orders")
class ProductionOrderController {

    private final ProductionService service;

    ProductionOrderController(ProductionService service) {
        this.service = service;
    }

    record OrderDto(String id, String code, String equipmentId, String equipmentCode, String model, String serialNumber, String projectId,
                    String projectCode, String customerCode, String customerName, String unitName, String executor, String supplierId,
                    String supplierName, String responsible, LocalDate plannedStart, LocalDate plannedEnd, String bomLabel, String status,
                    LocalDate releasedOn, LocalDate startedOn, LocalDate completedOn, LocalDate cancelledOn, String statusReason,
                    String notes, boolean late, String hours, int stepsDone, int stepsTotal, String version, Instant createdAt,
                    String createdBy, Instant updatedAt, String updatedBy) {
        static OrderDto of(ProductionRepository.OrderView v, LocalDate today) {
            ProductionOrder o = v.order();
            return new OrderDto(o.id().toString(), o.code(), o.equipmentId().toString(), v.equipmentCode(), v.model(), v.serialNumber(),
                    o.projectId().toString(), v.projectCode(), v.customerCode(), v.customerName(), v.unitName(), o.executor().name(),
                    o.supplierId() == null ? null : o.supplierId().toString(), v.supplierName(), o.responsible(), o.plannedStart(),
                    o.plannedEnd(), o.bomLabel(), o.status().name(), o.releasedOn(), o.startedOn(), o.completedOn(), o.cancelledOn(),
                    o.statusReason(), o.notes(), o.late(today), v.hours().toPlainString(), v.stepsDone(), v.stepsTotal(),
                    Long.toString(o.version()), o.createdAt(), o.createdBy(), o.updatedAt(), o.updatedBy());
        }
    }

    record StepDto(int position, String name, String status, LocalDate completedOn, String completedBy, String hours) {
        static StepDto of(ProductionRepository.StepView v) {
            return new StepDto(v.step().position(), v.step().name(), v.step().status().name(), v.step().completedOn(),
                    v.step().completedBy(), v.hours().toPlainString());
        }
    }

    record EntryDto(String id, int position, String stepName, LocalDate workDate, String worker, String hours, String losses,
                    String notes, Instant createdAt, String createdBy) {
        static EntryDto of(ProductionRepository.EntryView v) {
            var e = v.entry();
            return new EntryDto(e.id().toString(), e.position(), v.stepName(), e.workDate(), e.worker(), e.hours().toPlainString(),
                    e.losses(), e.notes(), e.createdAt(), e.createdBy());
        }
    }

    record OrderRequest(UUID equipmentId, UUID projectId, String executor, UUID supplierId, String responsible, LocalDate plannedStart,
                        LocalDate plannedEnd, String notes) {
        ProductionOrder.Data data() {
            ProductionOrder.Executor ex = null;
            if (executor != null && !executor.isBlank()) {
                try {
                    ex = ProductionOrder.Executor.valueOf(executor.strip().toUpperCase());
                } catch (IllegalArgumentException e) {
                    ex = null;
                }
            }
            return new ProductionOrder.Data(ex, supplierId, responsible, plannedStart, plannedEnd, notes);
        }
    }

    record GeneratedDto(List<OrderDto> created, List<String> skipped) { }

    record EntryRequest(Integer position, LocalDate workDate, String worker, BigDecimal hours, String losses, String notes) { }

    record CompletionRequest(LocalDate completedOn) { }

    record ReasonRequest(String reason) { }

    @GetMapping
    List<OrderDto> list(@RequestParam(value = "search", required = false) String search,
                        @RequestParam(value = "status", required = false) String status,
                        @RequestParam(value = "projectId", required = false) UUID projectId,
                        @RequestParam(value = "equipmentId", required = false) UUID equipmentId) {
        LocalDate today = service.today();
        return service.list(search, status, projectId, equipmentId).stream().map(v -> OrderDto.of(v, today)).toList();
    }

    @PostMapping
    ResponseEntity<OrderDto> open(@RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody OrderRequest body) {
        return respond(HttpStatus.CREATED, service.open(key, new ProductionService.OpenRequest(body.equipmentId(), body.data())));
    }

    @PostMapping("/generation")
    GeneratedDto generate(@RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody OrderRequest body) {
        LocalDate today = service.today();
        var g = service.generate(key, new ProductionService.GenerateRequest(body.projectId(), body.data()));
        return new GeneratedDto(g.created().stream().map(v -> OrderDto.of(v, today)).toList(), g.skipped());
    }

    @GetMapping("/{id}")
    ResponseEntity<OrderDto> get(@PathVariable UUID id) {
        return respond(HttpStatus.OK, service.get(id));
    }

    @PutMapping("/{id}")
    ResponseEntity<OrderDto> update(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                    @RequestBody OrderRequest body) {
        return respond(HttpStatus.OK, service.update(id, Versions.required(ifMatch), body.data()));
    }

    @PostMapping("/{id}/release")
    ResponseEntity<OrderDto> release(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return respond(HttpStatus.OK, service.release(id, Versions.required(ifMatch)));
    }

    @GetMapping("/{id}/steps")
    List<StepDto> steps(@PathVariable UUID id) {
        return service.steps(id).stream().map(StepDto::of).toList();
    }

    @PostMapping("/{id}/steps/{position}/completion")
    ResponseEntity<OrderDto> completeStep(@PathVariable UUID id, @PathVariable int position,
                                          @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return respond(HttpStatus.OK, service.completeStep(id, Versions.required(ifMatch), position));
    }

    @GetMapping("/{id}/entries")
    List<EntryDto> entries(@PathVariable UUID id) {
        return service.entries(id).stream().map(EntryDto::of).toList();
    }

    @PostMapping("/{id}/entries")
    ResponseEntity<EntryDto> report(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                    @RequestBody EntryRequest body) {
        var e = service.report(key, id, new ProductionService.EntryRequest(body.position() == null ? 0 : body.position(), body.workDate(),
                body.worker(), body.hours(), body.losses(), body.notes()));
        return ResponseEntity.status(HttpStatus.CREATED).body(EntryDto.of(e));
    }

    @PostMapping("/{id}/completion")
    ResponseEntity<OrderDto> complete(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                      @RequestBody(required = false) CompletionRequest body) {
        return respond(HttpStatus.OK, service.complete(id, Versions.required(ifMatch), body == null ? null : body.completedOn()));
    }

    @PostMapping("/{id}/suspension")
    ResponseEntity<OrderDto> suspend(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                     @RequestBody ReasonRequest body) {
        return respond(HttpStatus.OK, service.suspend(id, Versions.required(ifMatch), body.reason()));
    }

    @PostMapping("/{id}/resumption")
    ResponseEntity<OrderDto> resume(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return respond(HttpStatus.OK, service.resume(id, Versions.required(ifMatch)));
    }

    @PostMapping("/{id}/cancellation")
    ResponseEntity<OrderDto> cancel(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                    @RequestBody ReasonRequest body) {
        return respond(HttpStatus.OK, service.cancel(id, Versions.required(ifMatch), body.reason()));
    }

    @GetMapping("/{id}/history")
    List<HistoryEntry> history(@PathVariable UUID id) {
        return service.history(id).stream().map(HistoryEntry::of).toList();
    }

    private ResponseEntity<OrderDto> respond(HttpStatus status, ProductionRepository.OrderView v) {
        return ResponseEntity.status(status).eTag("\"" + v.order().version() + "\"").cacheControl(CacheControl.noStore())
                .body(OrderDto.of(v, service.today()));
    }
}
