package br.com.fourtech.rendamais.producao.infrastructure;

import br.com.fourtech.rendamais.producao.application.ProductionRepository;
import br.com.fourtech.rendamais.producao.domain.ProductionEntry;
import br.com.fourtech.rendamais.producao.domain.ProductionOrder;
import br.com.fourtech.rendamais.producao.domain.ProductionStep;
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
class JdbcProductionRepository implements ProductionRepository {

    private static final String ORDERS = """
            select o.*, e.code as equipment_code, coalesce(m.name, e.model) as model_name, e.serial_number, pr.code as project_code,
                   c.code as customer_code, c.legal_name as customer_name, e.unit_name, s.legal_name as supplier_name,
                   (select coalesce(sum(x.hours), 0) from production_entry x where x.order_id = o.id) as hours,
                   (select count(*) from production_step x where x.order_id = o.id and x.status = 'CONCLUIDA') as steps_done,
                   (select count(*) from production_step x where x.order_id = o.id) as steps_total
              from production_order o join equipment e on e.id = o.equipment_id join project pr on pr.id = o.project_id
                   join partner c on c.id = e.customer_id left join equipment_model m on m.id = e.model_id
                   left join partner s on s.id = o.supplier_id
            """;

    private final JdbcClient jdbc;

    JdbcProductionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String nextCode() {
        return String.format("OF-%06d", jdbc.sql("select nextval('production_order_code_seq')").query(Long.class).single());
    }

    @Override
    public void insert(ProductionOrder o) {
        jdbc.sql("""
                insert into production_order (id, code, equipment_id, project_id, executor, supplier_id, responsible, planned_start,
                       planned_end, bom_label, status, released_on, started_on, completed_on, cancelled_on, status_reason, notes, version,
                       created_at, created_by, updated_at, updated_by)
                values (:id, :code, :equipment, :project, :executor, :supplier, :responsible, :plannedStart, :plannedEnd, :bom, :status,
                        :released, :started, :completed, :cancelled, :reason, :notes, :version, :createdAt, :createdBy, :updatedAt, :updatedBy)
                """).param("id", o.id()).param("code", o.code()).param("equipment", o.equipmentId()).param("project", o.projectId())
                .param("executor", o.executor().name()).param("supplier", o.supplierId()).param("responsible", o.responsible())
                .param("plannedStart", date(o.plannedStart())).param("plannedEnd", date(o.plannedEnd())).param("bom", o.bomLabel())
                .param("status", o.status().name()).param("released", date(o.releasedOn())).param("started", date(o.startedOn()))
                .param("completed", date(o.completedOn())).param("cancelled", date(o.cancelledOn())).param("reason", o.statusReason())
                .param("notes", o.notes()).param("version", o.version()).param("createdAt", ts(o.createdAt()))
                .param("createdBy", o.createdBy()).param("updatedAt", ts(o.updatedAt())).param("updatedBy", o.updatedBy())
                .update();
    }

    @Override
    public boolean update(ProductionOrder o, long expectedVersion) {
        return jdbc.sql("""
                update production_order set executor = :executor, supplier_id = :supplier, responsible = :responsible,
                       planned_start = :plannedStart, planned_end = :plannedEnd, bom_label = :bom, status = :status, released_on = :released,
                       started_on = :started, completed_on = :completed, cancelled_on = :cancelled, status_reason = :reason, notes = :notes,
                       version = :version, updated_at = :updatedAt, updated_by = :updatedBy
                 where id = :id and version = :expected
                """).param("executor", o.executor().name()).param("supplier", o.supplierId()).param("responsible", o.responsible())
                .param("plannedStart", date(o.plannedStart())).param("plannedEnd", date(o.plannedEnd())).param("bom", o.bomLabel())
                .param("status", o.status().name()).param("released", date(o.releasedOn())).param("started", date(o.startedOn()))
                .param("completed", date(o.completedOn())).param("cancelled", date(o.cancelledOn())).param("reason", o.statusReason())
                .param("notes", o.notes()).param("version", o.version()).param("updatedAt", ts(o.updatedAt()))
                .param("updatedBy", o.updatedBy()).param("id", o.id()).param("expected", expectedVersion)
                .update() == 1;
    }

    @Override
    public void insertSteps(List<ProductionStep> steps) {
        for (ProductionStep s : steps) {
            jdbc.sql("""
                    insert into production_step (id, order_id, position, name, status, completed_on, completed_by)
                    values (:id, :order, :position, :name, :status, :on, :by)
                    """).param("id", s.id()).param("order", s.orderId()).param("position", s.position()).param("name", s.name())
                    .param("status", s.status().name()).param("on", date(s.completedOn())).param("by", s.completedBy()).update();
        }
    }

    @Override
    public void updateStep(ProductionStep s) {
        jdbc.sql("update production_step set status = :status, completed_on = :on, completed_by = :by where id = :id")
                .param("status", s.status().name()).param("on", date(s.completedOn())).param("by", s.completedBy()).param("id", s.id())
                .update();
    }

    @Override
    public void insert(ProductionEntry e) {
        jdbc.sql("""
                insert into production_entry (id, order_id, position, work_date, worker, hours, losses, notes, created_at, created_by)
                values (:id, :order, :position, :day, :worker, :hours, :losses, :notes, :createdAt, :createdBy)
                """).param("id", e.id()).param("order", e.orderId()).param("position", e.position()).param("day", date(e.workDate()))
                .param("worker", e.worker()).param("hours", e.hours()).param("losses", e.losses()).param("notes", e.notes())
                .param("createdAt", ts(e.createdAt())).param("createdBy", e.createdBy()).update();
    }

