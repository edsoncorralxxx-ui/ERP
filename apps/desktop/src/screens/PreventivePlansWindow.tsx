import { useMemo, useState } from 'react';
import { api, type ApiError } from '../api/client';
import type { PreventivePlan } from '../api/types';
import { dataDaApi, numero } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { JanelaLista, type Situacao } from './comum/JanelaLista';
import { CHAMADOS_ALTERADOS } from './ServiceTicketsWindow';

/** Avisado pela ficha do plano depois de gravar. */
export const PLANOS_ALTERADOS = 'renda:planos-de-manutencao-alterados';

const carregar = async (busca: string, situacao: Situacao) => {
  const q = new URLSearchParams({ includeInactive: String(situacao === 'TODOS') });
  if (busca) q.set('search', busca);
  return (await api.get<PreventivePlan[]>(`/api/v1/preventive-plans?${q.toString()}`)).data;
};

/**
 * Manutenções preventivas (menu Manutenção): o plano de cada equipamento, com a periodicidade e a próxima data. Gerar
 * chamados abre um chamado preventivo para cada plano que vence em até 30 dias; a chave (plano, revisão, data) impede
 * duplicar, então gerar de novo não cria outro chamado.
 */
export function PreventivePlansWindow() {
  const win = useWindow();
  const { can } = useSession();
  const [gerando, setGerando] = useState(false);
  // Função estável: a lista registra o Novo na barra de ferramentas a cada mudança dela.
  const podeCriar = can('preventive_plan.revise');
  const { open } = win;
  const novo = useMemo(() => (podeCriar ? () => open('preventive-plan', 'novo') : undefined), [podeCriar, open]);

  const gerar = async () => {
    setGerando(true);
    try {
      const r = await api.post<{ created: { code: string }[]; alreadyOpen: number }>('/api/v1/preventive-plans/generation', {});
      const n = r.data.created.length;
      const abertos = r.data.alreadyOpen;
      win.notify({
        tone: n > 0 ? 'sucesso' : 'info',
        text:
          n === 0
            ? `Nenhum chamado novo: ${abertos === 0 ? 'nenhuma preventiva vence nos próximos 30 dias' : `${abertos} ${abertos === 1 ? 'plano já tem chamado aberto' : 'planos já têm chamado aberto'}`}`
            : `${n === 1 ? `Chamado ${r.data.created[0].code} aberto` : `${numero(n)} chamados preventivos abertos`} para as preventivas dos próximos 30 dias`,
      });
      window.dispatchEvent(new Event(PLANOS_ALTERADOS));
      window.dispatchEvent(new Event(CHAMADOS_ALTERADOS));
    } catch (e) {
      const x = e as ApiError;
      win.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    } finally {
      setGerando(false);
    }
  };

  return (
    <JanelaLista<PreventivePlan>
      nome={['plano de manutenção', 'planos de manutenção']}
      rotulo="Manutenções preventivas"
      placeholder="Plano, descrição, equipamento, série ou cliente"
      carregar={carregar}
      evento={PLANOS_ALTERADOS}
      eventos={[CHAMADOS_ALTERADOS]}
      abrir={(id, sequencia) => win.open('preventive-plan', id, sequencia)}
      rotuloLinha={(p) => `Abrir plano ${p.code}`}
      situacoes={[
        { valor: 'ATIVO', rotulo: 'Ativos' },
        { valor: 'TODOS', rotulo: 'Todos, com inativos' },
      ]}
      novo={novo}
      selo={(p) =>
        p.status === 'INATIVO' ? (
          <span className="rp-badge rp-badge--cancelado">Inativo</span>
        ) : p.openTicketCode ? (
          <span className="rp-badge rp-badge--pendente">Chamado aberto</span>
        ) : p.overdue ? (
          <span className="rp-badge rp-badge--cancelado">Vencida</span>
        ) : (
          <span className="rp-badge rp-badge--aprovado">Em dia</span>
        )
      }
      acoes={
        can('preventive_plan.generate') ? (
          <button type="button" className="rp-btn" disabled={gerando} onClick={() => void gerar()}>
            <span>
              <u>G</u>erar chamados
            </span>
          </button>
        ) : undefined
      }
      filtros={[
        { chave: 'cliente', rotulo: 'Cliente', testa: (p, v) => p.customerName.toLowerCase().includes(v.toLowerCase()) },
        {
          chave: 'vencimento',
          rotulo: 'Vencimento',
          opcoes: [
            { valor: 'VENCIDAS', rotulo: 'Vencidas' },
            { valor: 'ABERTO', rotulo: 'Com chamado aberto' },
          ],
          testa: (p, v) => (v === 'VENCIDAS' ? p.overdue : !!p.openTicketCode),
        },
      ]}
      colunas={[
        { titulo: 'Plano', valor: (p) => p.code },
        { titulo: 'Equipamento', valor: (p) => `${p.equipmentCode} — ${p.model}` },
        { titulo: 'Cliente', valor: (p) => p.customerName },
        { titulo: 'Plano de manutenção', valor: (p) => p.description },
        { titulo: 'Periodicidade', num: true, valor: (p) => `${numero(p.intervalDays)} dias` },
        { titulo: 'Última', valor: (p) => dataDaApi(p.lastDone) },
        { titulo: 'Próxima', valor: (p) => dataDaApi(p.nextDue) },
        { titulo: 'Revisão', num: true, valor: (p) => numero(p.revision) },
      ]}
    />
  );
}
