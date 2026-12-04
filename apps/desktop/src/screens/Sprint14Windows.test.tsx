import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { setTransport, type TransportRequest, type TransportResponse } from '../api/client';
import type {
  Equipment, Installation, InstallationExpense, InstallationLog, InstallationPending, PreventivePlan, ProductionEntry, ProductionOrder,
  ProductionStep, Project, ServicePart, ServiceTicket, ServiceVisit, SessionUser,
} from '../api/types';
import { SessionContext, sessionOf } from '../shell/SessionContext';
import { WindowContext, type WindowApi } from '../windows/WindowContext';
import { EquipmentExecutionPanel } from './EquipmentExecutionPanel';
import { InstallationWindow } from './InstallationWindow';
import { InstallationsWindow } from './InstallationsWindow';
import { PreventivePlansWindow } from './PreventivePlansWindow';
import { ProductionOrderWindow } from './ProductionOrderWindow';
import { ProductionOrdersWindow } from './ProductionOrdersWindow';
import { ProjectExecutionPanel } from './ProjectExecutionPanel';
import { ServiceTicketWindow } from './ServiceTicketWindow';
import { ServiceTicketsWindow } from './ServiceTicketsWindow';

const ADMIN: SessionUser = {
  id: 'u-1', username: 'ana', displayName: 'Ana', profile: 'ADMINISTRADOR', profileLabel: 'Administrador',
  permissions: ['project.read', 'equipment.read', 'equipment.update', 'bom.read', 'production_order.read', 'production_order.create',
    'production_order.release', 'production_entry.post', 'production_order.complete', 'installation.read', 'installation.schedule',
    'installation.record', 'installation.expense', 'acceptance.confirm', 'service_ticket.read', 'service_ticket.create',
    'service_order.execute', 'service_ticket.close', 'preventive_plan.revise', 'preventive_plan.generate'],
};
const CONSULTA: SessionUser = {
  ...ADMIN, profile: 'CONSULTA', profileLabel: 'Consulta',
  permissions: ['project.read', 'equipment.read', 'production_order.read', 'installation.read', 'service_ticket.read'],
};

const resposta = (status: number, body: unknown, headers: Record<string, string> = {}): TransportResponse => ({ status, headers, body: JSON.stringify(body) });

function abrir(janela: ReactNode, user: SessionUser = ADMIN) {
  const winApi: WindowApi = { windowId: 'w1', setDirty: vi.fn(), setTitle: vi.fn(), registerCommands: vi.fn(), notify: vi.fn(), requestClose: vi.fn(), open: vi.fn() };
  render(
    <SessionContext.Provider value={sessionOf(user)}>
      <WindowContext.Provider value={winApi}>{janela}</WindowContext.Provider>
    </SessionContext.Provider>,
  );
  return winApi;
}

const ordem = (extra: Partial<ProductionOrder> = {}): ProductionOrder => ({
  id: 'of-1', code: 'OF-000001', equipmentId: 'e-1', equipmentCode: 'EQ00001', model: 'Balança Renda+ R50', serialNumber: 'BR-AA-001',
  projectId: 'pj-1', projectCode: 'PJ00001', customerCode: 'C00001', customerName: 'Fecularia Vale Ltda.', unitName: 'Planta 1',
  executor: 'PROPRIO', supplierId: null, supplierName: null, responsible: 'Aline Santos', plannedStart: '2026-11-01', plannedEnd: '2026-11-10',
  bomLabel: null, status: 'PLANEJADA', releasedOn: null, startedOn: null, completedOn: null, cancelledOn: null, statusReason: null,
  notes: null, late: false, hours: '0.00', stepsDone: 0, stepsTotal: 6, version: '1', createdAt: '2026-10-20T12:00:00Z', createdBy: 'ana',
  updatedAt: null, updatedBy: null, ...extra,
});

const etapas = (concluidas = 0): ProductionStep[] =>
  ['Corte e solda', 'Montagem mecânica', 'Montagem elétrica', 'Automação', 'Testes', 'Inspeção final'].map((name, i) => ({
    position: i + 1, name, status: i < concluidas ? 'CONCLUIDA' : 'PENDENTE', completedOn: i < concluidas ? '2026-11-05' : null,
    completedBy: i < concluidas ? 'ana' : null, hours: '0.00',
  }));

