package br.com.fourtech.rendamais.repasses.infrastructure;

import br.com.fourtech.rendamais.plataforma.web.HistoryEntry;
import br.com.fourtech.rendamais.plataforma.web.Versions;
import br.com.fourtech.rendamais.repasses.application.DistributionRepository;
import br.com.fourtech.rendamais.repasses.application.DistributionService;
import br.com.fourtech.rendamais.repasses.domain.DistributionPolicy;
import br.com.fourtech.rendamais.repasses.domain.DistributionRule;
import br.com.fourtech.rendamais.repasses.domain.DistributionRun;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Distribuição de lucros aos sócios (Sprint 15): política, regras versionadas, execuções (simular, conferir,
 * confirmar, ajustar, cancelar) e o painel de lucros.
 */
@RestController
class DistributionController {

    private final DistributionService service;

    DistributionController(DistributionService service) {
        this.service = service;
    }

    /** Percentual na resposta sem zeros à direita: 10 e não 10,0000, como a tela mostra. */
    private static String percent(java.math.BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros().toPlainString();
    }

    // ───────────── DTOs ─────────────

    record PolicyDto(boolean withholdingEnabled, String withholdingPercent, String withholdingThresholdCents, String darfCode,
                     int dueDay, String presumptionGoodsPercent, String presumptionServicesPercent, String exemptDeduction,
                     boolean bookkeeping, String notes, String version, Instant updatedAt, String updatedBy) {
        static PolicyDto of(DistributionPolicy p) {
            return new PolicyDto(p.withholdingEnabled(), percent(p.withholdingPercent()),
                    Long.toString(p.withholdingThresholdCents()), p.darfCode(), p.dueDay(),
                    percent(p.presumptionGoodsPercent()), percent(p.presumptionServicesPercent()),
                    p.exemptDeduction().name(), p.bookkeeping(), p.notes(), Long.toString(p.version()), p.updatedAt(),
                    p.updatedBy());
        }
    }

    record PolicyRequest(Boolean withholdingEnabled, BigDecimal withholdingPercent, String withholdingThresholdCents,
                         BigDecimal presumptionGoodsPercent, BigDecimal presumptionServicesPercent, String exemptDeduction,
                         Boolean bookkeeping, String notes) {
        DistributionPolicy.Data data() {
            Long limite = null;
            if (withholdingThresholdCents != null && !withholdingThresholdCents.isBlank()) {
                try {
                    limite = Long.parseLong(withholdingThresholdCents.strip());
                } catch (NumberFormatException e) {
                    limite = -1L;
                }
            }
            return new DistributionPolicy.Data(withholdingEnabled, withholdingPercent, limite, presumptionGoodsPercent,
                    presumptionServicesPercent, exemptDeduction, bookkeeping, notes);
        }
    }

    record RuleLineDto(String partnerId, String partnerCode, String partnerName, String percent) { }

    record RuleDto(String id, String code, String name, String base, String status, Integer revision, LocalDate validFrom,
                   String reservePercent, String notes, int revisions, List<RuleLineDto> lines, String version, Instant createdAt,
                   String createdBy, Instant updatedAt, String updatedBy) {
        static RuleDto of(DistributionRepository.RuleView v) {
            DistributionRule r = v.rule();
            DistributionRule.Revision rev = v.current();
            List<RuleLineDto> linhas = rev == null ? List.of() : rev.lines().stream().map(l -> new RuleLineDto(
                    l.partnerId().toString(), v.partnerCodes().get(l.partnerId()), v.partnerNames().get(l.partnerId()),
                    percent(l.percent()))).toList();
            return new RuleDto(r.id().toString(), r.code(), r.name(), r.base().name(), r.status().name(),
                    rev == null ? null : rev.revision(), rev == null ? null : rev.validFrom(),
                    rev == null ? null : percent(rev.reservePercent()), rev == null ? null : rev.notes(), v.revisions(),
                    linhas, Long.toString(r.version()), r.createdAt(), r.createdBy(), r.updatedAt(), r.updatedBy());
        }
    }

    record RevisionDto(String id, int revision, LocalDate validFrom, String reservePercent, String notes, List<RuleLineDto> lines,
                       Instant createdAt, String createdBy) { }

    record RuleRequest(String name, LocalDate validFrom, BigDecimal reservePercent, String notes, List<LineRequest> lines) {
        record LineRequest(UUID partnerId, BigDecimal percent) { }

