import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { setTransport, type TransportRequest, type TransportResponse } from '../api/client';
import type {
  DistributionAdjustment, DistributionPanel, DistributionPeriod, DistributionPolicy, DistributionRule, DistributionRun, SessionUser,
} from '../api/types';
import { SessionContext, sessionOf } from '../shell/SessionContext';
import { WindowContext, type WindowApi } from '../windows/WindowContext';
import { DistributionRuleWindow } from './DistributionRuleWindow';
import { DistributionRulesWindow } from './DistributionRulesWindow';
import { DistributionWindow } from './DistributionWindow';
import { DistributionsWindow } from './DistributionsWindow';
import { ProfitPanelWindow } from './ProfitPanelWindow';

const ADMIN: SessionUser = {
  id: 'u-1', username: 'ana', displayName: 'Ana', profile: 'ADMINISTRADOR', profileLabel: 'Administrador',
  permissions: ['partner.read', 'distribution.read', 'distribution_rule.revise', 'distribution.simulate', 'distribution.confirm',
    'distribution.adjust', 'distribution_policy.admin'],
};
const CONSULTA: SessionUser = { ...ADMIN, profile: 'CONSULTA', profileLabel: 'Consulta', permissions: ['partner.read', 'distribution.read'] };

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

const POLITICA: DistributionPolicy = {
  withholdingEnabled: true, withholdingPercent: '10', withholdingThresholdCents: '5000000', darfCode: '1841', dueDay: 20,
  presumptionGoodsPercent: '8', presumptionServicesPercent: '32', exemptDeduction: 'DAS_TOTAL', bookkeeping: false, notes: null,
  version: '1', updatedAt: null, updatedBy: null,
};

const SOCIOS = [
  { id: 's-1', code: 'S0001', legalName: 'Edson Corral', status: 'ATIVO' },
  { id: 's-2', code: 'S0002', legalName: 'Maria Corral', status: 'ATIVO' },
];

const regra = (extra: Partial<DistributionRule> = {}): DistributionRule => ({
  id: 'rg-1', code: 'RD-0001', name: 'Sócios da Fourtech', base: 'RESULTADO', status: 'ATIVO', revision: 1, validFrom: '2026-01-01',
  reservePercent: '10', notes: null, revisions: 1, version: '1', createdAt: '2026-01-02T12:00:00Z', createdBy: 'ana', updatedAt: null,
  updatedBy: null,
  lines: [
    { partnerId: 's-1', partnerCode: 'S0001', partnerName: 'Edson Corral', percent: '60' },
    { partnerId: 's-2', partnerCode: 'S0002', partnerName: 'Maria Corral', percent: '30' },
  ],
  ...extra,
});

const execucao = (extra: Partial<DistributionRun> = {}): DistributionRun => ({
  id: 'dl-1', code: 'DL-0001', ruleId: 'rg-1', ruleCode: 'RD-0001', ruleName: 'Sócios da Fourtech', revision: 1, competence: '2026-11',
  base: 'RESULTADO', baseCents: '19000000', availableCents: '60000000', exemptLimitCents: '2400000', reserveCents: '0',
  grossCents: '60000000', withholdingCents: '6000000', netCents: '54000000', taxableCents: '57600000', status: 'SIMULADA',
  memory: { receita: '30000000', receitaMercadoria: '30000000', receitaServico: '0', despesas: '11000000', das: '0',
    resultado: '19000000', limiteIsencaoCompetencia: '2400000', limiteIsencao: '2400000', isencaoJaUsada: '0',
    resultadoDisponivel: '19000000', valorDistribuido: '60000000', reserva: '0', reservaPercentual: '0',
    retencaoLigada: true, retencaoPercentual: '10', retencaoLimiteMensal: '5000000', escrituracaoContabil: false },
  confirmedOn: null, cancelledOn: null, statusReason: null, notes: null, withholdingTitleId: null, version: '1',
  createdAt: '2026-12-01T12:00:00Z', createdBy: 'ana', updatedAt: null, updatedBy: null,
  lines: [
    { partnerId: 's-1', partnerCode: 'S0001', partnerName: 'Edson Corral', percent: '90', grossCents: '54000000',
      withholdingCents: '5400000', netCents: '48600000', monthBeforeCents: '0', titleId: null },
    { partnerId: 's-2', partnerCode: 'S0002', partnerName: 'Maria Corral', percent: '10', grossCents: '6000000',
      withholdingCents: '600000', netCents: '5400000', monthBeforeCents: '0', titleId: null },
  ],
  ...extra,
});

