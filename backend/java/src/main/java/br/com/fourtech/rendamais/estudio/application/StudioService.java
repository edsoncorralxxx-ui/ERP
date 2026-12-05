package br.com.fourtech.rendamais.estudio.application;

import br.com.fourtech.rendamais.acesso.api.CurrentUser;
import br.com.fourtech.rendamais.acesso.api.CurrentUserHolder;
import br.com.fourtech.rendamais.acesso.api.Permissions;
import br.com.fourtech.rendamais.auditoria.api.AuditEntry;
import br.com.fourtech.rendamais.auditoria.api.AuditQuery;
import br.com.fourtech.rendamais.auditoria.api.AuditTrail;
import br.com.fourtech.rendamais.estudio.api.CustomFieldsApi;
import br.com.fourtech.rendamais.estudio.domain.FormDefinition;
import br.com.fourtech.rendamais.estudio.domain.Tela;
import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.Ficha;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.NotFoundException;
import br.com.fourtech.rendamais.kernel.VersionConflictException;
import br.com.fourtech.rendamais.plataforma.eventos.Outbox;
import br.com.fourtech.rendamais.plataforma.web.CorrelationId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Estúdio (Sprint 16): edita, publica e restaura a definição das telas, e valida os campos personalizados para quem
 * grava os registros. Editar exige {@code form_definition.edit}; publicar, {@code form_definition.publish}; ler a
 * definição publicada não exige permissão (toda ficha precisa dela para se desenhar).
 */
@Service
public class StudioService implements CustomFieldsApi {

    static final String ENTITY = "form_definition";

    private final FormDefinitionRepository repository;
    private final ScreenCatalog screens;
    private final AuditTrail audit;
    private final AuditQuery auditQuery;
    private final Outbox outbox;
    private final Clock clock;

    public StudioService(FormDefinitionRepository repository, ScreenCatalog screens, AuditTrail audit, AuditQuery auditQuery, Outbox outbox,
                         Clock clock) {
        this.repository = repository;
        this.screens = screens;
        this.audit = audit;
        this.auditQuery = auditQuery;
        this.outbox = outbox;
        this.clock = clock;
    }

    /** A tela no Estúdio: o rascunho em edição (se houver) e a publicada em uso (se houver). */
    public record StudioView(Tela tela, FormDefinition draft, FormDefinition published) { }

    /** Linha da lista do Estúdio: a tela, a revisão publicada e se há rascunho. */
    public record Summary(Tela tela, FormDefinitionRepository.Revision published, FormDefinitionRepository.Revision draft) { }

    // ───────────── Leitura ─────────────

    @Transactional(readOnly = true)
    public List<Summary> forms() {
        CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        List<FormDefinitionRepository.Revision> atuais = repository.current();
        List<Summary> saida = new ArrayList<>();
        for (Tela t : Tela.values()) {
            saida.add(new Summary(t,
                    atuais.stream().filter(r -> r.formKey().equals(t.chave()) && r.status() == FormDefinition.Status.PUBLICADA).findFirst().orElse(null),
                    atuais.stream().filter(r -> r.formKey().equals(t.chave()) && r.status() == FormDefinition.Status.RASCUNHO).findFirst().orElse(null)));
        }
        return saida;
    }

    @Transactional(readOnly = true)
    public StudioView form(String formKey) {
        CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        Tela tela = tela(formKey);
        return new StudioView(tela, repository.draft(tela.chave()).orElse(null), repository.published(tela.chave()).orElse(null));
    }

    /** A definição que as fichas usam; sem nenhuma publicada, vazia (a tela fica como o sistema a desenhou). */
    @Transactional(readOnly = true)
    public Optional<FormDefinition> published(String formKey) {
        CurrentUserHolder.get();
        return repository.published(tela(formKey).chave());
    }

    @Transactional(readOnly = true)
    public List<FormDefinitionRepository.Revision> revisions(String formKey) {
        CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        return repository.revisions(tela(formKey).chave());
    }

    @Transactional(readOnly = true)
    public FormDefinition revision(String formKey, int revision) {
        CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        return repository.revision(tela(formKey).chave(), revision).orElseThrow(() -> new NotFoundException("Revisão não encontrada."));
    }

    @Transactional(readOnly = true)
    public List<AuditQuery.AuditRecord> history(String formKey) {
        CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        return auditQuery.history(ENTITY, tela(formKey).chave());
    }

    public List<ScreenCatalog.Screen> screens() {
        CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        return screens.screens();
    }

    // ───────────── Comandos ─────────────

