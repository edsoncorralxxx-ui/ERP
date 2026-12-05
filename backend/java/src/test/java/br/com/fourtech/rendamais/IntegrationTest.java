package br.com.fourtech.rendamais;

import br.com.fourtech.rendamais.acesso.api.Profile;
import br.com.fourtech.rendamais.acesso.application.SessionService;
import br.com.fourtech.rendamais.acesso.application.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base dos testes com PostgreSQL real. Usa o banco indicado em RENDA_TEST_JDBC_URL (e RENDA_TEST_DB_USER /
 * RENDA_TEST_DB_PASSWORD) quando definido; caso contrário sobe um PostgreSQL 16 via Testcontainers (exige Docker).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTest {

    /** Administrador e usuário de consulta usados pelos testes de API. */
    protected static final String ADMIN = "admin.teste";
    protected static final String CONSULTA = "consulta.teste";
    protected static final String SENHA = "senha-de-teste-123";

    @Autowired
    protected UserService userService;

    @Autowired
    protected SessionService sessionService;

    @Autowired
    protected JdbcClient jdbc;

    /** Garante o usuário (ativo, desbloqueado, com a senha de teste) e abre uma sessão para ele. */
    protected String login(String username, Profile profile) {
        boolean exists = jdbc.sql("select exists(select 1 from app_user where username = :u)").param("u", username)
                .query(Boolean.class).single();
        if (!exists) {
            userService.create(username, username, profile.name(), SENHA, "teste");
        }
        jdbc.sql("update app_user set active = true, failed_attempts = 0, locked_until = null, profile = :p where username = :u")
                .param("p", profile.name()).param("u", username).update();
        var result = sessionService.login(username, SENHA);
        if (result instanceof SessionService.LoginResult.Success s) {
            return s.token();
        }
        throw new IllegalStateException("login de teste falhou: " + result);
    }

    /**
     * Apaga produção, instalação e pós-venda (Sprint 14), documentos e vínculos (Sprint 6), recebimentos, estornos, movimentos e contas criadas nos testes (Sprint 5) e pedidos, propostas, projetos,
     * equipamentos e títulos (Sprint 4), que referenciam parceiros e itens.
     */
    protected void limpaDocumentos() {
        // Fiscal (Sprints 7 e 12): competências, cálculos, guias, PGDAS-D, etapas, fechamentos, revisões, histórico,
        // obrigações e opções criados nos testes; os dados semeados voltam ao estado original.
        jdbc.sql("delete from tax_period_closure").update();
        jdbc.sql("delete from tax_das_guide").update();
        jdbc.sql("delete from tax_pgdas_declaration").update();
        jdbc.sql("delete from tax_closing_step").update();
        jdbc.sql("delete from tax_simulation").update();
        jdbc.sql("delete from tax_period").update();
        jdbc.sql("delete from tax_parameter_revision where revision > 2").update();
        jdbc.sql("delete from tax_revenue_history").update();
        jdbc.sql("delete from tax_revenue_import").update();
        jdbc.sql("delete from tax_ibs_cbs_option").update();
        jdbc.sql("delete from tax_obligation where created_by <> 'sistema' or template_id is not null").update();
        jdbc.sql("""
                update tax_obligation set status = 'DECISAO_PENDENTE', delivered_on = null, receipt_number = null, notes = null,
                       version = 1, updated_at = null, updated_by = null
                """).update();
        jdbc.sql("delete from item_fiscal_profile").update();
        jdbc.sql("delete from tax_activity where created_by <> 'sistema'").update();
        jdbc.sql("update tax_activity set status = 'ATIVO', version = 1, updated_at = null, updated_by = null").update();
        jdbc.sql("""
                update tax_company_profile set opted_since = null, revenue_recognition = 'COMPETENCIA', annual_limit_cents = 480000000,
                       sublimit_cents = 360000000, tolerance = 0.2, alert_threshold = 0.9, version = 1
                """).update();
        // Estúdio (Sprint 16): definições de tela criadas nos testes.
        jdbc.sql("delete from form_element").update();
        jdbc.sql("delete from form_definition").update();
        // Repasses (Sprint 15): ajustes, execuções, regras e a política de distribuição voltam ao padrão da migração.
        jdbc.sql("delete from distribution_adjustment").update();
        jdbc.sql("delete from distribution_run_line").update();
        jdbc.sql("delete from distribution_run").update();
        jdbc.sql("delete from distribution_rule_line").update();
        jdbc.sql("delete from distribution_rule_revision").update();
        jdbc.sql("delete from distribution_rule").update();
        jdbc.sql("""
                update distribution_policy set withholding_enabled = true, withholding_percent = 10.00,
                       withholding_threshold_cents = 5000000, withholding_darf_code = '1841', withholding_due_day = 20,
                       presumption_goods_percent = 8.00, presumption_services_percent = 32.00, exempt_deduction = 'DAS_TOTAL',
                       bookkeeping = false, notes = null, version = 1, updated_at = null, updated_by = null
                """).update();
        jdbc.sql("delete from document_title_invoicing").update();
        jdbc.sql("delete from document_title_link").update();
        jdbc.sql("delete from document_line").update();
        jdbc.sql("delete from business_document").update();
        jdbc.sql("delete from settlement_reversal").update();
        jdbc.sql("delete from cash_movement").update();
        jdbc.sql("delete from transfer").update();
        jdbc.sql("delete from settlement_allocation").update();
        jdbc.sql("delete from settlement").update();
        jdbc.sql("delete from bank_account where created_by <> 'sistema'").update();
        jdbc.sql("update bank_account set status = 'ATIVO'").update();
        jdbc.sql("delete from financial_title").update();
        // Contas a pagar (Sprint 8): categorias criadas nos testes; as semeadas voltam ao estado original.
        jdbc.sql("delete from financial_category where created_by <> 'sistema'").update();
        jdbc.sql("update financial_category set status = 'ATIVO'").update();
        // Produção, instalação e pós-venda (Sprint 14): tudo nasce dos equipamentos dos testes.
        jdbc.sql("delete from service_part").update();
        jdbc.sql("delete from service_visit").update();
        jdbc.sql("delete from service_ticket").update();
        jdbc.sql("delete from preventive_plan").update();
        jdbc.sql("delete from installation_pending").update();
        jdbc.sql("delete from installation_expense").update();
        jdbc.sql("delete from installation_log").update();
        jdbc.sql("delete from installation").update();
        jdbc.sql("delete from production_entry").update();
        jdbc.sql("delete from production_step").update();
        jdbc.sql("delete from production_order").update();
        // Engenharia (Sprint 10): BOMs dos equipamentos, revisões, cargas do arquivo, modelos e códigos de referência.
        jdbc.sql("delete from equipment_bom_line").update();
        jdbc.sql("delete from equipment_bom").update();
        jdbc.sql("delete from bom_line").update();
        jdbc.sql("update bom_import set revision_id = null").update();
        jdbc.sql("delete from bom_revision").update();
        jdbc.sql("delete from bom_import").update();
        jdbc.sql("delete from bom").update();
        jdbc.sql("delete from item_reference_code").update();
        jdbc.sql("delete from equipment").update();
        jdbc.sql("delete from equipment_model").update();
        jdbc.sql("delete from project").update();
        jdbc.sql("delete from sales_order").update();
        jdbc.sql("delete from proposal").update();
        // CRM (Sprint 11): interações, oportunidades com etapas e concorrentes, prospecções, cargas; etapas voltam ao padrão.
        jdbc.sql("delete from crm_interaction").update();
        jdbc.sql("delete from opportunity").update();
        jdbc.sql("delete from lead").update();
        jdbc.sql("delete from lead_import").update();
        jdbc.sql("""
                update opportunity_stage set version = 1, updated_at = null, updated_by = null,
                       name = case code when 'PROSPECCAO' then 'Prospecção' when 'QUALIFICACAO' then 'Qualificação'
                                        when 'VISITA_TECNICA' then 'Visita técnica' when 'PROPOSTA' then 'Proposta' else 'Negociação' end,
                       close_percent = case code when 'PROSPECCAO' then 10 when 'QUALIFICACAO' then 25 when 'VISITA_TECNICA' then 40
                                                 when 'PROPOSTA' then 60 else 80 end
                """).update();
    }

    protected String adminToken() {
        return login(ADMIN, Profile.ADMINISTRADOR);
    }

    private static PostgreSQLContainer container;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("RENDA_TEST_JDBC_URL");
        if (url != null && !url.isBlank()) {
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", () -> env("RENDA_TEST_DB_USER", "renda"));
            registry.add("spring.datasource.password", () -> env("RENDA_TEST_DB_PASSWORD", "renda"));
        } else {
            if (container == null) {
                container = new PostgreSQLContainer("postgres:16-alpine");
                container.start();
            }
            registry.add("spring.datasource.url", container::getJdbcUrl);
            registry.add("spring.datasource.username", container::getUsername);
            registry.add("spring.datasource.password", container::getPassword);
        }
        registry.add("spring.flyway.clean-disabled", () -> "false");
        // Os testes chamam a entrega da outbox diretamente; o agendamento automático ficaria disputando os mesmos eventos.
        registry.add("renda.outbox.poll-ms", () -> "86400000");
    }

    private static String env(String key, String fallback) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? fallback : v;
    }
}
