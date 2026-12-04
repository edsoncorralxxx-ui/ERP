import { api } from '../api/client';
import type { ProductionOrder } from '../api/types';
import { dataDaApi, decimalDaApi } from '../format';
import { useWindow } from '../windows/WindowContext';
import { JanelaLista, type Situacao } from './comum/JanelaLista';
import { seloOrdem } from './comum/Selos';

/** Avisado pela ficha da ordem depois de cada comando. */
export const ORDENS_ALTERADAS = 'renda:ordens-de-producao-alteradas';

/** Situação da lista pela chave da janela: `producao-orders/concluidas` abre nas concluídas. */
const SITUACOES: Record<string, string> = { concluidas: 'CONCLUIDA' };

const carregar = (padrao: string) => async (busca: string, situacao: Situacao) => {
  const q = new URLSearchParams({ status: situacao || padrao });
  if (busca) q.set('search', busca);
  return (await api.get<ProductionOrder[]>(`/api/v1/production-orders?${q.toString()}`)).data;
};

/**
 * Ordens de produção (menu Produção): a fabricação de cada equipamento vendido, com as datas previstas, o executor, as
 * etapas concluídas e as horas apontadas. Atrasada é calculada pelo término previsto, nunca gravada.
 */
export function ProductionOrdersWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const padrao = SITUACOES[recordKey] ?? 'ABERTAS';
  const situacoes = [
    { valor: padrao, rotulo: padrao === 'ABERTAS' ? 'Em aberto' : 'Concluídas' },
    ...[
      { valor: 'ABERTAS', rotulo: 'Em aberto' },
      { valor: 'PLANEJADA', rotulo: 'Planejadas' },
      { valor: 'LIBERADA', rotulo: 'Liberadas' },
      { valor: 'EM_PRODUCAO', rotulo: 'Em produção' },
      { valor: 'SUSPENSA', rotulo: 'Suspensas' },
      { valor: 'CONCLUIDA', rotulo: 'Concluídas' },
      { valor: 'CANCELADA', rotulo: 'Canceladas' },
      { valor: 'TODAS', rotulo: 'Todas' },
    ].filter((o) => o.valor !== padrao),
  ];
  return (
    <JanelaLista<ProductionOrder>
      nome={['ordem de produção', 'ordens de produção']}
      rotulo="Ordens de produção"
      placeholder="Ordem, equipamento, série, modelo, projeto ou cliente"
      carregar={carregar(padrao)}
      evento={ORDENS_ALTERADAS}
      abrir={(id, sequencia) => win.open('production-order', id, sequencia)}
      rotuloLinha={(o) => `Abrir ordem ${o.code}`}
      situacoes={situacoes}
      selo={(o) => seloOrdem(o)}
      total={(linhas) => `Horas apontadas: ${decimalDaApi(linhas.reduce((t, o) => t + Number(o.hours), 0).toFixed(2))}`}
      filtros={[
        {
          chave: 'executor',
          rotulo: 'Executor',
          opcoes: [
            { valor: 'PROPRIO', rotulo: 'Fabricação própria' },
            { valor: 'TERCEIRO', rotulo: 'Terceiro' },
          ],
          testa: (o, v) => o.executor === v,
        },
        { chave: 'cliente', rotulo: 'Cliente', testa: (o, v) => o.customerName.toLowerCase().includes(v.toLowerCase()) },
      ]}
      colunas={[
        { titulo: 'Ordem', valor: (o) => o.code },
        { titulo: 'Equipamento', valor: (o) => `${o.equipmentCode} — ${o.model}` },
        { titulo: 'Nº de série', valor: (o) => o.serialNumber ?? '' },
        { titulo: 'Cliente', valor: (o) => o.customerName },
        { titulo: 'Início previsto', valor: (o) => dataDaApi(o.plannedStart) },
        { titulo: 'Término previsto', valor: (o) => dataDaApi(o.plannedEnd) },
        { titulo: 'Etapas', num: true, valor: (o) => `${o.stepsDone} de ${o.stepsTotal}` },
        { titulo: 'Horas', num: true, valor: (o) => decimalDaApi(o.hours) },
      ]}
    />
  );
}
