package br.com.fourtech.rendamais.projetos.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Execução do projeto pelo equipamento (Sprint 14): a produção, a instalação e o pós-venda leem o equipamento com o
 * projeto, o cliente e a garantia, e avisam os marcos reais — produção iniciada e concluída, instalação iniciada e aceite
 * do cliente. O projeto avança de estágio por esses marcos (nunca volta) e o aceite dá a data de aceite e o início da
 * garantia do equipamento (PD-015). Os avisos correm na transação de quem chama.
 */
public interface ProjectExecutionApi {

    record EquipmentInfo(UUID id, String code, String model, String serialNumber, boolean active, UUID projectId, String projectCode,
                         String projectName, String projectStage, LocalDate contractDelivery, UUID customerId, String customerCode,
                         String customerName, String unitName, LocalDate producedOn, LocalDate acceptedOn, LocalDate warrantyStart,
                         Integer warrantyMonths, LocalDate warrantyEnd) { }

    Optional<EquipmentInfo> equipmentInfo(UUID equipmentId);

    /** Equipamentos do projeto (ativos e cancelados), em ordem de código. */
    List<EquipmentInfo> projectEquipment(UUID projectId);

    /** Ordem de produção liberada: o projeto passa a Produção (se ainda não passou). */
    void productionReleased(UUID equipmentId);

    /** Produção concluída: grava a data no equipamento; com todos os equipamentos ativos produzidos, o projeto passa a Instalação. */
    void produced(UUID equipmentId, LocalDate on);

    /** Instalação iniciada: o projeto passa a Instalação. */
    void installationStarted(UUID equipmentId);

    /** Aceite do cliente: data de aceite e início da garantia no equipamento; com todos aceitos, o projeto passa a Aceito. */
    void accepted(UUID equipmentId, LocalDate on, int warrantyMonths);
}
