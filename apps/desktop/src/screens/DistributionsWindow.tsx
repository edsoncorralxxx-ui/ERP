import { useMemo } from 'react';
import { api } from '../api/client';
import type { DistributionRun } from '../api/types';
import { competenciaDaApi, numero, reais } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { JanelaLista, type Situacao } from './comum/JanelaLista';
import { seloDistribuicao } from './comum/Selos';

/** Avisado pela ficha da execução depois de cada comando. */
export const DISTRIBUICOES_ALTERADAS = 'renda:distribuicoes-alteradas';

const carregar = async (busca: string, situacao: Situacao) => {
  const q = new URLSearchParams({ status: situacao || 'ABERTAS' });
  const linhas = (await api.get<DistributionRun[]>(`/api/v1/distributions?${q.toString()}`)).data;
  const t = busca.trim().toLowerCase();
  if (!t) return linhas;
  return linhas.filter(
    (r) =>
      r.code.toLowerCase().includes(t) ||
      r.ruleCode.toLowerCase().includes(t) ||
      r.ruleName.toLowerCase().includes(t) ||
      competenciaDaApi(`${r.competence}-01`).includes(t),
  );
};

/**
 * Distribuição de lucros (menu Contabilidade / Controladoria): as execuções por competência, da simulação ao
 * pagamento. O bruto é o que sai da empresa; o IRRF é a retenção da Lei 15.270/2025 quando o sócio passa do limite do
 * mês; o líquido é o título a pagar de cada sócio. A busca filtra as linhas já carregadas, por execução, regra ou
 * competência.
 */
export function DistributionsWindow() {
  const win = useWindow();
  const { can } = useSession();
  const podeSimular = can('distribution.simulate');
  const { open } = win;
  // Função estável: a lista registra o Novo na barra de ferramentas a cada mudança dela.
  const novo = useMemo(() => (podeSimular ? () => open('distribution', 'nova') : undefined), [podeSimular, open]);

  return (
    <JanelaLista<DistributionRun>
      nome={['distribuição', 'distribuições']}
      rotulo="Distribuição de lucros"
      placeholder="Execução, regra ou competência"
      carregar={carregar}
      evento={DISTRIBUICOES_ALTERADAS}
      abrir={(id, sequencia) => win.open('distribution', id, sequencia)}
      rotuloLinha={(r) => `Abrir distribuição ${r.code}`}
      situacoes={[
        { valor: 'ABERTAS', rotulo: 'Simuladas e conferidas' },
        { valor: 'CONFIRMADA', rotulo: 'Confirmadas' },
        { valor: 'CANCELADA', rotulo: 'Canceladas' },
        { valor: 'TODAS', rotulo: 'Todas' },
      ]}
      novo={novo}
      selo={(r) => seloDistribuicao(r.status)}
      total={(linhas) => `Bruto distribuído: ${reais(linhas.reduce((t, r) => t + BigInt(r.grossCents), 0n).toString())}`}
      filtros={[
        { chave: 'regra', rotulo: 'Regra', testa: (r, v) => r.ruleName.toLowerCase().includes(v.toLowerCase()) },
        {
          chave: 'retencao',
          rotulo: 'Retenção',
          opcoes: [
            { valor: 'COM', rotulo: 'Com IRRF retido' },
            { valor: 'SEM', rotulo: 'Sem retenção' },
          ],
          testa: (r, v) => (v === 'COM' ? BigInt(r.withholdingCents) > 0n : BigInt(r.withholdingCents) === 0n),
        },
      ]}
      colunas={[
        { titulo: 'Execução', valor: (r) => r.code },
        { titulo: 'Competência', valor: (r) => competenciaDaApi(`${r.competence}-01`) },
        { titulo: 'Regra', valor: (r) => `${r.ruleCode} — ${r.ruleName}` },
        { titulo: 'Revisão', num: true, valor: (r) => numero(r.revision) },
        { titulo: 'Sócios', num: true, valor: (r) => numero(r.lines.length) },
        { titulo: 'Bruto', num: true, valor: (r) => reais(r.grossCents) },
        { titulo: 'IRRF', num: true, valor: (r) => reais(r.withholdingCents) },
        { titulo: 'Líquido', num: true, valor: (r) => reais(r.netCents) },
      ]}
    />
  );
}
