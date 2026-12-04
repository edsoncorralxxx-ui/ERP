package br.com.fourtech.rendamais.plataforma.manutencao;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Apaga os dados de negócio numa transação já aberta: todas as tabelas, menos o histórico das migrações, as tarefas de
 * manutenção e as tabelas de referência das migrações (etapas do funil, parâmetros do Simples Nacional, modelos de
 * obrigação, categorias financeiras, atividades e perfil fiscal, tabelas auxiliares e dados da empresa). As sequências
 * recomeçam do 1. Usada pela carga de demonstração ({@code RENDA_DEMO}) e pela limpeza total pedida pelo PO.
 */
@Component
public class LimpezaDoBanco {

    /** Tabelas que nunca são apagadas. */
    public static final Set<String> FICAM = Set.of("flyway_schema_history", "maintenance_task", "opportunity_stage", "reference_table",
            "tax_parameter_revision", "tax_obligation_template", "financial_category", "tax_activity", "tax_company_profile",
            "company_profile");

    /** Usuários e sessões: ficam na carga de demonstração, saem na limpeza total. */
    public static final Set<String> USUARIOS = Set.of("app_user", "user_session");

    private final JdbcClient jdbc;
    private final DataSource dataSource;

    LimpezaDoBanco(JdbcClient jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    /** Apaga e devolve quantas tabelas foram apagadas; com {@code usuarios}, apaga também usuários e sessões. */
    public int apagar(boolean usuarios) {
        Set<String> ficam = new HashSet<>(FICAM);
        if (!usuarios) ficam.addAll(USUARIOS);
        List<String> tabelas = jdbc.sql("select tablename from pg_tables where schemaname = current_schema() order by tablename")
                .query(String.class).list().stream().filter(t -> !ficam.contains(t)).toList();
        jdbc.sql("truncate table " + tabelas.stream().map(t -> "\"" + t + "\"").collect(Collectors.joining(", ")) + " restart identity")
                .update();
        for (String seq : jdbc.sql("select sequence_name from information_schema.sequences where sequence_schema = current_schema()")
                .query(String.class).list()) {
            jdbc.sql("select setval('\"" + seq + "\"', 1, false)").query(Long.class).single();
        }
        return tabelas.size();
    }

    /** Repõe os registros de sistema das migrações (unidades, moeda, calendário, beneficiário do DAS, Caixa, opção IBS/CBS). */
    public void reporRegistrosDeSistema(String... cargasExtras) {
        ClassPathResource[] scripts = new ClassPathResource[cargasExtras.length + 1];
        scripts[0] = new ClassPathResource("demo/base-sistema.sql");
        for (int i = 0; i < cargasExtras.length; i++) scripts[i + 1] = new ClassPathResource(cargasExtras[i]);
        new ResourceDatabasePopulator(scripts).execute(dataSource);
    }

    /** Executa uma carga SQL do classpath (ex.: a do mock, que já traz os seus registros de sistema). */
    public void carregar(String script) {
        new ResourceDatabasePopulator(new ClassPathResource(script)).execute(dataSource);
    }
}
