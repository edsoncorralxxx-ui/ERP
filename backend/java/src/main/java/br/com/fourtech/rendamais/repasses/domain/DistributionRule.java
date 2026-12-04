package br.com.fourtech.rendamais.repasses.domain;

import br.com.fourtech.rendamais.kernel.DomainException.FieldIssue;
import br.com.fourtech.rendamais.kernel.InvalidStateException;
import br.com.fourtech.rendamais.kernel.RuleViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Regra de distribuição (formulário "repasses" do B01): quem recebe e quanto, versionada. Cada revisão tem data de
 * vigência, a parte que fica na empresa (reserva interna) e uma linha por sócio com o percentual. A soma dos
 * percentuais mais a reserva é 100%: o lucro distribuído não some nem se multiplica.
 *
 * <p>A revisão vigente numa competência é a de maior {@code validFrom} que já começou. Revisar não mexe nas execuções
 * já confirmadas: elas guardam a revisão que usaram.
 */
public record DistributionRule(UUID id, String code, String name, Base base, Status status, long version, Instant createdAt,
                               String createdBy, Instant updatedAt, String updatedBy) {

    /** Base do repasse (B01): o lucro do período (RESULTADO), o faturado ou o recebido. */
    public enum Base { RESULTADO, FATURAMENTO, RECEBIMENTO }

    public enum Status { ATIVO, INATIVO }

    /** Linha da revisão: um sócio e o seu percentual. */
    public record Line(UUID partnerId, BigDecimal percent) { }

    public record Revision(UUID id, UUID ruleId, int revision, LocalDate validFrom, BigDecimal reservePercent, String notes,
                           List<Line> lines, Instant createdAt, String createdBy) {
        public Revision {
            lines = List.copyOf(lines);
        }

        public BigDecimal distributedPercent() {
            return lines.stream().map(Line::percent).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    public record Data(String name, LocalDate validFrom, BigDecimal reservePercent, String notes, List<Line> lines) { }

    public DistributionRule {
        Objects.requireNonNull(id);
        Objects.requireNonNull(code);
        Objects.requireNonNull(status);
    }

    public static DistributionRule create(String code, String name, Instant now, String actor) {
        return new DistributionRule(UUID.randomUUID(), code, validName(name), Base.RESULTADO, Status.ATIVO, 1, now, actor, now, actor);
    }

    public DistributionRule rename(String novo, Instant now, String actor) {
        if (status == Status.INATIVO) throw new InvalidStateException("A regra " + code + " está inativa.");
        return new DistributionRule(id, code, validName(novo), base, status, version + 1, createdAt, createdBy, now, actor);
    }

    public DistributionRule status(Status s, Instant now, String actor) {
        if (s == status) return this;
        return new DistributionRule(id, code, name, base, s, version + 1, createdAt, createdBy, now, actor);
    }

    /**
     * Confere a revisão nova: pelo menos um sócio, sem percentual zerado ou negativo, e a soma com a reserva igual a
     * 100%. O resíduo de centavos no rateio é tratado na execução, não aqui.
     */
    public static Revision validated(UUID ruleId, int revision, Data d, Instant now, String actor) {
        List<FieldIssue> issues = new ArrayList<>();
        if (d.validFrom() == null) issues.add(new FieldIssue("validFrom", "Informe a vigência."));
        BigDecimal reserva = d.reservePercent() == null ? BigDecimal.ZERO : d.reservePercent();
        if (reserva.signum() < 0 || reserva.compareTo(BigDecimal.valueOf(100)) > 0) {
            issues.add(new FieldIssue("reservePercent", "Reserva de 0 a 100%."));
        }
        List<Line> linhas = d.lines() == null ? List.of() : d.lines();
        if (linhas.isEmpty()) issues.add(new FieldIssue("lines", "Informe ao menos um sócio."));
        for (int i = 0; i < linhas.size(); i++) {
            Line l = linhas.get(i);
            if (l.partnerId() == null) issues.add(new FieldIssue("lines[" + i + "].partnerId", "Escolha o sócio."));
            if (l.percent() == null || l.percent().signum() <= 0 || l.percent().compareTo(BigDecimal.valueOf(100)) > 0) {
                issues.add(new FieldIssue("lines[" + i + "].percent", "Percentual de 0,0001 a 100."));
            }
        }
        if (linhas.stream().map(Line::partnerId).distinct().count() != linhas.size()) {
            issues.add(new FieldIssue("lines", "Um sócio não pode aparecer duas vezes."));
        }
        if (issues.isEmpty()) {
            BigDecimal soma = linhas.stream().map(Line::percent).reduce(BigDecimal.ZERO, BigDecimal::add).add(reserva);
            if (soma.compareTo(BigDecimal.valueOf(100)) != 0) {
                issues.add(new FieldIssue("lines", "A soma dos percentuais com a reserva deve ser 100%; está em "
                        + soma.stripTrailingZeros().toPlainString() + "%."));
            }
        }
        if (!issues.isEmpty()) throw new RuleViolationException("DISTRIBUTION_RULE_INVALID", "Corrija os campos indicados.", issues);
        String obs = d.notes() == null || d.notes().isBlank() ? null : d.notes().strip();
        return new Revision(UUID.randomUUID(), ruleId, revision, d.validFrom(), reserva, obs, linhas, now, actor);
    }

    private static String validName(String raw) {
        String n = raw == null ? "" : raw.strip().replaceAll("\\s+", " ");
        if (n.isEmpty() || n.length() > 200) {
            throw new RuleViolationException("DISTRIBUTION_RULE_INVALID", "Corrija os campos indicados.",
                    List.of(new FieldIssue("name", n.isEmpty() ? "Informe o nome da regra." : "Máximo de 200 caracteres.")));
        }
        return n;
    }
}
