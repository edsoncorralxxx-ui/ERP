package br.com.fourtech.rendamais.engenharia.infrastructure;

import br.com.fourtech.rendamais.acesso.api.CurrentUser;
import br.com.fourtech.rendamais.acesso.api.CurrentUserHolder;
import br.com.fourtech.rendamais.acesso.api.Profile;
import br.com.fourtech.rendamais.engenharia.application.BomImportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Carga da planilha de lançamentos ({@code RENDA_DEMO=lancamentos}), depois do SQL: importa a BOM real da balança
 * (demo/bom-balanca-hidrostatica-rev00.json, Mecânica e Elétrica com o Painel elétrico) pelo mesmo caminho da tela
 * "Importar BOM" — prévia e confirmação —, no modelo da Balança Renda+ que a carga já cadastrou. A revisão fica em
 * rascunho: a aprovação espera a quantidade que falta na origem (Suporte 45° p/ Trilho DIN).
 */
@Component
@Order(10)
class DemoBomLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoBomLoader.class);
    static final String ARQUIVO = "demo/bom-balanca-hidrostatica-rev00.json";

    private final BomImportService imports;
    private final String modo;

    DemoBomLoader(BomImportService imports, @Value("${renda.demo:}") String modo) {
        this.imports = imports;
        this.modo = modo == null ? "" : modo.strip();
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!modo.equals("lancamentos")) return;
        String content = new ClassPathResource(ARQUIVO).getContentAsString(StandardCharsets.UTF_8);
        CurrentUserHolder.set(new CurrentUser(new UUID(0, 0), "carga-planilha", "Carga da planilha", Profile.ADMINISTRADOR, new UUID(0, 0)));
        try {
            BomImportService.Preview p = imports.upload(new BomImportService.ImportRequest("bom-balanca-hidrostatica-rev00.json", content));
            BomImportService.Preview done = imports.confirm("carga-planilha-bom", p.bomImport().id());
            log.info("BOM da balança importada: {} linhas no modelo {} (revisão em rascunho)", done.lineCount(), done.product());
        } finally {
            CurrentUserHolder.clear();
        }
    }
}
