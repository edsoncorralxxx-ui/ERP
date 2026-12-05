package br.com.fourtech.rendamais.estudio.infrastructure;

import br.com.fourtech.rendamais.estudio.application.FormDefinitionRepository;
import br.com.fourtech.rendamais.estudio.domain.FormDefinition;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcFormDefinitionRepository implements FormDefinitionRepository {

    private static final TypeReference<List<String>> LISTA = new TypeReference<>() { };
    private static final String COLUNAS = """
            id, form_key, revision, status, notes, based_on, published_at, published_by, version, created_at, created_by,
            updated_at, updated_by""";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    JdbcFormDefinitionRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Optional<FormDefinition> draft(String formKey) {
        return one("form_key = :k and status = 'RASCUNHO'", formKey, null, false);
    }

    @Override
    public Optional<FormDefinition> published(String formKey) {
        return one("form_key = :k and status = 'PUBLICADA'", formKey, null, false);
    }

    @Override
    public Optional<FormDefinition> revision(String formKey, int revision) {
        return one("form_key = :k and revision = :r", formKey, revision, false);
    }

    @Override
    public Optional<FormDefinition> draftForUpdate(String formKey) {
        return one("form_key = :k and status = 'RASCUNHO'", formKey, null, true);
    }

    @Override
    public Optional<FormDefinition> publishedForUpdate(String formKey) {
        return one("form_key = :k and status = 'PUBLICADA'", formKey, null, true);
    }

    private Optional<FormDefinition> one(String where, String formKey, Integer revision, boolean lock) {
        var spec = jdbc.sql("select " + COLUNAS + " from form_definition where " + where + (lock ? " for update" : "")).param("k", formKey);
        if (revision != null) spec = spec.param("r", revision);
        return spec.query((rs, n) -> head(rs)).optional().map(this::comElementos);
    }

    @Override
    public List<Revision> revisions(String formKey) {
        return jdbc.sql(revisaoSql("where d.form_key = :k") + " order by d.revision desc").param("k", formKey)
                .query((rs, n) -> revisao(rs)).list();
    }

    @Override
    public List<Revision> current() {
        return jdbc.sql(revisaoSql("where d.status in ('RASCUNHO', 'PUBLICADA')") + " order by d.form_key, d.revision")
                .query((rs, n) -> revisao(rs)).list();
    }

    private static String revisaoSql(String where) {
        return """
                select d.id, d.form_key, d.revision, d.status, d.notes, d.based_on, d.published_at, d.published_by, d.created_at,
                       d.created_by,
                       (select count(*) from form_element e where e.definition_id = d.id and e.kind = 'CAMPO') as campos,
                       (select count(*) from form_element e where e.definition_id = d.id and e.kind = 'CAMPO'
                               and e.origin = 'PERSONALIZADO') as personalizados,
                       (select count(*) from form_element e where e.definition_id = d.id and e.kind = 'BOTAO') as botoes
                  from form_definition d
                """ + where;
    }

    @Override
    public int nextRevision(String formKey) {
        return jdbc.sql("select coalesce(max(revision), 0) + 1 from form_definition where form_key = :k").param("k", formKey)
                .query(Integer.class).single();
    }

    @Override
    public void insert(FormDefinition d) {
        jdbc.sql("""
                insert into form_definition (id, form_key, revision, status, notes, based_on, published_at, published_by, version,
                       created_at, created_by, updated_at, updated_by)
                values (:id, :k, :r, :s, :notes, :base, :pubAt, :pubBy, :v, :cAt, :cBy, :uAt, :uBy)
                """).param("id", d.id()).param("k", d.formKey()).param("r", d.revision()).param("s", d.status().name())
                .param("notes", d.notes()).param("base", d.basedOn()).param("pubAt", ts(d.publishedAt())).param("pubBy", d.publishedBy())
                .param("v", d.version()).param("cAt", ts(d.createdAt())).param("cBy", d.createdBy()).param("uAt", ts(d.updatedAt()))
                .param("uBy", d.updatedBy()).update();
        elementos(d);
    }

    @Override
    public boolean update(FormDefinition d, long expectedVersion) {
        int n = jdbc.sql("""
                update form_definition set status = :s, notes = :notes, published_at = :pubAt, published_by = :pubBy, version = :v,
                       updated_at = :uAt, updated_by = :uBy
                 where id = :id and version = :expected
                """).param("s", d.status().name()).param("notes", d.notes()).param("pubAt", ts(d.publishedAt()))
                .param("pubBy", d.publishedBy()).param("v", d.version()).param("uAt", ts(d.updatedAt())).param("uBy", d.updatedBy())
                .param("id", d.id()).param("expected", expectedVersion).update();
        if (n == 0) return false;
        jdbc.sql("delete from form_element where definition_id = :id").param("id", d.id()).update();
        elementos(d);
        return true;
    }

    @Override
    public void delete(UUID id) {
        jdbc.sql("delete from form_definition where id = :id").param("id", id).update();
    }

    private void elementos(FormDefinition d) {
        for (FormDefinition.Element e : d.elements()) {
            jdbc.sql("""
                    insert into form_element (id, definition_id, kind, origin, element_key, label, hidden, position, section, field_type,
                           required, max_length, min_value, max_value, decimals, options, hint, action, target, source_field)
                    values (:id, :def, :kind, :origin, :key, :label, :hidden, :pos, :section, :type, :req, :max, :minV, :maxV, :dec,
                            cast(:options as jsonb), :hint, :action, :target, :source)
                    """).param("id", e.id()).param("def", d.id()).param("kind", e.kind().name()).param("origin", e.origin().name())
                    .param("key", e.key()).param("label", e.label()).param("hidden", e.hidden()).param("pos", e.position())
                    .param("section", e.section()).param("type", e.fieldType() == null ? null : e.fieldType().name())
                    .param("req", e.required()).param("max", e.maxLength()).param("minV", e.minValue()).param("maxV", e.maxValue())
                    .param("dec", e.decimals()).param("options", e.options().isEmpty() ? null : json.writeValueAsString(e.options()))
                    .param("hint", e.hint()).param("action", e.action() == null ? null : e.action().name()).param("target", e.target())
                    .param("source", e.sourceField()).update();
        }
    }

    private FormDefinition comElementos(FormDefinition d) {
        List<FormDefinition.Element> elementos = jdbc.sql("""
                select id, kind, origin, element_key, label, hidden, position, section, field_type, required, max_length, min_value,
                       max_value, decimals, options::text as options, hint, action, target, source_field
                  from form_element where definition_id = :id order by kind, position
                """).param("id", d.id()).query((rs, n) -> new FormDefinition.Element(rs.getObject("id", UUID.class),
                FormDefinition.Kind.valueOf(rs.getString("kind")), FormDefinition.Origin.valueOf(rs.getString("origin")),
                rs.getString("element_key"), rs.getString("label"), rs.getBoolean("hidden"), rs.getInt("position"), rs.getString("section"),
                rs.getString("field_type") == null ? null : FormDefinition.FieldType.valueOf(rs.getString("field_type")),
                rs.getBoolean("required"), (Integer) rs.getObject("max_length"), rs.getBigDecimal("min_value"), rs.getBigDecimal("max_value"),
                (Integer) rs.getObject("decimals"), rs.getString("options") == null ? List.of() : json.readValue(rs.getString("options"), LISTA),
                rs.getString("hint"), rs.getString("action") == null ? null : FormDefinition.Action.valueOf(rs.getString("action")),
                rs.getString("target"), rs.getString("source_field"))).list();
        return new FormDefinition(d.id(), d.formKey(), d.revision(), d.status(), d.notes(), d.basedOn(), elementos, d.publishedAt(),
                d.publishedBy(), d.version(), d.createdAt(), d.createdBy(), d.updatedAt(), d.updatedBy());
    }

    private static FormDefinition head(ResultSet rs) throws SQLException {
        return new FormDefinition(rs.getObject("id", UUID.class), rs.getString("form_key"), rs.getInt("revision"),
                FormDefinition.Status.valueOf(rs.getString("status")), rs.getString("notes"), (Integer) rs.getObject("based_on"), List.of(),
                instant(rs, "published_at"), rs.getString("published_by"), rs.getLong("version"), instant(rs, "created_at"),
                rs.getString("created_by"), instant(rs, "updated_at"), rs.getString("updated_by"));
    }

    private static Revision revisao(ResultSet rs) throws SQLException {
        return new Revision(rs.getObject("id", UUID.class), rs.getString("form_key"), rs.getInt("revision"),
                FormDefinition.Status.valueOf(rs.getString("status")), rs.getString("notes"), (Integer) rs.getObject("based_on"),
                rs.getInt("campos"), rs.getInt("personalizados"), rs.getInt("botoes"), instant(rs, "published_at"),
                rs.getString("published_by"), instant(rs, "created_at"), rs.getString("created_by"));
    }

    private static Instant instant(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }
}
