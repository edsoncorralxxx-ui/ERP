package br.com.fourtech.rendamais.posvenda.application;

import br.com.fourtech.rendamais.posvenda.domain.PreventivePlan;
import br.com.fourtech.rendamais.posvenda.domain.ServiceRecords;
import br.com.fourtech.rendamais.posvenda.domain.ServiceTicket;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência dos chamados, atendimentos, peças e planos de manutenção preventiva. */
public interface AfterSalesRepository {

    record TicketView(ServiceTicket ticket, String equipmentCode, String model, String serialNumber, String customerCode, String customerName,
                      String unitName, String planCode, BigDecimal hours, int visits, int parts) { }

    record PlanView(PreventivePlan plan, String equipmentCode, String model, String serialNumber, String customerCode, String customerName,
                    String unitName, String openTicketCode) { }

    record PartView(ServiceRecords.Part part, String itemCode) { }

    String nextTicketCode();

    /** Grava o chamado; o preventivo repetido (mesmo plano, revisão e data) não entra e devolve falso. */
    boolean insert(ServiceTicket ticket);

    boolean update(ServiceTicket ticket, long expectedVersion);

    Optional<ServiceTicket> findForUpdate(UUID id);

    Optional<TicketView> find(UUID id);

    /** {@code status}: ABERTOS (aberto e em atendimento), TODOS ou uma situação; {@code kind} e os ids são opcionais. */
    List<TicketView> list(String search, String status, String kind, UUID equipmentId, UUID customerId, int limit);

    void insert(ServiceRecords.Visit visit);

    List<ServiceRecords.Visit> visits(UUID ticketId);

    void insert(ServiceRecords.Part part);

    List<PartView> parts(UUID ticketId);

    String nextPlanCode();

    void insert(PreventivePlan plan);

    boolean update(PreventivePlan plan, long expectedVersion);

    Optional<PreventivePlan> findPlanForUpdate(UUID id);

    Optional<PlanView> findPlan(UUID id);

    List<PlanView> listPlans(String search, boolean includeInactive, UUID equipmentId, int limit);

    /** Planos ativos com a próxima data até {@code until} e sem chamado preventivo aberto. */
    List<PreventivePlan> duePlans(LocalDate until);

    /** Quantos planos venceriam até {@code until} mas já têm um chamado preventivo aberto. */
    int duePlansWithOpenTicket(LocalDate until);
}