        DistributionRule.Data data() {
            List<DistributionRule.Line> ls = lines == null ? List.of()
                    : lines.stream().map(l -> new DistributionRule.Line(l.partnerId(), l.percent())).toList();
            return new DistributionRule.Data(name, validFrom, reservePercent, notes, ls);
        }
    }

    record RunLineDto(String partnerId, String partnerCode, String partnerName, String percent, String grossCents,
                      String withholdingCents, String netCents, String monthBeforeCents, String titleId) { }

    record RunDto(String id, String code, String ruleId, String ruleCode, String ruleName, int revision, String competence,
                  String base, String baseCents, String availableCents, String exemptLimitCents, String reserveCents,
                  String grossCents, String withholdingCents, String netCents, String taxableCents, String status,
                  Map<String, Object> memory, LocalDate confirmedOn, LocalDate cancelledOn, String statusReason, String notes,
                  String withholdingTitleId, List<RunLineDto> lines, String version, Instant createdAt, String createdBy,
                  Instant updatedAt, String updatedBy) {
        static RunDto of(DistributionRepository.RunView v) {
            DistributionRun r = v.run();
            List<RunLineDto> linhas = r.lines().stream().map(l -> new RunLineDto(l.partnerId().toString(),
                    v.partnerCodes().get(l.partnerId()), v.partnerNames().get(l.partnerId()), percent(l.percent()),
                    Long.toString(l.grossCents()), Long.toString(l.withholdingCents()), Long.toString(l.netCents()),
                    Long.toString(l.monthBeforeCents()), l.titleId() == null ? null : l.titleId().toString())).toList();
            return new RunDto(r.id().toString(), r.code(), r.ruleId().toString(), v.ruleCode(), v.ruleName(), v.revision(),
                    r.competence().toString(), r.base().name(), Long.toString(r.baseCents()), Long.toString(r.availableCents()),
                    Long.toString(r.exemptLimitCents()), Long.toString(r.reserveCents()), Long.toString(r.grossCents()),
                    Long.toString(r.withholdingCents()), Long.toString(r.netCents()), Long.toString(r.taxableCents()),
                    r.status().name(), r.memory(), r.confirmedOn(), r.cancelledOn(), r.statusReason(), r.notes(),
                    r.withholdingTitleId() == null ? null : r.withholdingTitleId().toString(), linhas,
                    Long.toString(r.version()), r.createdAt(), r.createdBy(), r.updatedAt(), r.updatedBy());
        }
    }

    record SimulateRequest(UUID ruleId, String competence, String amountCents, String notes) { }

    record ConfirmRequest(LocalDate paymentDate) { }

    record AdjustRequest(UUID partnerId, String deltaCents, String reason) { }

    record ReasonRequest(String reason) { }

    record AdjustmentDto(String id, String code, String partnerId, String partnerName, String deltaCents, String reason,
                         Instant createdAt, String createdBy) {
        static AdjustmentDto of(DistributionRepository.AdjustmentView a) {
            return new AdjustmentDto(a.id().toString(), a.code(), a.partnerId() == null ? null : a.partnerId().toString(),
                    a.partnerName(), Long.toString(a.deltaCents()), a.reason(), a.createdAt(), a.createdBy());
        }
    }

    record PeriodDto(String competence, String revenueCents, String expenseCents, String dasCents, String resultCents,
                     String exemptLimitCents, String distributedCents, String withholdingCents) {
        static PeriodDto of(DistributionService.PeriodView p) {
            return new PeriodDto(p.competence().toString(), Long.toString(p.revenueCents()), Long.toString(p.expenseCents()),
                    Long.toString(p.dasCents()), Long.toString(p.resultCents()), Long.toString(p.exemptLimitCents()),
                    Long.toString(p.distributedCents()), Long.toString(p.withholdingCents()));
        }
    }

    record PanelDto(int year, String resultYearCents, String distributedYearCents, String withholdingYearCents,
                    String reserveYearCents, String availableCents, String exemptLimitYearCents, String exemptUsedCents,
                    String taxableYearCents, boolean bookkeeping, boolean withholdingEnabled, List<PeriodDto> months,
                    List<PartnerShareDto> partners, List<AlertDto> alerts) { }

    record PartnerShareDto(String partnerId, String code, String name, String grossCents, String withholdingCents,
                           String netCents) { }

