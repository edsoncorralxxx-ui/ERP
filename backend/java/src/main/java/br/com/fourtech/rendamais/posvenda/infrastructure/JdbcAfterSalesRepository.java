package br.com.fourtech.rendamais.posvenda.infrastructure;

import br.com.fourtech.rendamais.posvenda.application.AfterSalesRepository;
import br.com.fourtech.rendamais.posvenda.domain.PreventivePlan;
import br.com.fourtech.rendamais.posvenda.domain.ServiceRecords;
import br.com.fourtech.rendamais.posvenda.domain.ServiceTicket;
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
class JdbcAfterSalesRepository implements AfterSalesRepository {

    private static final String TICKETS = """
            select t.*, e.code as equipment_code, coalesce(m.name, e.model) as model_name, e.serial_number, c.code as customer_code,
                   c.legal_name as customer_name, e.unit_name, pl.code as plan_code,
                   (select coalesce(sum(x.hours), 0) from service_visit x where x.ticket_id = t.id) as hours,
                   (select count(*) from service_visit x where x.ticket_id = t.id) as visits,
                   (select count(*) from service_part x where x.ticket_id = t.id) as parts
              from service_ticket t join equipment e on e.id = t.equipment_id join partner c on c.id = t.customer_id
                   left join equipment_model m on m.id = e.model_id left join preventive_plan pl on pl.id = t.plan_id
            """;

    private static final String PLANS = """
            select p.*, e.code as equipment_code, coalesce(m.name, e.model) as model_name, e.serial_number, c.code as customer_code,
                   c.legal_name as customer_name, e.unit_name,
                   (select t.code from service_ticket t where t.plan_id = p.id and t.status in ('ABERTO', 'EM_ATENDIMENTO') limit 1) as open_ticket
              from preventive_plan p join equipment e on e.id = p.equipment_id join partner c on c.id = e.customer_id
                   left join equipment_model m on m.id = e.model_id
            """;

    private final JdbcClient jdbc;

    JdbcAfterSalesRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String nextTicketCode() {
        return String.format("CH-%06d", jdbc.sql("select nextval('service_ticket_code_seq')").query(Long.class).single());
    }

    @Override
    public boolean insert(ServiceTicket t) {
        return jdbc.sql("""
                insert into service_ticket (id, code, equipment_id, customer_id, kind, channel, contact_name, symptom, priority, warranty,
                       opened_on, due_date, responsible, status, failure_code, solution, closed_on, status_reason, plan_id, plan_revision,
                       plan_due, version, created_at, created_by, updated_at, updated_by)
                values (:id, :code, :equipment, :customer, :kind, :channel, :contact, :symptom, :priority, :warranty, :opened, :due,
                        :responsible, :status, :failure, :solution, :closed, :reason, :plan, :planRevision, :planDue, :version, :createdAt,
                        :createdBy, :updatedAt, :updatedBy)
                on conflict do nothing
                """).param("id", t.id()).param("code", t.code()).param("equipment", t.equipmentId()).param("customer", t.customerId())
                .param("kind", t.kind().name()).param("channel", t.channel().name()).param("contact", t.contactName())
                .param("symptom", t.symptom()).param("priority", t.priority().name()).param("warranty", t.warranty().name())
                .param("opened", date(t.openedOn())).param("due", date(t.dueDate())).param("responsible", t.responsible())
                .param("status", t.status().name()).param("failure", t.failureCode() == null ? null : t.failureCode().name())
                .param("solution", t.solution()).param("closed", date(t.closedOn())).param("reason", t.statusReason())
                .param("plan", t.planId()).param("planRevision", t.planRevision()).param("planDue", date(t.planDue()))
                .param("version", t.version()).param("createdAt", ts(t.createdAt())).param("createdBy", t.createdBy())
                .param("updatedAt", ts(t.updatedAt())).param("updatedBy", t.updatedBy()).update() == 1;
    }