    /**
     * Abre o rascunho da tela, copiado da publicada (ou vazio). Se já existe um, devolve o mesmo: o comando é
     * idempotente por natureza (um rascunho por tela, garantido pelo banco).
     */
    @Transactional
    public FormDefinition startDraft(String formKey) {
        CurrentUser user = CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        Tela tela = tela(formKey);
        Optional<FormDefinition> existente = repository.draftForUpdate(tela.chave());
        if (existente.isPresent()) return existente.get();
        return novoRascunho(tela, repository.published(tela.chave()).orElse(null), user, "FORM_DRAFT_STARTED");
    }

    /** Restaura uma revisão anterior como rascunho novo (a publicada continua valendo até publicar). */
    @Transactional
    public FormDefinition restore(String formKey, int revision) {
        CurrentUser user = CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        Tela tela = tela(formKey);
        repository.draftForUpdate(tela.chave()).ifPresent(d -> {
            throw new InvalidStateException("A tela " + tela.titulo() + " já tem um rascunho (revisão " + d.revision()
                    + "); descarte-o antes de restaurar outra revisão.");
        });
        FormDefinition base = repository.revision(tela.chave(), revision).orElseThrow(() -> new NotFoundException("Revisão não encontrada."));
        return novoRascunho(tela, base, user, "FORM_DRAFT_RESTORED");
    }

    @Transactional
    public FormDefinition saveDraft(String formKey, long expectedVersion, String notes, List<FormDefinition.ElementData> elements) {
        CurrentUser user = CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        Tela tela = tela(formKey);
        FormDefinition atual = lockedDraft(tela, expectedVersion);
        FormDefinition nova = atual.editar(tela, notes, elements, repository.published(tela.chave()).orElse(null), screens::exists,
                clock.instant(), user.username());
        if (!repository.update(nova, expectedVersion)) throw new VersionConflictException(ENTITY, expectedVersion, atual.version());
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("campos", change(atual.campos().size(), nova.campos().size()));
        changes.put("personalizados", change(atual.personalizados().size(), nova.personalizados().size()));
        changes.put("botoes", change(atual.botoes().size(), nova.botoes().size()));
        audit.record(new AuditEntry(user.username(), "FORM_DRAFT_SAVED", ENTITY, tela.chave(), nova.version(), null, changes,
                CorrelationId.current()));
        return nova;
    }

    @Transactional
    public void discardDraft(String formKey, long expectedVersion) {
        CurrentUser user = CurrentUserHolder.require(Permissions.FORM_DEFINITION_EDIT);
        Tela tela = tela(formKey);
        FormDefinition atual = lockedDraft(tela, expectedVersion);
        repository.delete(atual.id());
        audit.record(new AuditEntry(user.username(), "FORM_DRAFT_DISCARDED", ENTITY, tela.chave(), atual.version(), null,
                Map.of("revisao", new AuditEntry.Change(Integer.toString(atual.revision()), null)), CorrelationId.current()));
    }

    /**
     * Publica o rascunho: ele passa a valer em todas as fichas da tela, e a publicada anterior vira substituída. A
     * validação roda de novo contra a publicada do momento (o tipo de um campo publicado não muda).
     */
    @Transactional
    public FormDefinition publish(String formKey, long expectedVersion) {
        CurrentUser user = CurrentUserHolder.require(Permissions.FORM_DEFINITION_PUBLISH);
        Tela tela = tela(formKey);
        FormDefinition atual = lockedDraft(tela, expectedVersion);
        Optional<FormDefinition> anterior = repository.publishedForUpdate(tela.chave());
        Instant now = clock.instant();
        // Revalida contra a publicada do momento: outra pessoa pode ter publicado entre a edição e agora.
        atual.editar(tela, atual.notes(), dadosDe(atual), anterior.orElse(null), screens::exists, now, user.username());
        anterior.ifPresent(p -> {
            if (!repository.update(p.substituir(now, user.username()), p.version())) {
                throw new VersionConflictException(ENTITY, p.version(), p.version() + 1);
            }
        });
        FormDefinition publicada = atual.publicar(now, user.username());
        if (!repository.update(publicada, expectedVersion)) throw new VersionConflictException(ENTITY, expectedVersion, atual.version());
        Map<String, AuditEntry.Change> changes = new LinkedHashMap<>();
        changes.put("revisao", new AuditEntry.Change(anterior.map(p -> Integer.toString(p.revision())).orElse(null),
                Integer.toString(publicada.revision())));
        changes.put("personalizados", new AuditEntry.Change(null, Integer.toString(publicada.personalizados().size())));
        changes.put("botoes", new AuditEntry.Change(null, Integer.toString(publicada.botoes().size())));
        audit.record(new AuditEntry(user.username(), "FORM_DEFINITION_PUBLISHED", ENTITY, tela.chave(), publicada.version(), null, changes,
                CorrelationId.current()));
        outbox.append("FormDefinitionPublished", ENTITY, tela.chave(), Map.of("formKey", tela.chave(), "revision", publicada.revision()),
                user.username());
        return publicada;
    }

