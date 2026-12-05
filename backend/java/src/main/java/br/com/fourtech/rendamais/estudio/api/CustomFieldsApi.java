package br.com.fourtech.rendamais.estudio.api;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;

import java.util.List;
import java.util.Map;

/**
 * Porta pública do Estúdio para os módulos que gravam registros com {@code profile} (cadastros): valida os campos
 * personalizados ({@code x_...}) pela definição publicada da tela. Lê na transação do chamador e não confere permissão —
 * quem chama confere a sua.
 */
public interface CustomFieldsApi {

    /**
     * Devolve o {@code profile} com os campos personalizados validados (texto aparado, número normalizado, dinheiro em
     * centavos) e os do sistema como vieram, para o domínio validar. Problemas vão para {@code issues} como
     * {@code profile.x_...}. Campo personalizado obrigatório e visível que falta é recusado. Um valor de campo que saiu
     * da definição publicada é mantido se não mudou (o dado não se perde) e recusado se mudou. {@code profile} nulo
     * devolve nulo (o registro mantém o que tem).
     */
    Map<String, Object> validate(String formKey, Map<String, ?> profile, Map<String, Object> stored, List<FieldIssue> issues);
}