    @Override
    public boolean update(ServiceTicket t, long expectedVersion) {
        return jdbc.sql("""
                update service_ticket set channel = :channel, contact_name = :contact, symptom = :symptom, priority = :priority,
                       due_date = :due, responsible = :responsible, status = :status, failure_code = :failure, solution = :solution,
                       closed_on = :closed, status_reason = :reason, version = :version, updated_at = :updatedAt, updated_by = :updatedBy
                 where id = :id and version = :expected
                """).param("channel", t.channel().name()).param("contact", t.contactName()).param("symptom", t.symptom())
                .param("priority", t.priority().name()).param("due", date(t.dueDate())).param("responsible", t.responsible())
                .param("status", t.status().name()).param("failure", t.failureCode() == null ? null : t.failureCode().name())
                .param("solution", t.solution()).param("closed", date(t.closedOn())).param("reason", t.statusReason())
                .param("version", t.version()).param("updatedAt", ts(t.updatedAt())).param("updatedBy", t.updatedBy()).param("id", t.id())
                .param("expected", expectedVersion).update() == 1;
    }

    @Override
    public Optional<ServiceTicket> findForUpdate(UUID id) {
        return jdbc.sql("select * from service_ticket where id = :id for update").param("id", id).query(JdbcAfterSalesRepository::ticket).optional();
    }

    @Override
    public Optional<TicketView> find(UUID id) {
        return jdbc.sql(TICKETS + " where t.id = :id").param("id", id).query(JdbcAfterSalesRepository::ticketView).optional();
    }

    @Override
    public List<TicketView> list(String search, String status, String kind, UUID equipmentId, UUID customerId, int limit) {
        return jdbc.sql(TICKETS + """
                 where (cast(:status as varchar) = 'TODOS'
                        or (cast(:status as varchar) = 'ABERTOS' and t.status in ('ABERTO', 'EM_ATENDIMENTO'))
                        or t.status = cast(:status as varchar))
                   and (cast(:kind as varchar) is null or t.kind = cast(:kind as varchar))
                   and (cast(:equipment as uuid) is null or t.equipment_id = cast(:equipment as uuid))
                   and (cast(:customer as uuid) is null or t.customer_id = cast(:customer as uuid))
                   and (cast(:term as varchar) is null
                        or t.code ilike '%' || cast(:term as varchar) || '%'
                        or e.code ilike '%' || cast(:term as varchar) || '%'
                        or e.serial_number ilike '%' || cast(:term as varchar) || '%'
                        or t.symptom ilike '%' || cast(:term as varchar) || '%'
                        or c.legal_name ilike '%' || cast(:term as varchar) || '%')
                 order by t.opened_on desc, t.code desc limit :limit
                """).param("status", status).param("kind", kind).param("equipment", equipmentId).param("customer", customerId)
                .param("term", search).param("limit", limit).query(JdbcAfterSalesRepository::ticketView).list();
    }

    @Override
    public void insert(ServiceRecords.Visit v) {
        jdbc.sql("""
                insert into service_visit (id, ticket_id, visit_date, technician, mode, hours, description, created_at, created_by)
                values (:id, :ticket, :day, :technician, :mode, :hours, :description, :createdAt, :createdBy)
                """).param("id", v.id()).param("ticket", v.ticketId()).param("day", date(v.visitDate())).param("technician", v.technician())
                .param("mode", v.mode().name()).param("hours", v.hours()).param("description", v.description())
                .param("createdAt", ts(v.createdAt())).param("createdBy", v.createdBy()).update();
    }

    @Override
    public List<ServiceRecords.Visit> visits(UUID ticketId) {
        return jdbc.sql("select * from service_visit where ticket_id = :t order by visit_date desc, created_at desc").param("t", ticketId)
                .query((rs, n) -> new ServiceRecords.Visit(rs.getObject("id", UUID.class), rs.getObject("ticket_id", UUID.class),
                        localDate(rs, "visit_date"), rs.getString("technician"), ServiceRecords.Mode.valueOf(rs.getString("mode")),
                        rs.getBigDecimal("hours"), rs.getString("description"), instant(rs, "created_at"), rs.getString("created_by"))).list();
    }

