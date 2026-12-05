package br.com.fourtech.rendamais.estudio.infrastructure;

import br.com.fourtech.rendamais.estudio.application.FormDefinitionRepository;
import br.com.fourtech.rendamais.estudio.application.ScreenCatalog;
import br.com.fourtech.rendamais.estudio.application.StudioService;
import br.com.fourtech.rendamais.estudio.domain.FormDefinition;
import br.com.fourtech.rendamais.plataforma.web.HistoryEntry;
import br.com.fourtech.rendamais.plataforma.web.Versions;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Estúdio (Sprint 16): a definição das telas — rascunho, publicação, revisões e histórico — e a definição publicada
 * que as fichas usam ({@code GET /api/v1/forms/{key}}). Tudo sai com {@code no-store}: a tela muda por comando.
 */
@RestController
class StudioController {

    private final StudioService service;

    StudioController(StudioService service) {
        this.service = service;
    }

    // ───────────── DTOs ─────────────

    record ElementDto(String kind, String origin, String key, String label, boolean hidden, int position, String section, String fieldType,
                      boolean required, Integer maxLength, String minValue, String maxValue, Integer decimals, List<String> options,
                      String hint, String action, String target, String sourceField) {
        static ElementDto of(FormDefinition.Element e) {
            return new ElementDto(e.kind().name(), e.origin().name(), e.key(), e.label(), e.hidden(), e.position(), e.section(),
                    e.fieldType() == null ? null : e.fieldType().name(), e.required(), e.maxLength(), plain(e.minValue()),
                    plain(e.maxValue()), e.decimals(), e.options(), e.hint(), e.action() == null ? null : e.action().name(), e.target(),
                    e.sourceField());
        }
    }

    record DefinitionDto(String id, String formKey, Integer revision, String status, String notes, Integer basedOn, List<ElementDto> elements,
                         Instant publishedAt, String publishedBy, String version, Instant createdAt, String createdBy, Instant updatedAt,
                         String updatedBy) {
        static DefinitionDto of(FormDefinition d) {
            return d == null ? null : new DefinitionDto(d.id().toString(), d.formKey(), d.revision(), d.status().name(), d.notes(),
                    d.basedOn(), d.elements().stream().map(ElementDto::of).toList(), d.publishedAt(), d.publishedBy(),
                    Long.toString(d.version()), d.createdAt(), d.createdBy(), d.updatedAt(), d.updatedBy());
        }

        /** Tela sem personalização publicada: sem elementos, e a ficha fica como o sistema a desenhou. */
        static DefinitionDto vazia(String formKey) {
            return new DefinitionDto(null, formKey, null, null, null, null, List.of(), null, null, null, null, null, null, null);
        }
    }

    record RevisionDto(String id, int revision, String status, String notes, Integer basedOn, int fields, int custom, int buttons,
                       Instant publishedAt, String publishedBy, Instant createdAt, String createdBy) {
        static RevisionDto of(FormDefinitionRepository.Revision r) {
            return r == null ? null : new RevisionDto(r.id().toString(), r.revision(), r.status().name(), r.notes(), r.basedOn(), r.fields(),
                    r.custom(), r.buttons(), r.publishedAt(), r.publishedBy(), r.createdAt(), r.createdBy());
        }
    }

    record FormSummaryDto(String formKey, String title, RevisionDto published, RevisionDto draft) { }

    record StudioDto(String formKey, String title, DefinitionDto draft, DefinitionDto published) { }

    record ElementRequest(String kind, String origin, String key, String label, Boolean hidden, String section, String fieldType,
                          Boolean required, Integer maxLength, BigDecimal minValue, BigDecimal maxValue, Integer decimals, List<String> options,
                          String hint, String action, String target, String sourceField) {
        FormDefinition.ElementData data() {
            return new FormDefinition.ElementData(kind, origin, key, label, hidden, section, fieldType, required, maxLength, minValue,
                    maxValue, decimals, options, hint, action, target, sourceField);
        }
    }

