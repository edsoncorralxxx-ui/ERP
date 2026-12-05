package br.com.fourtech.rendamais.estudio.infrastructure;

import br.com.fourtech.rendamais.estudio.application.ScreenCatalog;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Telas do menu lidas de {@code b01/menu.json} — o mesmo arquivo que o app usa para o menu lateral, empacotado no
 * servidor pelo Maven. Só os itens com janela entram (os esmaecidos não abrem nada).
 */
@Component
class JsonScreenCatalog implements ScreenCatalog {

    private final List<Screen> telas;

    JsonScreenCatalog(JsonMapper json) {
        try (InputStream in = new ClassPathResource("b01/menu.json").getInputStream()) {
            JsonNode raiz = json.readTree(in);
            List<Screen> lista = new ArrayList<>();
            Set<String> vistas = new LinkedHashSet<>();
            for (JsonNode m : raiz.path("modulos")) {
                for (JsonNode it : m.path("itens")) {
                    String janela = it.path("janela").asString(null);
                    if (janela != null && !janela.isBlank() && vistas.add(janela)) {
                        lista.add(new Screen(janela, it.path("rotulo").asString(""), m.path("nome").asString("")));
                    }
                }
            }
            this.telas = List.copyOf(lista);
        } catch (IOException e) {
            throw new UncheckedIOException("Catálogo do menu (b01/menu.json) não encontrado no servidor.", e);
        }
    }

    @Override
    public List<Screen> screens() {
        return telas;
    }
}
