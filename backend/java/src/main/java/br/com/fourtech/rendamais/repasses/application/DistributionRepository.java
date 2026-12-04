package br.com.fourtech.rendamais.repasses.application;

import br.com.fourtech.rendamais.repasses.domain.DistributionPolicy;
import br.com.fourtech.rendamais.repasses.domain.DistributionRule;
import br.com.fourtech.rendamais.repasses.domain.DistributionRun;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência das regras, execuções e da política de distribuição. */
public interface DistributionRepository {

    /** Regra com a revisão vigente hoje, quantas revisões ela tem e os nomes dos sócios das linhas. */
    record RuleView(DistributionRule rule, DistributionRule.Revision current, int revisions, Map<UUID, String> partnerNames,
                    Map<UUID, String> partnerCodes) { }

    /** Execução com o nome da regra e o nome de cada sócio das linhas. */
    record RunView(DistributionRun run, String ruleCode, String ruleName, int revision, Map<UUID, String> partnerNames,
                   Map<UUID, String> partnerCodes) { }

    record AdjustmentView(UUID id, String code, UUID runId, UUID partnerId, String partnerName, long deltaCents, String reason,
                          java.time.Instant createdAt, String createdBy) { }

    // ───────────── Política ─────────────

    DistributionPolicy policy();

    DistributionPolicy policyForUpdate();

    boolean update(DistributionPolicy policy, long expectedVersion);

    // ───────────── Regra ─────────────

    String nextRuleCode();

    void insert(DistributionRule rule);

    boolean update(DistributionRule rule, long expectedVersion);

    void insert(DistributionRule.Revision revision);

    Optional<DistributionRule> findRuleForUpdate(UUID id);

    Optional<RuleView> findRule(UUID id);

    Optional<DistributionRule> findRuleByName(String name);

    List<RuleView> listRules(boolean includeInactive, int limit);

    /** Revisão vigente na competência: a de maior vigência que já começou até o último dia do mês. */
    Optional<DistributionRule.Revision> revisionFor(UUID ruleId, YearMonth competence);

    Optional<DistributionRule.Revision> findRevision(UUID id);

    List<DistributionRule.Revision> revisionsOf(UUID ruleId);

    int nextRevisionNumber(UUID ruleId);

    // ───────────── Execução ─────────────

    String nextRunCode();

    void insert(DistributionRun run);

    boolean update(DistributionRun run, long expectedVersion);

    /** Apaga uma simulação (ela não cria obrigação nenhuma, então pode ser refeita). */
    void deleteSimulation(UUID id);

    Optional<DistributionRun> findRunForUpdate(UUID id);

    Optional<RunView> findRun(UUID id);

    /** Execução já conferida ou confirmada da regra naquela competência (uma só, pelo índice do banco). */
    Optional<String> liveRunCode(UUID ruleId, YearMonth competence, UUID exceptId);

    /** {@code status}: ABERTAS (simuladas e conferidas), TODAS ou uma situação. */
    List<RunView> listRuns(String status, YearMonth from, YearMonth to, UUID partnerId, int limit);

    /** Bruto já distribuído por sócio nas execuções conferidas e confirmadas de um mês (base da retenção). */
    Map<UUID, Long> grossByPartnerInMonth(YearMonth month, UUID exceptRunId);

    /** Bruto distribuído (conferidas e confirmadas) por competência, no intervalo. */
    Map<YearMonth, Long> grossByCompetence(YearMonth from, YearMonth to);

    /** Bruto e IRRF de um sócio no intervalo. */
    record PartnerTotals(long grossCents, long withholdingCents) {
        long netCents() {
            return grossCents - withholdingCents;
        }
    }

    /** Bruto e IRRF por sócio no intervalo, para o painel e a ficha do sócio. */
    Map<UUID, PartnerTotals> totalsByPartner(YearMonth from, YearMonth to);

    /** IRRF retido por competência, no intervalo. */
    Map<YearMonth, Long> withholdingByCompetence(YearMonth from, YearMonth to);

    // ───────────── Ajustes ─────────────

    String nextAdjustmentCode();

    void insert(AdjustmentView adjustment);

    List<AdjustmentView> adjustmentsOf(UUID runId);
}