    record DraftRequest(String notes, List<ElementRequest> elements) { }

    record ScreenDto(String window, String label, String module) { }

    // ───────────── Definição publicada (todas as fichas) ─────────────

    @GetMapping("/api/v1/forms/{key}")
    ResponseEntity<DefinitionDto> published(@PathVariable String key) {
        DefinitionDto d = service.published(key).map(DefinitionDto::of).orElseGet(() -> DefinitionDto.vazia(key));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(d);
    }

    // ───────────── Estúdio ─────────────

    @GetMapping("/api/v1/studio/forms")
    List<FormSummaryDto> forms() {
        return service.forms().stream().map(s -> new FormSummaryDto(s.tela().chave(), s.tela().titulo(), RevisionDto.of(s.published()),
                RevisionDto.of(s.draft()))).toList();
    }

    @GetMapping("/api/v1/studio/screens")
    List<ScreenDto> screens() {
        return service.screens().stream().map((ScreenCatalog.Screen s) -> new ScreenDto(s.window(), s.label(), s.module())).toList();
    }

    @GetMapping("/api/v1/studio/forms/{key}")
    ResponseEntity<StudioDto> form(@PathVariable String key) {
        StudioService.StudioView v = service.form(key);
        var b = ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if (v.draft() != null) b = b.eTag("\"" + v.draft().version() + "\"");
        return b.body(new StudioDto(v.tela().chave(), v.tela().titulo(), DefinitionDto.of(v.draft()), DefinitionDto.of(v.published())));
    }

    @PostMapping("/api/v1/studio/forms/{key}/draft")
    ResponseEntity<DefinitionDto> startDraft(@PathVariable String key) {
        return draft(HttpStatus.OK, service.startDraft(key));
    }

    @PutMapping("/api/v1/studio/forms/{key}/draft")
    ResponseEntity<DefinitionDto> saveDraft(@PathVariable String key, @RequestHeader(value = "If-Match", required = false) String ifMatch,
                                            @RequestBody DraftRequest body) {
        List<FormDefinition.ElementData> dados = body.elements() == null ? List.of() : body.elements().stream().map(ElementRequest::data).toList();
        return draft(HttpStatus.OK, service.saveDraft(key, Versions.required(ifMatch), body.notes(), dados));
    }

    @DeleteMapping("/api/v1/studio/forms/{key}/draft")
    ResponseEntity<Void> discardDraft(@PathVariable String key, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        service.discardDraft(key, Versions.required(ifMatch));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/studio/forms/{key}/publication")
    ResponseEntity<DefinitionDto> publish(@PathVariable String key, @RequestHeader(value = "If-Match", required = false) String ifMatch) {
        return draft(HttpStatus.OK, service.publish(key, Versions.required(ifMatch)));
    }

    @GetMapping("/api/v1/studio/forms/{key}/revisions")
    List<RevisionDto> revisions(@PathVariable String key) {
        return service.revisions(key).stream().map(RevisionDto::of).toList();
    }

    @GetMapping("/api/v1/studio/forms/{key}/revisions/{revision}")
    ResponseEntity<DefinitionDto> revision(@PathVariable String key, @PathVariable int revision) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(DefinitionDto.of(service.revision(key, revision)));
    }

    @PostMapping("/api/v1/studio/forms/{key}/revisions/{revision}/restoration")
    ResponseEntity<DefinitionDto> restore(@PathVariable String key, @PathVariable int revision) {
        return draft(HttpStatus.CREATED, service.restore(key, revision));
    }

    @GetMapping("/api/v1/studio/forms/{key}/history")
    List<HistoryEntry> history(@PathVariable String key) {
        return service.history(key).stream().map(HistoryEntry::of).toList();
    }

    private static ResponseEntity<DefinitionDto> draft(HttpStatus status, FormDefinition d) {
        return ResponseEntity.status(status).eTag("\"" + d.version() + "\"").cacheControl(CacheControl.noStore()).body(DefinitionDto.of(d));
    }

    private static String plain(BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros().toPlainString();
    }
}
