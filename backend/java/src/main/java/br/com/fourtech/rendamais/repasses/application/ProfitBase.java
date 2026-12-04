package br.com.fourtech.rendamais.repasses.application;

import br.com.fourtech.rendamais.documentos.api.DocumentQueryApi;
import br.com.fourtech.rendamais.financeiro.api.TitleQueryApi;
import br.com.fourtech.rendamais.repasses.domain.DistributionPolicy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resultado do período e limite de isenção, com os dados que o ERP tem.
 *
 * <p><b>Resultado</b> = receita das notas de saída ativas da competência − títulos a pagar da competência. O DAS entra
 * nas despesas porque ele é um título a pagar (gerado pela apuração); a própria distribuição de lucros e o IRRF retido
 * ficam de fora, porque não são despesa da empresa.
 *
 * <p><b>Atenção, e isto está escrito na tela:</b> este é um <i>resultado gerencial</i>, não lucro contábil. Ele não
 * conhece depreciação, estoques, provisões nem o regime de competência da contabilidade. Para distribuir acima do
 * limite presumido com isenção, o §2º do art. 14 da LC 123/2006 exige escrituração contábil que comprove o lucro —
 * quem faz essa prova é o contador, não o ERP.
 *
 * <p><b>Limite de isenção</b> = presunção do lucro presumido sobre a receita (8% sobre mercadorias, nos anexos I e II;
 * 32% sobre serviços, nos anexos III a V) − o devido no Simples no período (o DAS inteiro ou só o IRPJ, conforme a
 * política).
 */
class ProfitBase {

    /** Categorias dos títulos que a distribuição cria: não são despesa da empresa e ficam fora do resultado. */
    static final List<String> CATEGORIAS_FORA = List.of("DISTRIBUICAO_LUCROS", "IRRF_LUCROS");
    /** Origem do título do DAS, criada pela apuração do Simples (Sprint 12). */
    static final String ORIGEM_DAS = "TAX_PERIOD";
    /** Anexos do Simples cuja receita é de mercadorias (presunção de 8%); os demais são serviços (32%). */
    private static final List<String> ANEXOS_MERCADORIA = List.of("I", "II");

    /** O período de uma competência, com tudo que o cálculo usa. */
    record Period(YearMonth competence, long revenueCents, long goodsRevenueCents, long servicesRevenueCents, long expenseCents,
                  long dasCents, long resultCents, long exemptLimitCents) { }

    private final DocumentQueryApi documents;
    private final TitleQueryApi titles;

    ProfitBase(DocumentQueryApi documents, TitleQueryApi titles) {
        this.documents = documents;
        this.titles = titles;
    }

    /** Os períodos de {@code from} a {@code to}, em ordem, mesmo os meses sem nota nem título (resultado zero). */
    List<Period> periods(YearMonth from, YearMonth to, DistributionPolicy policy) {
        Map<YearMonth, DocumentQueryApi.Revenue> receitas = documents.revenue(from, to);
        TitleQueryApi.PayableTotals despesas = titles.payableTotals(from, to, CATEGORIAS_FORA);
        Map<YearMonth, Long> dasPorMes = new LinkedHashMap<>();
        for (YearMonth m = from; !m.isAfter(to); m = m.plusMonths(1)) {
            dasPorMes.put(m, titles.payablesByOrigin(ORIGEM_DAS, m, m));
        }
        List<Period> saida = new ArrayList<>();
        for (YearMonth m = from; !m.isAfter(to); m = m.plusMonths(1)) {
            DocumentQueryApi.Revenue r = receitas.get(m);
            long mercadorias = 0;
            long servicos = 0;
            if (r != null) {
                for (var e : r.byAnnex().entrySet()) {
                    if (ANEXOS_MERCADORIA.contains(e.getKey())) mercadorias += e.getValue();
                    else servicos += e.getValue();
                }
            }
            long receita = mercadorias + servicos;
            long despesa = despesas.byCompetence().getOrDefault(m, 0L);
            long das = dasPorMes.getOrDefault(m, 0L);
            saida.add(new Period(m, receita, mercadorias, servicos, despesa, das, receita - despesa,
                    exemptLimit(mercadorias, servicos, das, policy)));
        }
        return saida;
    }

    /** Presunção sobre a receita menos o devido no Simples; nunca negativo. */
    static long exemptLimit(long goodsCents, long servicesCents, long dasCents, DistributionPolicy policy) {
        BigDecimal cem = BigDecimal.valueOf(100);
        long presumido = BigDecimal.valueOf(goodsCents).multiply(policy.presumptionGoodsPercent()).divide(cem, 0, RoundingMode.DOWN)
                .add(BigDecimal.valueOf(servicesCents).multiply(policy.presumptionServicesPercent()).divide(cem, 0, RoundingMode.DOWN))
                .longValueExact();
        // A dedução é o DAS inteiro do período, que é a leitura conservadora de "valor devido na forma do Simples
        // Nacional". Subtrair só a parcela de IRPJ exigiria a repartição do DAS por tributo, que está no módulo fiscal
        // e o de repasses não acessa (dependências do B01): a política recusa essa opção enquanto for assim, em vez de
        // o sistema estimar a parcela por conta própria.
        return Math.max(0, presumido - dasCents);
    }
}