    @Override
    public void insert(ServiceRecords.Part p) {
        jdbc.sql("""
                insert into service_part (id, ticket_id, item_id, description, quantity, under_warranty, created_at, created_by)
                values (:id, :ticket, :item, :description, :quantity, :warranty, :createdAt, :createdBy)
                """).param("id", p.id()).param("ticket", p.ticketId()).param("item", p.itemId()).param("description", p.description())
                .param("quantity", p.quantity()).param("warranty", p.underWarranty()).param("createdAt", ts(p.createdAt()))
                .param("createdBy", p.createdBy()).update();
    }

    @Override
    public List<PartView> parts(UUID ticketId) {
        return jdbc.sql("""
                select p.*, i.code as item_code from service_part p left join item i on i.id = p.item_id
                 where p.ticket_id = :t order by p.created_at
                """).param("t", ticketId).query((rs, n) -> new PartView(new ServiceRecords.Part(rs.getObject("id", UUID.class),
                rs.getObject("ticket_id", UUID.class), rs.getObject("item_id", UUID.class), rs.getString("description"), rs.getBigDecimal("quantity"),
                rs.getBoolean("under_warranty"), instant(rs, "created_at"), rs.getString("created_by")), rs.getString("item_code"))).list();
    }

    @Override
    public String nextPlanCode() {
        return String.format("PM-%05d", jdbc.sql("select nextval('preventive_plan_code_seq')").query(Long.class).single());
    }

    @Override
    public void insert(PreventivePlan p) {
        jdbc.sql("""
                insert into preventive_plan (id, code, equipment_id, description, interval_days, next_due, last_done, revision, status,
                       version, created_at, created_by, updated_at, updated_by)
                values (:id, :code, :equipment, :description, :interval, :next, :last, :revision, :status, :version, :createdAt,
                        :createdBy, :updatedAt, :updatedBy)
                """).param("id", p.id()).param("code", p.code()).param("equipment", p.equipmentId()).param("description", p.description())
                .param("interval", p.intervalDays()).param("next", date(p.nextDue())).param("last", date(p.lastDone()))
                .param("revision", p.revision()).param("status", p.status().name()).param("version", p.version())
                .param("createdAt", ts(p.createdAt())).param("createdBy", p.createdBy()).param("updatedAt", ts(p.updatedAt()))
                .param("updatedBy", p.updatedBy()).update();
    }

    @Override
    public boolean update(PreventivePlan p, long expectedVersion) {
        return jdbc.sql("""
                update preventive_plan set description = :description, interval_days = :interval, next_due = :next, last_done = :last,
                       revision = :revision, status = :status, version = :version, updated_at = :updatedAt, updated_by = :updatedBy
                 where id = :id and version = :expected
                """).param("description", p.description()).param("interval", p.intervalDays()).param("next", date(p.nextDue()))
                .param("last", date(p.lastDone())).param("revision", p.revision()).param("status", p.status().name())
                .param("version", p.version()).param("updatedAt", ts(p.updatedAt())).param("updatedBy", p.updatedBy()).param("id", p.id())
                .param("expected", expectedVersion).update() == 1;
    }

    @Override
    public Optional<PreventivePlan> findPlanForUpdate(UUID id) {
        return jdbc.sql("select * from preventive_plan where id = :id for update").param("id", id).query(JdbcAfterSalesRepository::plan).optional();
    }

    @Override
    public Optional<PlanView> findPlan(UUID id) {
        return jdbc.sql(PLANS + " where p.id = :id").param("id", id).query(JdbcAfterSalesRepository::planView).optional();
    }

    @Override
    public List<PlanView> listPlans(String search, boolean includeInactive, UUID equipmentId, int limit) {
        return jdbc.sql(PLANS + """
                 where (:all or p.status = 'ATIVO')
                   and (cast(:equipment as uuid) is null or p.equipment_id = cast(:equipment as uuid))
                   and (cast(:term as varchar) is null
                        or p.code ilike '%' || cast(:term as varchar) || '%'
                        or p.description ilike '%' || cast(:term as varchar) || '%'
                        or e.code ilike '%' || cast(:term as varchar) || '%'
                        or e.serial_number ilike '%' || cast(:term as varchar) || '%'
                        or c.legal_name ilike '%' || cast(:term as varchar) || '%')
                 order by p.next_due, p.code limit :limit
                """).param("all", includeInactive).param("equipment", equipmentId).param("term", search).param("limit", limit)
                .query(JdbcAfterSalesRepository::planView).list();
    }

