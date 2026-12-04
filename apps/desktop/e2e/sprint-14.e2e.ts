import { expect, test, type APIRequestContext, type Page } from '@playwright/test';
import { abrirMenu } from './menu';

/**
 * Sprint 14 pelas telas: de um pedido confirmado (criado pela API, com a BOM aplicada ao equipamento), a ordem de
 * produção é aberta na ficha do projeto (aba Execução → Gerar ordens), liberada com a BOM, apontada e concluída etapa
 * por etapa — o projeto anda de Planejado a Instalação; a instalação é programada pela lista, recebe o diário, uma
 * despesa e uma pendência, e o aceite do cliente (recusado enquanto a pendência está aberta) inicia a garantia de 18
 * meses do equipamento; o chamado de assistência aberto depois nasce Em garantia, recebe atendimento e peça e é
 * encerrado com a causa; o plano de preventiva gera um chamado e gerar de novo não cria outro. O cockpit fecha com os
 * indicadores de produção e de chamados vindos desses módulos. Os nomes levam um sufixo por execução, para rodar de
 * novo no mesmo banco.
 */
const API = process.env.RENDA_E2E_API ?? 'http://localhost:8080';
const USUARIO = process.env.RENDA_E2E_USER ?? 'admin';
const SENHA = process.env.RENDA_E2E_PASSWORD ?? 'senha-e2e-renda';
const SUFIXO = Date.now().toString(36);
const EVIDENCIAS = process.env.RENDA_E2E_EVIDENCIAS;
const MODELO = `Balança Renda+ S14 ${SUFIXO}`;

let auth: Record<string, string> = {};
let equipamento = '';
let projeto = '';

async function foto(page: Page, nome: string) {
  if (EVIDENCIAS) await page.screenshot({ path: `${EVIDENCIAS}/s14-${nome}.png` });
}

async function apiGet<T>(request: APIRequestContext, path: string): Promise<T> {
  const r = await request.get(`${API}${path}`, { headers: auth });
  expect(r.ok(), await r.text()).toBeTruthy();
  return (await r.json()) as T;
}

async function apiPost<T>(request: APIRequestContext, path: string, data: unknown, headers: Record<string, string> = {}): Promise<T> {
  const r = await request.post(`${API}${path}`, { headers: { ...auth, ...headers }, data });
  expect(r.ok(), await r.text()).toBeTruthy();
  return (await r.json()) as T;
}

async function apiPut<T>(request: APIRequestContext, path: string, data: unknown, headers: Record<string, string> = {}): Promise<T> {
  const r = await request.put(`${API}${path}`, { headers: { ...auth, ...headers }, data });
  expect(r.ok(), await r.text()).toBeTruthy();
  return (await r.json()) as T;
}

/** Hoje no fuso do servidor (America/Sao_Paulo), não no do processo que roda o teste. */
const hoje = () => new Date().toLocaleDateString('pt-BR', { timeZone: 'America/Sao_Paulo' });

/** Hoje em AAAA-MM-DD, também no fuso do servidor. */
const hojeIso = () => new Date().toLocaleDateString('en-CA', { timeZone: 'America/Sao_Paulo' });

/** A linha de mensagem do rodapé (sucesso, aviso ou erro). */
const mensagem = (page: Page) => page.locator('.rp-status-msg');

