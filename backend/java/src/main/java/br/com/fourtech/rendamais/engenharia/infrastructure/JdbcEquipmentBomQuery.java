package br.com.fourtech.rendamais.engenharia.infrastructure;

import br.com.fourtech.rendamais.engenharia.api.EquipmentBomQueryApi;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
class JdbcEquipmentBomQuery implements EquipmentBomQueryApi {

    private final JdbcClient jdbc;

    JdbcEquipmentBomQuery(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<AppliedBom> applied(UUID equipmentId) {
        return jdbc.sql("""
                select b.code, b.name, r.revision, eb.applied_at
                  from equipment_bom eb join bom_revision r on r.id = eb.revision_id join bom b on b.id = r.bom_id
                 where eb.equipment_id = :e
                """).param("e", equipmentId)
                .query((rs, n) -> new AppliedBom(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getTimestamp(4).toInstant())).optional();
    }
}
