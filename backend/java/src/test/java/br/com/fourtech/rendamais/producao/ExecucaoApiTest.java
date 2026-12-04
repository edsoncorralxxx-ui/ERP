package br.com.fourtech.rendamais.producao;

import br.com.fourtech.rendamais.acesso.api.Profile;
import br.com.fourtech.rendamais.cadastros.CadastrosApiTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 14 contra PostgreSQL real: ordem de produção por equipamento (liberação exige a BOM aplicada, apontamentos,
 * etapas e conclusão), instalação (diário, despesas, pendências e aceite que inicia a garantia), chamado de assistência
 * (garantia avaliada pela data, atendimento, peças e encerramento), manutenção preventiva sem chamado duplicado, o
 * avanço do estágio do projeto e as permissões do perfil Consulta.
 */
class ExecucaoApiTest extends CadastrosApiTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MODELO = "Balança Renda+ Sprint 14";

    private static JsonNode json(HttpResponse<String> r) {
        return JSON.readTree(r.body());
    }

    /** Pedido confirmado com {@code quantidade} equipamentos do modelo; devolve os ids dos equipamentos, em ordem de código. */
    private String[] equipamentos(String chave, int quantidade) throws Exception {
        HttpResponse<String> c = post("/api/v1/customers", "s14-" + chave + "-cli", """
                {"legalName":"Fecularia Sprint 14 %s Ltda.","units":[{"name":"Planta 1","city":"Paranavaí","state":"PR"}]}
                """.formatted(chave));
        assertThat(c.statusCode()).as(c.body()).isEqualTo(201);
        String cliente = campo(c.body(), "id");
        String unidade = jdbc.sql("select id::text from partner_unit where partner_id = cast(:p as uuid)").param("p", cliente)
                .query(String.class).single();
        HttpResponse<String> p = post("/api/v1/sales-orders", "s14-" + chave + "-ped", """
                {"customerId":"%s","unitId":"%s","contractDate":"2026-10-01","promisedDate":"2026-12-20",
                 "lines":[{"kind":"EQUIPAMENTO","description":"%s","quantity":"%d","unitPrice":"150000.00"}],
                 "installments":[{"dueDate":"2027-01-10","amountCents":"%d"}]}
                """.formatted(cliente, unidade, MODELO, quantidade, quantidade * 15000000L));
        assertThat(p.statusCode()).as(p.body()).isEqualTo(201);
        String pedido = campo(p.body(), "id");
        HttpResponse<String> ok = call("POST", "/api/v1/sales-orders/" + pedido + "/confirmations", admin, null,
                Map.of("If-Match", "\"1\"", "Idempotency-Key", "s14-" + chave + "-conf"));
        assertThat(ok.statusCode()).as(ok.body()).isEqualTo(200);
        return jdbc.sql("""
                select e.id::text from equipment e join project p on p.id = e.project_id where p.order_id = cast(:o as uuid) order by e.code
                """).param("o", pedido).query(String.class).list().toArray(String[]::new);
    }

    /** Item de material usado nas linhas da BOM dos testes. */
    private String material(String chave) throws Exception {
        HttpResponse<String> i = post("/api/v1/items", "s14-" + chave + "-item", """
                {"description":"Célula de carga %s","nature":"MATERIAL","uom":"UN","categoryId":"%s","stockControlled":true,
                 "referenceCost":"1200.00"}
                """.formatted(chave, categoria("Instrumentação " + chave)));
        assertThat(i.statusCode()).as(i.body()).isEqualTo(201);
        return campo(i.body(), "id");
    }

    /** Aplica ao equipamento uma BOM mínima do modelo, para a ordem poder ser liberada. */
    private void aplicaBom(String chave, String equipamento) throws Exception {
        String modeloId = jdbc.sql("select model_id::text from equipment where id = cast(:e as uuid)").param("e", equipamento)
                .query(String.class).single();
        String existente = jdbc.sql("select id::text from bom where model_id = cast(:m as uuid)").param("m", modeloId)
                .query(String.class).optional().orElse(null);
        String bom;
        if (existente != null) {
            bom = existente;
        } else {
            HttpResponse<String> b = post("/api/v1/boms", "s14-" + chave + "-bom", """
                    {"name":"BOM %s","modelId":"%s"}
                    """.formatted(chave, modeloId));
            assertThat(b.statusCode()).as(b.body()).isEqualTo(201);
            bom = campo(b.body(), "id");
            HttpResponse<String> l = withVersion("PUT", "/api/v1/boms/" + bom, json(b).get("version").asString(), """
                    {"lines":[{"kind":"ITEM","itemId":"%s","description":"Célula de carga","quantity":"4","unitCost":"1200.00"}]}
                    """.formatted(material(chave)));
            assertThat(l.statusCode()).as(l.body()).isEqualTo(200);
        }
        HttpResponse<String> a = post("/api/v1/equipment/" + equipamento + "/bom", "s14-" + chave + "-apl", "{\"bomId\":\"" + bom + "\"}");
        assertThat(a.statusCode()).as(a.body()).isEqualTo(200);
    }

    private String estagio(String equipamento) {
        return jdbc.sql("select p.stage from project p join equipment e on e.project_id = p.id where e.id = cast(:e as uuid)")
                .param("e", equipamento).query(String.class).single();
    }

    private static String hoje() {
        return LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo")).toString();
    }

    private static String ontem() {
        return LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo")).minusDays(1).toString();
    }

    @Test
    void ordemDeProducaoVaiDaAberturaAConclusaoELevaOProjetoDeProducaoAInstalacao() throws Exception {
        String[] eqs = equipamentos("of1", 1);
        String equipamento = eqs[0];
        assertThat(estagio(equipamento)).isEqualTo("PLANEJADO");

        // Abrir: o término previsto antes do início é recusado.
        HttpResponse<String> ruim = post("/api/v1/production-orders", "s14-of1-ruim", """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-11-10","plannedEnd":"2026-11-01"}
                """.formatted(equipamento));
        assertThat(ruim.statusCode()).isEqualTo(422);
        assertThat(ruim.body()).contains("PRODUCTION_ORDER_INVALID", "plannedEnd");

        // Terceiro sem fornecedor também é recusado.
        assertThat(post("/api/v1/production-orders", "s14-of1-terc", """
                {"equipmentId":"%s","executor":"TERCEIRO","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento)).statusCode()).isEqualTo(422);

        HttpResponse<String> abre = post("/api/v1/production-orders", "s14-of1-nova", """
                {"equipmentId":"%s","executor":"PROPRIO","responsible":"Aline Santos","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento));
        assertThat(abre.statusCode()).as(abre.body()).isEqualTo(201);
        JsonNode of = json(abre);
        String id = of.get("id").asString();
        assertThat(of.get("code").asString()).startsWith("OF-");
        assertThat(of.get("status").asString()).isEqualTo("PLANEJADA");
        assertThat(of.get("stepsTotal").asInt()).isEqualTo(6);
        assertThat(of.get("stepsDone").asInt()).isZero();

        // Repetir a chave devolve a mesma ordem; outra ordem para o mesmo equipamento é recusada.
        assertThat(json(post("/api/v1/production-orders", "s14-of1-nova", """
                {"equipmentId":"%s","executor":"PROPRIO","responsible":"Aline Santos","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento))).get("id").asString()).isEqualTo(id);
        HttpResponse<String> outra = post("/api/v1/production-orders", "s14-of1-outra", """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento));
        assertThat(outra.statusCode()).isEqualTo(409);
        assertThat(outra.body()).contains("já tem a ordem");

        // Liberar sem a BOM aplicada é recusado; o projeto continua planejado.
        HttpResponse<String> semBom = call("POST", "/api/v1/production-orders/" + id + "/release", admin, null, Map.of("If-Match", "\"1\""));
        assertThat(semBom.statusCode()).isEqualTo(422);
        assertThat(semBom.body()).contains("PRODUCTION_BOM_MISSING");
        assertThat(estagio(equipamento)).isEqualTo("PLANEJADO");

        // Com a BOM aplicada, libera: a ordem guarda a BOM e o projeto passa a Produção.
        aplicaBom("of1", equipamento);
        HttpResponse<String> libera = call("POST", "/api/v1/production-orders/" + id + "/release", admin, null, Map.of("If-Match", "\"1\""));
        assertThat(libera.statusCode()).as(libera.body()).isEqualTo(200);
        assertThat(json(libera).get("status").asString()).isEqualTo("LIBERADA");
        assertThat(json(libera).get("bomLabel").asString()).contains("rev. 0");
        assertThat(estagio(equipamento)).isEqualTo("PRODUCAO");
        assertThat(conta("select count(*) from outbox_event where event_type = 'ProductionOrderReleased'")).isEqualTo(1);

        // Apontamento: dia futuro e horas fora da faixa são recusados.
        assertThat(post("/api/v1/production-orders/" + id + "/entries", "s14-of1-fut", """
                {"position":1,"workDate":"2099-01-01","worker":"João","hours":"4"}
                """).statusCode()).isEqualTo(422);
        assertThat(post("/api/v1/production-orders/" + id + "/entries", "s14-of1-h0", """
                {"position":1,"workDate":"%s","worker":"João","hours":"30"}
                """.formatted(hoje())).statusCode()).isEqualTo(422);

        HttpResponse<String> aponta = post("/api/v1/production-orders/" + id + "/entries", "s14-of1-ap1", """
                {"position":1,"workDate":"%s","worker":"João Pedro","hours":"7.5","losses":"2 chapas refugadas"}
                """.formatted(ontem()));
        assertThat(aponta.statusCode()).as(aponta.body()).isEqualTo(201);
        assertThat(json(aponta).get("stepName").asString()).isEqualTo("Corte e solda");
        // Repetir a chave não cria outro apontamento.
        assertThat(post("/api/v1/production-orders/" + id + "/entries", "s14-of1-ap1", """
                {"position":1,"workDate":"%s","worker":"João Pedro","hours":"7.5","losses":"2 chapas refugadas"}
                """.formatted(ontem())).statusCode()).isEqualTo(201);
        assertThat(conta("select count(*) from production_entry")).isEqualTo(1);

        JsonNode depois = json(get("/api/v1/production-orders/" + id));
        assertThat(depois.get("status").asString()).isEqualTo("EM_PRODUCAO");
        assertThat(depois.get("hours").asString()).isEqualTo("7.50");

        // Concluir a ordem com etapas pendentes é recusado.
        HttpResponse<String> cedo = call("POST", "/api/v1/production-orders/" + id + "/completion", admin, "{}",
                Map.of("If-Match", "\"" + depois.get("version").asString() + "\""));
        assertThat(cedo.statusCode()).isEqualTo(422);
        assertThat(cedo.body()).contains("PRODUCTION_STEPS_PENDING");

        // Conclui as 6 etapas, uma a uma, com a versão lida.
        String version = json(get("/api/v1/production-orders/" + id)).get("version").asString();
        for (int etapa = 1; etapa <= 6; etapa++) {
            HttpResponse<String> e = call("POST", "/api/v1/production-orders/" + id + "/steps/" + etapa + "/completion", admin, null,
                    Map.of("If-Match", "\"" + version + "\""));
            assertThat(e.statusCode()).as(e.body()).isEqualTo(200);
            version = json(e).get("version").asString();
        }
        JsonNode comEtapas = json(get("/api/v1/production-orders/" + id));
        assertThat(comEtapas.get("stepsDone").asInt()).isEqualTo(6);
        // Etapa já concluída não recebe apontamento.
        assertThat(post("/api/v1/production-orders/" + id + "/entries", "s14-of1-ap9", """
                {"position":1,"workDate":"%s","worker":"João Pedro","hours":"1"}
                """.formatted(hoje())).statusCode()).isEqualTo(409);

        // Conclusão no futuro é recusada; com hoje, grava a produção no equipamento e o projeto passa a Instalação.
        assertThat(call("POST", "/api/v1/production-orders/" + id + "/completion", admin, "{\"completedOn\":\"2099-01-01\"}",
                Map.of("If-Match", "\"" + version + "\"")).statusCode()).isEqualTo(422);
        HttpResponse<String> conclui = call("POST", "/api/v1/production-orders/" + id + "/completion", admin, "{}",
                Map.of("If-Match", "\"" + version + "\""));
        assertThat(conclui.statusCode()).as(conclui.body()).isEqualTo(200);
        assertThat(json(conclui).get("status").asString()).isEqualTo("CONCLUIDA");
        assertThat(json(conclui).get("completedOn").asString()).isEqualTo(hoje());
        assertThat(estagio(equipamento)).isEqualTo("INSTALACAO");
        assertThat(jdbc.sql("select produced_on::text from equipment where id = cast(:e as uuid)").param("e", equipamento)
                .query(String.class).single()).isEqualTo(hoje());

        // Concluída não é mais alterada nem cancelada.
        String ultima = json(get("/api/v1/production-orders/" + id)).get("version").asString();
        assertThat(call("POST", "/api/v1/production-orders/" + id + "/cancellation", admin, "{\"reason\":\"x\"}",
                Map.of("If-Match", "\"" + ultima + "\"")).statusCode()).isEqualTo(409);

        // Histórico: abertura, liberação, apontamento, etapas e conclusão.
        assertThat(json(get("/api/v1/production-orders/" + id + "/history")).size()).isGreaterThanOrEqualTo(9);
    }

    @Test
    void suspenderERetomarNaoPerdemOApontamentoECancelarLiberaOEquipamentoParaOutraOrdem() throws Exception {
        String equipamento = equipamentos("of2", 1)[0];
        aplicaBom("of2", equipamento);
        String id = json(post("/api/v1/production-orders", "s14-of2-nova", """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento))).get("id").asString();
        call("POST", "/api/v1/production-orders/" + id + "/release", admin, null, Map.of("If-Match", "\"1\""));
        post("/api/v1/production-orders/" + id + "/entries", "s14-of2-ap1", """
                {"position":2,"workDate":"%s","worker":"Equipe A","hours":"8"}
                """.formatted(hoje()));
        String v = json(get("/api/v1/production-orders/" + id)).get("version").asString();

        // Suspender exige motivo.
        assertThat(call("POST", "/api/v1/production-orders/" + id + "/suspension", admin, "{}", Map.of("If-Match", "\"" + v + "\"")).statusCode())
                .isEqualTo(422);
        HttpResponse<String> susp = call("POST", "/api/v1/production-orders/" + id + "/suspension", admin,
                "{\"reason\":\"Falta a célula de carga\"}", Map.of("If-Match", "\"" + v + "\""));
        assertThat(susp.statusCode()).as(susp.body()).isEqualTo(200);
        assertThat(json(susp).get("status").asString()).isEqualTo("SUSPENSA");
        assertThat(json(susp).get("statusReason").asString()).isEqualTo("Falta a célula de carga");

        // Suspensa não recebe apontamento.
        assertThat(post("/api/v1/production-orders/" + id + "/entries", "s14-of2-ap2", """
                {"position":2,"workDate":"%s","worker":"Equipe A","hours":"2"}
                """.formatted(hoje())).statusCode()).isEqualTo(409);

        // Retomar volta a Em produção (já havia apontamento) e as horas continuam lá.
        HttpResponse<String> volta = call("POST", "/api/v1/production-orders/" + id + "/resumption", admin, null,
                Map.of("If-Match", "\"" + json(susp).get("version").asString() + "\""));
        assertThat(volta.statusCode()).as(volta.body()).isEqualTo(200);
        assertThat(json(volta).get("status").asString()).isEqualTo("EM_PRODUCAO");
        assertThat(json(volta).get("hours").asString()).isEqualTo("8.00");

        // Cancelar com motivo: o equipamento aceita outra ordem e os apontamentos ficam.
        HttpResponse<String> cancela = call("POST", "/api/v1/production-orders/" + id + "/cancellation", admin,
                "{\"reason\":\"Pedido renegociado\"}", Map.of("If-Match", "\"" + json(volta).get("version").asString() + "\""));
        assertThat(cancela.statusCode()).as(cancela.body()).isEqualTo(200);
        assertThat(json(cancela).get("status").asString()).isEqualTo("CANCELADA");
        assertThat(conta("select count(*) from production_entry")).isEqualTo(1);
        HttpResponse<String> nova = post("/api/v1/production-orders", "s14-of2-nova2", """
                {"equipmentId":"%s","executor":"TERCEIRO","supplierId":"%s","plannedStart":"2026-12-01","plannedEnd":"2026-12-20"}
                """.formatted(equipamento, fornecedor("of2")));
        assertThat(nova.statusCode()).as(nova.body()).isEqualTo(201);
        assertThat(json(nova).get("supplierName").asString()).contains("Metalúrgica");
    }

    private String fornecedor(String chave) throws Exception {
        HttpResponse<String> f = post("/api/v1/suppliers", "s14-" + chave + "-forn", """
                {"legalName":"Metalúrgica Terceirizada %s Ltda."}
                """.formatted(chave));
        assertThat(f.statusCode()).as(f.body()).isEqualTo(201);
        return campo(f.body(), "id");
    }

    @Test
    void gerarOrdensDoProjetoCriaUmaPorEquipamentoSemOrdemENaoDuplica() throws Exception {
        String[] eqs = equipamentos("of3", 3);
        String projeto = jdbc.sql("select project_id::text from equipment where id = cast(:e as uuid)").param("e", eqs[0])
                .query(String.class).single();
        // O primeiro equipamento já tem ordem própria.
        post("/api/v1/production-orders", "s14-of3-uma", """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(eqs[0]));

        HttpResponse<String> g = post("/api/v1/production-orders/generation", "s14-of3-ger", """
                {"projectId":"%s","executor":"PROPRIO","plannedStart":"2026-11-05","plannedEnd":"2026-11-25"}
                """.formatted(projeto));
        assertThat(g.statusCode()).as(g.body()).isEqualTo(200);
        JsonNode r = json(g);
        assertThat(r.get("created").size()).isEqualTo(2);
        assertThat(r.get("skipped").size()).isEqualTo(1);
        assertThat(r.get("skipped").get(0).asString()).contains("já tem a ordem");
        assertThat(conta("select count(*) from production_order")).isEqualTo(3);

        // Gerar de novo, com outra chave, não cria nada: todos já têm ordem.
        HttpResponse<String> g2 = post("/api/v1/production-orders/generation", "s14-of3-ger2", """
                {"projectId":"%s","executor":"PROPRIO","plannedStart":"2026-11-05","plannedEnd":"2026-11-25"}
                """.formatted(projeto));
        assertThat(g2.statusCode()).as(g2.body()).isEqualTo(200);
        assertThat(json(g2).get("created").size()).isZero();
        assertThat(conta("select count(*) from production_order")).isEqualTo(3);

        // A lista do projeto traz as três; o filtro de situação confere.
        assertThat(json(get("/api/v1/production-orders?projectId=" + projeto)).size()).isEqualTo(3);
        assertThat(json(get("/api/v1/production-orders?projectId=" + projeto + "&status=LIBERADA")).size()).isZero();
    }

    @Test
    void instalacaoVaiDaProgramacaoAoAceiteEIniciaAGarantiaDoEquipamento() throws Exception {
        String equipamento = equipamentos("in1", 1)[0];
        aplicaBom("in1", equipamento);

        // Programar sem equipe é recusado.
        assertThat(post("/api/v1/installations", "s14-in1-semequipe", """
                {"equipmentId":"%s","plannedStart":"2026-12-01","plannedEnd":"2026-12-05"}
                """.formatted(equipamento)).statusCode()).isEqualTo(422);

        HttpResponse<String> prog = post("/api/v1/installations", "s14-in1-prog", """
                {"equipmentId":"%s","plannedStart":"2026-12-01","plannedEnd":"2026-12-05","team":"Diego Moreira e Lucas Fernandes"}
                """.formatted(equipamento));
        assertThat(prog.statusCode()).as(prog.body()).isEqualTo(201);
        JsonNode inst = json(prog);
        String id = inst.get("id").asString();
        assertThat(inst.get("code").asString()).startsWith("IN-");
        assertThat(inst.get("status").asString()).isEqualTo("PROGRAMADA");

        // Outra instalação para o mesmo equipamento é recusada.
        assertThat(post("/api/v1/installations", "s14-in1-outra", """
                {"equipmentId":"%s","plannedStart":"2026-12-01","plannedEnd":"2026-12-05","team":"x"}
                """.formatted(equipamento)).statusCode()).isEqualTo(409);

        // O primeiro dia de diário inicia a execução e leva o projeto a Instalação.
        HttpResponse<String> diario = post("/api/v1/installations/" + id + "/logs", "s14-in1-log1", """
                {"workDate":"%s","stage":"MECANICA","hours":"8","team":"Diego","description":"Nivelamento e fixação da estrutura"}
                """.formatted(ontem()));
        assertThat(diario.statusCode()).as(diario.body()).isEqualTo(201);
        JsonNode comDiario = json(get("/api/v1/installations/" + id));
        assertThat(comDiario.get("status").asString()).isEqualTo("EM_ANDAMENTO");
        assertThat(comDiario.get("startedOn").asString()).isEqualTo(ontem());
        assertThat(comDiario.get("hours").asString()).isEqualTo("8.00");
        assertThat(estagio(equipamento)).isEqualTo("INSTALACAO");

        // Despesa de campo com valor e categoria.
        HttpResponse<String> desp = post("/api/v1/installations/" + id + "/expenses", "s14-in1-desp", """
                {"expenseDate":"%s","category":"HOSPEDAGEM","description":"Hotel 2 noites","amountCents":"48000","receipt":"NF 1234"}
                """.formatted(ontem()));
        assertThat(desp.statusCode()).as(desp.body()).isEqualTo(201);
        assertThat(json(get("/api/v1/installations/" + id)).get("expenseCents").asString()).isEqualTo("48000");
        assertThat(conta("select count(*) from outbox_event where event_type = 'ExpenseRecognized'")).isEqualTo(1);

        // Pendência aberta: o aceite é recusado até ela ser resolvida.
        HttpResponse<String> pend = post("/api/v1/installations/" + id + "/pendings", "s14-in1-pend", """
                {"description":"Falta a tampa do coletor","responsible":"Engenharia","dueDate":"2026-12-10"}
                """);
        assertThat(pend.statusCode()).as(pend.body()).isEqualTo(201);
        String pendId = json(pend).get("id").asString();
        String v = json(get("/api/v1/installations/" + id)).get("version").asString();
        HttpResponse<String> semResolver = call("POST", "/api/v1/installations/" + id + "/acceptance", admin, """
                {"acceptedOn":"%s","acceptedBy":"Carlos (cliente)","acceptanceEvidence":"Termo assinado"}
                """.formatted(hoje()), Map.of("If-Match", "\"" + v + "\""));
        assertThat(semResolver.statusCode()).isEqualTo(422);
        assertThat(semResolver.body()).contains("ACCEPTANCE_PENDING_ITEMS");
        assertThat(json(call("POST", "/api/v1/installations/" + id + "/pendings/" + pendId + "/resolution", admin, null, Map.of()))
                .get("resolvedOn").asString()).isEqualTo(hoje());

        // Sem a produção concluída, o aceite ainda é recusado: a garantia só começa com o equipamento produzido.
        HttpResponse<String> semProducao = call("POST", "/api/v1/installations/" + id + "/acceptance", admin, """
                {"acceptedOn":"%s","acceptedBy":"Carlos (cliente)","acceptanceEvidence":"Termo assinado"}
                """.formatted(hoje()), Map.of("If-Match", "\"" + v + "\""));
        assertThat(semProducao.statusCode()).isEqualTo(422);
        assertThat(semProducao.body()).contains("ACCEPTANCE_PRODUCTION_PENDING");
        produzir("in1", equipamento);

        // Aceite sem evidência é recusado; com evidência, grava a garantia no equipamento e o projeto passa a Aceito.
        HttpResponse<String> semEvidencia = call("POST", "/api/v1/installations/" + id + "/acceptance", admin, """
                {"acceptedOn":"%s","acceptedBy":"Carlos (cliente)"}
                """.formatted(hoje()), Map.of("If-Match", "\"" + v + "\""));
        assertThat(semEvidencia.statusCode()).isEqualTo(422);
        assertThat(semEvidencia.body()).contains("acceptanceEvidence");
        HttpResponse<String> aceita = call("POST", "/api/v1/installations/" + id + "/acceptance", admin, """
                {"acceptedOn":"%s","acceptedBy":"Carlos Eduardo (cliente)","acceptanceEvidence":"Termo de aceite assinado em 2 vias",
                 "warrantyMonths":18}
                """.formatted(hoje()), Map.of("If-Match", "\"" + v + "\""));
        assertThat(aceita.statusCode()).as(aceita.body()).isEqualTo(200);
        JsonNode a = json(aceita);
        assertThat(a.get("status").asString()).isEqualTo("ACEITA");
        assertThat(a.get("warrantyMonths").asInt()).isEqualTo(18);
        assertThat(a.get("warrantyEnd").asString()).isEqualTo(LocalDate.parse(hoje()).plusMonths(18).minusDays(1).toString());
        assertThat(estagio(equipamento)).isEqualTo("ACEITO");

        JsonNode eq = json(get("/api/v1/equipment/" + equipamento));
        assertThat(eq.get("acceptedOn").asString()).isEqualTo(hoje());
        assertThat(eq.get("warrantyStart").asString()).isEqualTo(hoje());
        assertThat(eq.get("warrantyMonths").asInt()).isEqualTo(18);
        assertThat(conta("select count(*) from outbox_event where event_type = 'InstallationAccepted'")).isEqualTo(1);

        // Aceita não é mais reprogramada nem cancelada.
        String ultima = json(get("/api/v1/installations/" + id)).get("version").asString();
        assertThat(call("POST", "/api/v1/installations/" + id + "/cancellation", admin, "{\"reason\":\"x\"}",
                Map.of("If-Match", "\"" + ultima + "\"")).statusCode()).isEqualTo(409);
    }

    /** Abre, libera, conclui as etapas e conclui a ordem de produção do equipamento. */
    private void produzir(String chave, String equipamento) throws Exception {
        String id = json(post("/api/v1/production-orders", "s14-" + chave + "-prod", """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-10-20","plannedEnd":"2026-11-10"}
                """.formatted(equipamento))).get("id").asString();
        String v = json(call("POST", "/api/v1/production-orders/" + id + "/release", admin, null, Map.of("If-Match", "\"1\"")))
                .get("version").asString();
        for (int etapa = 1; etapa <= 6; etapa++) {
            v = json(call("POST", "/api/v1/production-orders/" + id + "/steps/" + etapa + "/completion", admin, null,
                    Map.of("If-Match", "\"" + v + "\""))).get("version").asString();
        }
        HttpResponse<String> c = call("POST", "/api/v1/production-orders/" + id + "/completion", admin, "{}", Map.of("If-Match", "\"" + v + "\""));
        assertThat(c.statusCode()).as(c.body()).isEqualTo(200);
    }

    @Test
    void chamadoEmGarantiaEForaDaGarantiaSeguemOAceiteRegistradoDoEquipamento() throws Exception {
        String equipamento = equipamentos("ch1", 1)[0];
        aplicaBom("ch1", equipamento);

        // Sem aceite, a garantia fica a avaliar.
        HttpResponse<String> semAceite = post("/api/v1/service-tickets", "s14-ch1-ab1", """
                {"equipmentId":"%s","channel":"TELEFONE","symptom":"Balança não zera","priority":"ALTA","contactName":"Operador"}
                """.formatted(equipamento));
        assertThat(semAceite.statusCode()).as(semAceite.body()).isEqualTo(201);
        JsonNode t1 = json(semAceite);
        assertThat(t1.get("warranty").asString()).isEqualTo("A_AVALIAR");
        assertThat(t1.get("code").asString()).startsWith("CH-");
        // Prioridade ALTA: prazo de 2 dias.
        assertThat(t1.get("dueDate").asString()).isEqualTo(LocalDate.parse(hoje()).plusDays(2).toString());
        assertThat(t1.get("status").asString()).isEqualTo("ABERTO");

        // Encerrar sem atendimento é recusado.
        HttpResponse<String> semVisita = call("POST", "/api/v1/service-tickets/" + t1.get("id").asString() + "/closure", admin, """
                {"failureCode":"OPERACAO","solution":"Orientado o operador"}
                """, Map.of("If-Match", "\"1\""));
        assertThat(semVisita.statusCode()).isEqualTo(422);
        assertThat(semVisita.body()).contains("SERVICE_TICKET_NO_VISIT");

        // Atendimento remoto: o chamado passa a Em atendimento.
        HttpResponse<String> visita = post("/api/v1/service-tickets/" + t1.get("id").asString() + "/visits", "s14-ch1-v1", """
                {"visitDate":"%s","technician":"Lucas Fernandes","mode":"REMOTO","hours":"1.5","description":"Recalibração orientada por telefone"}
                """.formatted(hoje()));
        assertThat(visita.statusCode()).as(visita.body()).isEqualTo(201);
        JsonNode comVisita = json(get("/api/v1/service-tickets/" + t1.get("id").asString()));
        assertThat(comVisita.get("status").asString()).isEqualTo("EM_ATENDIMENTO");
        assertThat(comVisita.get("visits").asInt()).isEqualTo(1);
        assertThat(comVisita.get("hours").asString()).isEqualTo("1.50");

        HttpResponse<String> encerra = call("POST", "/api/v1/service-tickets/" + t1.get("id").asString() + "/closure", admin, """
                {"failureCode":"OPERACAO","solution":"Operador orientado; equipamento conforme"}
                """, Map.of("If-Match", "\"" + comVisita.get("version").asString() + "\""));
        assertThat(encerra.statusCode()).as(encerra.body()).isEqualTo(200);
        assertThat(json(encerra).get("status").asString()).isEqualTo("ENCERRADO");
        assertThat(json(encerra).get("closedOn").asString()).isEqualTo(hoje());
        // Encerrado não recebe mais atendimento.
        assertThat(post("/api/v1/service-tickets/" + t1.get("id").asString() + "/visits", "s14-ch1-v2", """
                {"visitDate":"%s","technician":"Lucas","mode":"REMOTO","hours":"1","description":"x"}
                """.formatted(hoje())).statusCode()).isEqualTo(409);

        // Com o aceite de hoje e 12 meses, o chamado de hoje fica em garantia e a peça entra como garantia.
        produzir("ch1", equipamento);
        aceitar("ch1", equipamento, hoje(), 12);
        HttpResponse<String> emGarantia = post("/api/v1/service-tickets", "s14-ch1-ab2", """
                {"equipmentId":"%s","channel":"WHATSAPP","symptom":"Vazamento no cilindro","priority":"CRITICA"}
                """.formatted(equipamento));
        assertThat(emGarantia.statusCode()).as(emGarantia.body()).isEqualTo(201);
        JsonNode t2 = json(emGarantia);
        assertThat(t2.get("warranty").asString()).isEqualTo("EM_GARANTIA");
        assertThat(t2.get("dueDate").asString()).isEqualTo(LocalDate.parse(hoje()).plusDays(1).toString());

        post("/api/v1/service-tickets/" + t2.get("id").asString() + "/visits", "s14-ch1-v3", """
                {"visitDate":"%s","technician":"Diego Moreira","mode":"PRESENCIAL","hours":"6","description":"Troca do cilindro"}
                """.formatted(hoje()));
        HttpResponse<String> peca = post("/api/v1/service-tickets/" + t2.get("id").asString() + "/parts", "s14-ch1-p1", """
                {"description":"Cilindro pneumático 32 mm","quantity":"1"}
                """);
        assertThat(peca.statusCode()).as(peca.body()).isEqualTo(201);
        assertThat(json(peca).get("underWarranty").asBoolean()).isTrue();

        // Chamado aberto depois do fim da garantia fica fora da garantia.
        String antigo = equipamentos("ch2", 1)[0];
        aplicaBom("ch2", antigo);
        produzir("ch2", antigo);
        aceitar("ch2", antigo, LocalDate.parse(hoje()).minusMonths(24).toString(), 12);
        HttpResponse<String> fora = post("/api/v1/service-tickets", "s14-ch2-ab1", """
                {"equipmentId":"%s","channel":"EMAIL","symptom":"Revisão geral","priority":"BAIXA"}
                """.formatted(antigo));
        assertThat(fora.statusCode()).as(fora.body()).isEqualTo(201);
        assertThat(json(fora).get("warranty").asString()).isEqualTo("FORA_GARANTIA");
        assertThat(json(fora).get("dueDate").asString()).isEqualTo(LocalDate.parse(hoje()).plusDays(10).toString());

        // Lista por tipo e situação.
        assertThat(json(get("/api/v1/service-tickets?status=TODOS")).size()).isEqualTo(3);
        assertThat(json(get("/api/v1/service-tickets?status=ENCERRADO")).size()).isEqualTo(1);
        assertThat(json(get("/api/v1/service-tickets?kind=PREVENTIVO&status=TODOS")).size()).isZero();
    }

    /** Programa a instalação, registra o diário e confirma o aceite na data informada. */
    private void aceitar(String chave, String equipamento, String data, int meses) throws Exception {
        String id = json(post("/api/v1/installations", "s14-" + chave + "-inst", """
                {"equipmentId":"%s","plannedStart":"2026-11-20","plannedEnd":"2026-11-30","team":"Equipe de campo"}
                """.formatted(equipamento))).get("id").asString();
        HttpResponse<String> inicio = call("POST", "/api/v1/installations/" + id + "/start", admin, "{\"date\":\"" + data + "\"}",
                Map.of("If-Match", "\"1\""));
        assertThat(inicio.statusCode()).as(inicio.body()).isEqualTo(200);
        HttpResponse<String> a = call("POST", "/api/v1/installations/" + id + "/acceptance", admin, """
                {"acceptedOn":"%s","acceptedBy":"Cliente","acceptanceEvidence":"Termo assinado","warrantyMonths":%d}
                """.formatted(data, meses), Map.of("If-Match", "\"" + json(inicio).get("version").asString() + "\""));
        assertThat(a.statusCode()).as(a.body()).isEqualTo(200);
    }

    @Test
    void preventivaGeraUmChamadoPorDataProgramadaEEncerrarAdiaAProximaData() throws Exception {
        String equipamento = equipamentos("pm1", 1)[0];
        aplicaBom("pm1", equipamento);
        produzir("pm1", equipamento);
        aceitar("pm1", equipamento, hoje(), 12);

        // Periodicidade fora da faixa é recusada.
        assertThat(post("/api/v1/preventive-plans", "s14-pm1-ruim", """
                {"equipmentId":"%s","description":"Revisão","intervalDays":0,"nextDue":"%s"}
                """.formatted(equipamento, hoje())).statusCode()).isEqualTo(422);

        HttpResponse<String> plano = post("/api/v1/preventive-plans", "s14-pm1-novo", """
                {"equipmentId":"%s","description":"Aferição semestral e troca de filtros","intervalDays":180,"nextDue":"%s"}
                """.formatted(equipamento, hoje()));
        assertThat(plano.statusCode()).as(plano.body()).isEqualTo(201);
        JsonNode p = json(plano);
        String planoId = p.get("id").asString();
        assertThat(p.get("code").asString()).startsWith("PM-");
        assertThat(p.get("revision").asInt()).isEqualTo(1);

        // Gerar cria um chamado preventivo; gerar de novo não cria outro.
        HttpResponse<String> g = post("/api/v1/preventive-plans/generation", null, null);
        assertThat(g.statusCode()).as(g.body()).isEqualTo(200);
        assertThat(json(g).get("created").size()).isEqualTo(1);
        JsonNode chamado = json(g).get("created").get(0);
        assertThat(chamado.get("kind").asString()).isEqualTo("PREVENTIVO");
        assertThat(chamado.get("planCode").asString()).isEqualTo(p.get("code").asString());
        assertThat(chamado.get("warranty").asString()).isEqualTo("EM_GARANTIA");
        assertThat(json(post("/api/v1/preventive-plans/generation", null, null)).get("created").size()).isZero();
        assertThat(conta("select count(*) from service_ticket where kind = 'PREVENTIVO'")).isEqualTo(1);

        // Encerrar o chamado preventivo leva a próxima data para o encerramento mais a periodicidade.
        String ch = chamado.get("id").asString();
        post("/api/v1/service-tickets/" + ch + "/visits", "s14-pm1-v1", """
                {"visitDate":"%s","technician":"Lucas","mode":"PRESENCIAL","hours":"4","description":"Aferição feita, filtros trocados"}
                """.formatted(hoje()));
        String v = json(get("/api/v1/service-tickets/" + ch)).get("version").asString();
        HttpResponse<String> fecha = call("POST", "/api/v1/service-tickets/" + ch + "/closure", admin, """
                {"failureCode":"SEM_FALHA","solution":"Preventiva executada conforme plano"}
                """, Map.of("If-Match", "\"" + v + "\""));
        assertThat(fecha.statusCode()).as(fecha.body()).isEqualTo(200);
        JsonNode depois = json(get("/api/v1/preventive-plans/" + planoId));
        assertThat(depois.get("lastDone").asString()).isEqualTo(hoje());
        assertThat(depois.get("nextDue").asString()).isEqualTo(LocalDate.parse(hoje()).plusDays(180).toString());

        // Revisar o plano muda a revisão; inativar tira da geração.
        HttpResponse<String> rev = call("PUT", "/api/v1/preventive-plans/" + planoId, admin, """
                {"description":"Aferição trimestral","intervalDays":90,"nextDue":"%s"}
                """.formatted(hoje()), Map.of("If-Match", "\"" + depois.get("version").asString() + "\""));
        assertThat(rev.statusCode()).as(rev.body()).isEqualTo(200);
        assertThat(json(rev).get("revision").asInt()).isEqualTo(2);
        // A revisão nova vence hoje: gera um chamado novo (chave plano+revisão+data diferente).
        assertThat(json(post("/api/v1/preventive-plans/generation", null, null)).get("created").size()).isEqualTo(1);

        String atual = json(get("/api/v1/preventive-plans/" + planoId)).get("version").asString();
        assertThat(call("POST", "/api/v1/preventive-plans/" + planoId + "/deactivate", admin, null,
                Map.of("If-Match", "\"" + atual + "\"")).statusCode()).isEqualTo(200);
        assertThat(json(get("/api/v1/preventive-plans")).size()).isZero();
        assertThat(json(get("/api/v1/preventive-plans?includeInactive=true")).size()).isEqualTo(1);
    }

    @Test
    void consultaVeEnaoExecuta() throws Exception {
        String equipamento = equipamentos("perm", 1)[0];
        aplicaBom("perm", equipamento);
        String ordem = json(post("/api/v1/production-orders", "s14-perm-of", """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento))).get("id").asString();
        String instalacao = json(post("/api/v1/installations", "s14-perm-in", """
                {"equipmentId":"%s","plannedStart":"2026-12-01","plannedEnd":"2026-12-05","team":"Equipe"}
                """.formatted(equipamento))).get("id").asString();
        String chamado = json(post("/api/v1/service-tickets", "s14-perm-ch", """
                {"equipmentId":"%s","channel":"TELEFONE","symptom":"Ruído","priority":"MEDIA"}
                """.formatted(equipamento))).get("id").asString();

        String consulta = login(CONSULTA, Profile.CONSULTA);
        assertThat(call("GET", "/api/v1/production-orders", consulta, null, Map.of()).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/production-orders/" + ordem + "/steps", consulta, null, Map.of()).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/installations/" + instalacao, consulta, null, Map.of()).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/service-tickets/" + chamado + "/visits", consulta, null, Map.of()).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/preventive-plans", consulta, null, Map.of()).statusCode()).isEqualTo(200);

        assertThat(call("POST", "/api/v1/production-orders", consulta, """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento), Map.of("Idempotency-Key", "s14-perm-neg1")).statusCode()).isEqualTo(403);
        assertThat(call("POST", "/api/v1/production-orders/" + ordem + "/release", consulta, null, Map.of("If-Match", "\"1\"")).statusCode())
                .isEqualTo(403);
        assertThat(call("POST", "/api/v1/installations/" + instalacao + "/acceptance", consulta, """
                {"acceptedOn":"%s","acceptedBy":"x","acceptanceEvidence":"y"}
                """.formatted(hoje()), Map.of("If-Match", "\"1\"")).statusCode()).isEqualTo(403);
        assertThat(call("POST", "/api/v1/service-tickets/" + chamado + "/visits", consulta, """
                {"visitDate":"%s","technician":"x","mode":"REMOTO","hours":"1","description":"y"}
                """.formatted(hoje()), Map.of("Idempotency-Key", "s14-perm-neg2")).statusCode()).isEqualTo(403);
        assertThat(call("POST", "/api/v1/preventive-plans/generation", consulta, null, Map.of()).statusCode()).isEqualTo(403);
    }

    @Test
    void cockpitTrazProducaoEChamadosComOsDadosDosModulos() throws Exception {
        String equipamento = equipamentos("ck1", 1)[0];
        aplicaBom("ck1", equipamento);
        String ordem = json(post("/api/v1/production-orders", "s14-ck1-of", """
                {"equipmentId":"%s","executor":"PROPRIO","plannedStart":"2026-11-01","plannedEnd":"2026-11-10"}
                """.formatted(equipamento))).get("id").asString();
        call("POST", "/api/v1/production-orders/" + ordem + "/release", admin, null, Map.of("If-Match", "\"1\""));
        post("/api/v1/service-tickets", "s14-ck1-ch", """
                {"equipmentId":"%s","channel":"TELEFONE","symptom":"Ruído no motor","priority":"MEDIA"}
                """.formatted(equipamento));

        JsonNode c = json(get("/api/v1/cockpit"));
        assertThat(c.get("production").get("value").asInt()).isEqualTo(1);
        assertThat(c.get("tickets").get("value").asInt()).isEqualTo(1);
        assertThat(c.get("productionByWeek").get("series").get(0).get("name").asString()).isEqualTo("Concluídas");

        JsonNode prod = json(get("/api/v1/cockpit/indicators/producao"));
        assertThat(prod.get("total").asInt()).isEqualTo(1);
        assertThat(prod.get("openKind").asString()).isEqualTo("production-order");
        assertThat(prod.get("rows").get(0).get("cells").get(0).asString()).startsWith("OF-");

        JsonNode tickets = json(get("/api/v1/cockpit/indicators/chamados"));
        assertThat(tickets.get("total").asInt()).isEqualTo(1);
        assertThat(tickets.get("openKind").asString()).isEqualTo("service-ticket");

        // Instalação programada entra em "Instalações programadas" com a data da instalação.
        post("/api/v1/installations", "s14-ck1-in", """
                {"equipmentId":"%s","plannedStart":"%s","plannedEnd":"%s","team":"Equipe"}
                """.formatted(equipamento, hoje(), hoje()));
        JsonNode inst = json(get("/api/v1/cockpit/indicators/instalacoes"));
        assertThat(inst.get("total").asInt()).isEqualTo(1);
        assertThat(inst.get("rows").get(0).get("badge").asString()).isEqualTo("Programada");
    }
}