    @Override
    public List<PreventivePlan> duePlans(LocalDate until) {
        return jdbc.sql("""
                select p.* from preventive_plan p join equipment e on e.id = p.equipment_id
                 where p.status = 'ATIVO' and e.status = 'ATIVO' and p.next_due <= :until
                   and not exists (select 1 from service_ticket t where t.plan_id = p.id and t.status in ('ABERTO', 'EM_ATENDIMENTO'))
                 order by p.next_due, p.code for update of p
                """).param("until", date(until)).query(JdbcAfterSalesRepository::plan).list();
    }

    @Override
    public int duePlansWithOpenTicket(LocalDate until) {
        return jdbc.sql("""
                select count(*)::int from preventive_plan p join equipment e on e.id = p.equipment_id
                 where p.status = 'ATIVO' and e.status = 'ATIVO' and p.next_due <= :until
                   and exists (select 1 from service_ticket t where t.plan_id = p.id and t.status in ('ABERTO', 'EM_ATENDIMENTO'))
                """).param("until", date(until)).query(Integer.class).single();
    }

    private static TicketView ticketView(ResultSet rs, int n) throws SQLException {
        return new TicketView(ticket(rs, n), rs.getString("equipment_code"), rs.getString("model_name"), rs.getString("serial_number"),
                rs.getString("customer_code"), rs.getString("customer_name"), rs.getString("unit_name"), rs.getString("plan_code"),
                rs.getBigDecimal("hours"), rs.getInt("visits"), rs.getInt("parts"));
    }

    private static ServiceTicket ticket(ResultSet rs, int n) throws SQLException {
        String failure = rs.getString("failure_code");
        return new ServiceTicket(rs.getObject("id", UUID.class), rs.getString("code"), rs.getObject("equipment_id", UUID.class),
                rs.getObject("customer_id", UUID.class), ServiceTicket.Kind.valueOf(rs.getString("kind")),
                ServiceTicket.Channel.valueOf(rs.getString("channel")), rs.getString("contact_name"), rs.getString("symptom"),
                ServiceTicket.Priority.valueOf(rs.getString("priority")), ServiceTicket.Warranty.valueOf(rs.getString("warranty")),
                localDate(rs, "opened_on"), localDate(rs, "due_date"), rs.getString("responsible"), ServiceTicket.Status.valueOf(rs.getString("status")),
                failure == null ? null : ServiceTicket.FailureCode.valueOf(failure), rs.getString("solution"), localDate(rs, "closed_on"),
                rs.getString("status_reason"), rs.getObject("plan_id", UUID.class), (Integer) rs.getObject("plan_revision"), localDate(rs, "plan_due"),
                rs.getLong("version"), instant(rs, "created_at"), rs.getString("created_by"), instant(rs, "updated_at"), rs.getString("updated_by"));
    }

    private static PlanView planView(ResultSet rs, int n) throws SQLException {
        return new PlanView(plan(rs, n), rs.getString("equipment_code"), rs.getString("model_name"), rs.getString("serial_number"),
                rs.getString("customer_code"), rs.getString("customer_name"), rs.getString("unit_name"), rs.getString("open_ticket"));
    }

    private static PreventivePlan plan(ResultSet rs, int n) throws SQLException {
        return new PreventivePlan(rs.getObject("id", UUID.class), rs.getString("code"), rs.getObject("equipment_id", UUID.class),
                rs.getString("description"), rs.getInt("interval_days"), localDate(rs, "next_due"), localDate(rs, "last_done"),
                rs.getInt("revision"), PreventivePlan.Status.valueOf(rs.getString("status")), rs.getLong("version"), instant(rs, "created_at"),
                rs.getString("created_by"), instant(rs, "updated_at"), rs.getString("updated_by"));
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