    @Override
    public Optional<ProductionOrder> findForUpdate(UUID id) {
        return jdbc.sql("select * from production_order where id = :id for update").param("id", id).query(JdbcProductionRepository::order)
                .optional();
    }

    @Override
    public Optional<OrderView> find(UUID id) {
        return jdbc.sql(ORDERS + " where o.id = :id").param("id", id).query(JdbcProductionRepository::view).optional();
    }

    @Override
    public Optional<String> liveOrderCode(UUID equipmentId) {
        return jdbc.sql("select code from production_order where equipment_id = :e and status <> 'CANCELADA'").param("e", equipmentId)
                .query(String.class).optional();
    }

    @Override
    public List<OrderView> list(String search, String status, UUID projectId, UUID equipmentId, int limit) {
        return jdbc.sql(ORDERS + """
                 where (cast(:status as varchar) = 'TODAS'
                        or (cast(:status as varchar) = 'ABERTAS' and o.status in ('PLANEJADA', 'LIBERADA', 'EM_PRODUCAO', 'SUSPENSA'))
                        or o.status = cast(:status as varchar))
                   and (cast(:project as uuid) is null or o.project_id = cast(:project as uuid))
                   and (cast(:equipment as uuid) is null or o.equipment_id = cast(:equipment as uuid))
                   and (cast(:term as varchar) is null
                        or o.code ilike '%' || cast(:term as varchar) || '%'
                        or e.code ilike '%' || cast(:term as varchar) || '%'
                        or e.serial_number ilike '%' || cast(:term as varchar) || '%'
                        or coalesce(m.name, e.model) ilike '%' || cast(:term as varchar) || '%'
                        or pr.code ilike '%' || cast(:term as varchar) || '%'
                        or c.legal_name ilike '%' || cast(:term as varchar) || '%')
                 order by o.code desc limit :limit
                """).param("status", status).param("project", projectId).param("equipment", equipmentId).param("term", search)
                .param("limit", limit).query(JdbcProductionRepository::view).list();
    }

    @Override
    public List<ProductionStep> stepsForUpdate(UUID orderId) {
        return jdbc.sql("select * from production_step where order_id = :o order by position for update").param("o", orderId)
                .query(JdbcProductionRepository::step).list();
    }

    @Override
    public List<StepView> steps(UUID orderId) {
        return jdbc.sql("""
                select s.*, (select coalesce(sum(x.hours), 0) from production_entry x where x.order_id = s.order_id and x.position = s.position) as hours
                  from production_step s where s.order_id = :o order by s.position
                """).param("o", orderId).query((rs, n) -> new StepView(step(rs, n), rs.getBigDecimal("hours"))).list();
    }

    @Override
    public List<EntryView> entries(UUID orderId) {
        return jdbc.sql("""
                select x.*, s.name as step_name from production_entry x
                  join production_step s on s.order_id = x.order_id and s.position = x.position
                 where x.order_id = :o order by x.work_date desc, x.created_at desc
                """).param("o", orderId).query((rs, n) -> new EntryView(new ProductionEntry(rs.getObject("id", UUID.class),
                rs.getObject("order_id", UUID.class), rs.getInt("position"), localDate(rs, "work_date"), rs.getString("worker"),
                rs.getBigDecimal("hours"), rs.getString("losses"), rs.getString("notes"), instant(rs, "created_at"), rs.getString("created_by")),
                rs.getString("step_name"))).list();
    }

    private static OrderView view(ResultSet rs, int n) throws SQLException {
        return new OrderView(order(rs, n), rs.getString("equipment_code"), rs.getString("model_name"), rs.getString("serial_number"),
                rs.getString("project_code"), rs.getString("customer_code"), rs.getString("customer_name"), rs.getString("unit_name"),
                rs.getString("supplier_name"), rs.getBigDecimal("hours"), rs.getInt("steps_done"), rs.getInt("steps_total"));
    }

    private static ProductionOrder order(ResultSet rs, int n) throws SQLException {
        return new ProductionOrder(rs.getObject("id", UUID.class), rs.getString("code"), rs.getObject("equipment_id", UUID.class),
                rs.getObject("project_id", UUID.class), ProductionOrder.Executor.valueOf(rs.getString("executor")),
                rs.getObject("supplier_id", UUID.class), rs.getString("responsible"), localDate(rs, "planned_start"),
                localDate(rs, "planned_end"), rs.getString("bom_label"), ProductionOrder.Status.valueOf(rs.getString("status")),
                localDate(rs, "released_on"), localDate(rs, "started_on"), localDate(rs, "completed_on"), localDate(rs, "cancelled_on"),
                rs.getString("status_reason"), rs.getString("notes"), rs.getLong("version"), instant(rs, "created_at"),
                rs.getString("created_by"), instant(rs, "updated_at"), rs.getString("updated_by"));
    }

    private static ProductionStep step(ResultSet rs, int n) throws SQLException {
        return new ProductionStep(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class), rs.getInt("position"),
                rs.getString("name"), ProductionStep.Status.valueOf(rs.getString("status")), localDate(rs, "completed_on"),
                rs.getString("completed_by"));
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