const mes = (i: number, extra: Partial<DistributionPeriod> = {}): DistributionPeriod => ({
  competence: `2026-${String(i + 1).padStart(2, '0')}`, revenueCents: '0', expenseCents: '0', dasCents: '0', resultCents: '0',
  exemptLimitCents: '0', distributedCents: '0', withholdingCents: '0', ...extra,
});

const painel = (extra: Partial<DistributionPanel> = {}): DistributionPanel => ({
  year: 2026, resultYearCents: '19000000', distributedYearCents: '5000000', withholdingYearCents: '0', reserveYearCents: '0',
  availableCents: '14000000', exemptLimitYearCents: '2400000', exemptUsedCents: '2400000', taxableYearCents: '2600000',
  bookkeeping: false, withholdingEnabled: true,
  months: Array.from({ length: 12 }, (_, i) => (i === 10 ? mes(i, { resultCents: '19000000', distributedCents: '5000000' }) : mes(i))),
  partners: [{ partnerId: 's-1', code: 'S0001', name: 'Edson Corral', grossCents: '5000000', withholdingCents: '0', netCents: '5000000' }],
  alerts: [{ level: 'Crítico', text: 'R$ 26.000,00 distribuídos acima do limite de isenção: a diferença é rendimento tributável do sócio.' }],
  ...extra,
});