    record AlertDto(String level, String text) { }

    // ───────────── Política ─────────────

    @GetMapping("/api/v1/distribution-policy")
    ResponseEntity<PolicyDto> policy() {
        DistributionPolicy p = service.policy();
        return ResponseEntity.ok().eTag("\"" + p.version() + "\"").cacheControl(CacheControl.noStore()).body(PolicyDto.of(p));
    }

    @PutMapping("/api/v1/distribution-policy")
    ResponseEntity<PolicyDto> savePolicy(@RequestHeader(value = "If-Match", required = false) String ifMatch,
                                         @RequestBody PolicyRequest body) {
        DistributionPolicy p = service.savePolicy(Versions.required(ifMatch), body.data());
        return ResponseEntity.ok().eTag("\"" + p.version() + "\"").cacheControl(CacheControl.noStore()).body(PolicyDto.of(p));
    }

    // ───────────── Regra ─────────────

    @GetMapping("/api/v1/distribution-rules")
    List<RuleDto> rules(@RequestParam(value = "includeInactive", defaultValue = "false") boolean includeInactive) {
        return service.rules(includeInactive).stream().map(v -> RuleDto.of(v)).toList();
    }

    @PostMapping("/api/v1/distribution-rules")
    ResponseEntity<RuleDto> createRule(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                       @RequestBody RuleRequest body) {
        return rule(HttpStatus.CREATED, service.createRule(key, body.data()));
    }

    @GetMapping("/api/v1/distribution-rules/{id}")
    ResponseEntity<RuleDto> rule(@PathVariable UUID id) {
        return rule(HttpStatus.OK, service.rule(id));
    }

    @PutMapping("/api/v1/distribution-rules/{id}")
    ResponseEntity<RuleDto> reviseRule(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                       @RequestBody RuleRequest body) {
        return rule(HttpStatus.OK, service.reviseRule(id, Versions.required(ifMatch), body.data()));
    }

    @PostMapping("/api/v1/distribution-rules/{id}/deactivate")
    ResponseEntity<RuleDto> deactivateRule(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return rule(HttpStatus.OK, service.setRuleStatus(id, Versions.required(ifMatch), DistributionRule.Status.INATIVO));
    }

    @PostMapping("/api/v1/distribution-rules/{id}/reactivate")
    ResponseEntity<RuleDto> reactivateRule(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return rule(HttpStatus.OK, service.setRuleStatus(id, Versions.required(ifMatch), DistributionRule.Status.ATIVO));
    }

    @GetMapping("/api/v1/distribution-rules/{id}/revisions")
    List<RevisionDto> revisions(@PathVariable UUID id) {
        return service.revisions(id).stream().map(r -> new RevisionDto(r.id().toString(), r.revision(), r.validFrom(),
                percent(r.reservePercent()), r.notes(), r.lines().stream().map(l -> new RuleLineDto(
                        l.partnerId().toString(), null, null, percent(l.percent()))).toList(), r.createdAt(),
                r.createdBy())).toList();
    }

    @GetMapping("/api/v1/distribution-rules/{id}/history")
    List<HistoryEntry> ruleHistory(@PathVariable UUID id) {
        return service.ruleHistory(id).stream().map(HistoryEntry::of).toList();
    }

    // ───────────── Execução ─────────────

    @GetMapping("/api/v1/distributions")
    List<RunDto> runs(@RequestParam(value = "status", required = false) String status,
                      @RequestParam(value = "from", required = false) String from,
                      @RequestParam(value = "to", required = false) String to,
                      @RequestParam(value = "partnerId", required = false) UUID partnerId) {
        return service.runs(status, competence(from), competence(to), partnerId).stream().map(RunDto::of).toList();
    }

    @PostMapping("/api/v1/distributions")
    ResponseEntity<RunDto> simulate(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                    @RequestBody SimulateRequest body) {
        Long valor = null;
        if (body.amountCents() != null && !body.amountCents().isBlank()) {
            try {
                valor = Long.parseLong(body.amountCents().strip());
            } catch (NumberFormatException e) {
                valor = -1L;
            }
        }
        return run(HttpStatus.CREATED, service.simulate(key, new DistributionRun.Data(body.ruleId(), competence(body.competence()),
                valor, body.notes())));
    }

