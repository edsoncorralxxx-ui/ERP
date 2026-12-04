package br.com.fourtech.rendamais.repasses.infrastructure;

import br.com.fourtech.rendamais.repasses.application.DistributionRepository;
import br.com.fourtech.rendamais.repasses.domain.DistributionPolicy;
import br.com.fourtech.rendamais.repasses.domain.DistributionRule;
import br.com.fourtech.rendamais.repasses.domain.DistributionRun;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcDistributionRepository implements DistributionRepository {

    private static final TypeReference<Map<String, Object>> MAPA = new TypeReference<>() { };

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcDistributionRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // ───────────── Política ─────────────

    @Override
    public DistributionPolicy policy() {
        return jdbc.sql("select * from distribution_policy where id = 1").query(JdbcDistributionRepository::policyRow).single();
    }

    @Override
    public DistributionPolicy policyForUpdate() {
        return jdbc.sql("select * from distribution_policy where id = 1 for update").query(JdbcDistributionRepository::policyRow).single();
    }

    @Override
    public boolean update(DistributionPolicy p, long expectedVersion) {
        return jdbc.sql("""
                update distribution_policy set withholding_enabled = :reter, withholding_percent = :percentual,
                       withholding_threshold_cents = :limite, presumption_goods_percent = :mercadorias,
                       presumption_services_percent = :servicos, exempt_deduction = :deducao, bookkeeping = :escrituracao,
                       notes = :notas, version = :version, updated_at = :updatedAt, updated_by = :updatedBy
                 where id = 1 and version = :expected
                """).param("reter", p.withholdingEnabled()).param("percentual", p.withholdingPercent())
                .param("limite", p.withholdingThresholdCents()).param("mercadorias", p.presumptionGoodsPercent())
                .param("servicos", p.presumptionServicesPercent()).param("deducao", p.exemptDeduction().name())
                .param("escrituracao", p.bookkeeping()).param("notas", p.notes()).param("version", p.version())
                .param("updatedAt", ts(p.updatedAt())).param("updatedBy", p.updatedBy()).param("expected", expectedVersion)
                .update() == 1;
    }

    private static DistributionPolicy policyRow(ResultSet rs, int n) throws SQLException {
        return new DistributionPolicy(rs.getBoolean("withholding_enabled"), rs.getBigDecimal("withholding_percent"),
                rs.getLong("withholding_threshold_cents"), rs.getString("withholding_darf_code"), rs.getInt("withholding_due_day"),
                rs.getBigDecimal("presumption_goods_percent"), rs.getBigDecimal("presumption_services_percent"),
                DistributionPolicy.Deduction.valueOf(rs.getString("exempt_deduction")), rs.getBoolean("bookkeeping"),
                rs.getString("notes"), rs.getLong("version"), instant(rs, "updated_at"), rs.getString("updated_by"));
    }

    // ───────────── Regra ─────────────

    @Override
    public String nextRuleCode() {
        return String.format("RD-%04d", jdbc.sql("select nextval('distribution_rule_code_seq')").query(Long.class).single());
    }

    @Override
    public void insert(DistributionRule r) {
        jdbc.sql("""
                insert into distribution_rule (id, code, name, base, status, version, created_at, created_by, updated_at, updated_by)
                values (:id, :code, :name, :base, :status, :version, :createdAt, :createdBy, :updatedAt, :updatedBy)
                """).param("id", r.id()).param("code", r.code()).param("name", r.name()).param("base", r.base().name())
                .param("status", r.status().name()).param("version", r.version()).param("createdAt", ts(r.createdAt()))
                .param("createdBy", r.createdBy()).param("updatedAt", ts(r.updatedAt())).param("updatedBy", r.updatedBy())
                .update();
    }

    @Override
    public boolean update(DistributionRule r, long expectedVersion) {
        return jdbc.sql("""
                update distribution_rule set name = :name, status = :status, version = :version, updated_at = :updatedAt,
                       updated_by = :updatedBy where id = :id and version = :expected
                """).param("name", r.name()).param("status", r.status().name()).param("version", r.version())
                .param("updatedAt", ts(r.updatedAt())).param("updatedBy", r.updatedBy()).param("id", r.id())
                .param("expected", expectedVersion).update() == 1;
    }

    @Override
    public void insert(DistributionRule.Revision rev) {
        jdbc.sql("""
                insert into distribution_rule_revision (id, rule_id, revision, valid_from, reserve_percent, notes, created_at, created_by)
                values (:id, :rule, :revision, :validFrom, :reserva, :notas, :createdAt, :createdBy)
                """).param("id", rev.id()).param("rule", rev.ruleId()).param("revision", rev.revision())
                .param("validFrom", Date.valueOf(rev.validFrom())).param("reserva", rev.reservePercent()).param("notas", rev.notes())
                .param("createdAt", ts(rev.createdAt())).param("createdBy", rev.createdBy()).update();
        int pos = 0;
        for (DistributionRule.Line l : rev.lines()) {
            jdbc.sql("""
                    insert into distribution_rule_line (id, revision_id, partner_id, percent, position)
                    values (:id, :revision, :partner, :percent, :position)
                    """).param("id", UUID.randomUUID()).param("revision", rev.id()).param("partner", l.partnerId())
                    .param("percent", l.percent()).param("position", pos++).update();
        }
    }

    @Override
    public Optional<DistributionRule> findRuleForUpdate(UUID id) {
        return jdbc.sql("select * from distribution_rule where id = :id for update").param("id", id)
                .query(JdbcDistributionRepository::rule).optional();
    }

    @Override
    public Optional<RuleView> findRule(UUID id) {
        return jdbc.sql("select * from distribution_rule where id = :id").param("id", id).query(JdbcDistributionRepository::rule)
                .optional().map(this::ruleView);
    }

    @Override
    public Optional<DistributionRule> findRuleByName(String name) {
        return jdbc.sql("select * from distribution_rule where lower(name) = lower(:name)").param("name", name)
                .query(JdbcDistributionRepository::rule).optional();
    }

    @Override
    public List<RuleView> listRules(boolean includeInactive, int limit) {
        return jdbc.sql("""
                select * from distribution_rule where (:all or status = 'ATIVO') order by code limit :limit
                """).param("all", includeInactive).param("limit", limit).query(JdbcDistributionRepository::rule).list()
                .stream().map(this::ruleView).toList();
    }

    private RuleView ruleView(DistributionRule r) {
        int revisoes = jdbc.sql("select count(*)::int from distribution_rule_revision where rule_id = :r").param("r", r.id())
                .query(Integer.class).single();
        DistributionRule.Revision vigente = revisionFor(r.id(), YearMonth.now(java.time.ZoneId.of("America/Sao_Paulo"))).orElse(null);
        Map<UUID, String> nomes = new LinkedHashMap<>();
        Map<UUID, String> codigos = new LinkedHashMap<>();
        if (vigente != null && !vigente.lines().isEmpty()) {
            jdbc.sql("select id, code, legal_name from partner where id = any (:ids)")
                    .param("ids", vigente.lines().stream().map(DistributionRule.Line::partnerId).toArray(UUID[]::new))
                    .query((rs, n) -> {
                        UUID id = rs.getObject(1, UUID.class);
                        codigos.put(id, rs.getString(2));
                        return nomes.put(id, rs.getString(3));
                    }).list();
        }
        return new RuleView(r, vigente, revisoes, nomes, codigos);
    }

    @Override
    public Optional<DistributionRule.Revision> revisionFor(UUID ruleId, YearMonth competence) {
        return jdbc.sql("""
                select * from distribution_rule_revision where rule_id = :r and valid_from <= :fim
                 order by valid_from desc, revision desc limit 1
                """).param("r", ruleId).param("fim", Date.valueOf(competence.atEndOfMonth()))
                .query(JdbcDistributionRepository::revision).optional().map(this::withLines);
    }

    @Override
    public Optional<DistributionRule.Revision> findRevision(UUID id) {
        return jdbc.sql("select * from distribution_rule_revision where id = :id").param("id", id)
                .query(JdbcDistributionRepository::revision).optional().map(this::withLines);
    }

    @Override
    public List<DistributionRule.Revision> revisionsOf(UUID ruleId) {
        return jdbc.sql("select * from distribution_rule_revision where rule_id = :r order by revision desc").param("r", ruleId)
                .query(JdbcDistributionRepository::revision).list().stream().map(this::withLines).toList();
    }

    @Override
    public int nextRevisionNumber(UUID ruleId) {
        return jdbc.sql("select coalesce(max(revision), 0)::int + 1 from distribution_rule_revision where rule_id = :r")
                .param("r", ruleId).query(Integer.class).single();
    }

    private DistributionRule.Revision withLines(DistributionRule.Revision rev) {
        List<DistributionRule.Line> linhas = jdbc.sql("""
                select partner_id, percent from distribution_rule_line where revision_id = :r order by position
                """).param("r", rev.id())
                .query((rs, n) -> new DistributionRule.Line(rs.getObject(1, UUID.class), rs.getBigDecimal(2))).list();
        return new DistributionRule.Revision(rev.id(), rev.ruleId(), rev.revision(), rev.validFrom(), rev.reservePercent(),
                rev.notes(), linhas, rev.createdAt(), rev.createdBy());
    }

    private static DistributionRule rule(ResultSet rs, int n) throws SQLException {
        return new DistributionRule(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                DistributionRule.Base.valueOf(rs.getString("base")), DistributionRule.Status.valueOf(rs.getString("status")),
                rs.getLong("version"), instant(rs, "created_at"), rs.getString("created_by"), instant(rs, "updated_at"),
                rs.getString("updated_by"));
    }

    private static DistributionRule.Revision revision(ResultSet rs, int n) throws SQLException {
        return new DistributionRule.Revision(rs.getObject("id", UUID.class), rs.getObject("rule_id", UUID.class),
                rs.getInt("revision"), localDate(rs, "valid_from"), rs.getBigDecimal("reserve_percent"), rs.getString("notes"),
                List.of(), instant(rs, "created_at"), rs.getString("created_by"));
    }

    // ───────────── Execução ─────────────

    @Override
    public String nextRunCode() {
        return String.format("DL-%06d", jdbc.sql("select nextval('distribution_run_code_seq')").query(Long.class).single());
    }

    @Override
    public void insert(DistributionRun r) {
        jdbc.sql("""
                insert into distribution_run (id, code, rule_id, revision_id, competence, base, base_cents, available_cents,
                       exempt_limit_cents, reserve_cents, gross_cents, withholding_cents, net_cents, taxable_cents, status, memory,
                       policy_version, confirmed_on, cancelled_on, status_reason, notes, withholding_title_id, version, created_at,
                       created_by, updated_at, updated_by)
                values (:id, :code, :rule, :revision, :competence, :base, :base_cents, :disponivel, :limite, :reserva, :bruto,
                        :retencao, :liquido, :tributavel, :status, cast(:memoria as jsonb), :politica, :confirmada, :cancelada,
                        :motivo, :notas, :darf, :version, :createdAt, :createdBy, :updatedAt, :updatedBy)
                """).param("id", r.id()).param("code", r.code()).param("rule", r.ruleId()).param("revision", r.revisionId())
                .param("competence", Date.valueOf(r.competence().atDay(1))).param("base", r.base().name())
                .param("base_cents", r.baseCents()).param("disponivel", r.availableCents()).param("limite", r.exemptLimitCents())
                .param("reserva", r.reserveCents()).param("bruto", r.grossCents()).param("retencao", r.withholdingCents())
                .param("liquido", r.netCents()).param("tributavel", r.taxableCents()).param("status", r.status().name())
                .param("memoria", json.writeValueAsString(r.memory())).param("politica", r.policyVersion())
                .param("confirmada", date(r.confirmedOn())).param("cancelada", date(r.cancelledOn())).param("motivo", r.statusReason())
                .param("notas", r.notes()).param("darf", r.withholdingTitleId()).param("version", r.version())
                .param("createdAt", ts(r.createdAt())).param("createdBy", r.createdBy()).param("updatedAt", ts(r.updatedAt()))
                .param("updatedBy", r.updatedBy()).update();
        insertLines(r);
    }

    private void insertLines(DistributionRun r) {
        for (DistributionRun.Line l : r.lines()) {
            jdbc.sql("""
                    insert into distribution_run_line (id, run_id, partner_id, percent, gross_cents, withholding_cents, net_cents,
                           month_before_cents, title_id, position)
                    values (:id, :run, :partner, :percent, :bruto, :retencao, :liquido, :antes, :titulo, :position)
                    """).param("id", l.id()).param("run", r.id()).param("partner", l.partnerId()).param("percent", l.percent())
                    .param("bruto", l.grossCents()).param("retencao", l.withholdingCents()).param("liquido", l.netCents())
                    .param("antes", l.monthBeforeCents()).param("titulo", l.titleId()).param("position", l.position()).update();
        }
    }

    @Override
    public boolean update(DistributionRun r, long expectedVersion) {
        boolean ok = jdbc.sql("""
                update distribution_run set status = :status, confirmed_on = :confirmada, cancelled_on = :cancelada,
                       status_reason = :motivo, withholding_title_id = :darf, version = :version, updated_at = :updatedAt,
                       updated_by = :updatedBy
                 where id = :id and version = :expected
                """).param("status", r.status().name()).param("confirmada", date(r.confirmedOn()))
                .param("cancelada", date(r.cancelledOn())).param("motivo", r.statusReason()).param("darf", r.withholdingTitleId())
                .param("version", r.version()).param("updatedAt", ts(r.updatedAt())).param("updatedBy", r.updatedBy())
                .param("id", r.id()).param("expected", expectedVersion).update() == 1;
        if (!ok) return false;
        // Os títulos entram nas linhas na confirmação; o resto da linha não muda depois da simulação.
        for (DistributionRun.Line l : r.lines()) {
            jdbc.sql("update distribution_run_line set title_id = :titulo where id = :id").param("titulo", l.titleId())
                    .param("id", l.id()).update();
        }
        return true;
    }

    @Override
    public void deleteSimulation(UUID id) {
        jdbc.sql("delete from distribution_run where id = :id and status = 'SIMULADA'").param("id", id).update();
    }

    @Override
    public Optional<DistributionRun> findRunForUpdate(UUID id) {
        return jdbc.sql("select * from distribution_run where id = :id for update").param("id", id)
                .query(this::run).optional().map(this::withRunLines);
    }

    @Override
    public Optional<RunView> findRun(UUID id) {
        return jdbc.sql("select * from distribution_run where id = :id").param("id", id).query(this::run).optional()
                .map(this::withRunLines).map(this::runView);
    }

    @Override
    public Optional<String> liveRunCode(UUID ruleId, YearMonth competence, UUID exceptId) {
        return jdbc.sql("""
                select code from distribution_run where rule_id = :r and competence = :c
                   and status in ('CONFERIDA', 'CONFIRMADA') and (cast(:except as uuid) is null or id <> cast(:except as uuid))
                 limit 1
                """).param("r", ruleId).param("c", Date.valueOf(competence.atDay(1))).param("except", exceptId)
                .query(String.class).optional();
    }

    @Override
    public List<RunView> listRuns(String status, YearMonth from, YearMonth to, UUID partnerId, int limit) {
        return jdbc.sql("""
                select r.* from distribution_run r
                 where (cast(:status as varchar) = 'TODAS'
                        or (cast(:status as varchar) = 'ABERTAS' and r.status in ('SIMULADA', 'CONFERIDA'))
                        or r.status = cast(:status as varchar))
                   and r.competence >= :de and r.competence <= :ate
                   and (cast(:socio as uuid) is null
                        or exists (select 1 from distribution_run_line l where l.run_id = r.id and l.partner_id = cast(:socio as uuid)))
                 order by r.competence desc, r.code desc limit :limit
                """).param("status", status).param("de", Date.valueOf(from.atDay(1))).param("ate", Date.valueOf(to.atDay(1)))
                .param("socio", partnerId).param("limit", limit).query(this::run).list()
                .stream().map(this::withRunLines).map(this::runView).toList();
    }

    @Override
    public Map<UUID, Long> grossByPartnerInMonth(YearMonth month, UUID exceptRunId) {
        Map<UUID, Long> saida = new LinkedHashMap<>();
        jdbc.sql("""
                select l.partner_id, coalesce(sum(l.gross_cents), 0) from distribution_run r
                  join distribution_run_line l on l.run_id = r.id
                 where r.competence = :c and r.status in ('CONFERIDA', 'CONFIRMADA')
                   and (cast(:except as uuid) is null or r.id <> cast(:except as uuid))
                 group by l.partner_id
                """).param("c", Date.valueOf(month.atDay(1))).param("except", exceptRunId)
                .query((rs, n) -> saida.put(rs.getObject(1, UUID.class), rs.getLong(2))).list();
        return saida;
    }

    @Override
    public Map<YearMonth, Long> grossByCompetence(YearMonth from, YearMonth to) {
        Map<YearMonth, Long> saida = new LinkedHashMap<>();
        jdbc.sql("""
                select competence, coalesce(sum(gross_cents), 0) from distribution_run
                 where competence >= :de and competence <= :ate and status in ('CONFERIDA', 'CONFIRMADA')
                 group by competence order by competence
                """).param("de", Date.valueOf(from.atDay(1))).param("ate", Date.valueOf(to.atDay(1)))
                .query((rs, n) -> saida.put(YearMonth.from(rs.getDate(1).toLocalDate()), rs.getLong(2))).list();
        return saida;
    }

    @Override
    public Map<UUID, PartnerTotals> totalsByPartner(YearMonth from, YearMonth to) {
        Map<UUID, PartnerTotals> saida = new LinkedHashMap<>();
        jdbc.sql("""
                select l.partner_id, coalesce(sum(l.gross_cents), 0), coalesce(sum(l.withholding_cents), 0) from distribution_run r
                  join distribution_run_line l on l.run_id = r.id
                 where r.competence >= :de and r.competence <= :ate and r.status in ('CONFERIDA', 'CONFIRMADA')
                 group by l.partner_id
                """).param("de", Date.valueOf(from.atDay(1))).param("ate", Date.valueOf(to.atDay(1)))
                .query((rs, n) -> saida.put(rs.getObject(1, UUID.class), new PartnerTotals(rs.getLong(2), rs.getLong(3)))).list();
        return saida;
    }

    @Override
    public Map<YearMonth, Long> withholdingByCompetence(YearMonth from, YearMonth to) {
        Map<YearMonth, Long> saida = new LinkedHashMap<>();
        jdbc.sql("""
                select competence, coalesce(sum(withholding_cents), 0) from distribution_run
                 where competence >= :de and competence <= :ate and status in ('CONFERIDA', 'CONFIRMADA')
                 group by competence order by competence
                """).param("de", Date.valueOf(from.atDay(1))).param("ate", Date.valueOf(to.atDay(1)))
                .query((rs, n) -> saida.put(YearMonth.from(rs.getDate(1).toLocalDate()), rs.getLong(2))).list();
        return saida;
    }

    private DistributionRun withRunLines(DistributionRun r) {
        List<DistributionRun.Line> linhas = jdbc.sql("""
                select * from distribution_run_line where run_id = :r order by position
                """).param("r", r.id()).query((rs, n) -> new DistributionRun.Line(rs.getObject("id", UUID.class),
                rs.getObject("partner_id", UUID.class), rs.getBigDecimal("percent"), rs.getLong("gross_cents"),
                rs.getLong("withholding_cents"), rs.getLong("net_cents"), rs.getLong("month_before_cents"),
                rs.getObject("title_id", UUID.class), rs.getInt("position"))).list();
        return new DistributionRun(r.id(), r.code(), r.ruleId(), r.revisionId(), r.competence(), r.base(), r.baseCents(),
                r.availableCents(), r.exemptLimitCents(), r.reserveCents(), r.grossCents(), r.withholdingCents(), r.netCents(),
                r.taxableCents(), r.status(), r.memory(), r.policyVersion(), r.confirmedOn(), r.cancelledOn(), r.statusReason(),
                r.notes(), r.withholdingTitleId(), linhas, r.version(), r.createdAt(), r.createdBy(), r.updatedAt(), r.updatedBy());
    }

    private RunView runView(DistributionRun r) {
        var regra = jdbc.sql("""
                select d.code, d.name, v.revision from distribution_run r join distribution_rule d on d.id = r.rule_id
                  join distribution_rule_revision v on v.id = r.revision_id where r.id = :id
                """).param("id", r.id()).query((rs, n) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)}).single();
        Map<UUID, String> nomes = new LinkedHashMap<>();
        Map<UUID, String> codigos = new LinkedHashMap<>();
        jdbc.sql("""
                select p.id, p.code, p.legal_name from partner p
                 where p.id in (select partner_id from distribution_run_line where run_id = :r)
                """).param("r", r.id()).query((rs, n) -> {
            UUID id = rs.getObject(1, UUID.class);
            codigos.put(id, rs.getString(2));
            return nomes.put(id, rs.getString(3));
        }).list();
        return new RunView(r, regra[0], regra[1], Integer.parseInt(regra[2]), nomes, codigos);
    }

    private DistributionRun run(ResultSet rs, int n) throws SQLException {
        String memoria = rs.getString("memory");
        return new DistributionRun(rs.getObject("id", UUID.class), rs.getString("code"), rs.getObject("rule_id", UUID.class),
                rs.getObject("revision_id", UUID.class), YearMonth.from(rs.getDate("competence").toLocalDate()),
                DistributionRule.Base.valueOf(rs.getString("base")), rs.getLong("base_cents"), rs.getLong("available_cents"),
                rs.getLong("exempt_limit_cents"), rs.getLong("reserve_cents"), rs.getLong("gross_cents"),
                rs.getLong("withholding_cents"), rs.getLong("net_cents"), rs.getLong("taxable_cents"),
                DistributionRun.Status.valueOf(rs.getString("status")), memoria == null ? Map.of() : json.readValue(memoria, MAPA),
                (Long) rs.getObject("policy_version"), localDate(rs, "confirmed_on"), localDate(rs, "cancelled_on"),
                rs.getString("status_reason"), rs.getString("notes"), rs.getObject("withholding_title_id", UUID.class), List.of(),
                rs.getLong("version"), instant(rs, "created_at"), rs.getString("created_by"), instant(rs, "updated_at"),
                rs.getString("updated_by"));
    }

    // ───────────── Ajustes ─────────────

    @Override
    public String nextAdjustmentCode() {
        return String.format("AJ-%05d", jdbc.sql("select nextval('distribution_adjustment_code_seq')").query(Long.class).single());
    }

    @Override
    public void insert(AdjustmentView a) {
        jdbc.sql("""
                insert into distribution_adjustment (id, code, run_id, partner_id, delta_cents, reason, created_at, created_by)
                values (:id, :code, :run, :partner, :delta, :motivo, :createdAt, :createdBy)
                """).param("id", a.id()).param("code", a.code()).param("run", a.runId()).param("partner", a.partnerId())
                .param("delta", a.deltaCents()).param("motivo", a.reason()).param("createdAt", ts(a.createdAt()))
                .param("createdBy", a.createdBy()).update();
    }

    @Override
    public List<AdjustmentView> adjustmentsOf(UUID runId) {
        return jdbc.sql("""
                select a.*, p.legal_name from distribution_adjustment a left join partner p on p.id = a.partner_id
                 where a.run_id = :r order by a.created_at
                """).param("r", runId).query((rs, n) -> new AdjustmentView(rs.getObject("id", UUID.class), rs.getString("code"),
                rs.getObject("run_id", UUID.class), rs.getObject("partner_id", UUID.class), rs.getString("legal_name"),
                rs.getLong("delta_cents"), rs.getString("reason"), instant(rs, "created_at"), rs.getString("created_by"))).list();
    }

    // ───────────── Conversões ─────────────

    private static LocalDate localDate(ResultSet rs, String col) throws SQLException {
        Date d = rs.getDate(col);
        return d == null ? null : d.toLocalDate();
    }

    private static Date date(LocalDate d) {
        return d == null ? null : Date.valueOf(d);
    }

    private static Instant instant(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