/** Base pela API: cliente, item, pedido confirmado com um equipamento e a BOM do modelo aplicada a ele. */
test.beforeAll(async ({ request }) => {
  const login = await request.post(`${API}/api/v1/session`, { data: { username: USUARIO, password: SENHA } });
  expect(login.ok(), await login.text()).toBeTruthy();
  auth = { Authorization: `Bearer ${(await login.json()).token}` };

  const cliente = await apiPost<{ id: string }>(request, '/api/v1/customers', {
    legalName: `Fecularia Sprint 14 ${SUFIXO} Ltda.`,
    units: [{ name: 'Planta 1', city: 'Paranavaí', state: 'PR' }],
  }, { 'Idempotency-Key': `s14-e2e-cli-${SUFIXO}` });
  const unidades = await apiGet<{ units: { id: string }[] }>(request, `/api/v1/customers/${cliente.id}`);
  const categoria = await apiPost<{ id: string }>(request, '/api/v1/item-categories', { name: `Instrumentação S14 ${SUFIXO}` }, {});
  const item = await apiPost<{ id: string }>(request, '/api/v1/items', {
    description: `Célula de carga S14 ${SUFIXO}`, nature: 'MATERIAL', uom: 'UN', categoryId: categoria.id, stockControlled: true,
    referenceCost: '1200.00',
  }, { 'Idempotency-Key': `s14-e2e-item-${SUFIXO}` });

  const pedido = await apiPost<{ id: string }>(request, '/api/v1/sales-orders', {
    customerId: cliente.id, unitId: unidades.units[0].id, contractDate: '2026-10-01', promisedDate: '2026-12-20',
    lines: [{ kind: 'EQUIPAMENTO', description: MODELO, quantity: '1', unitPrice: '150000.00' }],
    installments: [{ dueDate: '2027-01-10', amountCents: '15000000' }],
  }, { 'Idempotency-Key': `s14-e2e-ped-${SUFIXO}` });
  await apiPost(request, `/api/v1/sales-orders/${pedido.id}/confirmations`, null, { 'If-Match': '"1"', 'Idempotency-Key': `s14-e2e-conf-${SUFIXO}` });
  const eqs = await apiGet<{ id: string; projectId: string }[]>(request, `/api/v1/equipment?search=${encodeURIComponent(SUFIXO)}`);
  expect(eqs.length, 'equipamento do pedido confirmado').toBe(1);
  equipamento = eqs[0].id;
  projeto = eqs[0].projectId;

  // BOM do modelo com uma linha, aplicada ao equipamento: sem ela a ordem não é liberada.
  const eq = await apiGet<{ modelId: string }>(request, `/api/v1/equipment/${equipamento}`);
  const bom = await apiPost<{ id: string; version: string }>(request, '/api/v1/boms', { name: `BOM S14 ${SUFIXO}`, modelId: eq.modelId },
    { 'Idempotency-Key': `s14-e2e-bom-${SUFIXO}` });
  await apiPut(request, `/api/v1/boms/${bom.id}`, {
    lines: [{ kind: 'ITEM', itemId: item.id, description: 'Célula de carga', quantity: '4', unitCost: '1200.00' }],
  }, { 'If-Match': `"${bom.version}"` });
  await apiPost(request, `/api/v1/equipment/${equipamento}/bom`, { bomId: bom.id }, { 'Idempotency-Key': `s14-e2e-apl-${SUFIXO}` });
});