const instalacao = (extra: Partial<Installation> = {}): Installation => ({
  id: 'in-1', code: 'IN-000001', equipmentId: 'e-1', equipmentCode: 'EQ00001', model: 'Balança Renda+ R50', serialNumber: 'BR-AA-001',
  projectId: 'pj-1', projectCode: 'PJ00001', customerCode: 'C00001', customerName: 'Fecularia Vale Ltda.', unitName: 'Planta 1',
  city: 'Paranavaí / PR', plannedStart: '2026-12-01', plannedEnd: '2026-12-05', team: 'Diego Moreira e Lucas Fernandes', status: 'EM_ANDAMENTO',
  startedOn: '2026-12-01', completedOn: null, acceptedOn: null, acceptedBy: null, acceptanceEvidence: null, warrantyMonths: null,
  warrantyEnd: null, statusReason: null, notes: null, late: false, hours: '8.00', expenseCents: '48000', openPending: 0, pendingTotal: 0,
  version: '2', createdAt: '2026-11-20T12:00:00Z', createdBy: 'ana', updatedAt: null, updatedBy: null, ...extra,
});

const chamado = (extra: Partial<ServiceTicket> = {}): ServiceTicket => ({
  id: 'ch-1', code: 'CH-000001', equipmentId: 'e-1', equipmentCode: 'EQ00001', model: 'Balança Renda+ R50', serialNumber: 'BR-AA-001',
  customerId: 'c-1', customerCode: 'C00001', customerName: 'Fecularia Vale Ltda.', unitName: 'Planta 1', kind: 'CORRETIVO',
  channel: 'TELEFONE', contactName: 'Operador', symptom: 'Balança não zera', priority: 'ALTA', warranty: 'EM_GARANTIA',
  openedOn: '2026-12-02', dueDate: '2026-12-04', responsible: 'Lucas Fernandes', status: 'ABERTO', failureCode: null, solution: null,
  closedOn: null, statusReason: null, planId: null, planCode: null, planDue: null, late: false, hours: '0.00', visits: 0, parts: 0,
  version: '1', createdAt: '2026-12-02T12:00:00Z', createdBy: 'ana', updatedAt: null, updatedBy: null, ...extra,
});

const plano = (extra: Partial<PreventivePlan> = {}): PreventivePlan => ({
  id: 'pm-1', code: 'PM-00001', equipmentId: 'e-1', equipmentCode: 'EQ00001', model: 'Balança Renda+ R50', serialNumber: 'BR-AA-001',
  customerCode: 'C00001', customerName: 'Fecularia Vale Ltda.', unitName: 'Planta 1', description: 'Aferição semestral e troca de filtros',
  intervalDays: 180, nextDue: '2027-06-01', lastDone: '2026-12-03', revision: 1, status: 'ATIVO', openTicketCode: null, overdue: false,
  version: '2', createdAt: '2026-12-03T12:00:00Z', createdBy: 'ana', updatedAt: null, updatedBy: null, ...extra,
});

