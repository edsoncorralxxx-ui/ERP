package br.com.fourtech.rendamais.instalacao.infrastructure;

import br.com.fourtech.rendamais.instalacao.application.InstallationRepository;
import br.com.fourtech.rendamais.instalacao.domain.Installation;
import br.com.fourtech.rendamais.instalacao.domain.InstallationRecords;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcInstallationRepository implements InstallationRepository {

    private static final String INSTALLATIONS = """
            select i.*, e.code as equipment_code, coalesce(m.name, e.model) as model_name, e.serial_number, pr.code as project_code,
                   c.code as customer_code, c.legal_name as customer_name, e.unit_name,
                   (select u.city || ' / ' || u.state from partner_unit u where u.id = e.unit_id) as city,
                   (select coalesce(sum(x.hours), 0) from installation_log x where x.installation_id = i.id) as hours,
                   (select coalesce(sum(x.amount_cents), 0) from installation_expense x where x.installation_id = i.id) as expense_cents,
                   (select count(*) from installation_pending x where x.installation_id = i.id and x.resolved_on is null) as open_pending,
                   (select count(*) from installation_pending x where x.installation_id = i.id) as pending_total
              from installation i join equipment e on e.id = i.equipment_id join project pr on pr.id = i.project_id
                   join partner c on c.id = e.customer_id left join equipment_model m on m.id = e.model_id
            """;

    private final JdbcClient jdbc;

    JdbcInstallationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String nextCode() {
        return String.format("IN-%06d", jdbc.sql("select nextval('installation_code_seq')").query(Long.class).single());
    }

    @Override
    public void insert(Installation i) {
        jdbc.sql("""
                insert into installation (id, code, equipment_id, project_id, planned_start, planned_end, team, status, started_on,
                       completed_on, accepted_on, accepted_by, acceptance_evidence, warranty_months, status_reason, notes, version,
                       created_at, created_by, updated_at, updated_by)
                values (:id, :code, :equipment, :project, :plannedStart, :plannedEnd, :team, :status, :started, :completed, :accepted,
                        :acceptedBy, :evidence, :months, :reason, :notes, :version, :createdAt, :createdBy, :updatedAt, :updatedBy)
                """).param("id", i.id()).param("code", i.code()).param("equipment", i.equipmentId()).param("project", i.projectId())
                .param("plannedStart", date(i.plannedStart())).param("plannedEnd", date(i.plannedEnd())).param("team", i.team())
                .param("status", i.status().name()).param("started", date(i.startedOn())).param("completed", date(i.completedOn()))
                .param("accepted", date(i.acceptedOn())).param("acceptedBy", i.acceptedBy()).param("evidence", i.acceptanceEvidence())
                .param("months", i.warrantyMonths()).param("reason", i.statusReason()).param("notes", i.notes()).param("version", i.version())
                .param("createdAt", ts(i.createdAt())).param("createdBy", i.createdBy()).param("updatedAt", ts(i.updatedAt()))
                .param("updatedBy", i.updatedBy()).update();
    }

    @Override
    public boolean update(Installation i, long expectedVersion) {
        return jdbc.sql("""
                update installation set planned_start = :plannedStart, planned_end = :plannedEnd, team = :team, status = :status,
                       started_on = :started, completed_on = :completed, accepted_on = :accepted, accepted_by = :acceptedBy,
                       acceptance_evidence = :evidence, warranty_months = :months, status_reason = :reason, notes = :notes,
                       version = :version, updated_at = :updatedAt, updated_by = :updatedBy
                 where id = :id and version = :expected
                """).param("plannedStart", date(i.plannedStart())).param("plannedEnd", date(i.plannedEnd())).param("team", i.team())
                .param("status", i.status().name()).param("started", date(i.startedOn())).param("completed", date(i.completedOn()))
                .param("accepted", date(i.acceptedOn())).param("acceptedBy", i.acceptedBy()).param("evidence", i.acceptanceEvidence())
                .param("months", i.warrantyMonths()).param("reason", i.statusReason()).param("notes", i.notes()).param("version", i.version())
                .param("updatedAt", ts(i.updatedAt())).param("updatedBy", i.updatedBy()).param("id", i.id()).param("expected", expectedVersion)
                .update() == 1;
    }

    @Override
    public Optional<Installation> findForUpdate(UUID id) {
        return jdbc.sql("select * from installation where id = :id for update").param("id", id).query(JdbcInstallationRepository::installation)
                .optional();
    }

    @Override
    public Optional<InstallationView> find(UUID id) {
        return jdbc.sql(INSTALLATIONS + " where i.id = :id").param("id", id).query(JdbcInstallationRepository::view).optional();
    }

    @Override
    public Optional<String> liveInstallationCode(UUID equipmentId) {
        return jdbc.sql("select code from installation where equipment_id = :e and status <> 'CANCELADA'").param("e", equipmentId)
                .query(String.class).optional();
    }

    @Override
    public List<InstallationView> list(String search, String status, UUID projectId, UUID equipmentId, int limit) {
        return jdbc.sql(INSTALLATIONS + """
                 where (cast(:status as varchar) = 'TODAS'
                        or (cast(:status as varchar) = 'ABERTAS' and i.status in ('PROGRAMADA', 'EM_ANDAMENTO', 'CONCLUIDA'))
                        or i.status = cast(:status as varchar))
                   and (cast(:project as uuid) is null or i.project_id = cast(:project as uuid))
                   and (cast(:equipment as uuid) is null or i.equipment_id = cast(:equipment as uuid))
                   and (cast(:term as varchar) is null
                        or i.code ilike '%' || cast(:term as varchar) || '%'
                        or e.code ilike '%' || cast(:term as varchar) || '%'
                        or e.serial_number ilike '%' || cast(:term as varchar) || '%'
                        or i.team ilike '%' || cast(:term as varchar) || '%'
                        or pr.code ilike '%' || cast(:term as varchar) || '%'
                        or c.legal_name ilike '%' || cast(:term as varchar) || '%')
                 order by i.planned_start desc, i.code desc limit :limit
                """).param("status", status).param("project", projectId).param("equipment", equipmentId).param("term", search)
                .param("limit", limit).query(JdbcInstallationRepository::view).list();
    }

    @Override
    public void insert(InstallationRecords.Log l) {
        jdbc.sql("""
                insert into installation_log (id, installation_id, work_date, stage, hours, team, description, created_at, created_by)
                values (:id, :inst, :day, :stage, :hours, :team, :description, :createdAt, :createdBy)
                """).param("id", l.id()).param("inst", l.installationId()).param("day", date(l.workDate())).param("stage", l.stage().name())
                .param("hours", l.hours()).param("team", l.team()).param("description", l.description()).param("createdAt", ts(l.createdAt()))
                .param("createdBy", l.createdBy()).update();
    }

    @Override
    public List<InstallationRecords.Log> logs(UUID installationId) {
        return jdbc.sql("select * from installation_log where installation_id = :i order by work_date desc, created_at desc")
                .param("i", installationId).query((rs, n) -> new InstallationRecords.Log(rs.getObject("id", UUID.class),
                        rs.getObject("installation_id", UUID.class), localDate(rs, "work_date"),
                        InstallationRecords.Stage.valueOf(rs.getString("stage")), rs.getBigDecimal("hours"), rs.getString("team"),
                        rs.getString("description"), instant(rs, "created_at"), rs.getString("created_by"))).list();
    }

    @Override
    public void insert(InstallationRecords.Expense x) {
        jdbc.sql("""
                insert into installation_expense (id, installation_id, expense_date, category, description, amount_cents, receipt,
                       created_at, created_by)
                values (:id, :inst, :day, :category, :description, :cents, :receipt, :createdAt, :createdBy)
                """).param("id", x.id()).param("inst", x.installationId()).param("day", date(x.expenseDate()))
                .param("category", x.category().name()).param("description", x.description()).param("cents", x.amountCents())
                .param("receipt", x.receipt()).param("createdAt", ts(x.createdAt())).param("createdBy", x.createdBy()).update();
    }

    @Override
    public List<InstallationRecords.Expense> expenses(UUID installationId) {
        return jdbc.sql("select * from installation_expense where installation_id = :i order by expense_date desc, created_at desc")
                .param("i", installationId).query((rs, n) -> new InstallationRecords.Expense(rs.getObject("id", UUID.class),
                        rs.getObject("installation_id", UUID.class), localDate(rs, "expense_date"),
                        InstallationRecords.ExpenseCategory.valueOf(rs.getString("category")), rs.getString("description"),
                        rs.getLong("amount_cents"), rs.getString("receipt"), instant(rs, "created_at"), rs.getString("created_by"))).list();
    }

    @Override
    public void insert(InstallationRecords.Pending p) {
        jdbc.sql("""
                insert into installation_pending (id, installation_id, description, responsible, due_date, resolved_on, resolved_by,
                       created_at, created_by)
                values (:id, :inst, :description, :responsible, :due, null, null, :createdAt, :createdBy)
                """).param("id", p.id()).param("inst", p.installationId()).param("description", p.description())
                .param("responsible", p.responsible()).param("due", date(p.dueDate())).param("createdAt", ts(p.createdAt()))
                .param("createdBy", p.createdBy()).update();
    }

    @Override
    public Optional<InstallationRecords.Pending> pendingForUpdate(UUID installationId, UUID pendingId) {
        return jdbc.sql("select * from installation_pending where installation_id = :i and id = :p for update").param("i", installationId)
                .param("p", pendingId).query(JdbcInstallationRepository::pending).optional();
    }

    @Override
    public void resolve(UUID pendingId, LocalDate on, String by) {
        jdbc.sql("update installation_pending set resolved_on = :on, resolved_by = :by where id = :id").param("on", date(on))
                .param("by", by).param("id", pendingId).update();
    }

    @Override
    public List<InstallationRecords.Pending> pendings(UUID installationId) {
        return jdbc.sql("""
                select * from installation_pending where installation_id = :i
                 order by resolved_on nulls first, due_date nulls last, created_at
                """).param("i", installationId).query(JdbcInstallationRepository::pending).list();
    }

    private static InstallationRecords.Pending pending(ResultSet rs, int n) throws SQLException {
        return new InstallationRecords.Pending(rs.getObject("id", UUID.class), rs.getObject("installation_id", UUID.class),
                rs.getString("description"), rs.getString("responsible"), localDate(rs, "due_date"), localDate(rs, "resolved_on"),
                rs.getString("resolved_by"), instant(rs, "created_at"), rs.getString("created_by"));
    }

    private static InstallationView view(ResultSet rs, int n) throws SQLException {
        return new InstallationView(installation(rs, n), rs.getString("equipment_code"), rs.getString("model_name"),
                rs.getString("serial_number"), rs.getString("project_code"), rs.getString("customer_code"), rs.getString("customer_name"),
                rs.getString("unit_name"), rs.getString("city"), rs.getBigDecimal("hours"), rs.getLong("expense_cents"),
                rs.getInt("open_pending"), rs.getInt("pending_total"));
    }

    private static Installation installation(ResultSet rs, int n) throws SQLException {
        return new Installation(rs.getObject("id", UUID.class), rs.getString("code"), rs.getObject("equipment_id", UUID.class),
                rs.getObject("project_id", UUID.class), localDate(rs, "planned_start"), localDate(rs, "planned_end"), rs.getString("team"),
                Installation.Status.valueOf(rs.getString("status")), localDate(rs, "started_on"), localDate(rs, "completed_on"),
                localDate(rs, "accepted_on"), rs.getString("accepted_by"), rs.getString("acceptance_evidence"),
                (Integer) rs.getObject("warranty_months"), rs.getString("status_reason"), rs.getString("notes"), rs.getLong("version"),
                instant(rs, "created_at"), rs.getString("created_by"), instant(rs, "updated_at"), rs.getString("updated_by"));
    }

    static LocalDate localDate(ResultSet rs, String col) throws SQLException {
        Date d = rs.getDate(col);
        return d == null ? null : d.toLocalDate();
    }

    static Date date(LocalDate d) {
        return d == null ? null : Date.valueOf(d);
    }

    static Instant instant(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
