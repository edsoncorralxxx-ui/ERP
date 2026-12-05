package br.com.fourtech.rendamais.estudio.domain;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/**
 * Telas que o Estúdio personaliza (Sprint 16): as fichas cujo registro tem a coluna {@code profile} (jsonb), onde mora o
 * valor dos campos personalizados. A chave é a mesma da lista de cadastro do app ({@code cadastro-lista/clientes}).
 * {@code protegidos} são os campos do sistema que não podem ser escondidos: sem eles o registro não é gravado. A
 * chave é a da linha da ficha no app (o {@code id} do campo, que nem sempre é o nome da API: "razao" e não "legalName").
 */
public enum Tela {
    CLIENTES("clientes", "Clientes", Chaves.PARCEIRO),
    FORNECEDORES("fornecedores", "Fornecedores", Chaves.PARCEIRO),
    TRANSPORTADORAS("transportadoras", "Transportadoras", Chaves.PARCEIRO),
    SOCIOS("socios", "Sócios", Chaves.PARCEIRO),
    PRODUTOS("produtos", "Produtos", Chaves.ITEM),
    SERVICOS("servicos", "Serviços", Chaves.ITEM),
    MATERIAIS("materiais", "Materiais e componentes", Chaves.ITEM);

    /** Fora do enum: as constantes de um enum são criadas antes dos campos estáticos dele. */
    private static final class Chaves {
        static final Set<String> PARCEIRO = Set.of("codigo", "razao", "cnpj", "legalName");
        static final Set<String> ITEM = Set.of("codigo", "descricao", "uom", "categoria", "description", "category");
    }

    private final String chave;
    private final String titulo;
    private final Set<String> protegidos;

    Tela(String chave, String titulo, Set<String> protegidos) {
        this.chave = chave;
        this.titulo = titulo;
        this.protegidos = protegidos;
    }

    public String chave() {
        return chave;
    }

    public String titulo() {
        return titulo;
    }

    public boolean protegido(String campo) {
        return protegidos.contains(campo);
    }

    public static Optional<Tela> of(String chave) {
        return Arrays.stream(values()).filter(t -> t.chave.equals(chave)).findFirst();
    }
}