    // ───────────── Porta dos cadastros ─────────────

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> validate(String formKey, Map<String, ?> profile, Map<String, Object> stored, List<FieldIssue> issues) {
        if (profile == null) return null;
        Map<String, Object> guardado = stored == null ? Map.of() : stored;
        List<FormDefinition.Element> campos = Tela.of(formKey).flatMap(t -> repository.published(t.chave()))
                .map(FormDefinition::personalizados).orElse(List.of());
        Map<String, FormDefinition.Element> porChave = new LinkedHashMap<>();
        campos.forEach(c -> porChave.put(c.key(), c));

        Map<String, Object> saida = new LinkedHashMap<>();
        Map<String, Object> personalizados = new LinkedHashMap<>();
        profile.forEach((k, v) -> {
            if (!k.startsWith(Ficha.PERSONALIZADO)) {
                saida.put(k, v);
            } else if (porChave.containsKey(k)) {
                personalizados.put(k, v);
            } else if (v != null && !"".equals(v.toString().strip())) {
                // Campo que saiu da definição: o valor gravado é mantido; mudar um valor que a tela não mostra, não.
                if (Objects.equals(guardado.get(k), v) || Objects.equals(String.valueOf(guardado.get(k)), String.valueOf(v))) {
                    saida.put(k, guardado.get(k));
                } else {
                    issues.add(new FieldIssue("profile." + k, "Campo personalizado que não está publicado nesta tela."));
                }
            }
        });
        Map<String, Object> validos = Ficha.de(campos.stream().map(FormDefinition.Element::comoCampoDaFicha).toList())
                .validar(personalizados, "profile.", issues);
        for (FormDefinition.Element c : campos) {
            if (c.required() && !c.hidden() && validos.get(c.key()) == null) {
                issues.add(new FieldIssue("profile." + c.key(), "Informe " + c.label() + "."));
            }
        }
        saida.putAll(validos);
        return saida;
    }

    // ───────────── Auxiliares ─────────────

    private FormDefinition novoRascunho(Tela tela, FormDefinition base, CurrentUser user, String acao) {
        FormDefinition rascunho = FormDefinition.rascunho(tela, repository.nextRevision(tela.chave()), base, clock.instant(), user.username());
        repository.insert(rascunho);
        audit.record(new AuditEntry(user.username(), acao, ENTITY, tela.chave(), rascunho.version(), null,
                Map.of("revisao", new AuditEntry.Change(base == null ? null : Integer.toString(base.revision()),
                        Integer.toString(rascunho.revision()))), CorrelationId.current()));
        return rascunho;
    }

    private FormDefinition lockedDraft(Tela tela, long expectedVersion) {
        FormDefinition atual = repository.draftForUpdate(tela.chave())
                .orElseThrow(() -> new NotFoundException("A tela " + tela.titulo() + " não tem rascunho; abra a edição antes."));
        if (atual.version() != expectedVersion) throw new VersionConflictException(ENTITY, expectedVersion, atual.version());
        return atual;
    }

    private static Tela tela(String formKey) {
        return Tela.of(formKey).orElseThrow(() -> new NotFoundException("Tela sem personalização no Estúdio."));
    }

    private static AuditEntry.Change change(int antes, int depois) {
        return new AuditEntry.Change(Integer.toString(antes), Integer.toString(depois));
    }

    /** Os elementos de uma definição como o Estúdio os envia, para revalidar na publicação. */
    static List<FormDefinition.ElementData> dadosDe(FormDefinition d) {
        return d.elements().stream().map(e -> new FormDefinition.ElementData(e.kind().name(), e.origin().name(), e.key(), e.label(),
                e.hidden(), e.section(), e.fieldType() == null ? null : e.fieldType().name(), e.required(), e.maxLength(), e.minValue(),
                e.maxValue(), e.decimals(), e.options(), e.hint(), e.action() == null ? null : e.action().name(), e.target(),
                e.sourceField())).toList();
    }
}
