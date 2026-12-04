package br.com.fourtech.rendamais.producao.application;

import br.com.fourtech.rendamais.producao.domain.ProductionEntry;
import br.com.fourtech.rendamais.producao.domain.ProductionOrder;
import br.com.fourtech.rendamais.producao.domain.ProductionStep;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência das ordens de produção, etapas e apontamentos. */
public interface ProductionRepository {

    /** Ordem com o equipamento, o projeto, o cliente, o fornecedor, as horas apontadas e as etapas concluídas. */
    record OrderView(ProductionOrder order, String equipmentCode, String model, String serialNumber, String projectCode,
                     String customerCode, String customerName, String unitName, String supplierName, BigDecimal hours, int stepsDone,
                     int stepsTotal) { }

    record StepView(ProductionStep step, BigDecimal hours) { }

    record EntryView(ProductionEntry entry, String stepName) { }

    String nextCode();

    void insert(ProductionOrder order);

    boolean update(ProductionOrder order, long expectedVersion);

    void insertSteps(List<ProductionStep> steps);

    void updateStep(ProductionStep step);

    void insert(ProductionEntry entry);

    Optional<ProductionOrder> findForUpdate(UUID id);

    Optional<OrderView> find(UUID id);

    /** Código da ordem viva (não cancelada) do equipamento. */
    Optional<String> liveOrderCode(UUID equipmentId);

    /**
     * {@code status}: ABERTAS (planejadas, liberadas, em produção e suspensas), TODAS ou uma situação; {@code projectId} e
     * {@code equipmentId} opcionais.
     */
    List<OrderView> list(String search, String status, UUID projectId, UUID equipmentId, int limit);

    List<ProductionStep> stepsForUpdate(UUID orderId);

    List<StepView> steps(UUID orderId);

    List<EntryView> entries(UUID orderId);
}
