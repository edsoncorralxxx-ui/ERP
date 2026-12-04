package br.com.fourtech.rendamais.producao.domain;

import java.time.LocalDate;
import java.util.UUID;

/** Etapa de fabricação da ordem: pendente, em andamento (com apontamento) ou concluída (com data e quem concluiu). */
public record ProductionStep(UUID id, UUID orderId, int position, String name, Status status, LocalDate completedOn, String completedBy) {

    public enum Status { PENDENTE, EM_ANDAMENTO, CONCLUIDA }

    public ProductionStep inProgress() {
        return status == Status.PENDENTE ? new ProductionStep(id, orderId, position, name, Status.EM_ANDAMENTO, null, null) : this;
    }

    public ProductionStep completed(LocalDate on, String actor) {
        return new ProductionStep(id, orderId, position, name, Status.CONCLUIDA, on, actor);
    }
}
