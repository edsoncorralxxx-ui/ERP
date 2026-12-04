package br.com.fourtech.rendamais.plataforma.manutencao;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.sql.Timestamp;

/**
 * Limpeza total pedida pelo PO em 03/12/2026 (migração V23): na primeira inicialização depois da atualização, apaga
 * todos os dados de negócio, os usuários e as sessões e repõe os registros de sistema, uma única vez. Roda antes do
 * primeiro administrador ({@code BootstrapAdministrator}) e da carga de demonstração, para que os dois encontrem o banco
 * já limpo. Tudo numa transação: se falhar, o banco fica como estava e a tarefa continua pendente.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class LimpezaTotal implements ApplicationRunner {

    static final String TAREFA = "LIMPEZA_TOTAL_2026_12";
    private static final Logger log = LoggerFactory.getLogger(LimpezaTotal.class);

    private final JdbcClient jdbc;
    private final LimpezaDoBanco limpeza;
    private final TransactionTemplate tx;
    private final Clock clock;

    LimpezaTotal(JdbcClient jdbc, LimpezaDoBanco limpeza, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.limpeza = limpeza;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        tx.executeWithoutResult(s -> {
            boolean pendente = jdbc.sql("select code from maintenance_task where code = :c and done_at is null for update")
                    .param("c", TAREFA).query(String.class).optional().isPresent();
            if (!pendente) return;
            int tabelas = limpeza.apagar(true);
            limpeza.reporRegistrosDeSistema();
            jdbc.sql("update maintenance_task set done_at = :agora where code = :c").param("agora", Timestamp.from(clock.instant()))
                    .param("c", TAREFA).update();
            log.warn("Limpeza total concluída: {} tabelas apagadas, inclusive usuários e sessões. Inicie o servidor com "
                    + "RENDA_BOOTSTRAP_ADMIN_USER e RENDA_BOOTSTRAP_ADMIN_PASSWORD para criar o primeiro administrador.", tabelas);
        });
    }
}
