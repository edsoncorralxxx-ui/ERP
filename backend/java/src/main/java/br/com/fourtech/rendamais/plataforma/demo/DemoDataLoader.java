package br.com.fourtech.rendamais.plataforma.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import br.com.fourtech.rendamais.plataforma.manutencao.LimpezaDoBanco;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Carga de demonstração (Sprint 13): com {@code RENDA_DEMO=recarregar}, ao subir o servidor apaga os dados de negócio e
 * carrega os dados do mock Renda+ ERP MOCK ({@code demo/carga-mock.sql}, gerado por tools/demo/carga_mock.py). Ficam os
 * usuários e as sessões, o histórico das migrações e as tabelas de referência das migrações (etapas do funil, parâmetros
 * do Simples Nacional, modelos de obrigação, categorias financeiras, contas, atividades e perfil fiscal da empresa).
 * Com {@code RENDA_DEMO=limpar}, apaga os mesmos dados e não carrega o mock: só repõe os registros de sistema das
 * migrações ({@code demo/base-sistema.sql}: beneficiário do DAS, conta Caixa e prazo da opção por IBS e CBS), para começar
 * a cadastrar dados reais. Com {@code RENDA_DEMO=lancamentos}, apaga e repõe como em {@code limpar} e carrega os dados
 * reais da planilha de lançamentos mensais ({@code demo/carga-lancamentos.sql}, gerado por tools/demo/carga_lancamentos.py):
 * clientes, itens, pedidos, projetos, equipamentos com série, notas e histórico de receita. Sem a variável, não faz nada. Tudo numa transação: se falhar, o banco fica como estava.
 * O que é apagado e o que fica está em {@link LimpezaDoBanco}.
 */
@Component
class DemoDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataLoader.class);

    private final LimpezaDoBanco limpeza;
    private final TransactionTemplate tx;
    private final String modo;

    DemoDataLoader(LimpezaDoBanco limpeza, TransactionTemplate tx, @Value("${renda.demo:}") String modo) {
        this.limpeza = limpeza;
        this.tx = tx;
        this.modo = modo == null ? "" : modo.strip();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (modo.isEmpty()) return;
        if (!modo.equals("recarregar") && !modo.equals("limpar") && !modo.equals("lancamentos")) {
            log.warn("RENDA_DEMO={} ignorado: use 'recarregar' (dados do mock), 'limpar' (banco vazio para dados reais) ou "
                    + "'lancamentos' (dados reais da planilha de lançamentos mensais)", modo);
            return;
        }
        tx.executeWithoutResult(s -> {
            int tabelas = limpeza.apagar(false);
            if (modo.equals("limpar")) {
                limpeza.reporRegistrosDeSistema();
                log.info("Banco limpo para dados reais: {} tabelas apagadas; usuários, parâmetros e registros de sistema mantidos", tabelas);
            } else if (modo.equals("lancamentos")) {
                limpeza.reporRegistrosDeSistema("demo/carga-lancamentos.sql");
                log.info("Banco limpo e carregado com a planilha de lançamentos mensais: {} tabelas apagadas", tabelas);
            } else {
                limpeza.carregar("demo/carga-mock.sql");
                log.info("Carga de demonstração do mock aplicada: {} tabelas apagadas e recarregadas", tabelas);
            }
        });
    }
}
