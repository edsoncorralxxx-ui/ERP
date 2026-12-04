package br.com.fourtech.rendamais.repasses.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Política de distribuição: o que a lei manda e o que está em disputa, com data de vigência e trilha, em vez de
 * escondido no código.
 *
 * <p><b>Retenção</b> — a Lei 15.270/2025 criou o IRRF de 10% quando o pagamento de lucros a uma mesma pessoa física
 * passa de R$ 50 mil no mês. A aplicação às empresas do Simples Nacional está em disputa (a Receita entende que sim; há
 * quem sustente que não, e a ADI 7.917 corre no STF). Decisão do PO em 04/12/2026: o padrão é <b>reter</b>, e o
 * contador pode desligar quando decidir, com a mudança registrada na auditoria.
 *
 * <p><b>Limite de isenção</b> — o art. 14 da LC 123/2006 isenta os lucros distribuídos, limitados ao resultado da
 * presunção do lucro presumido (art. 15 da Lei 9.249/1995: 8% sobre a receita de mercadorias e 32% sobre a de serviços)
 * menos o devido no Simples no período. O §2º afasta o teto quando a escrituração contábil comprova lucro maior — por
 * isso a marca {@code bookkeeping}. O sistema nunca bloqueia a distribuição por causa do limite: ele mostra quanto
 * passou, para o contador tratar como tributável.
 */
public record DistributionPolicy(boolean withholdingEnabled, BigDecimal withholdingPercent, long withholdingThresholdCents,
                                 String darfCode, int dueDay, BigDecimal presumptionGoodsPercent,
                                 BigDecimal presumptionServicesPercent, Deduction exemptDeduction, boolean bookkeeping,
                                 String notes, long version, Instant updatedAt, String updatedBy) {

    /**
     * O que subtrair da presunção. Só {@code DAS_TOTAL} funciona: deduzir apenas a parcela de IRPJ exigiria a
     * repartição do DAS por tributo, que vive no módulo fiscal e o de repasses não acessa — e o sistema não estima
     * essa parcela por conta própria. A opção fica aqui declarada, e recusada, para a conversa com o contador ser
     * explícita.
     */
    public enum Deduction { DAS_TOTAL, IRPJ }

    public record Data(Boolean withholdingEnabled, BigDecimal withholdingPercent, Long withholdingThresholdCents,
                       BigDecimal presumptionGoodsPercent, BigDecimal presumptionServicesPercent, String exemptDeduction,
                       Boolean bookkeeping, String notes) { }

    /** Aplica o que veio da tela sobre a política atual; o que não veio fica como está. */
    public DistributionPolicy apply(Data d, Instant now, String actor) {
        List<FieldIssue> issues = new ArrayList<>();
        BigDecimal percent = d.withholdingPercent() == null ? withholdingPercent : d.withholdingPercent();
        if (percent.signum() < 0 || percent.compareTo(BigDecimal.valueOf(100)) > 0) {
            issues.add(new FieldIssue("withholdingPercent", "Percentual de 0 a 100."));
        }
        long limite = d.withholdingThresholdCents() == null ? withholdingThresholdCents : d.withholdingThresholdCents();
        if (limite < 0) issues.add(new FieldIssue("withholdingThresholdCents", "O limite não pode ser negativo."));
        BigDecimal mercadorias = d.presumptionGoodsPercent() == null ? presumptionGoodsPercent : d.presumptionGoodsPercent();
        BigDecimal servicos = d.presumptionServicesPercent() == null ? presumptionServicesPercent : d.presumptionServicesPercent();
        for (var par : List.of(new Object[] {"presumptionGoodsPercent", mercadorias}, new Object[] {"presumptionServicesPercent", servicos})) {
            BigDecimal v = (BigDecimal) par[1];
            if (v.signum() <= 0 || v.compareTo(BigDecimal.valueOf(100)) > 0) {
                issues.add(new FieldIssue((String) par[0], "Percentual de presunção de 0,01 a 100."));
            }
        }
        Deduction deducao = exemptDeduction;
        if (d.exemptDeduction() != null) {
            Deduction escolhida = null;
            try {
                escolhida = Deduction.valueOf(d.exemptDeduction().strip().toUpperCase());
            } catch (IllegalArgumentException e) {
                issues.add(new FieldIssue("exemptDeduction", "Use DAS_TOTAL."));
            }
            if (escolhida == Deduction.IRPJ) {
                issues.add(new FieldIssue("exemptDeduction", "Deduzir só o IRPJ depende da repartição do DAS por tributo, "
                        + "que o módulo de repasses não acessa. Use DAS_TOTAL (o DAS inteiro do período)."));
            } else if (escolhida != null) {
                deducao = escolhida;
            }
        }
        String obs = d.notes() == null ? notes : (d.notes().isBlank() ? null : d.notes().strip());
        if (obs != null && obs.length() > 1000) issues.add(new FieldIssue("notes", "Máximo de 1000 caracteres."));
        if (!issues.isEmpty()) throw new RuleViolationException("DISTRIBUTION_POLICY_INVALID", "Corrija os campos indicados.", issues);
        return new DistributionPolicy(d.withholdingEnabled() == null ? withholdingEnabled : d.withholdingEnabled(),
                percent.setScale(2, RoundingMode.HALF_UP), limite, darfCode, dueDay,
                mercadorias.setScale(2, RoundingMode.HALF_UP), servicos.setScale(2, RoundingMode.HALF_UP), deducao,
                d.bookkeeping() == null ? bookkeeping : d.bookkeeping(), obs, version + 1, now, actor);
    }

    /**
     * IRRF de um pagamento, considerando o que o sócio já recebeu no mês: zero enquanto o total do mês não passa do
     * limite; passando, incide sobre o pagamento inteiro (não só sobre o excedente), como a lei determina.
     */
    public long withholding(long paymentCents, long monthBeforeCents) {
        if (!withholdingEnabled || paymentCents <= 0) return 0;
        if (monthBeforeCents + paymentCents <= withholdingThresholdCents) return 0;
        return BigDecimal.valueOf(paymentCents).multiply(withholdingPercent).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    public java.util.Map<String, String[]> diff(DistributionPolicy o) {
        java.util.Map<String, String[]> d = new java.util.LinkedHashMap<>();
        put(d, "withholdingEnabled", withholdingEnabled, o.withholdingEnabled);
        put(d, "withholdingPercent", withholdingPercent, o.withholdingPercent);
        put(d, "withholdingThresholdCents", withholdingThresholdCents, o.withholdingThresholdCents);
        put(d, "presumptionGoodsPercent", presumptionGoodsPercent, o.presumptionGoodsPercent);
        put(d, "presumptionServicesPercent", presumptionServicesPercent, o.presumptionServicesPercent);
        put(d, "exemptDeduction", exemptDeduction, o.exemptDeduction);
        put(d, "bookkeeping", bookkeeping, o.bookkeeping);
        put(d, "notes", notes, o.notes);
        return d;
    }

    private static void put(java.util.Map<String, String[]> d, String k, Object a, Object b) {
        if (!java.util.Objects.equals(a, b)) {
            d.put(k, new String[] {a == null ? null : a.toString(), b == null ? null : b.toString()});
        }
    }
}
