package br.com.fourtech.rendamais.posvenda.infrastructure;

import br.com.fourtech.rendamais.plataforma.web.HistoryEntry;
import br.com.fourtech.rendamais.plataforma.web.Versions;
import br.com.fourtech.rendamais.posvenda.application.AfterSalesRepository;
import br.com.fourtech.rendamais.posvenda.application.AfterSalesService;
import br.com.fourtech.rendamais.posvenda.domain.ServiceRecords;
import br.com.fourtech.rendamais.posvenda.domain.ServiceTicket;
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

/** Chamados de assistência (Sprint 14): lista, ficha com atendimentos e peças, e os comandos até o encerramento. */
@RestController
@RequestMapping("/api/v1/service-tickets")
class ServiceTicketController {

    private final AfterSalesService service;

    ServiceTicketController(AfterSalesService service) {
        this.service = service;
    }

    record TicketDto(String id, String code, String equipmentId, String equipmentCode, String model, String serialNumber, String customerId,
                     String customerCode, String customerName, String unitName, String kind, String channel, String contactName, String symptom,
                     String priority, String warranty, LocalDate openedOn, LocalDate dueDate, String responsible, String status,
                     String failureCode, String solution, LocalDate closedOn, String statusReason, String planId, String planCode,
                     LocalDate planDue, boolean late, String hours, int visits, int parts, String version, Instant createdAt, String createdBy,
                     Instant updatedAt, String updatedBy) {
        static TicketDto of(AfterSalesRepository.TicketView v, LocalDate today) {
            ServiceTicket t = v.ticket();
            return new TicketDto(t.id().toString(), t.code(), t.equipmentId().toString(), v.equipmentCode(), v.model(), v.serialNumber(),
                    t.customerId().toString(), v.customerCode(), v.customerName(), v.unitName(), t.kind().name(), t.channel().name(),
                    t.contactName(), t.symptom(), t.priority().name(), t.warranty().name(), t.openedOn(), t.dueDate(), t.responsible(),
                    t.status().name(), t.failureCode() == null ? null : t.failureCode().name(), t.solution(), t.closedOn(), t.statusReason(),
                    t.planId() == null ? null : t.planId().toString(), v.planCode(), t.planDue(), t.late(today), v.hours().toPlainString(),
                    v.visits(), v.parts(), Long.toString(t.version()), t.createdAt(), t.createdBy(), t.updatedAt(), t.updatedBy());
        }
    }

    record VisitDto(String id, LocalDate visitDate, String technician, String mode, String hours, String description, Instant createdAt,
                    String createdBy) {
        static VisitDto of(ServiceRecords.Visit v) {
            return new VisitDto(v.id().toString(), v.visitDate(), v.technician(), v.mode().name(), v.hours().toPlainString(), v.description(),
                    v.createdAt(), v.createdBy());
        }
    }

    record PartDto(String id, String itemId, String itemCode, String description, String quantity, boolean underWarranty, Instant createdAt,
                   String createdBy) {
        static PartDto of(AfterSalesRepository.PartView v) {
            var p = v.part();
            return new PartDto(p.id().toString(), p.itemId() == null ? null : p.itemId().toString(), v.itemCode(), p.description(),
                    p.quantity().stripTrailingZeros().toPlainString(), p.underWarranty(), p.createdAt(), p.createdBy());
        }
    }

    record TicketRequest(UUID equipmentId, String kind, String channel, String contactName, String symptom, String priority, String responsible,
                         LocalDate openedOn) {
        ServiceTicket.Data data() {
            return new ServiceTicket.Data(parse(ServiceTicket.Channel.class, channel), contactName, symptom, parse(ServiceTicket.Priority.class, priority),
                    responsible);
        }
    }

    record VisitRequest(LocalDate visitDate, String technician, String mode, BigDecimal hours, String description) { }

    record CloseRequest(String failureCode, String solution, LocalDate closedOn) { }

    record ReasonRequest(String reason) { }

    @GetMapping
    List<TicketDto> list(@RequestParam(value = "search", required = false) String search,
                         @RequestParam(value = "status", required = false) String status,
                         @RequestParam(value = "kind", required = false) String kind,
                         @RequestParam(value = "equipmentId", required = false) UUID equipmentId,
                         @RequestParam(value = "customerId", required = false) UUID customerId) {
        LocalDate today = service.today();
        return service.list(search, status, kind, equipmentId, customerId).stream().map(v -> TicketDto.of(v, today)).toList();
    }

    @PostMapping
    ResponseEntity<TicketDto> open(@RequestHeader(value = "Idempotency-Key", required = false) String key, @RequestBody TicketRequest body) {
        return respond(HttpStatus.CREATED, service.open(key, new AfterSalesService.OpenRequest(body.equipmentId(),
                parse(ServiceTicket.Kind.class, body.kind()), body.data(), body.openedOn())));
    }

    @GetMapping("/{id}")
    ResponseEntity<TicketDto> get(@PathVariable UUID id) {
        return respond(HttpStatus.OK, service.ticket(id));
    }

    @PutMapping("/{id}")
    ResponseEntity<TicketDto> update(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                     @RequestBody TicketRequest body) {
        return respond(HttpStatus.OK, service.update(id, Versions.required(ifMatch), body.data()));
    }

    @GetMapping("/{id}/visits")
    List<VisitDto> visits(@PathVariable UUID id) {
        return service.visits(id).stream().map(VisitDto::of).toList();
    }

    @PostMapping("/{id}/visits")
    ResponseEntity<VisitDto> recordVisit(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @RequestBody VisitRequest body) {
        var v = service.recordVisit(key, id, new AfterSalesService.VisitRequest(body.visitDate(), body.technician(),
                parse(ServiceRecords.Mode.class, body.mode()), body.hours(), body.description()));
        return ResponseEntity.status(HttpStatus.CREATED).body(VisitDto.of(v));
    }

    @GetMapping("/{id}/parts")
    List<PartDto> parts(@PathVariable UUID id) {
        return service.parts(id).stream().map(PartDto::of).toList();
    }

    @PostMapping("/{id}/parts")
    ResponseEntity<PartDto> addPart(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                    @RequestBody AfterSalesService.PartRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(PartDto.of(service.addPart(key, id, body)));
    }

    @PostMapping("/{id}/closure")
    ResponseEntity<TicketDto> close(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                    @RequestBody CloseRequest body) {
        return respond(HttpStatus.OK, service.close(id, Versions.required(ifMatch), new AfterSalesService.CloseRequest(
                parse(ServiceTicket.FailureCode.class, body.failureCode()), body.solution(), body.closedOn())));
    }

    @PostMapping("/{id}/cancellation")
    ResponseEntity<TicketDto> cancel(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                     @RequestBody ReasonRequest body) {
        return respond(HttpStatus.OK, service.cancel(id, Versions.required(ifMatch), body.reason()));
    }

    @GetMapping("/{id}/history")
    List<HistoryEntry> history(@PathVariable UUID id) {
        return service.ticketHistory(id).stream().map(HistoryEntry::of).toList();
    }

    private ResponseEntity<TicketDto> respond(HttpStatus status, AfterSalesRepository.TicketView v) {
        return ResponseEntity.status(status).eTag("\"" + v.ticket().version() + "\"").cacheControl(CacheControl.noStore())
                .body(TicketDto.of(v, service.today()));
    }

    static <E extends Enum<E>> E parse(Class<E> type, String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Enum.valueOf(type, raw.strip().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