    @GetMapping("/api/v1/distributions/period")
    PeriodDto period(@RequestParam("competence") String competence) {
        return PeriodDto.of(service.period(competence(competence)));
    }

    @GetMapping("/api/v1/distributions/panel")
    PanelDto panel(@RequestParam(value = "year", required = false) Integer year) {
        DistributionService.Panel p = service.panel(year);
        return new PanelDto(p.year(), Long.toString(p.resultYearCents()), Long.toString(p.distributedYearCents()),
                Long.toString(p.withholdingYearCents()), Long.toString(p.reserveYearCents()), Long.toString(p.availableCents()),
                Long.toString(p.exemptLimitYearCents()), Long.toString(p.exemptUsedCents()), Long.toString(p.taxableYearCents()),
                p.bookkeeping(), p.withholdingEnabled(), p.months().stream().map(PeriodDto::of).toList(),
                p.partners().stream().map(s -> new PartnerShareDto(s.partnerId().toString(), s.code(), s.name(),
                        Long.toString(s.grossCents()), Long.toString(s.withholdingCents()), Long.toString(s.netCents()))).toList(),
                p.alerts().stream().map(a -> new AlertDto(a.level(), a.text())).toList());
    }

    @GetMapping("/api/v1/distributions/{id}")
    ResponseEntity<RunDto> run(@PathVariable UUID id) {
        return run(HttpStatus.OK, service.run(id));
    }

    @DeleteMapping("/api/v1/distributions/{id}")
    ResponseEntity<Void> discard(@PathVariable UUID id) {
        service.discard(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/distributions/{id}/review")
    ResponseEntity<RunDto> review(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return run(HttpStatus.OK, service.review(id, Versions.required(ifMatch)));
    }

    @PostMapping("/api/v1/distributions/{id}/confirmation")
    ResponseEntity<RunDto> confirm(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                   @RequestBody(required = false) ConfirmRequest body) {
        return run(HttpStatus.OK, service.confirm(id, Versions.required(ifMatch), body == null ? null : body.paymentDate()));
    }

    @PostMapping("/api/v1/distributions/{id}/cancellation")
    ResponseEntity<RunDto> cancel(@PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                  @RequestBody ReasonRequest body) {
        return run(HttpStatus.OK, service.cancel(id, Versions.required(ifMatch), body.reason()));
    }

    @GetMapping("/api/v1/distributions/{id}/adjustments")
    List<AdjustmentDto> adjustments(@PathVariable UUID id) {
        return service.adjustments(id).stream().map(AdjustmentDto::of).toList();
    }

    @PostMapping("/api/v1/distributions/{id}/adjustments")
    ResponseEntity<AdjustmentDto> adjust(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @RequestBody AdjustRequest body) {
        long delta;
        try {
            delta = body.deltaCents() == null || body.deltaCents().isBlank() ? 0 : Long.parseLong(body.deltaCents().strip());
        } catch (NumberFormatException e) {
            delta = 0;
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(AdjustmentDto.of(service.adjust(key, id, body.partnerId(), delta,
                body.reason())));
    }

    @GetMapping("/api/v1/distributions/{id}/history")
    List<HistoryEntry> runHistory(@PathVariable UUID id) {
        return service.runHistory(id).stream().map(HistoryEntry::of).toList();
    }

    // ───────────── Auxiliares ─────────────

    private ResponseEntity<RuleDto> rule(HttpStatus status, DistributionRepository.RuleView v) {
        return ResponseEntity.status(status).eTag("\"" + v.rule().version() + "\"").cacheControl(CacheControl.noStore())
                .body(RuleDto.of(v));
    }

    private ResponseEntity<RunDto> run(HttpStatus status, DistributionRepository.RunView v) {
        return ResponseEntity.status(status).eTag("\"" + v.run().version() + "\"").cacheControl(CacheControl.noStore())
                .body(RunDto.of(v));
    }

    /** Competência AAAA-MM; vazio devolve nulo, e o serviço diz o que falta. */
    private static YearMonth competence(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return YearMonth.parse(raw.strip());
        } catch (RuntimeException e) {
            throw new br.com.fourtech.rendamais.kernel.RuleViolationException("DISTRIBUTION_INVALID",
                    "Corrija os campos indicados.",
                    List.of(new br.com.fourtech.rendamais.kernel.DomainException.FieldIssue("competence", "Use AAAA-MM.")));
        }
    }
}
