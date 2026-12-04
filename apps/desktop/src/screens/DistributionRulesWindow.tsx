import { useMemo } from 'react';
import { api } from '../api/client';
import type { DistributionRule } from '../api/types';
import { dataDaApi, numero } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { JanelaLista, type Situacao } from './comum/JanelaLista';
import { BASE_DISTRIBUICAO } from './comum/Selos';

/** Avisado pela ficha da regra depois de gravar. */
export const REGRAS_ALTERADAS = 'renda:regras-de-distribuicao-alteradas';

const carregar = async (busca: string, situacao: Situacao) => {
  const q = new URLSearchParams({ includeInactive: String(situacao === 'TODOS') });
  const linhas = (await api.get<DistributionRule[]>(`/api/v1/distribution-rules?${q.toString()}`)).data;
  const t = busca.trim().toLowerCase();
  return t ? linhas.filter((r) => r.code.toLowerCase().includes(t) || r.name.toLowerCase().includes(t)) : linhas;
};

/**
 * Regras de distribuição (menu Contabilidade / Controladoria): quanto do lucro cabe a cada sócio e quanto fica de
 * reserva na empresa. Cada alteração cria uma revisão nova, válida de uma data em diante, e as anteriores ficam para a
 * conferência das competências já distribuídas.
 */
export function DistributionRulesWindow() {
  const win = useWindow();
  const { can } = useSession();
  const podeRevisar = can('distribution_rule.revise');
  const { open } = win;
  // Função estável: a lista registra o Novo na barra de ferramentas a cada mudança dela.
  const novo = useMemo(() => (podeRevisar ? () => open('distribution-rule', 'nova') : undefined), [podeRevisar, open]);

  return (
    <JanelaLista<DistributionRule>
      nome={['regra de distribuição', 'regras de distribuição']}
      rotulo="Regras de distribuição"
      placeholder="Regra ou nome"
      carregar={carregar}
      evento={REGRAS_ALTERADAS}
      abrir={(id, sequencia) => win.open('distribution-rule', id, sequencia)}
      rotuloLinha={(r) => `Abrir regra ${r.code}`}
      situacoes={[
        { valor: 'ATIVO', rotulo: 'Ativas' },
        { valor: 'TODOS', rotulo: 'Todas, com inativas' },
      ]}
      novo={novo}
      colunas={[
        { titulo: 'Regra', valor: (r) => r.code },
        { titulo: 'Nome', valor: (r) => r.name },
        { titulo: 'Base', valor: (r) => BASE_DISTRIBUICAO[r.base] },
        { titulo: 'Sócios', num: true, valor: (r) => numero(r.lines.length) },
        { titulo: 'Reserva', num: true, valor: (r) => (r.reservePercent == null ? '' : `${r.reservePercent}%`) },
        { titulo: 'Revisão', num: true, valor: (r) => (r.revision == null ? '' : numero(r.revision)) },
        { titulo: 'Em vigor desde', valor: (r) => dataDaApi(r.validFrom) },
        { titulo: 'Revisões', num: true, valor: (r) => numero(r.revisions) },
      ]}
    />
  );
}
