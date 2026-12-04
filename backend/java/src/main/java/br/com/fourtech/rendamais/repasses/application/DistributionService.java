package br.com.fourtech.rendamais.repasses.application;

import br.com.fourtech.rendamais.acesso.api.CurrentUser;
import br.com.fourtech.rendamais.acesso.api.CurrentUserHolder;
import br.com.fourtech.rendamais.acesso.api.Permissions;
import br.com.fourtech.rendamais.auditoria.api.AuditEntry;
import br.com.fourtech.rendamais.auditoria.api.AuditQuery;
import br.com.fourtech.rendamais.auditoria.api.AuditTrail;
import br.com.fourtech.rendamais.cadastros.api.PartnerQueryApi;
import br.com.fourtech.rendamais.documentos.api.DocumentQueryApi;
import br.com.fourtech.rendamais.financeiro.api.TitleIssuanceApi;
import br.com.fourtech.rendamais.financeiro.api.TitleQueryApi;
import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.Money;
import br.com.fourtech.rendamais.kernel.NotFoundException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;
import br.com.fourtech.rendamais.kernel.VersionConflictException;
import br.com.fourtech.rendamais.plataforma.comando.CommandReceipts;
import br.com.fourtech.rendamais.plataforma.eventos.Outbox;
import br.com.fourtech.rendamais.plataforma.web.CorrelationId;
import br.com.fourtech.rendamais.repasses.domain.DistributionPolicy;
import br.com.fourtech.rendamais.repasses.domain.DistributionRule;
import br.com.fourtech.rendamais.repasses.domain.DistributionRun;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Distribuição de lucros aos sócios (Sprint 15, módulo repasses do B01).
 *
 * <p>Os quatro comandos do catálogo: <b>ReviseDistributionRule</b> (quem recebe e quanto, versionado),
 * <b>SimulateDistribution</b> (rateia sem criar obrigação), <b>ConfirmDistribution</b> (congela a memória e gera um
 * título a pagar por sócio, mais o DARF do IRRF quando há retenção) e <b>AdjustDistribution</b> (correção registrada,
 * sem apagar a execução). Cancelar uma execução cancela os títulos em aberto dela.
 *
 * <p>O resultado disponível e o limite de isenção vêm do {@link ProfitBase}, com os dados que o ERP tem: notas de saída
 * e títulos a pagar. É resultado gerencial, não lucro contábil — e isso aparece na tela.
 */
@Service
public class DistributionService {

    static final String RULE = "distribution_rule";
    static final String RUN = "distribution_run";
    static final String POLICY = "distribution_policy";
    /** Origem dos títulos criados pela distribuição, no financeiro. */
    static final String ORIGIN = "DISTRIBUTION";
    static final String CATEGORY_LUCROS = "DISTRIBUICAO_LUCROS";
    static final String CATEGORY_IRRF = "IRRF_LUCROS";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");

    private final DistributionRepository repository;
    private final PartnerQueryApi partners;
    private final TitleIssuanceApi titleIssuance;
    private final TitleQueryApi titles;
    private final ProfitBase profit;
    private final AuditTrail audit;
    private final AuditQuery auditQuery;
    private final Outbox outbox;
    private final CommandReceipts receipts;
    private final Clock clock;

    public DistributionService(DistributionRepository repository, PartnerQueryApi partners, TitleIssuanceApi titleIssuance,
                               TitleQueryApi titles, DocumentQueryApi documents, AuditTrail audit, AuditQuery auditQuery,
                               Outbox outbox, CommandReceipts receipts, Clock clock) {
        this.repository = repository;
        this.partners = partners;
        this.titleIssuance = titleIssuance;
        this.titles = titles;
        this.profit = new ProfitBase(documents, titles);
        this.audit = audit;
        this.auditQuery = auditQuery;
        this.outbox = outbox;
        this.receipts = receipts;
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    /** Lucro de um período, com o que o ERP calculou e o que já foi distribuído. */
    public record PeriodView(YearMonth competence, long revenueCents, long expenseCents, long dasCents, long resultCents,
                             long exemptLimitCents, long distributedCents, long withholdingCents) { }

    /** Painel de lucros: o ano, mês a mês, por sócio e os avisos. */
    public record Panel(int year, long resultYearCents, long distributedYearCents, long withholdingYearCents,
                        long reserveYearCents, long availableCents, long exemptLimitYearCents, long exemptUsedCents,
                        long taxableYearCents, boolean bookkeeping, boolean withholdingEnabled, List<PeriodView> months,
                        List<PartnerShare> partners, List<Alert> alerts) { }

    public record PartnerShare(UUID partnerId, String code, String name, java.math.BigDecimal percent, long grossCents,
                               long withholdingCents, long netCents) { }

    public record Alert(String level, String text) { }

    // ───────────── Política ─────────────

    @Transactional(readOnly = true)
    public DistributionPolicy policy() {
        CurrentUserHolder.require(Permissions.DISTRIBUTION_READ);
        return repository.policy();
    }

    @Transactional
    public DistributionPolicy savePolicy(long expectedVersion, DistributionPolicy.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_POLICY_ADMIN);
        DistributionPolicy atual = repository.policyForUpdate();
        if (atual.version() != expectedVersion) throw new VersionConflictException(POLICY, expectedVersion, atual.version());
        DistributionPolicy nova = atual.apply(data, clock.instant(), user.username());
        if (!repository.update(nova, expectedVersion)) throw new VersionConflictException(POLICY, expectedVersion, atual.version());
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        atual.diff(nova).forEach((f, v) -> changes.put(f, new AuditEntry.Change(v[0], v[1])));
        audit.record(new AuditEntry(user.username(), "DISTRIBUTION_POLICY_UPDATED", POLICY, "1", nova.version(), null, changes,
                CorrelationId.current()));
        return repository.policy();
    }

