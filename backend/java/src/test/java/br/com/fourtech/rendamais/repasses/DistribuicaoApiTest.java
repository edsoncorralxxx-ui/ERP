package br.com.fourtech.rendamais.repasses;

import br.com.fourtech.rendamais.acesso.api.Profile;
import br.com.fourtech.rendamais.cadastros.CadastrosApiTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 15 contra PostgreSQL real: a regra de distribuição versionada (soma dos percentuais com a reserva = 100%), o
 * resultado e o limite de isenção calculados das notas e dos títulos, a simulação com rateio e resíduo de centavos, a
 * retenção de 10% da Lei 15.270/2025 acima de R$ 50 mil por sócio no mês (somando o que já saiu), a confirmação que
 * gera um título a pagar por sócio e o DARF do IRRF, o cancelamento que cancela os títulos, o ajuste e o painel.
 */
class DistribuicaoApiTest extends CadastrosApiTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final YearMonth COMP = YearMonth.of(2026, 11);

    /** Número da nota: único por cliente e série, mas sequencial deixa o teste legível. */
    private int numeroNota = 1001;

    private static JsonNode json(HttpResponse<String> r) {
        return JSON.readTree(r.body());
    }

    /** Sócio: parceiro com o papel SOCIO. */
    private String socio(String chave, String nome) throws Exception {
        HttpResponse<String> r = post("/api/v1/socios", "s15-socio-" + chave, """
                {"legalName":"%s"}
                """.formatted(nome));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        return campo(r.body(), "id");
    }

    /** Receita da competência: uma nota de saída de produto, pelo pedido confirmado. */
    private void receita(String chave, long centavos) throws Exception {
        HttpResponse<String> c = post("/api/v1/customers", "s15-receita-" + chave + "-cli", """
                {"legalName":"Fecularia Lucros %s Ltda.","units":[{"name":"Matriz","city":"Paranavaí","state":"PR"}]}
                """.formatted(chave));
        assertThat(c.statusCode()).as(c.body()).isEqualTo(201);
        String cliente = campo(c.body(), "id");
        String unidade = jdbc.sql("select id::text from partner_unit where partner_id = cast(:p as uuid)").param("p", cliente)
                .query(String.class).single();
        String categoria = categoria("Balanças " + chave);
        HttpResponse<String> item = post("/api/v1/items", "s15-receita-" + chave + "-item", """
                {"description":"Balança de renda %s","nature":"MATERIAL","uom":"UN","categoryId":"%s","stockControlled":true}
                """.formatted(chave, categoria));
        assertThat(item.statusCode()).as(item.body()).isEqualTo(201);
        HttpResponse<String> p = post("/api/v1/sales-orders", "s15-receita-" + chave + "-ped", """
                {"customerId":"%s","unitId":"%s","contractDate":"2026-11-03",
                 "lines":[{"kind":"MATERIAL","description":"Balança de renda %s","quantity":"1","unitPrice":"%d.00","itemId":"%s"}],
                 "installments":[{"dueDate":"2026-11-20","amountCents":"%d"}]}
                """.formatted(cliente, unidade, chave, centavos / 100, campo(item.body(), "id"), centavos));
        assertThat(p.statusCode()).as(p.body()).isEqualTo(201);
        String pedido = campo(p.body(), "id");
        assertThat(call("POST", "/api/v1/sales-orders/" + pedido + "/confirmations", admin, null,
                Map.of("If-Match", "\"1\"", "Idempotency-Key", "s15-receita-" + chave + "-conf")).statusCode()).isEqualTo(200);
        // Regime de caixa (PD-023): a nota só fatura o que já foi recebido, então a parcela é recebida no caixa.
        String titulo = jdbc.sql("select id::text from financial_title where origin_id like :o").param("o", pedido + ":%")
                .query(String.class).single();
        String caixa = jdbc.sql("select id::text from bank_account where created_by = 'sistema' limit 1")
                .query(String.class).single();
        HttpResponse<String> rec = post("/api/v1/settlements", "s15-receita-" + chave + "-rec", """
                {"accountId":"%s","effectiveDate":"%s","amountCents":"%d","allocations":[{"titleId":"%s","amountCents":"%d"}]}
                """.formatted(caixa, COMP.atDay(5), centavos, titulo, centavos));
        assertThat(rec.statusCode()).as(rec.body()).isEqualTo(201);
        // Nota de saída pelo pedido: as linhas de material ficam no anexo II (mercadoria, presunção de 8%).
        HttpResponse<String> nf = post("/api/v1/documents", "s15-receita-" + chave + "-nf", """
                {"direction":"SAIDA","orderId":"%s","series":"1","number":"%d","issueDate":"%s","competence":"%s"}
                """.formatted(pedido, numeroNota++, COMP.atDay(10), COMP));
        assertThat(nf.statusCode()).as(nf.body()).isEqualTo(201);
        assertThat(nf.body()).contains("\"totalCents\":\"" + centavos + "\"");
    }

    /** Despesa da competência: um título a pagar manual. */
    private void despesa(String chave, long centavos) throws Exception {
        HttpResponse<String> f = post("/api/v1/suppliers", "s15-despesa-" + chave + "-forn", """
                {"legalName":"Fornecedor Lucros %s Ltda."}
                """.formatted(chave));
        assertThat(f.statusCode()).as(f.body()).isEqualTo(201);
        HttpResponse<String> t = post("/api/v1/payables", "s15-despesa-" + chave + "-cp", """
                {"supplierId":"%s","category":"MATERIAIS","competence":"%s","issueDate":"2026-11-05","totalCents":"%d",
                 "installments":[{"dueDate":"2026-11-25","amountCents":"%d"}]}
                """.formatted(campo(f.body(), "id"), COMP, centavos, centavos));
        assertThat(t.statusCode()).as(t.body()).isEqualTo(201);
    }

    /** Regra com os sócios informados (percentual em ordem) e a reserva. */
    private JsonNode regra(String chave, String nome, java.util.List<String> socios, java.util.List<String> percentuais, String reserva)
            throws Exception {
        StringBuilder linhas = new StringBuilder();
        for (int i = 0; i < socios.size(); i++) {
            if (i > 0) linhas.append(',');
            linhas.append("{\"partnerId\":\"").append(socios.get(i)).append("\",\"percent\":").append(percentuais.get(i)).append('}');
        }
        HttpResponse<String> r = post("/api/v1/distribution-rules", "s15-regra-" + chave, """
                {"name":"%s","validFrom":"2026-01-01","reservePercent":%s,"lines":[%s]}
                """.formatted(nome, reserva, linhas));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        return json(r);
    }

    @Test
    void regraExigeSomaDeCemPorCentoComAReservaESociosAtivos() throws Exception {
        String a = socio("r1a", "Edson Corral");
        String b = socio("r1b", "Maria Corral");

        // Soma 90% com reserva zero: recusado, com o total na mensagem.
        HttpResponse<String> ruim = post("/api/v1/distribution-rules", "s15-r1-ruim", """
                {"name":"Regra errada","validFrom":"2026-01-01","reservePercent":0,
                 "lines":[{"partnerId":"%s","percent":60},{"partnerId":"%s","percent":30}]}
                """.formatted(a, b));
        assertThat(ruim.statusCode()).isEqualTo(422);
        assertThat(ruim.body()).contains("DISTRIBUTION_RULE_INVALID", "100%", "90");

        // Sócio repetido também é recusado.
        assertThat(post("/api/v1/distribution-rules", "s15-r1-rep", """
                {"name":"Regra repetida","validFrom":"2026-01-01","reservePercent":0,
                 "lines":[{"partnerId":"%s","percent":50},{"partnerId":"%s","percent":50}]}
                """.formatted(a, a)).statusCode()).isEqualTo(422);

        // 60 + 30 + 10 de reserva = 100: aceito.
        JsonNode regra = regra("r1", "Sócios da Fourtech", java.util.List.of(a, b), java.util.List.of("60", "30"), "10");
        assertThat(regra.get("code").asString()).startsWith("RD-");
        assertThat(regra.get("revision").asInt()).isEqualTo(1);
        assertThat(regra.get("reservePercent").asString()).isEqualTo("10");
        assertThat(regra.get("lines").size()).isEqualTo(2);
        assertThat(regra.get("lines").get(0).get("partnerName").asString()).isEqualTo("Edson Corral");

        // Revisar cria a revisão 2 e mantém a anterior.
        HttpResponse<String> rev = call("PUT", "/api/v1/distribution-rules/" + regra.get("id").asString(), admin, """
                {"validFrom":"2026-12-01","reservePercent":0,
                 "lines":[{"partnerId":"%s","percent":50},{"partnerId":"%s","percent":50}]}
                """.formatted(a, b), Map.of("If-Match", "\"" + regra.get("version").asString() + "\""));
        assertThat(rev.statusCode()).as(rev.body()).isEqualTo(200);
        assertThat(json(rev).get("revisions").asInt()).isEqualTo(2);
        assertThat(json(get("/api/v1/distribution-rules/" + regra.get("id").asString() + "/revisions")).size()).isEqualTo(2);

        // Sócio inativo não entra numa revisão nova.
        String versao = json(get("/api/v1/distribution-rules/" + regra.get("id").asString())).get("version").asString();
        assertThat(call("POST", "/api/v1/socios/" + b + "/deactivate", admin, "{\"reason\":\"Saiu da sociedade\"}",
                Map.of("If-Match", "\"1\"")).statusCode()).isEqualTo(200);
        HttpResponse<String> comInativo = call("PUT", "/api/v1/distribution-rules/" + regra.get("id").asString(), admin, """
                {"validFrom":"2027-01-01","reservePercent":0,
                 "lines":[{"partnerId":"%s","percent":50},{"partnerId":"%s","percent":50}]}
                """.formatted(a, b), Map.of("If-Match", "\"" + versao + "\""));
        assertThat(comInativo.statusCode()).isEqualTo(422);
        assertThat(comInativo.body()).contains("está inativo");
    }

    @Test
    void resultadoELimiteDeIsencaoSaemDasNotasEDosTitulos() throws Exception {
        receita("p1", 30000000);   // R$ 300.000,00 de produto (anexo II)
        despesa("p1", 11000000);   // R$ 110.000,00 de despesa

        JsonNode periodo = json(get("/api/v1/distributions/period?competence=" + COMP));
        assertThat(periodo.get("revenueCents").asString()).isEqualTo("30000000");
        assertThat(periodo.get("expenseCents").asString()).isEqualTo("11000000");
        // Resultado gerencial: receita − despesas.
        assertThat(periodo.get("resultCents").asString()).isEqualTo("19000000");
        // Limite de isenção: 8% de R$ 300.000,00 = R$ 24.000,00, sem DAS na competência.
        assertThat(periodo.get("exemptLimitCents").asString()).isEqualTo("2400000");
        assertThat(periodo.get("dasCents").asString()).isEqualTo("0");
        assertThat(periodo.get("distributedCents").asString()).isEqualTo("0");
    }

    @Test
    void simulacaoRateiaComResiduoDeCentavosENaoCriaObrigacao() throws Exception {
        receita("s2", 10000000);
        String a = socio("s2a", "Sócio Um");
        String b = socio("s2b", "Sócio Dois");
        String c = socio("s2c", "Sócio Três");
        JsonNode regra = regra("s2", "Três sócios", java.util.List.of(a, b, c), java.util.List.of("33.3334", "33.3333", "33.3333"), "0");

        // R$ 1.000,01 entre três: o resíduo de centavos vai para a primeira linha.
        HttpResponse<String> sim = post("/api/v1/distributions", "s15-s2-sim", """
                {"ruleId":"%s","competence":"%s","amountCents":"100001"}
                """.formatted(regra.get("id").asString(), COMP));
        assertThat(sim.statusCode()).as(sim.body()).isEqualTo(201);
        JsonNode run = json(sim);
        assertThat(run.get("code").asString()).startsWith("DL-");
        assertThat(run.get("status").asString()).isEqualTo("SIMULADA");
        long soma = 0;
        for (JsonNode l : run.get("lines")) soma += Long.parseLong(l.get("grossCents").asString());
        assertThat(soma).isEqualTo(100001L);
        assertThat(Long.parseLong(run.get("lines").get(0).get("grossCents").asString()))
                .isGreaterThanOrEqualTo(Long.parseLong(run.get("lines").get(1).get("grossCents").asString()));
        assertThat(run.get("grossCents").asString()).isEqualTo("100001");

        // Simulação não cria título nenhum.
        assertThat(conta("select count(*) from financial_title where origin_type = 'DISTRIBUTION'")).isZero();

        // Outra simulação na mesma competência é recusada enquanto a primeira estiver conferida...
        String v = run.get("version").asString();
        assertThat(call("POST", "/api/v1/distributions/" + run.get("id").asString() + "/review", admin, null,
                Map.of("If-Match", "\"" + v + "\"")).statusCode()).isEqualTo(200);
        HttpResponse<String> outra = post("/api/v1/distributions", "s15-s2-sim2", """
                {"ruleId":"%s","competence":"%s","amountCents":"50000"}
                """.formatted(regra.get("id").asString(), COMP));
        assertThat(outra.statusCode()).isEqualTo(409);
        assertThat(outra.body()).contains("já tem a execução");

        // ...e a simulação descartada libera a competência.
        JsonNode conferida = json(get("/api/v1/distributions/" + run.get("id").asString()));
        assertThat(call("POST", "/api/v1/distributions/" + run.get("id").asString() + "/cancellation", admin,
                "{\"reason\":\"Refazer com outro valor\"}", Map.of("If-Match", "\"" + conferida.get("version").asString() + "\""))
                .statusCode()).isEqualTo(200);
        assertThat(post("/api/v1/distributions", "s15-s2-sim3", """
                {"ruleId":"%s","competence":"%s","amountCents":"50000"}
                """.formatted(regra.get("id").asString(), COMP)).statusCode()).isEqualTo(201);
    }

    @Test
    void retencaoDeDezPorCentoAcimaDeCinquentaMilPorSocioNoMes() throws Exception {
        receita("s3", 100000000);
        String a = socio("s3a", "Sócio Grande");
        String b = socio("s3b", "Sócio Pequeno");
        // 90% para um, 10% para o outro: de R$ 600.000,00 saem R$ 540.000,00 e R$ 60.000,00.
        JsonNode regra = regra("s3", "Regra com retenção", java.util.List.of(a, b), java.util.List.of("90", "10"), "0");
        JsonNode run = json(post("/api/v1/distributions", "s15-s3-sim", """
                {"ruleId":"%s","competence":"%s","amountCents":"60000000"}
                """.formatted(regra.get("id").asString(), COMP)));

        JsonNode grande = run.get("lines").get(0);
        JsonNode pequeno = run.get("lines").get(1);
        assertThat(grande.get("grossCents").asString()).isEqualTo("54000000");
        // Passou de R$ 50 mil no mês: 10% sobre o pagamento inteiro, não sobre o excedente.
        assertThat(grande.get("withholdingCents").asString()).isEqualTo("5400000");
        assertThat(grande.get("netCents").asString()).isEqualTo("48600000");
        // R$ 6.000,00 não passam do limite: sem retenção.
        assertThat(pequeno.get("grossCents").asString()).isEqualTo("6000000");
        assertThat(pequeno.get("withholdingCents").asString()).isEqualTo("600000");
        assertThat(run.get("withholdingCents").asString()).isEqualTo("6000000");

        // Com a retenção desligada na política, a mesma distribuição sai sem IRRF.
        JsonNode politica = json(get("/api/v1/distribution-policy"));
        assertThat(politica.get("withholdingEnabled").asBoolean()).isTrue();
        assertThat(call("PUT", "/api/v1/distribution-policy", admin, "{\"withholdingEnabled\":false}",
                Map.of("If-Match", "\"" + politica.get("version").asString() + "\"")).statusCode()).isEqualTo(200);
        assertThat(call("DELETE", "/api/v1/distributions/" + run.get("id").asString(), admin, null, Map.of()).statusCode())
                .isEqualTo(204);
        JsonNode semRetencao = json(post("/api/v1/distributions", "s15-s3-sim2", """
                {"ruleId":"%s","competence":"%s","amountCents":"60000000"}
                """.formatted(regra.get("id").asString(), COMP)));
        assertThat(semRetencao.get("withholdingCents").asString()).isEqualTo("0");

        // Deduzir só o IRPJ é recusado, com a explicação.
        JsonNode p2 = json(get("/api/v1/distribution-policy"));
        HttpResponse<String> irpj = call("PUT", "/api/v1/distribution-policy", admin, "{\"exemptDeduction\":\"IRPJ\"}",
                Map.of("If-Match", "\"" + p2.get("version").asString() + "\""));
        assertThat(irpj.statusCode()).isEqualTo(422);
        assertThat(irpj.body()).contains("repartição do DAS por tributo");
    }

    @Test
    void confirmacaoGeraUmTituloPorSocioMaisODarfEOCancelamentoDesfaz() throws Exception {
        receita("s4", 50000000);
        String a = socio("s4a", "Sócio A");
        String b = socio("s4b", "Sócio B");
        JsonNode regra = regra("s4", "Metade para cada", java.util.List.of(a, b), java.util.List.of("50", "50"), "0");
        JsonNode run = json(post("/api/v1/distributions", "s15-s4-sim", """
                {"ruleId":"%s","competence":"%s","amountCents":"20000000"}
                """.formatted(regra.get("id").asString(), COMP)));
        String id = run.get("id").asString();

        // Confirmar: um título por sócio (líquido) e um DARF com o IRRF dos dois.
        HttpResponse<String> conf = call("POST", "/api/v1/distributions/" + id + "/confirmation", admin,
                "{\"paymentDate\":\"2026-12-10\"}", Map.of("If-Match", "\"" + run.get("version").asString() + "\""));
        assertThat(conf.statusCode()).as(conf.body()).isEqualTo(200);
        JsonNode confirmada = json(conf);
        assertThat(confirmada.get("status").asString()).isEqualTo("CONFIRMADA");
        assertThat(confirmada.get("lines").get(0).get("titleId").isNull()).isFalse();
        assertThat(confirmada.get("withholdingTitleId").isNull()).isFalse();
        assertThat(conta("select count(*) from financial_title where origin_type = 'DISTRIBUTION' and category = 'DISTRIBUICAO_LUCROS'"))
                .isEqualTo(2);
        assertThat(conta("select count(*) from financial_title where origin_type = 'DISTRIBUTION' and category = 'IRRF_LUCROS'"))
                .isEqualTo(1);
        // O DARF vence no dia 20 do mês seguinte à competência, como o DAS.
        assertThat(jdbc.sql("select due_date::text from financial_title where category = 'IRRF_LUCROS'").query(String.class).single())
                .isEqualTo("2026-12-20");
        assertThat(conta("select count(*) from outbox_event where event_type = 'DistributionConfirmed'")).isEqualTo(1);

        // O título do sócio aparece em Contas a pagar, com o beneficiário certo.
        assertThat(get("/api/v1/payables?status=TODOS").body()).contains("Distribuição de lucros " + confirmada.get("code").asString());

        // Ajuste exige motivo e fica registrado.
        assertThat(post("/api/v1/distributions/" + id + "/adjustments", "s15-s4-aj0", """
                {"deltaCents":"1000"}
                """).statusCode()).isEqualTo(422);
        HttpResponse<String> ajuste = post("/api/v1/distributions/" + id + "/adjustments", "s15-s4-aj1", """
                {"partnerId":"%s","deltaCents":"-150000","reason":"Erro no percentual da ata"}
                """.formatted(a));
        assertThat(ajuste.statusCode()).as(ajuste.body()).isEqualTo(201);
        assertThat(json(ajuste).get("code").asString()).startsWith("AJ-");
        assertThat(json(get("/api/v1/distributions/" + id + "/adjustments")).size()).isEqualTo(1);

        // Cancelar com motivo cancela os títulos em aberto da execução.
        String versao = json(get("/api/v1/distributions/" + id)).get("version").asString();
        HttpResponse<String> cancel = call("POST", "/api/v1/distributions/" + id + "/cancellation", admin,
                "{\"reason\":\"Ata revista pelos sócios\"}", Map.of("If-Match", "\"" + versao + "\""));
        assertThat(cancel.statusCode()).as(cancel.body()).isEqualTo(200);
        assertThat(json(cancel).get("status").asString()).isEqualTo("CANCELADA");
        assertThat(conta("select count(*) from financial_title where origin_type = 'DISTRIBUTION' and lifecycle = 'ACTIVE'")).isZero();
    }

    @Test
    void painelMostraOAnoOsSociosEOsAvisosDoLimiteDeIsencao() throws Exception {
        receita("s5", 20000000);   // R$ 200.000,00 → limite isento de 8% = R$ 16.000,00
        despesa("s5", 5000000);
        String a = socio("s5a", "Sócio Painel");
        JsonNode regra = regra("s5", "Sócio único", java.util.List.of(a), java.util.List.of("100"), "0");
        // Distribui R$ 50.000,00: passa do limite isento do ano.
        JsonNode run = json(post("/api/v1/distributions", "s15-s5-sim", """
                {"ruleId":"%s","competence":"%s","amountCents":"5000000"}
                """.formatted(regra.get("id").asString(), COMP)));
        assertThat(call("POST", "/api/v1/distributions/" + run.get("id").asString() + "/confirmation", admin, "{}",
                Map.of("If-Match", "\"" + run.get("version").asString() + "\"")).statusCode()).isEqualTo(200);

        JsonNode painel = json(get("/api/v1/distributions/panel?year=2026"));
        assertThat(painel.get("year").asInt()).isEqualTo(2026);
        assertThat(painel.get("resultYearCents").asString()).isEqualTo("15000000");
        assertThat(painel.get("distributedYearCents").asString()).isEqualTo("5000000");
        assertThat(painel.get("exemptLimitYearCents").asString()).isEqualTo("1600000");
        // Passou R$ 34.000,00 do limite: o painel diz quanto, e o aviso é crítico sem escrituração contábil.
        assertThat(painel.get("taxableYearCents").asString()).isEqualTo("3400000");
        assertThat(painel.get("months").size()).isEqualTo(12);
        assertThat(painel.get("partners").size()).isGreaterThanOrEqualTo(1);
        String avisos = painel.get("alerts").toString();
        assertThat(avisos).contains("limite de isenção", "tributável");

        // Com escrituração contábil marcada, o mesmo excedente vira aviso de atenção, não crítico.
        JsonNode politica = json(get("/api/v1/distribution-policy"));
        assertThat(call("PUT", "/api/v1/distribution-policy", admin, "{\"bookkeeping\":true}",
                Map.of("If-Match", "\"" + politica.get("version").asString() + "\"")).statusCode()).isEqualTo(200);
        assertThat(json(get("/api/v1/distributions/panel?year=2026")).get("alerts").toString()).contains("§2º afasta o teto");
    }

    @Test
    void consultaVeEnaoDistribui() throws Exception {
        String a = socio("s6a", "Sócio Consulta");
        JsonNode regra = regra("s6", "Regra consulta", java.util.List.of(a), java.util.List.of("100"), "0");
        String consulta = login(CONSULTA, Profile.CONSULTA);

        assertThat(call("GET", "/api/v1/distribution-rules", consulta, null, Map.of()).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/distributions/panel", consulta, null, Map.of()).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/distribution-policy", consulta, null, Map.of()).statusCode()).isEqualTo(200);

        assertThat(call("POST", "/api/v1/distributions", consulta, """
                {"ruleId":"%s","competence":"%s","amountCents":"1000"}
                """.formatted(regra.get("id").asString(), COMP), Map.of("Idempotency-Key", "s15-s6-neg1")).statusCode()).isEqualTo(403);
        assertThat(call("PUT", "/api/v1/distribution-policy", consulta, "{\"bookkeeping\":true}",
                Map.of("If-Match", "\"1\"")).statusCode()).isEqualTo(403);
        assertThat(call("PUT", "/api/v1/distribution-rules/" + regra.get("id").asString(), consulta, """
                {"validFrom":"2027-01-01","reservePercent":0,"lines":[{"partnerId":"%s","percent":100}]}
                """.formatted(a), Map.of("If-Match", "\"1\"")).statusCode()).isEqualTo(403);
    }

    @Test
    void competenciaFuturaERegraSemRevisaoSaoRecusadas() throws Exception {
        String a = socio("s7a", "Sócio Datas");
        JsonNode regra = regra("s7", "Regra de datas", java.util.List.of(a), java.util.List.of("100"), "0");
        YearMonth futuro = YearMonth.from(LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"))).plusMonths(2);
        HttpResponse<String> adiante = post("/api/v1/distributions", "s15-s7-fut", """
                {"ruleId":"%s","competence":"%s","amountCents":"1000"}
                """.formatted(regra.get("id").asString(), futuro));
        assertThat(adiante.statusCode()).isEqualTo(422);
        assertThat(adiante.body()).contains("não pode ser futura");

        // A regra vale de 2026-01-01: competência anterior à vigência não tem revisão.
        HttpResponse<String> antes = post("/api/v1/distributions", "s15-s7-antes", """
                {"ruleId":"%s","competence":"2025-06","amountCents":"1000"}
                """.formatted(regra.get("id").asString()));
        assertThat(antes.statusCode()).isEqualTo(422);
        assertThat(antes.body()).contains("DISTRIBUTION_NO_REVISION");
    }
}
