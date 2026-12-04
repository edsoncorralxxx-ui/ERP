package br.com.fourtech.rendamais.instalacao.application;

import br.com.fourtech.rendamais.instalacao.domain.Installation;
import br.com.fourtech.rendamais.instalacao.domain.InstallationRecords;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Porta de persistência das instalações, do diário, das despesas e das pendências. */
public interface InstallationRepository {

    /** Instalação com o equipamento, o projeto, o cliente, a cidade, as horas, as despesas e as pendências abertas. */
    record InstallationView(Installation installation, String equipmentCode, String model, String serialNumber, String projectCode,
                            String customerCode, String customerName, String unitName, String city, BigDecimal hours, long expenseCents,
                            int openPending, int pendingTotal) { }

    String nextCode();

    void insert(Installation installation);

    boolean update(Installation installation, long expectedVersion);

    Optional<Installation> findForUpdate(UUID id);

    Optional<InstallationView> find(UUID id);

    Optional<String> liveInstallationCode(UUID equipmentId);

    /** {@code status}: ABERTAS (programadas, em andamento e concluídas sem aceite), TODAS ou uma situação. */
    List<InstallationView> list(String search, String status, UUID projectId, UUID equipmentId, int limit);

    void insert(InstallationRecords.Log log);

    List<InstallationRecords.Log> logs(UUID installationId);

    void insert(InstallationRecords.Expense expense);

    List<InstallationRecords.Expense> expenses(UUID installationId);

    void insert(InstallationRecords.Pending pending);

    Optional<InstallationRecords.Pending> pendingForUpdate(UUID installationId, UUID pendingId);

    void resolve(UUID pendingId, java.time.LocalDate on, String by);

    List<InstallationRecords.Pending> pendings(UUID installationId);
}