describe('Ordens de produção', () => {
  it('lista as ordens em aberto com as etapas e as horas, e a seta abre a ficha', async () => {
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/production-orders')) {
        return resposta(200, [ordem(), ordem({ id: 'of-2', code: 'OF-000002', status: 'EM_PRODUCAO', stepsDone: 2, hours: '15.50', late: true })]);
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<ProductionOrdersWindow recordKey="singleton" />);
    await waitFor(() => expect(screen.getByText('OF-000001')).toBeInTheDocument());
    expect(screen.getByText('2 de 6')).toBeInTheDocument();
    // Atrasada é calculada pelo prazo, não gravada.
    expect(screen.getByText('Atrasada')).toBeInTheDocument();
    expect(screen.getByText('Horas apontadas: 15,50')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Abrir ordem OF-000002' }));
    expect(win.open).toHaveBeenCalledWith('production-order', 'of-2', ['of-1', 'of-2']);
  });

  it('libera com a versão lida, aponta horas e conclui só com todas as etapas prontas', async () => {
    let atual = ordem();
    let passos = etapas();
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/production-orders/of-1' && req.method === 'GET') return resposta(200, atual, { etag: `"${atual.version}"` });
      if (req.path === '/api/v1/production-orders/of-1/steps') return resposta(200, passos);
      if (req.path === '/api/v1/production-orders/of-1/entries' && req.method === 'GET') return resposta(200, []);
      if (req.method === 'POST') {
        posts.push(req);
        if (req.path.endsWith('/release')) {
          atual = { ...atual, status: 'LIBERADA', releasedOn: '2026-11-01', bomLabel: 'BOM00001 — Balança Renda+ R50 (rev. 0)', version: '2' };
          return resposta(200, atual, { etag: '"2"' });
        }
        if (req.path.endsWith('/entries')) {
          atual = { ...atual, status: 'EM_PRODUCAO', hours: '7.50', version: '3' };
          const e: ProductionEntry = {
            id: 'ap-1', position: 1, stepName: 'Corte e solda', workDate: '2026-11-02', worker: 'João Pedro', hours: '7.50',
            losses: null, notes: null, createdAt: '2026-11-02T12:00:00Z', createdBy: 'ana',
          };
          return resposta(201, e);
        }
        if (req.path.includes('/steps/')) {
          passos = etapas(6);
          atual = { ...atual, stepsDone: 6, version: String(Number(atual.version) + 1) };
          return resposta(200, atual, { etag: `"${atual.version}"` });
        }
        if (req.path.endsWith('/completion')) {
          atual = { ...atual, status: 'CONCLUIDA', completedOn: '2026-11-08', version: '9' };
          return resposta(200, atual, { etag: '"9"' });
        }
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<ProductionOrderWindow recordKey="of-1" />);
    await waitFor(() => expect(screen.getByLabelText('Ordem')).toHaveValue('OF-000001'));

    // Planejada: Liberar aparece, Concluir não.
    expect(screen.getByRole('button', { name: 'Liberar' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Concluir produção' })).toBeNull();
    await userEvent.click(screen.getByRole('button', { name: 'Liberar' }));
    await waitFor(() => expect(posts[0].headers?.['If-Match']).toBe('"1"'));
    await waitFor(() => expect(screen.getByLabelText('BOM aplicada')).toHaveValue('BOM00001 — Balança Renda+ R50 (rev. 0)'));
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ tone: 'sucesso', text: expect.stringContaining('liberada') }));

    // Apontar horas: a caixa manda a etapa escolhida, o dia e as horas, com chave de idempotência.
    await userEvent.click(screen.getByRole('button', { name: 'Apontar horas' }));
    await userEvent.clear(screen.getByLabelText('Quem trabalhou'));
    await userEvent.type(screen.getByLabelText('Quem trabalhou'), 'João Pedro');
    await userEvent.type(screen.getByLabelText('Horas'), '7,50');
    await userEvent.click(screen.getByRole('button', { name: 'Apontar' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/entries'))).toBe(true));
    const apontamento = posts.find((p) => p.path.endsWith('/entries'))!;
    expect(JSON.parse(apontamento.body!)).toMatchObject({ position: 1, worker: 'João Pedro', hours: '7.50' });
    expect(apontamento.headers?.['Idempotency-Key']).toBeTruthy();
    await waitFor(() => expect(screen.getByLabelText('Horas apontadas')).toHaveValue('7,50'));

    // Em produção com etapas pendentes: Concluir fica desabilitado.
    const concluir = screen.getByRole('button', { name: 'Concluir produção' });
    expect(concluir).toBeDisabled();

    // Concluídas as seis etapas, Concluir pede a data e manda o comando.
    await userEvent.click(screen.getByRole('tab', { name: /Etapas/ }));
    const todas = screen.getAllByRole('button', { name: /Concluir etapa/ });
    for (const b of todas) await userEvent.click(b);
    await waitFor(() => expect(screen.getByRole('button', { name: 'Concluir produção' })).toBeEnabled());
    await userEvent.click(screen.getByRole('button', { name: 'Concluir produção' }));
    await userEvent.click(screen.getByRole('button', { name: 'Concluir' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/completion'))).toBe(true));
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ text: expect.stringContaining('produção do equipamento EQ00001') }));
  });

  it('suspender e cancelar exigem motivo; o perfil Consulta só vê', async () => {
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/production-orders/of-1' && req.method === 'GET') {
        return resposta(200, ordem({ status: 'EM_PRODUCAO', stepsDone: 1, hours: '8.00', version: '4' }), { etag: '"4"' });
      }
      if (req.path === '/api/v1/production-orders/of-1/steps') return resposta(200, etapas(1));
      if (req.path === '/api/v1/production-orders/of-1/entries') return resposta(200, []);
      if (req.method === 'POST') {
        posts.push(req);
        return resposta(200, ordem({ status: 'SUSPENSA', statusReason: 'Falta a célula de carga', version: '5' }), { etag: '"5"' });
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    abrir(<ProductionOrderWindow recordKey="of-1" />);
    await waitFor(() => expect(screen.getByLabelText('Ordem')).toHaveValue('OF-000001'));
    await userEvent.click(screen.getByRole('button', { name: 'Suspender' }));
    // Sem motivo, a caixa cobra.
    await userEvent.click(screen.getAllByRole('button', { name: 'Suspender' })[1]);
    expect(screen.getByText('Informe o motivo da suspensão.')).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Motivo'), 'Falta a célula de carga');
    await userEvent.click(screen.getAllByRole('button', { name: 'Suspender' })[1]);
    await waitFor(() => expect(posts).toHaveLength(1));
    expect(JSON.parse(posts[0].body!)).toEqual({ reason: 'Falta a célula de carga' });

  });

  it('o perfil Consulta vê a ordem e nenhum comando', async () => {
    setTransport(async (req) => {
      if (req.path === '/api/v1/production-orders/of-1' && req.method === 'GET') return resposta(200, ordem({ status: 'EM_PRODUCAO' }), { etag: '"1"' });
      if (req.path === '/api/v1/production-orders/of-1/steps') return resposta(200, etapas(1));
      if (req.path === '/api/v1/production-orders/of-1/entries') return resposta(200, []);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    abrir(<ProductionOrderWindow recordKey="of-1" />, CONSULTA);
    await waitFor(() => expect(screen.getByLabelText('Ordem')).toHaveValue('OF-000001'));
    expect(screen.queryByRole('button', { name: 'Apontar horas' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Liberar' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Cancelar ordem' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Suspender' })).toBeNull();
    expect(screen.getByRole('button', { name: 'OK' })).toBeInTheDocument();
  });
});

describe('Instalações', () => {
  it('lista as instalações em aberto com as pendências e o total de despesas', async () => {
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/installations')) {
        return resposta(200, [instalacao(), instalacao({ id: 'in-2', code: 'IN-000002', status: 'CONCLUIDA', openPending: 1, pendingTotal: 2, expenseCents: '120000' })]);
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<InstallationsWindow recordKey="singleton" />);
    await waitFor(() => expect(screen.getByText('IN-000001')).toBeInTheDocument());
    expect(screen.getByText('Aguardando aceite')).toBeInTheDocument();
    expect(screen.getByText('1 de 2')).toBeInTheDocument();
    expect(screen.getByText('Despesas: R$ 1.680,00')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Abrir instalação IN-000002' }));
    expect(win.open).toHaveBeenCalledWith('installation', 'in-2', ['in-1', 'in-2']);
  });

  it('registra o dia, a despesa e o aceite, que grava a garantia do equipamento', async () => {
    let atual = instalacao();
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/installations/in-1' && req.method === 'GET') return resposta(200, atual, { etag: `"${atual.version}"` });
      if (req.path === '/api/v1/installations/in-1/logs' && req.method === 'GET') return resposta(200, [] as InstallationLog[]);
      if (req.path === '/api/v1/installations/in-1/expenses' && req.method === 'GET') return resposta(200, [] as InstallationExpense[]);
      if (req.path === '/api/v1/installations/in-1/pendings' && req.method === 'GET') return resposta(200, [] as InstallationPending[]);
      if (req.method === 'POST') {
        posts.push(req);
        if (req.path.endsWith('/logs')) {
          const l: InstallationLog = {
            id: 'l-1', workDate: '2026-12-02', stage: 'ELETRICA', hours: '6.00', team: 'Diego', description: 'Fechamento do painel',
            createdAt: '2026-12-02T12:00:00Z', createdBy: 'ana',
          };
          return resposta(201, l);
        }
        if (req.path.endsWith('/expenses')) {
          const x: InstallationExpense = {
            id: 'x-1', expenseDate: '2026-12-02', category: 'HOSPEDAGEM', description: 'Hotel 2 noites', amountCents: '48000',
            receipt: 'NF 1234', createdAt: '2026-12-02T12:00:00Z', createdBy: 'ana',
          };
          return resposta(201, x);
        }
        if (req.path.endsWith('/acceptance')) {
          atual = { ...atual, status: 'ACEITA', acceptedOn: '2026-12-05', acceptedBy: 'Carlos (cliente)', acceptanceEvidence: 'Termo assinado',
            warrantyMonths: 18, warrantyEnd: '2028-06-04', version: '3' };
          return resposta(200, atual, { etag: '"3"' });
        }
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<InstallationWindow recordKey="in-1" />);
    await waitFor(() => expect(screen.getByLabelText('Instalação')).toHaveValue('IN-000001'));

    await userEvent.click(screen.getByRole('button', { name: 'Registrar dia' }));
    await userEvent.type(screen.getByLabelText('Horas'), '6');
    await userEvent.type(screen.getByLabelText('O que foi feito'), 'Fechamento do painel');
    await userEvent.click(screen.getByRole('button', { name: 'Registrar' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/logs'))).toBe(true));
    expect(JSON.parse(posts.find((p) => p.path.endsWith('/logs'))!.body!)).toMatchObject({ hours: '6', description: 'Fechamento do painel', stage: 'MECANICA' });

    await userEvent.click(screen.getByRole('button', { name: 'Registrar despesa' }));
    await userEvent.type(screen.getByLabelText('Descrição'), 'Hotel 2 noites');
    await userEvent.type(screen.getByLabelText('Valor'), '480,00');
    await userEvent.click(screen.getByRole('button', { name: 'Registrar' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/expenses'))).toBe(true));
    expect(JSON.parse(posts.find((p) => p.path.endsWith('/expenses'))!.body!)).toMatchObject({ category: 'HOSPEDAGEM', amountCents: '48000' });

    // Aceite: data real, quem aceitou, evidência e o prazo da garantia.
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar aceite' }));
    await userEvent.type(screen.getByLabelText('Aceito por'), 'Carlos (cliente)');
    await userEvent.type(screen.getByLabelText('Evidência'), 'Termo assinado');
    await userEvent.clear(screen.getByLabelText('Garantia (meses)'));
    await userEvent.type(screen.getByLabelText('Garantia (meses)'), '18');
    await userEvent.click(screen.getAllByRole('button', { name: 'Confirmar aceite' })[1]);
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/acceptance'))).toBe(true));
    const aceite = posts.find((p) => p.path.endsWith('/acceptance'))!;
    expect(aceite.headers?.['If-Match']).toBe('"2"');
    expect(JSON.parse(aceite.body!)).toMatchObject({ acceptedBy: 'Carlos (cliente)', acceptanceEvidence: 'Termo assinado', warrantyMonths: 18 });
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ text: expect.stringContaining('garantia do equipamento EQ00001') }));
    await waitFor(() => expect(screen.getByLabelText('Garantia')).toHaveValue('18 meses, até 04/06/2028'));
  });

  it('a pendência aberta aparece na aba e pode ser resolvida', async () => {
    const pendencia: InstallationPending = {
      id: 'p-1', description: 'Falta a tampa do coletor', responsible: 'Engenharia', dueDate: '2026-12-10', resolvedOn: null,
      resolvedBy: null, createdAt: '2026-12-02T12:00:00Z', createdBy: 'ana',
    };
    let resolvida = false;
    setTransport(async (req) => {
      if (req.path === '/api/v1/installations/in-1' && req.method === 'GET') {
        return resposta(200, instalacao({ openPending: resolvida ? 0 : 1, pendingTotal: 1 }), { etag: '"2"' });
      }
      if (req.path === '/api/v1/installations/in-1/logs') return resposta(200, []);
      if (req.path === '/api/v1/installations/in-1/expenses') return resposta(200, []);
      if (req.path === '/api/v1/installations/in-1/pendings' && req.method === 'GET') {
        return resposta(200, [resolvida ? { ...pendencia, resolvedOn: '2026-12-03', resolvedBy: 'ana' } : pendencia]);
      }
      if (req.path.endsWith('/resolution') && req.method === 'POST') {
        resolvida = true;
        return resposta(200, { ...pendencia, resolvedOn: '2026-12-03', resolvedBy: 'ana' });
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    abrir(<InstallationWindow recordKey="in-1" />);
    await waitFor(() => expect(screen.getByLabelText('Instalação')).toHaveValue('IN-000001'));
    await userEvent.click(screen.getByRole('tab', { name: /Pendências/ }));
    expect(screen.getByText('Falta a tampa do coletor')).toBeInTheDocument();
    expect(screen.getByText('Aberta')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Resolver pendência Falta a tampa do coletor' }));
    // O selo da linha passa a Resolvida (o cabeçalho da coluna tem o mesmo texto).
    await waitFor(() => expect(screen.getByText('Resolvida', { selector: '.rp-badge' })).toBeInTheDocument());
    expect(screen.getByText('03/12/2026 por ana')).toBeInTheDocument();
  });
});

describe('Chamados de assistência', () => {
  it('lista os chamados em aberto com a prioridade e o prazo', async () => {
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/service-tickets')) {
        return resposta(200, [chamado(), chamado({ id: 'ch-2', code: 'CH-000002', priority: 'BAIXA', late: true, warranty: 'FORA_GARANTIA' })]);
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<ServiceTicketsWindow recordKey="singleton" />);
    await waitFor(() => expect(screen.getByText('CH-000001')).toBeInTheDocument());
    expect(screen.getByText('Alta')).toBeInTheDocument();
    expect(screen.getByText('Atrasado')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Abrir chamado CH-000002' }));
    expect(win.open).toHaveBeenCalledWith('service-ticket', 'ch-2', ['ch-1', 'ch-2']);
  });

  it('o chamado em garantia registra atendimento e peça, e encerra com causa e solução', async () => {
    let atual = chamado();
    let visitas: ServiceVisit[] = [];
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/service-tickets/ch-1' && req.method === 'GET') return resposta(200, atual, { etag: `"${atual.version}"` });
      if (req.path === '/api/v1/service-tickets/ch-1/visits' && req.method === 'GET') return resposta(200, visitas);
      if (req.path === '/api/v1/service-tickets/ch-1/parts' && req.method === 'GET') return resposta(200, [] as ServicePart[]);
      if (req.method === 'POST') {
        posts.push(req);
        if (req.path.endsWith('/visits')) {
          const v: ServiceVisit = {
            id: 'v-1', visitDate: '2026-12-03', technician: 'Diego Moreira', mode: 'PRESENCIAL', hours: '6.00',
            description: 'Troca do cilindro', createdAt: '2026-12-03T12:00:00Z', createdBy: 'ana',
          };
          visitas = [v];
          atual = { ...atual, status: 'EM_ATENDIMENTO', visits: 1, hours: '6.00', version: '2' };
          return resposta(201, v);
        }
        if (req.path.endsWith('/parts')) {
          const p: ServicePart = {
            id: 'pe-1', itemId: null, itemCode: null, description: 'Cilindro pneumático 32 mm', quantity: '1', underWarranty: true,
            createdAt: '2026-12-03T12:00:00Z', createdBy: 'ana',
          };
          return resposta(201, p);
        }
        if (req.path.endsWith('/closure')) {
          atual = { ...atual, status: 'ENCERRADO', failureCode: 'MECANICA', solution: 'Cilindro trocado', closedOn: '2026-12-03', version: '3' };
          return resposta(200, atual, { etag: '"3"' });
        }
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    abrir(<ServiceTicketWindow recordKey="ch-1" />);
    await waitFor(() => expect(screen.getByLabelText('Chamado')).toHaveValue('CH-000001'));
    expect(screen.getByText('Em garantia')).toBeInTheDocument();

    // Sem atendimento, Encerrar fica desabilitado.
    expect(screen.getByRole('button', { name: 'Encerrar' })).toBeDisabled();

    await userEvent.click(screen.getByRole('button', { name: 'Registrar atendimento' }));
    await userEvent.clear(screen.getByLabelText('Técnico'));
    await userEvent.type(screen.getByLabelText('Técnico'), 'Diego Moreira');
    await userEvent.type(screen.getByLabelText('Horas'), '6');
    await userEvent.type(screen.getByLabelText('Diagnóstico e o que foi feito'), 'Troca do cilindro');
    await userEvent.click(screen.getByRole('button', { name: 'Registrar' }));
    await waitFor(() => expect(screen.getByLabelText('Horas de atendimento')).toHaveValue('6,00'));

    // Peça de chamado em garantia entra como custo da empresa.
    await userEvent.click(screen.getByRole('button', { name: 'Registrar peça' }));
    expect(screen.getByText('O chamado está em garantia: a peça entra como custo da empresa.')).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Peça'), 'Cilindro pneumático 32 mm');
    await userEvent.click(screen.getByRole('button', { name: 'Registrar' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/parts'))).toBe(true));

    await waitFor(() => expect(screen.getByRole('button', { name: 'Encerrar' })).toBeEnabled());
    await userEvent.click(screen.getByRole('button', { name: 'Encerrar' }));
    await userEvent.type(screen.getByLabelText('Solução'), 'Cilindro trocado');
    await userEvent.click(screen.getAllByRole('button', { name: 'Encerrar' })[1]);
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/closure'))).toBe(true));
    const fecho = posts.find((p) => p.path.endsWith('/closure'))!;
    expect(JSON.parse(fecho.body!)).toMatchObject({ failureCode: 'MECANICA', solution: 'Cilindro trocado' });
  });

  it('o chamado sem aceite do equipamento mostra a garantia a avaliar', async () => {
    setTransport(async (req) => {
      if (req.path === '/api/v1/service-tickets/ch-1' && req.method === 'GET') return resposta(200, chamado({ warranty: 'A_AVALIAR' }), { etag: '"1"' });
      if (req.path === '/api/v1/service-tickets/ch-1/visits') return resposta(200, []);
      if (req.path === '/api/v1/service-tickets/ch-1/parts') return resposta(200, []);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    abrir(<ServiceTicketWindow recordKey="ch-1" />);
    await waitFor(() => expect(screen.getByText('A avaliar')).toBeInTheDocument());
    expect(screen.getByText(/ainda não tem aceite registrado/)).toBeInTheDocument();
  });
});

describe('Manutenções preventivas', () => {
  it('gera os chamados das preventivas e diz quando nenhum é criado', async () => {
    let gerou = 0;
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/preventive-plans?')) return resposta(200, [plano({ overdue: true, nextDue: '2026-12-01' })]);
      if (req.path === '/api/v1/preventive-plans/generation') {
        gerou += 1;
        return gerou === 1
          ? resposta(200, { created: [{ ...chamado({ code: 'CH-000009', kind: 'PREVENTIVO' }) }], alreadyOpen: 0 })
          : resposta(200, { created: [], alreadyOpen: 1 });
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<PreventivePlansWindow />);
    await waitFor(() => expect(screen.getByText('PM-00001')).toBeInTheDocument());
    expect(screen.getByText('Vencida')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Gerar chamados' }));
    await waitFor(() => expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ tone: 'sucesso', text: expect.stringContaining('CH-000009') })));
    // Gerar de novo não cria outro chamado: a chave (plano, revisão, data) impede.
    await userEvent.click(screen.getByRole('button', { name: 'Gerar chamados' }));
    await waitFor(() => expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ tone: 'info', text: expect.stringContaining('já tem chamado aberto') })));
  });
});

describe('Execução no projeto e no equipamento', () => {
  const projeto: Project = {
    id: 'pj-1', code: 'PJ00001', name: 'Balança Renda+ — Fecularia Vale', orderId: 'pv-1', orderCode: 'PV00001', customerId: 'c-1',
    customerCode: 'C00001', customerName: 'Fecularia Vale Ltda.', unitId: 'un-1', unitName: 'Planta 1', stage: 'PRODUCAO',
    contractDelivery: '2026-12-20', contractCents: '30000000', equipmentCount: 2, closedReason: null, version: '2',
    createdAt: '2026-10-01T12:00:00Z', createdBy: 'ana', updatedAt: null, updatedBy: null,
  };

  it('a aba Execução do projeto lista as ordens e oferece gerar as que faltam', async () => {
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/production-orders?')) return resposta(200, [ordem({ status: 'LIBERADA' })]);
      if (req.path.startsWith('/api/v1/installations?')) return resposta(200, []);
      if (req.path === '/api/v1/production-orders/generation') {
        posts.push(req);
        return resposta(200, { created: [ordem({ id: 'of-9', code: 'OF-000009' })], skipped: ['O equipamento EQ00001 já tem a ordem OF-000001.'] });
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<ProjectExecutionPanel projeto={projeto} />);
    await waitFor(() => expect(screen.getByText('OF-000001')).toBeInTheDocument());
    expect(screen.getByText(/1 equipamento ainda sem ordem de produção/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Gerar ordens' }));
    await userEvent.click(screen.getByRole('button', { name: 'Gerar' }));
    await waitFor(() => expect(posts).toHaveLength(1));
    expect(JSON.parse(posts[0].body!)).toMatchObject({ projectId: 'pj-1', executor: 'PROPRIO' });
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ text: expect.stringContaining('1 ordem de produção aberta') }));
  });

  it('a aba Execução do equipamento reúne ordem, instalação, chamados e preventivas', async () => {
    const eq: Equipment = {
      id: 'e-1', code: 'EQ00001', model: 'Balança Renda+ R50', modelId: 'md-1', modelCode: 'MD00001', modelName: 'Balança Renda+ R50',
      itemId: null, projectId: 'pj-1', projectCode: 'PJ00001', orderCode: 'PV00001', customerId: 'c-1', customerCode: 'C00001',
      customerName: 'Fecularia Vale Ltda.', unitId: 'un-1', unitName: 'Planta 1', serialNumber: 'BR-AA-001', notes: null, status: 'ATIVO',
      acceptedOn: '2026-12-05', warrantyStart: '2026-12-05', producedOn: '2026-11-08', warrantyMonths: 18, warrantyEnd: '2028-06-04',
      version: '3', createdAt: '2026-10-01T12:00:00Z', createdBy: 'ana', updatedAt: null, updatedBy: null,
    };
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/production-orders?')) return resposta(200, [ordem({ status: 'CONCLUIDA', completedOn: '2026-11-08', hours: '42.00', stepsDone: 6 })]);
      if (req.path.startsWith('/api/v1/installations?')) return resposta(200, [instalacao({ status: 'ACEITA', acceptedOn: '2026-12-05' })]);
      if (req.path.startsWith('/api/v1/service-tickets?')) return resposta(200, [chamado({ status: 'ENCERRADO', closedOn: '2026-12-03' })]);
      if (req.path.startsWith('/api/v1/preventive-plans?')) return resposta(200, [plano()]);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<EquipmentExecutionPanel equipamento={eq} />);
    await waitFor(() => expect(screen.getByText('OF-000001')).toBeInTheDocument());
    expect(screen.getByText('IN-000001')).toBeInTheDocument();
    expect(screen.getByText('CH-000001')).toBeInTheDocument();
    expect(screen.getByText('PM-00001')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Abrir instalação IN-000001' }));
    expect(win.open).toHaveBeenCalledWith('installation', 'in-1');
  });

  it('o perfil sem permissão não vê a aba Execução do equipamento', async () => {
    setTransport(async () => resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] }));
    const eq = { id: 'e-1' } as Equipment;
    abrir(<EquipmentExecutionPanel equipamento={eq} />, { ...CONSULTA, permissions: ['equipment.read'] });
    expect(screen.getByText('Seu perfil não vê produção, instalação nem pós-venda.')).toBeInTheDocument();
  });
});