    // ───────────── Regra ─────────────

    @Transactional(readOnly = true)
    public List<DistributionRepository.RuleView> rules(boolean includeInactive) {
        CurrentUserHolder.require(Permissions.DISTRIBUTION_READ);
        return repository.listRules(includeInactive, 200);
    }

    @Transactional(readOnly = true)
    public DistributionRepository.RuleView rule(UUID id) {
        CurrentUserHolder.require(Permissions.DISTRIBUTION_READ);
        return repository.findRule(id).orElseThrow(DistributionService::ruleNotFound);
    }

    @Transactional(readOnly = true)
    public List<DistributionRule.Revision> revisions(UUID id) {
        rule(id);
        return repository.revisionsOf(id);
    }

    @Transactional(readOnly = true)
    public List<AuditQuery.AuditRecord> ruleHistory(UUID id) {
        rule(id);
        return auditQuery.history(RULE, id.toString());
    }

    /** Cria a regra com a primeira revisão; o nome é único. */
    @Transactional
    public DistributionRepository.RuleView createRule(String idempotencyKey, DistributionRule.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_RULE_REVISE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "CreateDistributionRule", data);
        if (done.isPresent()) return repository.findRule(UUID.fromString(done.get())).orElseThrow();
        Instant now = clock.instant();
        DistributionRule rule = DistributionRule.create(repository.nextRuleCode(), data.name(), now, user.username());
        repository.findRuleByName(rule.name()).ifPresent(outra -> {
            throw new RuleViolationException("DISTRIBUTION_RULE_DUPLICATE", "Já existe a regra " + outra.code() + " — " + outra.name() + ".",
                    List.of(new FieldIssue("name", "Já usado na regra " + outra.code() + ".")));
        });
        DistributionRule.Revision revision = DistributionRule.validated(rule.id(), 1, data, now, user.username());
        checkSocios(revision);
        repository.insert(rule);
        repository.insert(revision);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("code", new AuditEntry.Change(null, rule.code()));
        changes.put("name", new AuditEntry.Change(null, rule.name()));
        changes.put("base", new AuditEntry.Change(null, rule.base().name()));
        changes.put("revisao", new AuditEntry.Change(null, "1"));
        changes.put("vigencia", new AuditEntry.Change(null, revision.validFrom().toString()));
        changes.put("socios", new AuditEntry.Change(null, Integer.toString(revision.lines().size())));
        audit.record(new AuditEntry(user.username(), "DISTRIBUTION_RULE_CREATED", RULE, rule.id().toString(), rule.version(), null,
                changes, CorrelationId.current()));
        outbox.append("DistributionRuleRevised", RULE, rule.id().toString(), Map.of("ruleId", rule.id().toString(),
                "revision", 1, "validFrom", revision.validFrom().toString()), user.username());
        receipts.complete(user.username(), key, rule.id().toString());
        return repository.findRule(rule.id()).orElseThrow();
    }

    /** ReviseDistributionRule: nova revisão com os sócios e percentuais; as execuções antigas guardam a revisão delas. */
    @Transactional
    public DistributionRepository.RuleView reviseRule(UUID id, long expectedVersion, DistributionRule.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_RULE_REVISE);
        DistributionRule atual = repository.findRuleForUpdate(id).orElseThrow(DistributionService::ruleNotFound);
        if (atual.version() != expectedVersion) throw new VersionConflictException(RULE, expectedVersion, atual.version());
        Instant now = clock.instant();
        int numero = repository.nextRevisionNumber(id);
        DistributionRule.Revision revision = DistributionRule.validated(id, numero, data, now, user.username());
        checkSocios(revision);
        DistributionRule renomeada = data.name() == null || data.name().isBlank() ? atual : atual.rename(data.name(), now, user.username());
        if (renomeada != atual) {
            repository.findRuleByName(renomeada.name()).filter(o -> !o.id().equals(id)).ifPresent(outra -> {
                throw new RuleViolationException("DISTRIBUTION_RULE_DUPLICATE", "Já existe a regra " + outra.code() + ".",
                        List.of(new FieldIssue("name", "Já usado na regra " + outra.code() + ".")));
            });
            if (!repository.update(renomeada, expectedVersion)) throw new VersionConflictException(RULE, expectedVersion, atual.version());
        }
        repository.insert(revision);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("revisao", new AuditEntry.Change(Integer.toString(numero - 1), Integer.toString(numero)));
        changes.put("vigencia", new AuditEntry.Change(null, revision.validFrom().toString()));
        changes.put("reserva", new AuditEntry.Change(null, revision.reservePercent().toPlainString() + "%"));
        changes.put("socios", new AuditEntry.Change(null, Integer.toString(revision.lines().size())));
        audit.record(new AuditEntry(user.username(), "DISTRIBUTION_RULE_REVISED", RULE, id.toString(),
                renomeada == atual ? atual.version() : renomeada.version(), null, changes, CorrelationId.current()));
        outbox.append("DistributionRuleRevised", RULE, id.toString(), Map.of("ruleId", id.toString(), "revision", numero,
                "validFrom", revision.validFrom().toString()), user.username());
        return repository.findRule(id).orElseThrow();
    }

    @Transactional
    public DistributionRepository.RuleView setRuleStatus(UUID id, long expectedVersion, DistributionRule.Status status) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_RULE_REVISE);
        DistributionRule atual = repository.findRuleForUpdate(id).orElseThrow(DistributionService::ruleNotFound);
        if (atual.version() != expectedVersion) throw new VersionConflictException(RULE, expectedVersion, atual.version());
        DistributionRule nova = atual.status(status, clock.instant(), user.username());
        if (nova == atual) return repository.findRule(id).orElseThrow();
        if (!repository.update(nova, expectedVersion)) throw new VersionConflictException(RULE, expectedVersion, atual.version());
        audit.record(new AuditEntry(user.username(), status == DistributionRule.Status.ATIVO ? "DISTRIBUTION_RULE_REACTIVATED"
                : "DISTRIBUTION_RULE_DEACTIVATED", RULE, id.toString(), nova.version(), null,
                Map.of("status", new AuditEntry.Change(atual.status().name(), nova.status().name())), CorrelationId.current()));
        return repository.findRule(id).orElseThrow();
    }

    /** Todo sócio da revisão precisa existir, ter o papel e estar ativo. */
    private void checkSocios(DistributionRule.Revision revision) {
        List<FieldIssue> issues = new ArrayList<>();
        for (int i = 0; i < revision.lines().size(); i++) {
            UUID id = revision.lines().get(i).partnerId();
            var socio = partners.socio(id).orElse(null);
            if (socio == null) issues.add(new FieldIssue("lines[" + i + "].partnerId", "Sócio não encontrado."));
            else if (!socio.active()) issues.add(new FieldIssue("lines[" + i + "].partnerId", "O sócio " + socio.code() + " está inativo."));
        }
        if (!issues.isEmpty()) throw new RuleViolationException("DISTRIBUTION_RULE_INVALID", "Corrija os campos indicados.", issues);
    }

    // ───────────── Execução ─────────────

    @Transactional(readOnly = true)
    public List<DistributionRepository.RunView> runs(String status, YearMonth from, YearMonth to, UUID partnerId) {
        CurrentUserHolder.require(Permissions.DISTRIBUTION_READ);
        String s = status == null || status.isBlank() ? "ABERTAS" : status.strip().toUpperCase();
        if (!s.equals("ABERTAS") && !s.equals("TODAS")) {
            try {
                DistributionRun.Status.valueOf(s);
            } catch (IllegalArgumentException e) {
                throw new RuleViolationException("DISTRIBUTION_INVALID", "Corrija os campos indicados.",
                        List.of(new FieldIssue("status", "Use ABERTAS, TODAS ou uma situação da execução.")));
            }
        }
        YearMonth fim = to == null ? YearMonth.from(today()) : to;
        YearMonth ini = from == null ? fim.minusMonths(23) : from;
        return repository.listRuns(s, ini, fim, partnerId, 500);
    }

    @Transactional(readOnly = true)
    public DistributionRepository.RunView run(UUID id) {
        CurrentUserHolder.require(Permissions.DISTRIBUTION_READ);
        return repository.findRun(id).orElseThrow(DistributionService::runNotFound);
    }

    @Transactional(readOnly = true)
    public List<DistributionRepository.AdjustmentView> adjustments(UUID id) {
        run(id);
        return repository.adjustmentsOf(id);
    }

    @Transactional(readOnly = true)
    public List<AuditQuery.AuditRecord> runHistory(UUID id) {
        run(id);
        return auditQuery.history(RUN, id.toString());
    }

    /** O resultado disponível e o limite de isenção de uma competência, para a tela antes de simular. */
    @Transactional(readOnly = true)
    public PeriodView period(YearMonth competence) {
        CurrentUserHolder.require(Permissions.DISTRIBUTION_READ);
        DistributionPolicy policy = repository.policy();
        ProfitBase.Period p = profit.periods(competence, competence, policy).get(0);
        long distribuido = repository.grossByCompetence(competence, competence).getOrDefault(competence, 0L);
        long retido = repository.withholdingByCompetence(competence, competence).getOrDefault(competence, 0L);
        return new PeriodView(competence, p.revenueCents(), p.expenseCents(), p.dasCents(), p.resultCents(), p.exemptLimitCents(),
                distribuido, retido);
    }

    /**
     * SimulateDistribution: rateia o valor pela revisão vigente na competência, sem criar obrigação. Simular de novo na
     * mesma competência substitui a simulação anterior (ela não gerou nada).
     */
    @Transactional
    public DistributionRepository.RunView simulate(String idempotencyKey, DistributionRun.Data data) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_SIMULATE);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "SimulateDistribution", data);
        if (done.isPresent()) return repository.findRun(UUID.fromString(done.get())).orElseThrow();
        if (data.ruleId() == null || data.competence() == null) {
            throw new RuleViolationException("DISTRIBUTION_INVALID", "Corrija os campos indicados.", List.of(
                    data.ruleId() == null ? new FieldIssue("ruleId", "Escolha a regra.") : new FieldIssue("competence", "Informe a competência.")));
        }
        DistributionRule rule = repository.findRuleForUpdate(data.ruleId()).orElseThrow(DistributionService::ruleNotFound);
        if (rule.status() == DistributionRule.Status.INATIVO) throw new InvalidStateException("A regra " + rule.code() + " está inativa.");
        YearMonth competence = data.competence();
        if (competence.isAfter(YearMonth.from(today()))) {
            throw new RuleViolationException("DISTRIBUTION_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("competence", "A competência não pode ser futura.")));
        }
        repository.liveRunCode(rule.id(), competence, null).ifPresent(code -> {
            throw new InvalidStateException("A competência " + competence + " já tem a execução " + code
                    + "; cancele-a antes de simular outra.");
        });
        DistributionRule.Revision revision = repository.revisionFor(rule.id(), competence)
                .orElseThrow(() -> new RuleViolationException("DISTRIBUTION_NO_REVISION",
                        "A regra " + rule.code() + " não tem revisão vigente em " + competence + ".", List.of()));
        DistributionPolicy policy = repository.policy();
        long disponivel = available(competence, policy);
        long limite = exemptLimitOfYear(competence, policy);
        long usado = exemptUsed(competence);
        long valor = data.amountCents() == null ? Math.max(0, disponivel) : data.amountCents();
        Map<UUID, Long> noMes = repository.grossByPartnerInMonth(competence, null);
        Map<String, Object> origem = origemDoResultado(competence, policy);

        Instant now = clock.instant();
        DistributionRun run = DistributionRun.simulate(repository.nextRunCode(), rule, revision, competence, valor, disponivel,
                limite, usado, policy, noMes, origem, data.notes(), now, user.username());
        repository.insert(run);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("code", new AuditEntry.Change(null, run.code()));
        changes.put("competencia", new AuditEntry.Change(null, competence.toString()));
        changes.put("valor", new AuditEntry.Change(null, Long.toString(valor)));
        changes.put("reserva", new AuditEntry.Change(null, Long.toString(run.reserveCents())));
        changes.put("retencao", new AuditEntry.Change(null, Long.toString(run.withholdingCents())));
        audit.record(new AuditEntry(user.username(), "DISTRIBUTION_SIMULATED", RUN, run.id().toString(), run.version(), null, changes,
                CorrelationId.current()));
        outbox.append("DistributionSimulated", RUN, run.id().toString(), Map.of("runId", run.id().toString(),
                "ruleRevision", revision.revision(), "baseCents", valor), user.username());
        receipts.complete(user.username(), key, run.id().toString());
        return repository.findRun(run.id()).orElseThrow();
    }

    /** Apaga uma simulação: ela não criou nada. */
    @Transactional
    public void discard(UUID id) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_SIMULATE);
        DistributionRun run = repository.findRunForUpdate(id).orElseThrow(DistributionService::runNotFound);
        if (run.status() != DistributionRun.Status.SIMULADA) {
            throw new InvalidStateException("Só a simulação é descartada; a execução " + run.code() + " está "
                    + DistributionRun.label(run.status()) + ". Use Cancelar.");
        }
        repository.deleteSimulation(id);
        audit.record(new AuditEntry(user.username(), "DISTRIBUTION_DISCARDED", RUN, id.toString(), run.version(), null,
                Map.of("code", new AuditEntry.Change(run.code(), null)), CorrelationId.current()));
    }

    /** Aprova o valor simulado: a competência fica reservada para esta execução. */
    @Transactional
    public DistributionRepository.RunView review(UUID id, long expectedVersion) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_SIMULATE);
        DistributionRun atual = locked(id, expectedVersion);
        return save(atual, atual.review(clock.instant(), user.username()), "DISTRIBUTION_REVIEWED", null, user.username());
    }

    /**
     * ConfirmDistribution: congela a memória e gera os títulos a pagar — um por sócio, com o líquido e vencimento no
     * dia informado, e um do DARF do IRRF quando houver retenção (vence no dia 20 do mês seguinte, como o DAS).
     */
    @Transactional
    public DistributionRepository.RunView confirm(UUID id, long expectedVersion, LocalDate paymentDate) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_CONFIRM);
        DistributionRun atual = locked(id, expectedVersion);
        if (!atual.open()) throw new InvalidStateException("A execução " + atual.code() + " está " + DistributionRun.label(atual.status()) + ".");
        LocalDate hoje = today();
        LocalDate vencimento = paymentDate == null ? hoje : paymentDate;
        if (vencimento.isBefore(atual.competence().atDay(1))) {
            throw new RuleViolationException("DISTRIBUTION_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("paymentDate", "O pagamento não pode ser antes da competência.")));
        }
        DistributionPolicy policy = repository.policy();

        // Um título a pagar por sócio, com o líquido. A origem guarda a execução e o sócio: confirmar de novo não duplica.
        List<DistributionRun.Line> comTitulos = new ArrayList<>();
        for (DistributionRun.Line l : atual.lines()) {
            if (l.netCents() <= 0) {
                comTitulos.add(l);
                continue;
            }
            var socio = partners.socio(l.partnerId()).orElseThrow(() -> new NotFoundException("Sócio não encontrado."));
            List<UUID> ids = titleIssuance.issuePayables(new TitleIssuanceApi.PayableRequest(ORIGIN, l.partnerId(), null, hoje,
                    CATEGORY_LUCROS, atual.competence(), List.of(new TitleIssuanceApi.Installment(
                            atual.id() + ":" + l.partnerId(), vencimento, Money.ofCents(l.netCents(), br.com.fourtech.rendamais.kernel.Currency.BRL),
                            "Distribuição de lucros " + atual.code() + " — " + socio.name()))));
            comTitulos.add(new DistributionRun.Line(l.id(), l.partnerId(), l.percent(), l.grossCents(), l.withholdingCents(),
                    l.netCents(), l.monthBeforeCents(), ids.get(0), l.position()));
        }

        // DARF do IRRF retido: um título só, no beneficiário do DAS, vencendo no dia da política do mês seguinte.
        UUID darf = atual.withholdingTitleId();
        if (atual.withholdingCents() > 0) {
            LocalDate vencDarf = atual.competence().plusMonths(1).atDay(Math.min(policy.dueDay(),
                    atual.competence().plusMonths(1).lengthOfMonth()));
            List<UUID> ids = titleIssuance.issuePayables(new TitleIssuanceApi.PayableRequest(ORIGIN, taxBeneficiary(), null, hoje,
                    CATEGORY_IRRF, atual.competence(), List.of(new TitleIssuanceApi.Installment(atual.id() + ":IRRF", vencDarf,
                            Money.ofCents(atual.withholdingCents(), br.com.fourtech.rendamais.kernel.Currency.BRL), "DARF " + policy.darfCode() + " — IRRF sobre lucros "
                            + atual.code()))));
            darf = ids.get(0);
        }

        DistributionRun confirmada = atual.confirm(hoje, comTitulos, darf, clock.instant(), user.username());
        DistributionRepository.RunView view = save(atual, confirmada, "DISTRIBUTION_CONFIRMED", null, user.username());
        List<Map<String, Object>> linhas = confirmada.lines().stream().map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("partnerId", l.partnerId().toString());
            m.put("grossCents", l.grossCents());
            m.put("withholdingCents", l.withholdingCents());
            m.put("netCents", l.netCents());
            return m;
        }).toList();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", id.toString());
        payload.put("ruleRevision", view.revision());
        payload.put("lines", linhas);
        payload.put("titleIds", confirmada.lines().stream().map(DistributionRun.Line::titleId).filter(java.util.Objects::nonNull)
                .map(UUID::toString).toList());
        payload.put("reserveCents", confirmada.reserveCents());
        outbox.append("DistributionConfirmed", RUN, id.toString(), payload, user.username());
        return view;
    }

    /** AdjustDistribution: registra a correção de uma execução confirmada, sem apagar nada. */
    @Transactional
    public DistributionRepository.AdjustmentView adjust(String idempotencyKey, UUID id, UUID partnerId, long deltaCents, String reason) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_ADJUST);
        String key = CommandReceipts.requireKey(idempotencyKey);
        var done = receipts.claim(user.username(), key, "AdjustDistribution", new Object[] {id, partnerId, deltaCents, reason});
        if (done.isPresent()) {
            UUID ajuste = UUID.fromString(done.get());
            return repository.adjustmentsOf(id).stream().filter(a -> a.id().equals(ajuste)).findFirst().orElseThrow();
        }
        DistributionRun run = repository.findRunForUpdate(id).orElseThrow(DistributionService::runNotFound);
        if (run.status() != DistributionRun.Status.CONFIRMADA) {
            throw new InvalidStateException("Só a execução confirmada recebe ajuste; a " + run.code() + " está "
                    + DistributionRun.label(run.status()) + ".");
        }
        String motivo = reason == null ? "" : reason.strip();
        List<FieldIssue> issues = new ArrayList<>();
        if (deltaCents == 0) issues.add(new FieldIssue("deltaCents", "Informe o valor do ajuste."));
        if (motivo.isEmpty()) issues.add(new FieldIssue("reason", "Informe o motivo do ajuste."));
        else if (motivo.length() > 500) issues.add(new FieldIssue("reason", "Máximo de 500 caracteres."));
        if (partnerId != null && run.lines().stream().noneMatch(l -> l.partnerId().equals(partnerId))) {
            issues.add(new FieldIssue("partnerId", "Este sócio não está na execução."));
        }
        if (!issues.isEmpty()) throw new RuleViolationException("DISTRIBUTION_INVALID", "Corrija os campos indicados.", issues);
        var ajuste = new DistributionRepository.AdjustmentView(UUID.randomUUID(), repository.nextAdjustmentCode(), id, partnerId, null,
                deltaCents, motivo, clock.instant(), user.username());
        repository.insert(ajuste);
        audit.record(new AuditEntry(user.username(), "DISTRIBUTION_ADJUSTED", RUN, id.toString(), run.version(), motivo,
                Map.of("ajuste", new AuditEntry.Change(null, ajuste.code() + ": " + deltaCents)), CorrelationId.current()));
        outbox.append("DistributionAdjusted", RUN, id.toString(), Map.of("adjustmentId", ajuste.id().toString(),
                "runId", id.toString(), "deltaCents", deltaCents), user.username());
        receipts.complete(user.username(), key, ajuste.id().toString());
        return repository.adjustmentsOf(id).stream().filter(a -> a.id().equals(ajuste.id())).findFirst().orElseThrow();
    }

    /** Cancela a execução com motivo; os títulos em aberto dela são cancelados, e quem já foi pago impede o cancelamento. */
    @Transactional
    public DistributionRepository.RunView cancel(UUID id, long expectedVersion, String reason) {
        CurrentUser user = CurrentUserHolder.require(Permissions.DISTRIBUTION_CONFIRM);
        DistributionRun atual = locked(id, expectedVersion);
        DistributionRun cancelada = atual.cancel(reason, today(), clock.instant(), user.username());
        if (atual.status() == DistributionRun.Status.CONFIRMADA) {
            List<String> origens = new ArrayList<>();
            atual.lines().stream().filter(l -> l.titleId() != null).forEach(l -> origens.add(atual.id() + ":" + l.partnerId()));
            if (atual.withholdingTitleId() != null) origens.add(atual.id() + ":IRRF");
            if (!origens.isEmpty()) titleIssuance.cancelOpen(ORIGIN, origens, "Distribuição " + atual.code() + " cancelada: "
                    + cancelada.statusReason());
        }
        return save(atual, cancelada, "DISTRIBUTION_CANCELLED", cancelada.statusReason(), user.username());
    }

    // ───────────── Painel ─────────────

    /** Painel de lucros do ano: resultado mês a mês, distribuído, limite de isenção, por sócio e avisos por regra. */
    @Transactional(readOnly = true)
    public Panel panel(Integer year) {
        CurrentUserHolder.require(Permissions.DISTRIBUTION_READ);
        LocalDate hoje = today();
        int ano = year == null ? hoje.getYear() : year;
        YearMonth ini = YearMonth.of(ano, 1);
        YearMonth fim = YearMonth.of(ano, 12);
        DistributionPolicy policy = repository.policy();
        List<ProfitBase.Period> periodos = profit.periods(ini, fim, policy);
        Map<YearMonth, Long> distribuido = repository.grossByCompetence(ini, fim);
        Map<YearMonth, Long> retido = repository.withholdingByCompetence(ini, fim);

        List<PeriodView> meses = new ArrayList<>();
        long resultadoAno = 0;
        long limiteAno = 0;
        for (ProfitBase.Period p : periodos) {
            meses.add(new PeriodView(p.competence(), p.revenueCents(), p.expenseCents(), p.dasCents(), p.resultCents(),
                    p.exemptLimitCents(), distribuido.getOrDefault(p.competence(), 0L), retido.getOrDefault(p.competence(), 0L)));
            resultadoAno += p.resultCents();
            limiteAno += p.exemptLimitCents();
        }
        long distribuidoAno = distribuido.values().stream().mapToLong(Long::longValue).sum();
        long retidoAno = retido.values().stream().mapToLong(Long::longValue).sum();
        long reservaAno = repository.listRuns("TODAS", ini, fim, null, 500).stream()
                .filter(v -> v.run().status() == DistributionRun.Status.CONFERIDA || v.run().status() == DistributionRun.Status.CONFIRMADA)
                .mapToLong(v -> v.run().reserveCents()).sum();
        long tributavelAno = Math.max(0, distribuidoAno - limiteAno);

        // Acumulado de todos os tempos: o lucro de anos anteriores continua distribuível.
        long disponivel = availableUpTo(fim, policy);

        Map<UUID, DistributionRepository.PartnerTotals> porSocio = repository.totalsByPartner(ini, fim);
        var zero = new DistributionRepository.PartnerTotals(0, 0);
        List<PartnerShare> socios = new ArrayList<>();
        for (var s : partners.activeSocios()) {
            var t = porSocio.getOrDefault(s.id(), zero);
            socios.add(new PartnerShare(s.id(), s.code(), s.name(), null, t.grossCents(), t.withholdingCents(), t.netCents()));
        }

        List<Alert> alertas = new ArrayList<>();
        if (tributavelAno > 0) {
            alertas.add(new Alert(policy.bookkeeping() ? "Atenção" : "Crítico",
                    "O distribuído no ano passa em " + reais(tributavelAno) + " o limite de isenção do art. 14 da LC 123. "
                    + (policy.bookkeeping() ? "Com escrituração contábil, o §2º afasta o teto se o lucro apurado comportar."
                    : "Sem escrituração contábil, esse excedente é tributável no sócio.")));
        }
        if (disponivel < 0) {
            alertas.add(new Alert("Crítico", "O distribuído acumulado passa o resultado acumulado em " + reais(-disponivel)
                    + ": antecipação de lucro que ainda não existe."));
        }
        if (!policy.withholdingEnabled()) {
            alertas.add(new Alert("Informativo", "A retenção de 10% (Lei 15.270/2025) está desligada na política. "
                    + "Pagamentos acima de " + reais(policy.withholdingThresholdCents()) + " por sócio no mês saem sem IRRF."));
        }
        if (partners.activeSocios().isEmpty()) {
            alertas.add(new Alert("Crítico", "Nenhum sócio cadastrado: cadastre os sócios em Cadastros → Sócios antes de distribuir."));
        }
        return new Panel(ano, resultadoAno, distribuidoAno, retidoAno, reservaAno, disponivel, limiteAno,
                Math.min(distribuidoAno, limiteAno), tributavelAno, policy.bookkeeping(), policy.withholdingEnabled(), meses,
                socios, alertas);
    }

    // ───────────── Auxiliares ─────────────

    /** Resultado acumulado até a competência menos o já distribuído e reservado: o que ainda pode sair. */
    private long availableUpTo(YearMonth competence, DistributionPolicy policy) {
        YearMonth ini = YearMonth.of(competence.getYear() - 4, 1);
        long resultado = profit.periods(ini, competence, policy).stream().mapToLong(ProfitBase.Period::resultCents).sum();
        long distribuido = repository.grossByCompetence(ini, competence).values().stream().mapToLong(Long::longValue).sum();
        long reservado = repository.listRuns("TODAS", ini, competence, null, 1000).stream()
                .filter(v -> v.run().status() == DistributionRun.Status.CONFERIDA || v.run().status() == DistributionRun.Status.CONFIRMADA)
                .mapToLong(v -> v.run().reserveCents()).sum();
        return resultado - distribuido - reservado;
    }

    private long available(YearMonth competence, DistributionPolicy policy) {
        return availableUpTo(competence, policy);
    }

    /** Limite de isenção do ano-calendário da competência (o art. 14 fala da receita bruta total anual). */
    private long exemptLimitOfYear(YearMonth competence, DistributionPolicy policy) {
        return profit.periods(YearMonth.of(competence.getYear(), 1), competence, policy).stream()
                .mapToLong(ProfitBase.Period::exemptLimitCents).sum();
    }

    private long exemptUsed(YearMonth competence) {
        return repository.grossByCompetence(YearMonth.of(competence.getYear(), 1), competence).values().stream()
                .mapToLong(Long::longValue).sum();
    }

    /**
     * As parcelas que formam o resultado da competência, para a memória de cálculo da execução: receita das notas (por
     * mercadoria e serviço), despesas dos títulos, DAS do período e o resultado. É o que permite conferir o número
     * depois, sem recalcular.
     */
    private Map<String, Object> origemDoResultado(YearMonth competence, DistributionPolicy policy) {
        ProfitBase.Period p = profit.periods(competence, competence, policy).get(0);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("receita", p.revenueCents());
        m.put("receitaMercadoria", p.goodsRevenueCents());
        m.put("receitaServico", p.servicesRevenueCents());
        m.put("despesas", p.expenseCents());
        m.put("das", p.dasCents());
        m.put("resultado", p.resultCents());
        m.put("limiteIsencaoCompetencia", p.exemptLimitCents());
        return m;
    }

    /** Beneficiário do DARF: o mesmo fornecedor de sistema do DAS (Receita Federal), semeado pelas migrações. */
    private UUID taxBeneficiary() {
        return UUID.fromString("00000000-0000-0000-0000-0000000000da");
    }

    private DistributionRun locked(UUID id, long expectedVersion) {
        DistributionRun atual = repository.findRunForUpdate(id).orElseThrow(DistributionService::runNotFound);
        if (atual.version() != expectedVersion) throw new VersionConflictException(RUN, expectedVersion, atual.version());
        return atual;
    }

    private DistributionRepository.RunView save(DistributionRun atual, DistributionRun nova, String action, String reason, String actor) {
        if (nova == atual) return repository.findRun(atual.id()).orElseThrow();
        if (!repository.update(nova, atual.version())) throw new VersionConflictException(RUN, atual.version(), atual.version() + 1);
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("status", new AuditEntry.Change(atual.status().name(), nova.status().name()));
        if (nova.confirmedOn() != null && atual.confirmedOn() == null) {
            changes.put("confirmada", new AuditEntry.Change(null, nova.confirmedOn().toString()));
            changes.put("bruto", new AuditEntry.Change(null, Long.toString(nova.grossCents())));
            changes.put("retencao", new AuditEntry.Change(null, Long.toString(nova.withholdingCents())));
            changes.put("liquido", new AuditEntry.Change(null, Long.toString(nova.netCents())));
        }
        audit.record(new AuditEntry(actor, action, RUN, nova.id().toString(), nova.version(), reason, changes, CorrelationId.current()));
        return repository.findRun(nova.id()).orElseThrow();
    }

    private static String reais(long cents) {
        java.text.NumberFormat f = java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("pt-BR"));
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return "R$ " + f.format(cents / 100.0);
    }

    private static NotFoundException ruleNotFound() {
        return new NotFoundException("Regra de distribuição não encontrada.");
    }

    private static NotFoundException runNotFound() {
        return new NotFoundException("Execução da distribuição não encontrada.");
    }
}