describe('Distribuição de lucros (Sprint 15)', () => {
  it('a lista mostra bruto, IRRF e líquido e abre a ficha da execução', async () => {
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/distributions?')) return resposta(200, [execucao(), execucao({ id: 'dl-2', code: 'DL-0002', status: 'CONFIRMADA' })]);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<DistributionsWindow />);
    await waitFor(() => expect(screen.getByText('DL-0001')).toBeInTheDocument());
    expect(screen.getAllByText('11/2026')).toHaveLength(2);
    expect(screen.getAllByText('R$ 600.000,00').length).toBeGreaterThan(0);
    expect(screen.getAllByText('R$ 60.000,00').length).toBeGreaterThan(0);
    expect(screen.getByText(/Bruto distribuído: R\$ 1\.200\.000,00/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Abrir distribuição DL-0001' }));
    expect(win.open).toHaveBeenCalledWith('distribution', 'dl-1', ['dl-1', 'dl-2']);
  });

  it('simula com a regra, a competência e o valor, mostrando antes o resultado da competência', async () => {
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/distribution-policy') return resposta(200, POLITICA, { etag: '"1"' });
      if (req.path === '/api/v1/distribution-rules') return resposta(200, [regra()]);
      if (req.path.startsWith('/api/v1/distributions/period')) {
        return resposta(200, mes(10, { revenueCents: '30000000', expenseCents: '11000000', resultCents: '19000000', exemptLimitCents: '2400000' }));
      }
      if (req.path === '/api/v1/distributions' && req.method === 'POST') {
        posts.push(req);
        return resposta(201, execucao(), { etag: '"1"' });
      }
      if (req.path === '/api/v1/distributions/dl-1') return resposta(200, execucao(), { etag: '"1"' });
      if (req.path === '/api/v1/distributions/dl-1/adjustments') return resposta(200, []);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<DistributionWindow recordKey="nova" />);
    await waitFor(() => expect(screen.getByLabelText('Regra')).toBeInTheDocument());

    await userEvent.clear(screen.getByLabelText('Competência'));
    await userEvent.type(screen.getByLabelText('Competência'), '11/2026');
    await waitFor(() => expect(screen.getByLabelText('Resultado gerencial da competência')).toHaveValue('R$ 190.000,00'));
    expect(screen.getByLabelText('Limite isento de IRPF')).toHaveValue('R$ 24.000,00');

    // "Usar o resultado inteiro" preenche o valor; simular manda a chave de idempotência.
    await userEvent.click(screen.getByRole('button', { name: 'Usar o resultado inteiro' }));
    await waitFor(() => expect(screen.getByLabelText('Valor a distribuir')).toHaveValue('190.000,00'));
    await userEvent.click(screen.getByRole('button', { name: 'Simular' }));
    await waitFor(() => expect(posts).toHaveLength(1));
    expect(JSON.parse(posts[0].body!)).toMatchObject({ ruleId: 'rg-1', competence: '2026-11', amountCents: '19000000' });
    expect(posts[0].headers?.['Idempotency-Key']).toBeTruthy();
    await waitFor(() => expect(screen.getByLabelText('Execução')).toHaveValue('DL-0001'));
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ tone: 'sucesso', text: expect.stringContaining('simulada') }));
    // A grade mostra o IRRF de quem passou do limite do mês e o líquido de cada sócio.
    expect(screen.getByText('S0001 — Edson Corral')).toBeInTheDocument();
    expect(screen.getAllByText('R$ 540.000,00').length).toBeGreaterThan(0);
    expect(screen.getByText('R$ 486.000,00')).toBeInTheDocument();
  });

  it('confere com a versão lida, confirma com a data e explica o que a confirmação gera', async () => {
    let atual = execucao();
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/distribution-policy') return resposta(200, POLITICA, { etag: '"1"' });
      if (req.path === '/api/v1/distributions/dl-1' && req.method === 'GET') return resposta(200, atual, { etag: `"${atual.version}"` });
      if (req.path === '/api/v1/distributions/dl-1/adjustments' && req.method === 'GET') return resposta(200, []);
      if (req.method === 'POST') {
        posts.push(req);
        if (req.path.endsWith('/review')) atual = { ...atual, status: 'CONFERIDA', version: '2' };
        if (req.path.endsWith('/confirmation')) {
          atual = { ...atual, status: 'CONFIRMADA', confirmedOn: '2026-12-10', withholdingTitleId: 't-irrf', version: '3' };
        }
        return resposta(200, atual, { etag: `"${atual.version}"` });
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<DistributionWindow recordKey="dl-1" />);
    await waitFor(() => expect(screen.getByLabelText('Execução')).toHaveValue('DL-0001'));

    await userEvent.click(screen.getByRole('button', { name: 'Conferir' }));
    await waitFor(() => expect(posts[0].headers?.['If-Match']).toBe('"1"'));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Confirmar' })).toBeInTheDocument());

    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }));
    const caixa = screen.getByRole('alertdialog', { name: 'Confirmar distribuição' });
    expect(caixa).toHaveTextContent(/um título a pagar por sócio/);
    expect(caixa).toHaveTextContent(/DARF do IRRF de R\$ 60\.000,00/);
    await userEvent.click(within(caixa).getByRole('button', { name: 'Confirmar' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/confirmation'))).toBe(true));
    const conf = posts.find((p) => p.path.endsWith('/confirmation'))!;
    expect(conf.headers?.['If-Match']).toBe('"2"');
    expect(JSON.parse(conf.body!).paymentDate).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ text: expect.stringContaining('títulos a pagar e o DARF do IRRF') }));
  });

  it('a memória de cálculo diz que o resultado é gerencial e aponta o que passa do limite isento', async () => {
    setTransport(async (req) => {
      if (req.path === '/api/v1/distribution-policy') return resposta(200, POLITICA, { etag: '"1"' });
      if (req.path === '/api/v1/distributions/dl-1') return resposta(200, execucao({ status: 'CONFIRMADA', withholdingTitleId: 't-irrf', version: '3' }), { etag: '"3"' });
      if (req.path === '/api/v1/distributions/dl-1/adjustments') return resposta(200, []);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<DistributionWindow recordKey="dl-1" />);
    await waitFor(() => expect(screen.getByLabelText('Execução')).toHaveValue('DL-0001'));
    await userEvent.click(screen.getByRole('tab', { name: /Memória de cálculo/ }));
    expect(screen.getByLabelText('Receita das notas de saída')).toHaveValue('R$ 300.000,00');
    expect(screen.getByLabelText('Despesas dos títulos a pagar')).toHaveValue('R$ 110.000,00');
    expect(screen.getByLabelText('Acima do limite isento')).toHaveValue('R$ 576.000,00');
    expect(screen.getByText(/não o lucro contábil/)).toBeInTheDocument();
    expect(screen.getByLabelText('DARF do IRRF')).toHaveValue('DARF 1841 — R$ 60.000,00');
    await userEvent.click(screen.getByRole('link', { name: 'Abrir o título do DARF' }));
    expect(win.open).toHaveBeenCalledWith('payable', 't-irrf');
  });

  it('o ajuste exige motivo e o cancelamento avisa que os títulos em aberto caem', async () => {
    const posts: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/distribution-policy') return resposta(200, POLITICA, { etag: '"1"' });
      if (req.path === '/api/v1/distributions/dl-1' && req.method === 'GET') {
        return resposta(200, execucao({ status: 'CONFIRMADA', confirmedOn: '2026-12-10', version: '3' }), { etag: '"3"' });
      }
      if (req.path === '/api/v1/distributions/dl-1/adjustments' && req.method === 'GET') return resposta(200, []);
      if (req.method === 'POST') {
        posts.push(req);
        if (req.path.endsWith('/adjustments')) {
          const a: DistributionAdjustment = {
            id: 'aj-1', code: 'AJ-0001', partnerId: 's-1', partnerName: 'Edson Corral', deltaCents: '-150000',
            reason: 'Erro no percentual da ata', createdAt: '2026-12-11T12:00:00Z', createdBy: 'ana',
          };
          return resposta(201, a);
        }
        return resposta(200, execucao({ status: 'CANCELADA', statusReason: 'Ata revista', version: '4' }), { etag: '"4"' });
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<DistributionWindow recordKey="dl-1" />);
    await waitFor(() => expect(screen.getByLabelText('Execução')).toHaveValue('DL-0001'));

    await userEvent.click(screen.getByRole('button', { name: 'Registrar ajuste' }));
    await userEvent.type(screen.getByLabelText('Diferença'), '1.500,00');
    await userEvent.type(screen.getByLabelText('Motivo'), 'Erro no percentual da ata');
    await userEvent.click(screen.getByRole('button', { name: 'Registrar' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/adjustments'))).toBe(true));
    const ajuste = posts.find((p) => p.path.endsWith('/adjustments'))!;
    expect(JSON.parse(ajuste.body!)).toMatchObject({ deltaCents: '-150000', reason: 'Erro no percentual da ata' });
    expect(ajuste.headers?.['Idempotency-Key']).toBeTruthy();

    await userEvent.click(screen.getByRole('button', { name: 'Cancelar distribuição' }));
    const aviso = screen.getByRole('alertdialog', { name: 'Cancelar distribuição' });
    expect(aviso).toHaveTextContent(/os títulos a pagar dela que ainda estiverem em aberto também/);
    await userEvent.type(within(aviso).getByLabelText('Motivo'), 'Ata revista');
    await userEvent.click(within(aviso).getByRole('button', { name: 'Cancelar distribuição' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/cancellation'))).toBe(true));
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ text: expect.stringContaining('cancelada') }));
  });

  it('o perfil Consulta vê a execução sem os botões de comando', async () => {
    setTransport(async (req) => {
      if (req.path === '/api/v1/distribution-policy') return resposta(200, POLITICA, { etag: '"1"' });
      if (req.path === '/api/v1/distributions/dl-1') return resposta(200, execucao(), { etag: '"1"' });
      if (req.path === '/api/v1/distributions/dl-1/adjustments') return resposta(200, []);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    abrir(<DistributionWindow recordKey="dl-1" />, CONSULTA);
    await waitFor(() => expect(screen.getByLabelText('Execução')).toHaveValue('DL-0001'));
    expect(screen.queryByRole('button', { name: 'Conferir' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Descartar simulação' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Cancelar distribuição' })).toBeNull();
    expect(screen.getByRole('button', { name: 'OK' })).toBeInTheDocument();
  });
});

describe('Regras de distribuição (Sprint 15)', () => {
  it('a lista mostra a revisão vigente e a reserva', async () => {
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/distribution-rules?')) return resposta(200, [regra()]);
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<DistributionRulesWindow />);
    await waitFor(() => expect(screen.getByText('RD-0001')).toBeInTheDocument());
    expect(screen.getByText('Sócios da Fourtech')).toBeInTheDocument();
    expect(screen.getByText('10%')).toBeInTheDocument();
    expect(screen.getByText('01/01/2026')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Abrir regra RD-0001' }));
    expect(win.open).toHaveBeenCalledWith('distribution-rule', 'rg-1', ['rg-1']);
  });

  it('avisa enquanto os percentuais com a reserva não fecham 100% e grava a revisão com a versão lida', async () => {
    const enviados: TransportRequest[] = [];
    setTransport(async (req) => {
      if (req.path === '/api/v1/socios?status=ATIVO') return resposta(200, SOCIOS);
      if (req.path === '/api/v1/distribution-rules/rg-1' && req.method === 'GET') return resposta(200, regra(), { etag: '"1"' });
      if (req.method === 'PUT') {
        enviados.push(req);
        return resposta(200, regra({ revision: 2, revisions: 2, reservePercent: '0', version: '2' }), { etag: '"2"' });
      }
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<DistributionRuleWindow recordKey="rg-1" />);
    await waitFor(() => expect(screen.getByLabelText('Regra')).toHaveValue('RD-0001'));
    expect(screen.getByText('100%')).toBeInTheDocument();

    // Mexer na reserva desfaz os 100%: a tela avisa antes de tentar gravar.
    await userEvent.clear(screen.getByLabelText('Reserva da empresa (%)'));
    await userEvent.type(screen.getByLabelText('Reserva da empresa (%)'), '5');
    await waitFor(() => expect(screen.getByText(/somam 95%/)).toBeInTheDocument());

    // Fechados os 100% (60 + 40), a nova revisão vai com If-Match e as linhas.
    await userEvent.clear(screen.getByLabelText('Reserva da empresa (%)'));
    await userEvent.type(screen.getByLabelText('Reserva da empresa (%)'), '0');
    await userEvent.clear(screen.getByLabelText('Percentual, linha 2'));
    await userEvent.type(screen.getByLabelText('Percentual, linha 2'), '40');
    await waitFor(() => expect(screen.queryByText(/somam/)).toBeNull());
    await userEvent.click(screen.getByRole('button', { name: 'Nova revisão' }));
    await waitFor(() => expect(enviados).toHaveLength(1));
    expect(enviados[0].headers?.['If-Match']).toBe('"1"');
    expect(JSON.parse(enviados[0].body!)).toMatchObject({
      reservePercent: '0',
      lines: [{ partnerId: 's-1', percent: '60' }, { partnerId: 's-2', percent: '40' }],
    });
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ tone: 'sucesso', text: expect.stringContaining('revisão 2') }));
  });
});

describe('Painel de lucros (Sprint 15)', () => {
  it('mostra o ano, o limite isento, os sócios e o aviso do excedente', async () => {
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/distributions/panel')) return resposta(200, painel());
      if (req.path === '/api/v1/distribution-policy') return resposta(200, POLITICA, { etag: '"1"' });
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    const win = abrir(<ProfitPanelWindow />);
    await waitFor(() => expect(screen.getByText('Resultado gerencial do ano')).toBeInTheDocument());
    expect(screen.getByText('R$ 190.000,00')).toBeInTheDocument();
    expect(screen.getByText('Limite isento de IRPF')).toBeInTheDocument();
    expect(screen.getByText(/DARF 1841, acima de R\$ 50\.000,00 no mês/)).toBeInTheDocument();
    expect(screen.getByText(/rendimento tributável do sócio/)).toBeInTheDocument();
    expect(screen.getByText(/sem escrituração contábil completa/)).toBeInTheDocument();
    expect(screen.getByText('Edson Corral')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: 'Abrir sócio S0001' }));
    expect(win.open).toHaveBeenCalledWith('partner', 'SOCIO:s-1');
  });

  it('o perfil Consulta não vê o botão de simular', async () => {
    setTransport(async (req) => {
      if (req.path.startsWith('/api/v1/distributions/panel')) return resposta(200, painel());
      if (req.path === '/api/v1/distribution-policy') return resposta(200, POLITICA, { etag: '"1"' });
      return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
    });
    abrir(<ProfitPanelWindow />, CONSULTA);
    await waitFor(() => expect(screen.getByText('Resultado gerencial do ano')).toBeInTheDocument());
    expect(screen.queryByRole('button', { name: 'Simular distribuição' })).toBeNull();
    expect(screen.getByRole('button', { name: 'Distribuições' })).toBeInTheDocument();
  });
});
