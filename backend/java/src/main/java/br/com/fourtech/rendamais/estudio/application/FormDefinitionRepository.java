package br.com.fourtech.rendamais.estudio.application;

import br.com.fourtech.rendamais.estudio.domain.FormDefinition;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência das definições de tela. */
public interface FormDefinitionRepository {

    /** Revisão de uma tela para a lista do Estúdio e a aba Revisões (sem os elementos). */
    record Revision(UUID id, String formKey, int revision, FormDefinition.Status status, String notes, Integer basedOn, int fields,
                    int custom, int buttons, java.time.Instant publishedAt, String publishedBy, java.time.Instant createdAt,
                    String createdBy) { }

    Optional<FormDefinition> draft(String formKey);

    Optional<FormDefinition> published(String formKey);

    Optional<FormDefinition> revision(String formKey, int revision);

    /** Rascunho bloqueado para gravar ou publicar. */
    Optional<FormDefinition> draftForUpdate(String formKey);

    /** Publicada bloqueada para substituir. */
    Optional<FormDefinition> publishedForUpdate(String formKey);

    List<Revision> revisions(String formKey);

    /** Última revisão de cada tela (rascunho e publicada), para a lista do Estúdio. */
    List<Revision> current();

    int nextRevision(String formKey);

    void insert(FormDefinition definition);

    /** Grava a definição e troca os elementos; falso se a versão não for mais a esperada. */
    boolean update(FormDefinition definition, long expectedVersion);

    void delete(UUID id);
}
