package br.com.fourtech.rendamais.estudio;

import br.com.fourtech.rendamais.acesso.api.Profile;
import br.com.fourtech.rendamais.cadastros.CadastrosApiTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 16 contra PostgreSQL real: o rascunho da tela com campos do sistema renomeados e escondidos, campos
 * personalizados e botões; as travas (campo obrigatório não se esconde, tipo publicado não muda, botão só abre tela do
 * menu); a publicação que passa a valer nos cadastros, com os valores no profile do registro; as revisões, a
 * restauração e o histórico. Nenhuma tabela nova é criada por personalização.
 */
class EstudioApiTest extends CadastrosApiTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonNode json(HttpResponse<String> r) {
        return JSON.readTree(r.body());
    }

    private HttpResponse<String> salvar(String versao, String elementos) throws Exception {
        return call("PUT", "/api/v1/studio/forms/clientes/draft", admin, "{\"notes\":\"Ficha da Fourtech\",\"elements\":[" + elementos + "]}",
                Map.of("If-Match", "\"" + versao + "\""));
    }

    private static final String ELEMENTOS = """
            {"kind":"CAMPO","origin":"SISTEMA","key":"stateRegistration","label":"IE","hidden":false},
            {"kind":"CAMPO","origin":"SISTEMA","key":"site","hidden":true},
            {"kind":"CAMPO","origin":"PERSONALIZADO","label":"Data da visita","fieldType":"DATA","required":true,"section":"Visita técnica"},
            {"kind":"CAMPO","origin":"PERSONALIZADO","label":"Porte","fieldType":"LISTA","options":["Pequeno","Médio","Grande"]},
            {"kind":"CAMPO","origin":"PERSONALIZADO","label":"Moagem extra","fieldType":"INTEIRO","minValue":0,"maxValue":100},
            {"kind":"BOTAO","label":"Títulos do cliente","action":"ABRIR_LISTA","target":"receivables"},
            {"kind":"BOTAO","label":"Escrever ao cliente","action":"ENVIAR_EMAIL","sourceField":"email"}
            """;

    private String cliente(String chave, String perfil) throws Exception {
        HttpResponse<String> r = post("/api/v1/customers", "s16-cli-" + chave, """
                {"legalName":"Fecularia Estúdio %s Ltda.","units":[{"name":"Matriz","city":"Paranavaí","state":"PR"}],"profile":%s}
                """.formatted(chave, perfil));
        return r.statusCode() + " " + r.body();
    }

    private String publicar() throws Exception {
        String v = json(get("/api/v1/studio/forms/clientes")).get("draft").get("version").asString();
        HttpResponse<String> r = call("POST", "/api/v1/studio/forms/clientes/publication", admin, null, Map.of("If-Match", "\"" + v + "\""));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        return json(r).get("revision").asString();
    }

    @Test
    void rascunhoComTravasPublicacaoEValoresNoCadastro() throws Exception {
        // Sem nada publicado, a tela é a do sistema: a ficha recebe uma definição vazia.
        JsonNode vazia = json(get("/api/v1/forms/clientes"));
        assertThat(vazia.get("elements").size()).isZero();
        assertThat(vazia.get("revision").isNull()).isTrue();

        // Abrir a edição cria o rascunho 1; abrir de novo devolve o mesmo.
        HttpResponse<String> r1 = post("/api/v1/studio/forms/clientes/draft", null, null);
        assertThat(r1.statusCode()).as(r1.body()).isEqualTo(200);
        assertThat(json(r1).get("status").asString()).isEqualTo("RASCUNHO");
        assertThat(json(r1).get("revision").asInt()).isEqualTo(1);
        assertThat(json(post("/api/v1/studio/forms/clientes/draft", null, null)).get("id").asString())
                .isEqualTo(json(r1).get("id").asString());

        // Esconder a razão social (obrigatória no cadastro) é recusado; botão para tela fora do menu também.
        HttpResponse<String> ruim = salvar("1", """
                {"kind":"CAMPO","origin":"SISTEMA","key":"razao","hidden":true},
                {"kind":"CAMPO","origin":"SISTEMA","key":"site","fieldType":"INTEIRO"},
                {"kind":"BOTAO","label":"Tela inventada","action":"ABRIR_TELA","target":"tabela-secreta"},
                {"kind":"BOTAO","label":"E-mail","action":"ENVIAR_EMAIL","sourceField":"legalName"},
                {"kind":"CAMPO","origin":"PERSONALIZADO","label":"Porte","fieldType":"LISTA","options":[]}
                """);
        assertThat(ruim.statusCode()).isEqualTo(422);
        assertThat(ruim.body()).contains("FORM_DEFINITION_INVALID", "não pode ser escondido", "O tipo de um campo do sistema não muda",
                "Escolha uma tela do menu", "Escolha um campo de e-mail", "ao menos uma opção");

        // Rascunho válido: a chave do personalizado sai do rótulo, sem acento.
        HttpResponse<String> ok = salvar("1", ELEMENTOS);
        assertThat(ok.statusCode()).as(ok.body()).isEqualTo(200);
        JsonNode rascunho = json(ok);
        assertThat(rascunho.get("version").asString()).isEqualTo("2");
        assertThat(rascunho.toString()).contains("\"key\":\"x_data_da_visita\"", "\"key\":\"x_porte\"", "\"key\":\"x_moagem_extra\"",
                "\"key\":\"titulos_do_cliente\"");
        // Editar com a versão antiga é recusado (412, como nas outras fichas).
        assertThat(salvar("1", ELEMENTOS).statusCode()).isEqualTo(412);

        // Antes de publicar, a ficha não aceita os campos do rascunho.
        assertThat(cliente("a", "{\"x_porte\":\"Médio\"}")).startsWith("422").contains("não está publicado");

        // Publicar: a ficha passa a receber a definição, e o cadastro valida e grava os valores.
        assertThat(publicar()).isEqualTo("1");
        JsonNode publicada = json(get("/api/v1/forms/clientes"));
        assertThat(publicada.get("status").asString()).isEqualTo("PUBLICADA");
        assertThat(publicada.get("elements").size()).isEqualTo(7);

        assertThat(cliente("b", "{\"x_porte\":\"Médio\"}")).startsWith("422").contains("Informe Data da visita");
        assertThat(cliente("c", "{\"x_data_da_visita\":\"2026-12-01\",\"x_porte\":\"Gigante\"}")).startsWith("422")
                .contains("profile.x_porte");
        assertThat(cliente("d", "{\"x_data_da_visita\":\"2026-12-01\",\"x_moagem_extra\":\"150\"}")).startsWith("422")
                .contains("profile.x_moagem_extra");
        String criado = cliente("e", "{\"x_data_da_visita\":\"2026-12-01\",\"x_porte\":\"Médio\",\"x_moagem_extra\":\"40\","
                + "\"stateRegistration\":\"123\"}");
        assertThat(criado).startsWith("201");
        String id = campo(criado.substring(4), "id");
        String guardado = jdbc.sql("select profile::text from partner where id = cast(:id as uuid)").param("id", id).query(String.class).single();
        assertThat(guardado).contains("\"x_porte\": \"Médio\"", "\"x_data_da_visita\": \"2026-12-01\"", "\"x_moagem_extra\": 40",
                "\"stateRegistration\": \"123\"");

        // Nenhuma tabela nem coluna nova: a personalização vive em form_definition/form_element e no profile.
        assertThat(conta("select count(*) from information_schema.columns where table_name = 'partner' and column_name like 'x_%'")).isZero();

        // Novo rascunho a partir da publicada: trocar o tipo de um campo publicado é recusado.
        JsonNode r2 = json(post("/api/v1/studio/forms/clientes/draft", null, null));
        assertThat(r2.get("revision").asInt()).isEqualTo(2);
        assertThat(r2.get("basedOn").asInt()).isEqualTo(1);
        assertThat(r2.get("elements").size()).isEqualTo(7);
        HttpResponse<String> tipo = salvar(r2.get("version").asString(), ELEMENTOS.replace("""
                "label":"Porte","fieldType":"LISTA\"""", """
                "key":"x_porte","label":"Porte","fieldType":"TEXTO\""""));
        assertThat(tipo.statusCode()).isEqualTo(422);
        assertThat(tipo.body()).contains("O tipo de um campo já publicado não muda");

        // Tirar "Moagem extra" e publicar a revisão 2: o valor gravado continua; mudar o valor que a tela não mostra, não.
        String semMoagem = ELEMENTOS.replace("""
                {"kind":"CAMPO","origin":"PERSONALIZADO","label":"Moagem extra","fieldType":"INTEIRO","minValue":0,"maxValue":100},
                """, "");
        assertThat(salvar(r2.get("version").asString(), semMoagem).statusCode()).isEqualTo(200);
        assertThat(publicar()).isEqualTo("2");
        String versaoCliente = json(get("/api/v1/customers/" + id)).get("version").asString();
        HttpResponse<String> mesmo = call("PUT", "/api/v1/customers/" + id, admin, """
                {"legalName":"Fecularia Estúdio e Ltda.","profile":{"x_data_da_visita":"2026-12-02","x_porte":"Grande","x_moagem_extra":40}}
                """, Map.of("If-Match", "\"" + versaoCliente + "\""));
        assertThat(mesmo.statusCode()).as(mesmo.body()).isEqualTo(200);
        assertThat(jdbc.sql("select profile ->> 'x_moagem_extra' from partner where id = cast(:id as uuid)").param("id", id)
                .query(String.class).single()).isEqualTo("40");
        HttpResponse<String> mudou = call("PUT", "/api/v1/customers/" + id, admin, """
                {"legalName":"Fecularia Estúdio e Ltda.","profile":{"x_data_da_visita":"2026-12-02","x_moagem_extra":41}}
                """, Map.of("If-Match", "\"" + json(mesmo).get("version").asString() + "\""));
        assertThat(mudou.statusCode()).isEqualTo(422);
        assertThat(mudou.body()).contains("não está publicado");

        // Revisões: a 2 publicada e a 1 substituída. Restaurar a 1 abre o rascunho 3; restaurar de novo, com rascunho, não.
        JsonNode revisoes = json(get("/api/v1/studio/forms/clientes/revisions"));
        assertThat(revisoes.size()).isEqualTo(2);
        assertThat(revisoes.get(0).get("status").asString()).isEqualTo("PUBLICADA");
        assertThat(revisoes.get(1).get("status").asString()).isEqualTo("SUBSTITUIDA");
        assertThat(revisoes.get(1).get("custom").asInt()).isEqualTo(3);
        HttpResponse<String> restaurada = post("/api/v1/studio/forms/clientes/revisions/1/restoration", null, null);
        assertThat(restaurada.statusCode()).as(restaurada.body()).isEqualTo(201);
        assertThat(json(restaurada).get("revision").asInt()).isEqualTo(3);
        assertThat(json(restaurada).get("basedOn").asInt()).isEqualTo(1);
        assertThat(post("/api/v1/studio/forms/clientes/revisions/1/restoration", null, null).statusCode()).isEqualTo(409);
        assertThat(call("DELETE", "/api/v1/studio/forms/clientes/draft", admin, null,
                Map.of("If-Match", "\"" + json(restaurada).get("version").asString() + "\"")).statusCode()).isEqualTo(204);

        // A lista do Estúdio mostra a publicada; o histórico guarda cada passo.
        assertThat(get("/api/v1/studio/forms").body()).contains("\"formKey\":\"clientes\"", "\"formKey\":\"produtos\"");
        assertThat(get("/api/v1/studio/forms/clientes/history").body()).contains("FORM_DEFINITION_PUBLISHED", "FORM_DRAFT_SAVED",
                "FORM_DRAFT_RESTORED", "FORM_DRAFT_DISCARDED");
        assertThat(conta("select count(*) from outbox_event where event_type = 'FormDefinitionPublished'")).isEqualTo(2);
    }

    @Test
    void itemTambemRecebeCamposDaSuaTela() throws Exception {
        HttpResponse<String> r = call("POST", "/api/v1/studio/forms/produtos/draft", admin, null, Map.of());
        String v = json(r).get("version").asString();
        assertThat(call("PUT", "/api/v1/studio/forms/produtos/draft", admin, """
                {"elements":[{"kind":"CAMPO","origin":"PERSONALIZADO","label":"Garantia (meses)","fieldType":"INTEIRO","minValue":0,"maxValue":60}]}
                """, Map.of("If-Match", "\"" + v + "\"")).statusCode()).isEqualTo(200);
        assertThat(call("POST", "/api/v1/studio/forms/produtos/publication", admin, null,
                Map.of("If-Match", "\"" + (Long.parseLong(v) + 1) + "\"")).statusCode()).isEqualTo(200);
        String categoria = categoria("Balanças S16");
        HttpResponse<String> item = post("/api/v1/items", "s16-item-0001", """
                {"description":"Balança de renda S16","nature":"MATERIAL","type":"PRODUTO","uom":"UN","categoryId":"%s",
                 "stockControlled":true,"profile":{"x_garantia_meses":"18"}}
                """.formatted(categoria));
        assertThat(item.statusCode()).as(item.body()).isEqualTo(201);
        assertThat(item.body()).contains("\"x_garantia_meses\":18");
        // A tela de serviços não tem o campo: o mesmo valor é recusado lá.
        HttpResponse<String> servico = post("/api/v1/items", "s16-item-0002", """
                {"description":"Calibração S16","nature":"SERVICO","type":"SERVICO","uom":"UN","categoryId":"%s",
                 "profile":{"x_garantia_meses":"18"}}
                """.formatted(categoria));
        assertThat(servico.statusCode()).isEqualTo(422);
    }

    @Test
    void consultaVeAFichaPublicadaMasNaoEntraNoEstudio() throws Exception {
        String consulta = login(CONSULTA, Profile.CONSULTA);
        assertThat(call("GET", "/api/v1/forms/clientes", consulta, null, Map.of()).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/studio/forms", consulta, null, Map.of()).statusCode()).isEqualTo(403);
        assertThat(call("POST", "/api/v1/studio/forms/clientes/draft", consulta, null, Map.of()).statusCode()).isEqualTo(403);
        assertThat(call("GET", "/api/v1/forms/tela-que-nao-existe", admin, null, Map.of()).statusCode()).isEqualTo(404);
    }
}