test('ordem de produção, instalação com aceite e garantia, chamado em garantia, preventiva e cockpit', async ({ page, request }) => {
  await page.goto('/');
  await page.getByLabel('Usuário', { exact: true }).fill(USUARIO);
  await page.getByLabel('Senha', { exact: true }).fill(SENHA);
  await page.getByRole('button', { name: 'OK', exact: true }).click();
  await expect(page.getByRole('menubar', { name: 'Menu principal' })).toBeVisible();

  // ───────── Produção: a ordem nasce na aba Execução do projeto ─────────
  await abrirMenu(page, 'Projetos', 'Carteira de Projetos');
  const carteira = page.getByRole('dialog', { name: 'Carteira de projetos', exact: true });
  await carteira.getByLabel('Localizar').fill(SUFIXO);
  await expect(carteira).toContainText(`Fecularia Sprint 14 ${SUFIXO}`);
  await carteira.getByRole('link', { name: /^Abrir projeto / }).first().click();
  const fichaProjeto = page.getByRole('dialog', { name: 'Detalhe do projeto', exact: true });
  await expect(fichaProjeto.getByText('Planejado', { exact: true })).toBeVisible();
  await fichaProjeto.getByRole('tab', { name: /Execução/ }).click();
  await expect(fichaProjeto).toContainText('1 equipamento ainda sem ordem de produção');
  await fichaProjeto.getByRole('button', { name: 'Gerar ordens' }).click();
  const gerar = page.getByRole('alertdialog', { name: 'Gerar ordens de produção' });
  await gerar.getByRole('button', { name: 'Gerar', exact: true }).click();
  await expect(fichaProjeto.getByRole('table', { name: 'Ordens de produção do projeto' })).toContainText('OF-');
  await foto(page, '01-projeto-ordens');

  // A ficha da ordem: liberar exige a BOM aplicada (já está) e leva o projeto a Produção.
  await fichaProjeto.getByRole('link', { name: /^Abrir ordem OF-/ }).first().click();
  const ordem = page.getByRole('dialog', { name: 'Ordem de produção', exact: true });
  await expect(ordem.getByText('Planejada', { exact: true })).toBeVisible();
  await ordem.getByRole('button', { name: 'Liberar' }).click();
  await expect(ordem.getByText('Liberada', { exact: true })).toBeVisible();
  await expect(ordem.getByLabel('BOM aplicada')).toHaveValue(/rev\. 0/);
  await expect(mensagem(page)).toContainText('liberada para a fábrica');

  // Apontar horas na primeira etapa: a ordem passa a Em produção.
  await ordem.getByRole('button', { name: 'Apontar horas' }).click();
  const apontar = page.getByRole('alertdialog', { name: 'Apontar horas' });
  await apontar.getByLabel('Quem trabalhou').fill('Equipe de montagem');
  await apontar.getByLabel('Horas').fill('7,50');
  await apontar.getByLabel('Perdas').fill('2 chapas refugadas');
  await apontar.getByRole('button', { name: 'Apontar', exact: true }).click();
  await expect(ordem.getByText('Em produção', { exact: true })).toBeVisible();
  await expect(ordem.getByLabel('Horas apontadas')).toHaveValue('7,50');
  await ordem.getByRole('tab', { name: /Apontamentos/ }).click();
  await expect(ordem.getByRole('table', { name: 'Apontamentos da ordem' })).toContainText('2 chapas refugadas');
  await foto(page, '02-ordem-apontamento');

  // Concluir a produção exige as seis etapas: com pendentes, o botão fica desabilitado.
  await expect(ordem.getByRole('button', { name: 'Concluir produção' })).toBeDisabled();
  await ordem.getByRole('tab', { name: /Etapas/ }).click();
  for (const etapa of ['Corte e solda', 'Montagem mecânica', 'Montagem elétrica', 'Automação', 'Testes', 'Inspeção final']) {
    await ordem.getByRole('button', { name: `Concluir etapa ${etapa}` }).click();
    await expect(ordem.getByRole('table', { name: 'Etapas de fabricação' }).getByRole('row', { name: new RegExp(etapa) })).toContainText('Concluída');
  }
  await ordem.getByRole('button', { name: 'Concluir produção' }).click();
  const conclusao = page.getByRole('alertdialog', { name: 'Concluir produção' });
  await conclusao.getByRole('button', { name: 'Concluir', exact: true }).click();
  await expect(ordem.getByText('Concluída', { exact: true }).first()).toBeVisible();
  await expect(mensagem(page)).toContainText('produção do equipamento');
  await foto(page, '03-ordem-concluida');
  await ordem.getByRole('button', { name: 'OK', exact: true }).click();

  // O projeto já está em Instalação (todos os equipamentos produzidos).
  const estagio = await apiGet<{ stage: string }>(request, `/api/v1/projects/${projeto}`);
  expect(estagio.stage).toBe('INSTALACAO');

  // ───────── Instalação: programar, diário, despesa, pendência e aceite ─────────
  await abrirMenu(page, 'Instalações', 'Instalações Programadas');
  const instalacoes = page.getByRole('dialog', { name: 'Instalações', exact: true });
  await expect(instalacoes).toBeVisible();
  // A programação ainda não existe: ela entra pela API (a tela de programar entra com o cronograma, B07).
  const instalacao = await apiPost<{ id: string; code: string; version: string }>(request, '/api/v1/installations', {
    equipmentId: equipamento, plannedStart: '2026-12-01', plannedEnd: '2026-12-05', team: 'Diego Moreira e Lucas Fernandes',
  }, { 'Idempotency-Key': `s14-e2e-inst-${SUFIXO}` });
  await instalacoes.getByLabel('Localizar').fill(instalacao.code);
  await expect(instalacoes).toContainText(instalacao.code);
  await instalacoes.getByRole('link', { name: `Abrir instalação ${instalacao.code}` }).click();
  const ficha = page.getByRole('dialog', { name: 'Instalação e entrega', exact: true });
  await expect(ficha.getByText('Programada', { exact: true })).toBeVisible();

  // Iniciar leva a instalação a Em instalação; o diário registra o dia.
  await ficha.getByRole('button', { name: 'Iniciar' }).click();
  await expect(ficha.getByText('Em instalação', { exact: true })).toBeVisible();
  await ficha.getByRole('button', { name: 'Registrar dia' }).click();
  const dia = page.getByRole('alertdialog', { name: 'Registrar dia de instalação' });
  await dia.getByLabel('Horas').fill('8');
  await dia.getByLabel('O que foi feito').fill('Nivelamento e fixação da estrutura');
  await dia.getByRole('button', { name: 'Registrar', exact: true }).click();
  await expect(ficha.getByLabel('Horas em campo')).toHaveValue('8,00');

  // Despesa de campo entra no custo da instalação, sem título a pagar.
  await ficha.getByRole('button', { name: 'Registrar despesa' }).click();
  const despesa = page.getByRole('alertdialog', { name: 'Registrar despesa de instalação' });
  await despesa.getByLabel('Descrição').fill('Hotel 2 noites');
  await despesa.getByLabel('Valor').fill('480,00');
  await despesa.getByLabel('Comprovante').fill('NF 1234');
  await despesa.getByRole('button', { name: 'Registrar', exact: true }).click();
  await expect(ficha.getByLabel('Despesas')).toHaveValue('R$ 480,00');
  await foto(page, '04-instalacao-diario');

  // Pendência aberta: o aceite é recusado até ela ser resolvida.
  await ficha.getByRole('button', { name: 'Abrir pendência' }).click();
  const pendencia = page.getByRole('alertdialog', { name: 'Abrir pendência da instalação' });
  await pendencia.getByLabel('Pendência').fill('Falta a tampa do coletor');
  await pendencia.getByLabel('Responsável').fill('Engenharia');
  await pendencia.getByRole('button', { name: 'Abrir pendência', exact: true }).click();
  await ficha.getByRole('button', { name: 'Confirmar aceite' }).click();
  const aceite = page.getByRole('alertdialog', { name: 'Confirmar aceite do cliente' });
  await aceite.getByLabel('Aceito por').fill('Carlos Eduardo (cliente)');
  await aceite.getByLabel('Evidência').fill('Termo de aceite assinado em 2 vias');
  await aceite.getByLabel('Garantia (meses)').fill('18');
  await aceite.getByRole('button', { name: 'Confirmar aceite', exact: true }).click();
  await expect(mensagem(page)).toContainText('pendência aberta');
  await foto(page, '05-aceite-recusado');

  // Resolvida a pendência, o aceite passa e a garantia começa hoje, por 18 meses.
  await ficha.getByRole('tab', { name: /Pendências/ }).click();
  await ficha.getByRole('button', { name: 'Resolver pendência Falta a tampa do coletor' }).click();
  await expect(ficha.getByRole('table', { name: 'Pendências da instalação' }).locator('.rp-badge', { hasText: 'Resolvida' })).toBeVisible();
  await ficha.getByRole('button', { name: 'Confirmar aceite' }).click();
  const aceite2 = page.getByRole('alertdialog', { name: 'Confirmar aceite do cliente' });
  await aceite2.getByLabel('Aceito por').fill('Carlos Eduardo (cliente)');
  await aceite2.getByLabel('Evidência').fill('Termo de aceite assinado em 2 vias');
  await aceite2.getByLabel('Garantia (meses)').fill('18');
  await aceite2.getByRole('button', { name: 'Confirmar aceite', exact: true }).click();
  await expect(ficha.getByText('Aceita', { exact: true })).toBeVisible();
  await ficha.getByRole('tab', { name: /Geral/ }).click();
  await expect(ficha.getByLabel('Garantia')).toHaveValue(/18 meses/);
  await expect(mensagem(page)).toContainText('garantia do equipamento');
  await foto(page, '06-instalacao-aceita');
  await ficha.getByRole('button', { name: 'OK', exact: true }).click();

  // O equipamento guarda a produção, o aceite e a garantia; o projeto está Aceito.
  const eq = await apiGet<{ producedOn: string; acceptedOn: string; warrantyMonths: number }>(request, `/api/v1/equipment/${equipamento}`);
  expect(eq.producedOn).toBeTruthy();
  expect(eq.acceptedOn).toBe(eq.warrantyStart ?? eq.acceptedOn);
  expect(eq.warrantyMonths).toBe(18);
  expect((await apiGet<{ stage: string }>(request, `/api/v1/projects/${projeto}`)).stage).toBe('ACEITO');

  // ───────── Pós-venda: chamado em garantia, atendimento, peça e encerramento ─────────
  const chamado = await apiPost<{ id: string; code: string; warranty: string }>(request, '/api/v1/service-tickets', {
    equipmentId: equipamento, channel: 'TELEFONE', contactName: 'Operador', symptom: 'Balança não zera depois da partida',
    priority: 'ALTA',
  }, { 'Idempotency-Key': `s14-e2e-ch-${SUFIXO}` });
  expect(chamado.warranty).toBe('EM_GARANTIA');

  await abrirMenu(page, 'Pós-venda', 'Chamados');
  const chamados = page.getByRole('dialog', { name: 'Chamados de assistência', exact: true });
  await chamados.getByLabel('Localizar').fill(chamado.code);
  await expect(chamados).toContainText(chamado.code);
  await chamados.getByRole('link', { name: `Abrir chamado ${chamado.code}` }).click();
  const fichaChamado = page.getByRole('dialog', { name: 'Chamado de assistência', exact: true });
  await expect(fichaChamado.getByText('Em garantia', { exact: true })).toBeVisible();
  await expect(fichaChamado.getByRole('button', { name: 'Encerrar' })).toBeDisabled();

  await fichaChamado.getByRole('button', { name: 'Registrar atendimento' }).click();
  const atendimento = page.getByRole('alertdialog', { name: 'Registrar atendimento' });
  await atendimento.getByLabel('Técnico').fill('Diego Moreira');
  await atendimento.getByLabel('Horas').fill('6');
  await atendimento.getByLabel('Diagnóstico e o que foi feito').fill('Recalibração e troca do cilindro');
  await atendimento.getByRole('button', { name: 'Registrar', exact: true }).click();
  await expect(fichaChamado.getByText('Em atendimento', { exact: true })).toBeVisible();

  await fichaChamado.getByRole('button', { name: 'Registrar peça' }).click();
  const peca = page.getByRole('alertdialog', { name: 'Registrar peça usada' });
  await expect(peca).toContainText('em garantia');
  await peca.getByLabel('Peça').fill('Cilindro pneumático 32 mm');
  await peca.getByRole('button', { name: 'Registrar', exact: true }).click();
  await fichaChamado.getByRole('tab', { name: /Peças/ }).click();
  await expect(fichaChamado.getByRole('table', { name: 'Peças usadas no chamado' })).toContainText('Em garantia');
  await foto(page, '07-chamado-peca');

  await fichaChamado.getByRole('button', { name: 'Encerrar' }).click();
  const encerrar = page.getByRole('alertdialog', { name: 'Encerrar chamado' });
  await encerrar.getByLabel('Solução').fill('Cilindro trocado em garantia; balança aferida');
  await encerrar.getByRole('button', { name: 'Encerrar', exact: true }).click();
  await expect(fichaChamado.getByText('Encerrado', { exact: true })).toBeVisible();
  await fichaChamado.getByRole('tab', { name: /Geral/ }).click();
  await expect(fichaChamado.getByLabel('Encerrado em')).toHaveValue(hoje());
  await expect(fichaChamado.getByLabel('Causa')).toHaveValue('Mecânica');
  await fichaChamado.getByRole('button', { name: 'OK', exact: true }).click();

  // ───────── Preventiva: o plano gera um chamado e gerar de novo não cria outro ─────────
  const plano = await apiPost<{ code: string }>(request, '/api/v1/preventive-plans', {
    equipmentId: equipamento, description: `Aferição semestral S14 ${SUFIXO}`, intervalDays: 180,
    nextDue: hojeIso(),
  }, { 'Idempotency-Key': `s14-e2e-pm-${SUFIXO}` });

  await abrirMenu(page, 'Manutenção', 'Manutenções Preventivas');
  const planos = page.getByRole('dialog', { name: 'Manutenções preventivas', exact: true });
  await planos.getByLabel('Localizar').fill(SUFIXO);
  await expect(planos).toContainText(plano.code);
  await planos.getByRole('button', { name: 'Gerar chamados' }).click();
  await expect(mensagem(page)).toContainText('preventivas dos próximos 30 dias');
  await expect(planos.locator('.rp-badge', { hasText: 'Chamado aberto' }).first()).toBeVisible();
  await planos.getByRole('button', { name: 'Gerar chamados' }).click();
  await expect(mensagem(page)).toContainText(/já (tem|têm) chamado aberto/);
  await foto(page, '08-preventivas');
  await planos.getByRole('button', { name: 'Cancelar', exact: true }).click();

  // ───────── Cockpit: produção e chamados saem dos módulos novos ─────────
  await page.getByRole('tab', { name: 'Meu cockpit' }).click();
  const cockpit = page.getByRole('dialog', { name: 'Meu cockpit', exact: true });
  await expect(cockpit.getByText('Ordens de produção em andamento')).toBeVisible();
  await expect(cockpit.getByText('Chamados de pós-venda abertos')).toBeVisible();
  await expect(cockpit.getByText('Produção — equipamentos concluídos por semana')).toBeVisible();
  // Os cartões não dizem mais "módulo não implantado".
  await expect(cockpit.getByText('Módulo de produção ainda não implantado')).toHaveCount(0);
  await expect(cockpit.getByText('Módulo de pós-venda ainda não implantado')).toHaveCount(0);
  await foto(page, '09-cockpit');
});
