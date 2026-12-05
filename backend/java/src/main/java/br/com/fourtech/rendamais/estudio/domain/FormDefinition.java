package br.com.fourtech.rendamais.estudio.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.Ficha;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Definição de uma tela (contrato FormDefinition do plano): o que a empresa mudou na ficha. É versionada — o Estúdio
 * edita o rascunho e publica; a publicada é a que as fichas usam; a anterior fica como substituída, para consulta e
 * para restaurar.
 *
 * <p>As travas que garantem que a personalização não fura o domínio Java ficam aqui: campo do sistema só muda rótulo e
 * visibilidade (e os protegidos nem isso); campo personalizado tem chave própria ({@code x_...}), tipo que não muda
 * depois de publicado e limites coerentes; botão só tem as funções predeterminadas, que abrem e propõem — nenhuma grava.
 */
public record FormDefinition(UUID id, String formKey, int revision, Status status, String notes, Integer basedOn,
                             List<Element> elements, Instant publishedAt, String publishedBy, long version, Instant createdAt,
                             String createdBy, Instant updatedAt, String updatedBy) {

    public enum Status { RASCUNHO, PUBLICADA, SUBSTITUIDA }

    public enum Kind { CAMPO, BOTAO }

    public enum Origin { SISTEMA, PERSONALIZADO }

    /** Tipos de campo personalizado; cada um vira um tipo do {@link Ficha} na validação do valor. */
    public enum FieldType { TEXTO, INTEIRO, DECIMAL, DINHEIRO, DATA, SIM_NAO, LISTA, EMAIL }

    /**
     * Funções predeterminadas dos botões. Todas só abrem e propõem (decisão do PO: o que grava pede confirmação de
     * uma pessoa): abrir uma tela, abrir uma lista já filtrada por este registro, escrever um e-mail para o endereço de
     * um campo.
     */
    public enum Action { ABRIR_TELA, ABRIR_LISTA, ENVIAR_EMAIL }

    public static final int MAX_PERSONALIZADOS = 60;
    public static final int MAX_BOTOES = 10;
    private static final Pattern CHAVE_SISTEMA = Pattern.compile("^[A-Za-z][A-Za-z0-9_.]{0,59}$");
    private static final Pattern CHAVE_PERSONALIZADA = Pattern.compile("^x_[a-z0-9_]{1,40}$");

    public FormDefinition {
        elements = List.copyOf(elements);
    }

    /** Campo ou botão da definição. Campos do sistema usam só {@code label} e {@code hidden}. */
    public record Element(UUID id, Kind kind, Origin origin, String key, String label, boolean hidden, int position, String section,
                          FieldType fieldType, boolean required, Integer maxLength, BigDecimal minValue, BigDecimal maxValue,
                          Integer decimals, List<String> options, String hint, Action action, String target, String sourceField) {
        public Element {
            options = options == null ? List.of() : List.copyOf(options);
        }

        public boolean campo() {
            return kind == Kind.CAMPO;
        }

        public boolean personalizado() {
            return origin == Origin.PERSONALIZADO;
        }

        /** O campo personalizado como campo do {@link Ficha}, para validar o valor gravado no registro. */
        public Ficha.Campo comoCampoDaFicha() {
            BigDecimal min = minValue, max = maxValue;
            return switch (fieldType) {
                case TEXTO -> new Ficha.Campo(key, Ficha.Tipo.TEXTO, maxLength == null ? 100 : maxLength, null, null, 0, List.of(), null, null);
                case EMAIL -> Ficha.Campo.email(key);
                case INTEIRO -> new Ficha.Campo(key, Ficha.Tipo.INTEIRO, 0, min == null ? BigDecimal.valueOf(-999_999_999L) : min,
                        max == null ? BigDecimal.valueOf(999_999_999L) : max, 0, List.of(), null, null);
                case DECIMAL -> new Ficha.Campo(key, Ficha.Tipo.DECIMAL, 0, min == null ? new BigDecimal("-999999999") : min,
                        max == null ? new BigDecimal("999999999") : max, decimals == null ? 2 : decimals, List.of(), null, null);
                case DINHEIRO -> Ficha.Campo.centavos(key);
                case DATA -> Ficha.Campo.data(key);
                case SIM_NAO -> Ficha.Campo.booleano(key);
                case LISTA -> Ficha.Campo.opcao(key, options.toArray(String[]::new));
            };
        }
    }

    /** O que o Estúdio envia ao gravar o rascunho: a lista inteira, na ordem da tela. */
    public record ElementData(String kind, String origin, String key, String label, Boolean hidden, String section, String fieldType,
                              Boolean required, Integer maxLength, BigDecimal minValue, BigDecimal maxValue, Integer decimals,
                              List<String> options, String hint, String action, String target, String sourceField) { }

    public boolean rascunho() {
        return status == Status.RASCUNHO;
    }

    public List<Element> campos() {
        return elements.stream().filter(Element::campo).toList();
    }

    public List<Element> personalizados() {
        return elements.stream().filter(e -> e.campo() && e.personalizado()).toList();
    }

    public List<Element> botoes() {
        return elements.stream().filter(e -> !e.campo()).toList();
    }

    /** Rascunho novo, vazio ou copiado de uma revisão (publicada ou substituída). */
    public static FormDefinition rascunho(Tela tela, int revision, FormDefinition base, Instant now, String actor) {
        List<Element> copia = base == null ? List.of() : base.elements().stream()
                .map(e -> new Element(UUID.randomUUID(), e.kind(), e.origin(), e.key(), e.label(), e.hidden(), e.position(), e.section(),
                        e.fieldType(), e.required(), e.maxLength(), e.minValue(), e.maxValue(), e.decimals(), e.options(), e.hint(),
                        e.action(), e.target(), e.sourceField()))
                .toList();
        return new FormDefinition(UUID.randomUUID(), tela.chave(), revision, Status.RASCUNHO, null,
                base == null ? null : base.revision(), copia, null, null, 1, now, actor, now, actor);
    }

    /**
     * Grava os elementos do rascunho, com todas as travas. {@code publicada} é a definição em uso (para o tipo dos
     * campos já publicados não mudar); {@code telaExiste} confere o destino dos botões no catálogo do menu.
     */
    public FormDefinition editar(Tela tela, String notas, List<ElementData> dados, FormDefinition publicada, Predicate<String> telaExiste,
                                 Instant now, String actor) {
        if (!rascunho()) throw new InvalidStateException("Só o rascunho é editado; publique ou restaure uma revisão.");
        List<FieldIssue> issues = new ArrayList<>();
        List<Element> saida = new ArrayList<>();
        Set<String> chavesCampo = new HashSet<>();
        Set<String> chavesBotao = new HashSet<>();
        Map<String, Element> jaPublicados = publicada == null ? Map.of()
                : publicada.personalizados().stream().collect(java.util.stream.Collectors.toMap(Element::key, e -> e));
        int personalizados = 0, botoes = 0;
        List<ElementData> lista = dados == null ? List.of() : dados;
        // Chaves já informadas: a chave gerada para um elemento novo não pode tomar a de outro elemento da lista.
        Set<String> informadas = new HashSet<>();
        lista.forEach(d -> {
            if (d.key() != null && !d.key().isBlank()) informadas.add(d.key().strip());
        });
        for (int i = 0; i < lista.size(); i++) {
            ElementData d = lista.get(i);
            String f = "elements[" + i + "].";
            Kind kind = enumOf(Kind.class, d.kind(), f + "kind", "Use CAMPO ou BOTAO.", issues);
            if (kind == null) continue;
            if (kind == Kind.BOTAO) {
                botoes++;
                Element b = botao(d, i, f, chavesBotao, informadas, telaExiste, issues);
                if (b != null) saida.add(b);
                continue;
            }
            Origin origin = enumOf(Origin.class, d.origin(), f + "origin", "Use SISTEMA ou PERSONALIZADO.", issues);
            if (origin == null) continue;
            if (origin == Origin.SISTEMA) {
                Element s = sistema(tela, d, i, f, chavesCampo, issues);
                if (s != null) saida.add(s);
            } else {
                personalizados++;
                Element p = personalizado(d, i, f, chavesCampo, informadas, jaPublicados, issues);
                if (p != null) saida.add(p);
            }
        }
        if (personalizados > MAX_PERSONALIZADOS) {
            issues.add(new FieldIssue("elements", "No máximo " + MAX_PERSONALIZADOS + " campos personalizados por tela."));
        }
        if (botoes > MAX_BOTOES) issues.add(new FieldIssue("elements", "No máximo " + MAX_BOTOES + " botões por tela."));
        // O e-mail do botão precisa ser um campo de e-mail desta tela (do sistema ou personalizado).
        for (int i = 0; i < saida.size(); i++) {
            Element e = saida.get(i);
            if (e.kind() == Kind.BOTAO && e.action() == Action.ENVIAR_EMAIL) {
                String origem = e.sourceField();
                boolean ok = origem != null && (Set.of("email", "nfeEmail").contains(origem) || saida.stream().anyMatch(o ->
                        o.campo() && o.personalizado() && o.key().equals(origem) && o.fieldType() == FieldType.EMAIL));
                if (!ok) issues.add(new FieldIssue("elements[" + i + "].sourceField",
                        "Escolha um campo de e-mail desta tela (E-mail, E-mail da NF-e ou um personalizado do tipo e-mail)."));
            }
        }
        String n = notas == null || notas.isBlank() ? null : notas.strip();
        if (n != null && n.length() > 500) issues.add(new FieldIssue("notes", "Máximo de 500 caracteres."));
        if (!issues.isEmpty()) throw new RuleViolationException("FORM_DEFINITION_INVALID", "Corrija os campos indicados.", issues);
        return new FormDefinition(id, formKey, revision, status, n, basedOn, saida, publishedAt, publishedBy, version + 1, createdAt,
                createdBy, now, actor);
    }

    public FormDefinition publicar(Instant now, String actor) {
        if (!rascunho()) throw new InvalidStateException("Só o rascunho é publicado.");
        return new FormDefinition(id, formKey, revision, Status.PUBLICADA, notes, basedOn, elements, now, actor, version + 1, createdAt,
                createdBy, now, actor);
    }

    public FormDefinition substituir(Instant now, String actor) {
        return new FormDefinition(id, formKey, revision, Status.SUBSTITUIDA, notes, basedOn, elements, publishedAt, publishedBy,
                version + 1, createdAt, createdBy, now, actor);
    }

    // ───────────── Validação de cada elemento ─────────────

    private static Element sistema(Tela tela, ElementData d, int pos, String f, Set<String> chaves, List<FieldIssue> issues) {
        String key = text(d.key());
        if (key == null || !CHAVE_SISTEMA.matcher(key).matches() || key.startsWith(Ficha.PERSONALIZADO)) {
            issues.add(new FieldIssue(f + "key", "Campo do sistema inválido."));
            return null;
        }
        if (!chaves.add(key)) {
            issues.add(new FieldIssue(f + "key", "Campo repetido na tela."));
            return null;
        }
        boolean hidden = Boolean.TRUE.equals(d.hidden());
        if (hidden && tela.protegido(key)) {
            issues.add(new FieldIssue(f + "hidden", "Este campo é obrigatório no cadastro e não pode ser escondido."));
        }
        if (d.fieldType() != null && !d.fieldType().isBlank()) {
            issues.add(new FieldIssue(f + "fieldType", "O tipo de um campo do sistema não muda: a regra dele está no cadastro."));
        }
        String label = label(d.label(), f, false, issues);
        return new Element(UUID.randomUUID(), Kind.CAMPO, Origin.SISTEMA, key, label, hidden, pos, null, null, false, null, null, null,
                null, List.of(), null, null, null, null);
    }

    private static Element personalizado(ElementData d, int pos, String f, Set<String> chaves, Set<String> informadas,
                                         Map<String, Element> jaPublicados, List<FieldIssue> issues) {
        String label = label(d.label(), f, true, issues);
        if (label == null) return null;
        String key = text(d.key());
        if (key == null) key = "x_" + slug(label, uniao(chaves, informadas), "x_");
        if (!CHAVE_PERSONALIZADA.matcher(key).matches()) {
            issues.add(new FieldIssue(f + "key", "A chave do campo personalizado começa por x_ e tem só letras minúsculas, números e _."));
            return null;
        }
        if (!chaves.add(key)) {
            issues.add(new FieldIssue(f + "key", "Campo repetido na tela."));
            return null;
        }
        FieldType tipo = enumOf(FieldType.class, d.fieldType(), f + "fieldType",
                "Escolha o tipo: texto, número inteiro, decimal, dinheiro, data, sim/não, lista ou e-mail.", issues);
        if (tipo == null) return null;
        Element publicado = jaPublicados.get(key);
        if (publicado != null && publicado.fieldType() != tipo) {
            issues.add(new FieldIssue(f + "fieldType", "O tipo de um campo já publicado não muda (os valores gravados são deste tipo). "
                    + "Crie outro campo."));
        }
        Integer max = null;
        if (tipo == FieldType.TEXTO) {
            max = d.maxLength() == null ? 100 : d.maxLength();
            if (max < 1 || max > 2000) issues.add(new FieldIssue(f + "maxLength", "Tamanho entre 1 e 2000 caracteres."));
        }
        BigDecimal min = null, maxV = null;
        Integer casas = null;
        if (tipo == FieldType.INTEIRO || tipo == FieldType.DECIMAL) {
            min = d.minValue();
            maxV = d.maxValue();
            if (min != null && maxV != null && min.compareTo(maxV) > 0) {
                issues.add(new FieldIssue(f + "maxValue", "O máximo é menor que o mínimo."));
            }
            if (tipo == FieldType.INTEIRO && ((min != null && min.stripTrailingZeros().scale() > 0)
                    || (maxV != null && maxV.stripTrailingZeros().scale() > 0))) {
                issues.add(new FieldIssue(f + "minValue", "Os limites de um número inteiro são inteiros."));
            }
        }
        if (tipo == FieldType.DECIMAL) {
            casas = d.decimals() == null ? 2 : d.decimals();
            if (casas < 0 || casas > 6) issues.add(new FieldIssue(f + "decimals", "De 0 a 6 casas decimais."));
        }
        List<String> opcoes = List.of();
        if (tipo == FieldType.LISTA) {
            Set<String> unicas = new LinkedHashSet<>();
            for (String o : d.options() == null ? List.<String>of() : d.options()) {
                String t = text(o);
                if (t == null) continue;
                if (t.length() > 60) issues.add(new FieldIssue(f + "options", "Cada opção tem no máximo 60 caracteres."));
                if (!unicas.add(t)) issues.add(new FieldIssue(f + "options", "Opção repetida: " + t + "."));
            }
            if (unicas.isEmpty()) issues.add(new FieldIssue(f + "options", "Informe ao menos uma opção da lista."));
            if (unicas.size() > 50) issues.add(new FieldIssue(f + "options", "No máximo 50 opções."));
            opcoes = List.copyOf(unicas);
        }
        String secao = text(d.section());
        if (secao != null && secao.length() > 40) issues.add(new FieldIssue(f + "section", "Máximo de 40 caracteres."));
        String dica = text(d.hint());
        if (dica != null && dica.length() > 200) issues.add(new FieldIssue(f + "hint", "Máximo de 200 caracteres."));
        return new Element(UUID.randomUUID(), Kind.CAMPO, Origin.PERSONALIZADO, key, label, Boolean.TRUE.equals(d.hidden()), pos, secao,
                tipo, Boolean.TRUE.equals(d.required()), max, min, maxV, casas, opcoes, dica, null, null, null);
    }

    private static Element botao(ElementData d, int pos, String f, Set<String> chaves, Set<String> informadas, Predicate<String> telaExiste,
                                 List<FieldIssue> issues) {
        String label = label(d.label(), f, true, issues);
        if (label == null) return null;
        Action acao = enumOf(Action.class, d.action(), f + "action",
                "Escolha a função: abrir tela, abrir lista deste registro ou enviar e-mail.", issues);
        if (acao == null) return null;
        String key = text(d.key());
        if (key == null) key = slug(label, uniao(chaves, informadas), "");
        if (!key.matches("^[a-z0-9_]{1,40}$")) {
            issues.add(new FieldIssue(f + "key", "Chave de botão inválida."));
            return null;
        }
        if (!chaves.add(key)) {
            issues.add(new FieldIssue(f + "key", "Botão repetido na tela."));
            return null;
        }
        String alvo = text(d.target());
        if (acao != Action.ENVIAR_EMAIL) {
            if (alvo == null || !telaExiste.test(alvo)) {
                issues.add(new FieldIssue(f + "target", "Escolha uma tela do menu."));
            }
        } else {
            alvo = null;
        }
        String origem = acao == Action.ENVIAR_EMAIL ? text(d.sourceField()) : null;
        return new Element(UUID.randomUUID(), Kind.BOTAO, Origin.PERSONALIZADO, key, label, Boolean.TRUE.equals(d.hidden()), pos, null,
                null, false, null, null, null, null, List.of(), null, acao, alvo, origem);
    }

    // ───────────── Auxiliares ─────────────

    private static String label(String raw, String f, boolean obrigatorio, List<FieldIssue> issues) {
        String t = text(raw);
        if (t == null) {
            if (obrigatorio) issues.add(new FieldIssue(f + "label", "Informe o rótulo."));
            return null;
        }
        if (t.length() > 60) issues.add(new FieldIssue(f + "label", "Máximo de 60 caracteres."));
        return t;
    }

    /**
     * Chave a partir do rótulo ("Data da visita" → data_da_visita), sem acento e sem repetir as que já existem
     * ({@code prefixo} é o que a chave final leva antes, para a comparação).
     */
    static String slug(String label, Set<String> usadas, String prefixo) {
        String base = Normalizer.normalize(label, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (base.isEmpty()) base = "campo";
        if (base.length() > 34) base = base.substring(0, 34);
        String chave = base;
        for (int n = 2; usadas.contains(prefixo + chave); n++) chave = base + "_" + n;
        return chave;
    }

    private static Set<String> uniao(Set<String> a, Set<String> b) {
        Set<String> u = new HashSet<>(a);
        u.addAll(b);
        return u;
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String raw, String field, String msg, List<FieldIssue> issues) {
        if (raw != null) {
            try {
                return Enum.valueOf(type, raw.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // cai na mensagem abaixo
            }
        }
        issues.add(new FieldIssue(field, msg));
        return null;
    }

    private static String text(String raw) {
        if (raw == null) return null;
        String t = raw.strip();
        return t.isEmpty() ? null : t;
    }
}
