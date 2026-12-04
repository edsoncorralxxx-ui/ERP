import { api } from '../api/client';
import type { Installation } from '../api/types';
import { dataDaApi, decimalDaApi, reais } from '../format';
import { useWindow } from '../windows/WindowContext';
import { JanelaLista, type Situacao } from './comum/JanelaLista';
import { seloInstalacao } from './comum/Selos';

/** Avisado pela ficha da instalação depois de cada comando. */
export const INSTALACOES_ALTERADAS = 'renda:instalacoes-alteradas';

/** Situação da lista pela chave da janela (itens do menu Instalações). */
const SITUACOES: Record<string, string> = { andamento: 'EM_ANDAMENTO', aceite: 'CONCLUIDA', aceitas: 'ACEITA' };
const ROTULOS: Record<string, string> = {
  EM_ANDAMENTO: 'Em instalação', CONCLUIDA: 'Aguardando aceite', ACEITA: 'Aceitas', ABERTAS: 'Em aberto',
};

const carregar = (padrao: string) => async (busca: string, situacao: Situacao) => {
  const q = new URLSearchParams({ status: situacao || padrao });
  if (busca) q.set('search', busca);
  return (await api.get<Installation[]>(`/api/v1/installations?${q.toString()}`)).data;
};

/**
 * Instalações (menu Instalações): a entrega técnica de cada equipamento na planta do cliente, com as datas previstas, a
 * equipe, as horas, as despesas e as pendências. O aceite do cliente inicia a garantia (PD-015).
 */
export function InstallationsWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const padrao = SITUACOES[recordKey] ?? 'ABERTAS';
  const situacoes = [
    { valor: padrao, rotulo: ROTULOS[padrao] ?? padrao },
    ...[
      { valor: 'ABERTAS', rotulo: 'Em aberto' },
      { valor: 'PROGRAMADA', rotulo: 'Programadas' },
      { valor: 'EM_ANDAMENTO', rotulo: 'Em instalação' },
      { valor: 'CONCLUIDA', rotulo: 'Aguardando aceite' },
      { valor: 'ACEITA', rotulo: 'Aceitas' },
      { valor: 'CANCELADA', rotulo: 'Canceladas' },
      { valor: 'TODAS', rotulo: 'Todas' },
    ].filter((o) => o.valor !== padrao),
  ];
  return (
    <JanelaLista<Installation>
      nome={['instalação', 'instalações']}
      rotulo="Instalações"
      placeholder="Instalação, equipamento, série, equipe, projeto ou cliente"
      carregar={carregar(padrao)}
      evento={INSTALACOES_ALTERADAS}
      abrir={(id, sequencia) => win.open('installation', id, sequencia)}
      rotuloLinha={(i) => `Abrir instalação ${i.code}`}
      situacoes={situacoes}
      selo={(i) => seloInstalacao(i)}
      total={(linhas) => `Despesas: ${reais(linhas.reduce((t, i) => t + BigInt(i.expenseCents), 0n).toString())}`}
      filtros={[
        { chave: 'cliente', rotulo: 'Cliente', testa: (i, v) => i.customerName.toLowerCase().includes(v.toLowerCase()) },
        {
          chave: 'pendencias',
          rotulo: 'Pendências',
          opcoes: [
            { valor: 'ABERTAS', rotulo: 'Com pendência aberta' },
            { valor: 'SEM', rotulo: 'Sem pendência aberta' },
          ],
          testa: (i, v) => (v === 'ABERTAS' ? i.openPending > 0 : i.openPending === 0),
        },
      ]}
      colunas={[
        { titulo: 'Instalação', valor: (i) => i.code },
        { titulo: 'Equipamento', valor: (i) => `${i.equipmentCode} — ${i.model}` },
        { titulo: 'Cliente', valor: (i) => i.customerName },
        { titulo: 'Cidade / UF', valor: (i) => i.city ?? i.unitName },
        { titulo: 'Início previsto', valor: (i) => dataDaApi(i.plannedStart) },
        { titulo: 'Aceite', valor: (i) => dataDaApi(i.acceptedOn) },
        { titulo: 'Horas', num: true, valor: (i) => decimalDaApi(i.hours) },
        { titulo: 'Pendências', num: true, valor: (i) => (i.pendingTotal === 0 ? '' : `${i.openPending} de ${i.pendingTotal}`) },
      ]}
    />
  );
}
