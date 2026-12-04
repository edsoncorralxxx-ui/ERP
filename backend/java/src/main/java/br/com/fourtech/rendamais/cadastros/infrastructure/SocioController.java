package br.com.fourtech.rendamais.cadastros.infrastructure;

import br.com.fourtech.rendamais.cadastros.application.PartnerService;
import br.com.fourtech.rendamais.cadastros.domain.Partner;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API de sócios (Sprint 15): o parceiro no papel de sócio, que é quem recebe a distribuição de lucros do módulo de
 * repasses. As rotas estão em {@link PartnerEndpoints}.
 */
@RestController
@RequestMapping("/api/v1/socios")
class SocioController extends PartnerEndpoints {

    SocioController(PartnerService service) {
        super(service, Partner.Role.SOCIO);
    }
}
