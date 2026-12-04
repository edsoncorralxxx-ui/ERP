import { api } from '../api/client';
import type { ServiceTicket } from '../api/types';
import { dataDaApi, decimalDaApi } from '../format';
import { useWindow } from '../windows/WindowContext';
import { JanelaLista, type Situacao } from './comum/JanelaLista';
import { CAUSA, GARANTIA, seloChamado, seloPrioridade } from './comum/Selos';

/** Avisado pela ficha do chamado depois de cada comando. */
export const CHAMADOS_ALTERADOS = 'renda:chamados-alterados';

/** A chave da janela escolhe a lista: corretivos, atrasados, todos (itens dos menus Manutenção e Pós-venda). */
const PRESETS: Record<string, { status: string; kind?: string; atrasados?: boolean; rotulo: string }> = {
  corretivos: { status: 'ABERTOS', kind: 'CORRETIVO', rotulo: 'Corretivos em aberto' },
  atrasados: { status: 'ABERTOS', atrasados: true, rotulo: 'Fora do prazo' },
  todos: { status: 'TODOS', rotulo: 'Todos' },
};

/**
 * Chamados de assistência (menus Pós-venda e Manutenção): o atendimento de cada equipamento, com a garantia avaliada
 * pelo aceite registrado, a prioridade e o prazo. Atrasado é calculado pelo prazo, nunca gravado.
 */
export function ServiceTicketsWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const preset = PRESETS[recordKey] ?? { status: 'ABERTOS', rotulo: 'Em aberto' };
  const situacoes = [
    { valor: preset.status, rotulo: preset.rotulo },
    ...[
      { valor: 'ABERTOS', rotulo: 'Em aberto' },
      { valor: 'ABERTO', rotulo: 'Aguardando atendimento' },
      { valor: 'EM_ATENDIMENTO', rotulo: 'Em atendimento' },
      { valor: 'ENCERRADO', rotulo: 'Encerrados' },
      { valor: 'CANCELADO', rotulo: 'Cancelados' },
      { valor: 'TODOS', rotulo: 'Todos' },
    ].filter((o) => o.valor !== preset.status),
  ];
  const carregar = async (busca: string, situacao: Situacao) => {
    const q = new URLSearchParams({ status: situacao || preset.status });
    if (preset.kind) q.set('kind', preset.kind);
    if (busca) q.set('search', busca);
    const linhas = (await api.get<ServiceTicket[]>(`/api/v1/service-tickets?${q.toString()}`)).data;
    return preset.atrasados ? linhas.filter((t) => t.late) : linhas;
  };
  return (
    <JanelaLista<ServiceTicket>
      nome={['chamado', 'chamados']}
      rotulo="Chamados de assistência"
      placeholder="Chamado, equipamento, série, sintoma ou cliente"
      carregar={carregar}
      evento={CHAMADOS_ALTERADOS}
      abrir={(id, sequencia) => win.open('service-ticket', id, sequencia)}
      rotuloLinha={(t) => `Abrir chamado ${t.code}`}
      situacoes={situacoes}
      selo={(t) => seloChamado(t)}
      total={(linhas) => `Horas de atendimento: ${decimalDaApi(linhas.reduce((s, t) => s + Number(t.hours), 0).toFixed(2))}`}
      filtros={[
        {
          chave: 'tipo',
          rotulo: 'Tipo',
          opcoes: [
            { valor: 'CORRETIVO', rotulo: 'Corretivo' },
            { valor: 'PREVENTIVO', rotulo: 'Preventivo' },
          ],
          testa: (t, v) => t.kind === v,
        },
        {
          chave: 'garantia',
          rotulo: 'Garantia',
          opcoes: Object.entries(GARANTIA).map(([valor, rotulo]) => ({ valor, rotulo })),
          testa: (t, v) => t.warranty === v,
        },
        { chave: 'cliente', rotulo: 'Cliente', testa: (t, v) => t.customerName.toLowerCase().includes(v.toLowerCase()) },
      ]}
      colunas={[
        { titulo: 'Chamado', valor: (t) => t.code },
        { titulo: 'Abertura', valor: (t) => dataDaApi(t.openedOn) },
        { titulo: 'Cliente', valor: (t) => t.customerName },
        { titulo: 'Equipamento', valor: (t) => `${t.equipmentCode} — ${t.model}` },
        { titulo: 'Sintoma', valor: (t) => t.symptom },
        { titulo: 'Prioridade', valor: (t) => seloPrioridade(t.priority) },
        { titulo: 'Prazo', valor: (t) => dataDaApi(t.dueDate) },
        { titulo: 'Causa', valor: (t) => (t.failureCode ? CAUSA[t.failureCode] : '') },
      ]}
    />
  );
}
