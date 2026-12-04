import { expect, test, type APIRequestContext, type Locator, type Page } from '@playwright/test';
import { abrirMenu } from './menu';

/**
 * Sprint 15 pelas telas: dois sócios cadastrados em Cadastros → Sócios; a regra de distribuição recusada enquanto os
 * percentuais com a reserva não fecham 100% e aceita quando fecham; a competência com receita de nota e despesa de
 * título (criadas pela API) virando resultado gerencial; a simulação mostrando o rateio, a retenção de 10% de quem
 * passa de R$ 50.000,00 no mês (Lei 15.270/2025) e o que fica acima do limite isento; conferir, confirmar e ver os
 * títulos a pagar dos sócios e o DARF 1841 em Contas a pagar; o ajuste com motivo; o painel de lucros com o mês a mês
 * e o aviso do excedente; e o cartão de lucros no cockpit. Os nomes levam um sufixo por execução, para rodar de novo no
 * mesmo banco.
 */
const API = process.env.RENDA_E2E_API ?? 'http://localhost:8080';
const USUARIO = process.env.RENDA_E2E_USER ?? 'admin';
const SENHA = process.env.RENDA_E2E_PASSWORD ?? 'senha-e2e-renda';
const SUFIXO = Date.now().toString(36);
const EVIDENCIAS = process.env.RENDA_E2E_EVIDENCIAS;

let auth: Record<string, string> = {};
let competencia = '';
let competenciaBr = '';

async function foto(page: Page, nome: string) {
  if (EVIDENCIAS) await page.screenshot({ path: `${EVIDENCIAS}/s15-${nome}.png` });
}

/** Escolhe numa Seleção do design system (lista desenhada, não a nativa do sistema). */
async function escolher(page: Page, campo: Locator, opcao: string | RegExp) {
  await campo.click();
  await page.getByRole('listbox').getByRole('option', { name: opcao }).first().click();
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

/** Hoje no fuso do servidor (America/Sao_Paulo), não no do processo que roda o teste. */
const hojeIso = () => new Date().toLocaleDateString('en-CA', { timeZone: 'America/Sao_Paulo' });

/** A linha de mensagem do rodapé (sucesso, aviso ou erro). */
const mensagem = (page: Page) => page.locator('.rp-status-msg');

/**
 * Base pela API: receita de R$ 600.000,00 (nota de saída de material, anexo II) e despesa de R$ 100.000,00 na
 * competência deste mês, para a distribuição ter de onde sair.
 */
test.beforeAll(async ({ request }) => {
  const login = await request.post(`${API}/api/v1/session`, { data: { username: USUARIO, password: SENHA } });
  expect(login.ok(), await login.text()).toBeTruthy();
  auth = { Authorization: `Bearer ${(await login.json()).token}` };

  const hoje = hojeIso();
  competencia = hoje.slice(0, 7);
  competenciaBr = `${competencia.slice(5)}/${competencia.slice(0, 4)}`;

  const cliente = await apiPost<{ id: string }>(request, '/api/v1/customers', {
    legalName: `Fecularia Sprint 15 ${SUFIXO} Ltda.`,
    units: [{ name: 'Planta 1', city: 'Paranavaí', state: 'PR' }],
  }, { 'Idempotency-Key': `s15-e2e-cli-${SUFIXO}` });
  const unidades = await apiGet<{ units: { id: string }[] }>(request, `/api/v1/customers/${cliente.id}`);
  const categoria = await apiPost<{ id: string }>(request, '/api/v1/item-categories', { name: `Balanças S15 ${SUFIXO}` }, {});
  const item = await apiPost<{ id: string }>(request, '/api/v1/items', {
    description: `Balança de renda S15 ${SUFIXO}`, nature: 'MATERIAL', uom: 'UN', categoryId: categoria.id, stockControlled: true,
  }, { 'Idempotency-Key': `s15-e2e-item-${SUFIXO}` });

  const pedido = await apiPost<{ id: string }>(request, '/api/v1/sales-orders', {
    customerId: cliente.id, unitId: unidades.units[0].id, contractDate: hoje,
    lines: [{ kind: 'MATERIAL', description: `Balança de renda S15 ${SUFIXO}`, quantity: '1', unitPrice: '600000.00', itemId: item.id }],
    installments: [{ dueDate: hoje, amountCents: '60000000' }],
  }, { 'Idempotency-Key': `s15-e2e-ped-${SUFIXO}` });
  await apiPost(request, `/api/v1/sales-orders/${pedido.id}/confirmations`, null, { 'If-Match': '"1"', 'Idempotency-Key': `s15-e2e-conf-${SUFIXO}` });

  // Regime de caixa (PD-023): a nota só fatura o que já foi recebido.
  const titulos = await apiGet<{ id: string; originId: string }[]>(request, '/api/v1/receivables?status=TODOS');
  const titulo = titulos.find((t) => t.originId?.startsWith(pedido.id))!;
  const contas = await apiGet<{ id: string }[]>(request, '/api/v1/bank-accounts');
  await apiPost(request, '/api/v1/settlements', {
    accountId: contas[0].id, effectiveDate: hoje, amountCents: '60000000',
    allocations: [{ titleId: titulo.id, amountCents: '60000000' }],
  }, { 'Idempotency-Key': `s15-e2e-rec-${SUFIXO}` });
  await apiPost(request, '/api/v1/documents', {
    direction: 'SAIDA', orderId: pedido.id, series: '1', number: String(Date.now()).slice(-6), issueDate: hoje, competence: competencia,
  }, { 'Idempotency-Key': `s15-e2e-nf-${SUFIXO}` });

  const fornecedor = await apiPost<{ id: string }>(request, '/api/v1/suppliers', {
    legalName: `Fornecedor Sprint 15 ${SUFIXO} Ltda.`,
  }, { 'Idempotency-Key': `s15-e2e-forn-${SUFIXO}` });
  await apiPost(request, '/api/v1/payables', {
    supplierId: fornecedor.id, category: 'MATERIAIS', competence: competencia, issueDate: hoje, totalCents: '10000000',
    installments: [{ dueDate: hoje, amountCents: '10000000' }],
  }, { 'Idempotency-Key': `s15-e2e-cp-${SUFIXO}` });
});

test('sócios, regra com reserva, simulação com retenção, confirmação com DARF, ajuste, painel e cockpit', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('Usuário', { exact: true }).fill(USUARIO);
  await page.getByLabel('Senha', { exact: true }).fill(SENHA);
  await page.getByRole('button', { name: 'OK', exact: true }).click();
  await expect(page.getByRole('menubar', { name: 'Menu principal' })).toBeVisible();

  // ───────── Cadastros → Sócios: os dois sócios da sociedade ─────────
  await abrirMenu(page, 'Cadastros', 'Sócios');
  const lista = page.getByRole('dialog', { name: 'Sócios', exact: true });
  for (const nome of [`Edson S15 ${SUFIXO}`, `Maria S15 ${SUFIXO}`]) {
    await lista.getByRole('button', { name: 'Novo' }).click();
    const ficha = page.getByRole('dialog', { name: /Dados mestre do sócio/ });
    await ficha.getByLabel('Razão social').fill(nome);
    await ficha.getByRole('button', { name: 'Adicionar' }).click();
    await expect(mensagem(page)).toContainText('adicionado com sucesso');
    await ficha.getByRole('button', { name: 'Cancelar', exact: true }).click();
  }
  await lista.getByRole('searchbox', { name: 'Localizar' }).fill(SUFIXO);
  await expect(lista).toContainText(`Edson S15 ${SUFIXO}`);
  await expect(lista).toContainText(`Maria S15 ${SUFIXO}`);
  await foto(page, '01-socios');
  await lista.getByRole('button', { name: 'Fechar' }).click();

  // ───────── Regra de distribuição: 100% com a reserva ─────────
  await abrirMenu(page, 'Contabilidade / Controladoria', 'Regras de Distribuição');
  const regras = page.getByRole('dialog', { name: 'Regras de distribuição', exact: true });
  await regras.getByRole('button', { name: 'Novo' }).click();
  // Gravada, a janela passa a se chamar "Regra RD-0001".
  const regra = page.getByRole('dialog', { name: /^Regra (de distribuição|RD-)/ });
  await regra.getByLabel('Nome').fill(`Sócios S15 ${SUFIXO}`);
  await regra.getByLabel('Em vigor desde').fill('01/01/2026');
  await escolher(page, regra.getByRole('combobox', { name: 'Sócio, linha 1' }), new RegExp(`Edson S15 ${SUFIXO}`));
  await regra.getByLabel('Percentual, linha 1').fill('90');

  // Com uma linha só de 90% e reserva 0, a tela avisa antes de tentar gravar.
  await expect(regra).toContainText('somam 90%');
  await regra.getByRole('button', { name: 'Adicionar sócio' }).click();
  await escolher(page, regra.getByRole('combobox', { name: 'Sócio, linha 2' }), new RegExp(`Maria S15 ${SUFIXO}`));
  await regra.getByLabel('Percentual, linha 2').fill('10');
  await expect(regra).not.toContainText('somam');
  await regra.getByRole('button', { name: 'Adicionar', exact: true }).click();
  await expect(mensagem(page)).toContainText('cadastrada com sucesso');
  await expect(regra.getByRole('textbox', { name: 'Regra' })).toHaveValue(/^RD-/);
  await foto(page, '02-regra');
  await regra.getByRole('button', { name: 'Cancelar', exact: true }).click();
  await regras.getByRole('button', { name: 'Fechar' }).click();

  // ───────── Simulação: o resultado da competência, o rateio e a retenção ─────────
  await abrirMenu(page, 'Contabilidade / Controladoria', 'Distribuição de Lucros');
  const distribuicoes = page.getByRole('dialog', { name: 'Distribuição de lucros', exact: true });
  await distribuicoes.getByRole('button', { name: 'Novo' }).click();
  // Simulada, a janela passa a se chamar "Distribuição DL-0001".
  const ficha = page.getByRole('dialog', { name: /^Distribuição (de lucros aos sócios|DL-)/ });
  await escolher(page, ficha.getByRole('combobox', { name: 'Regra' }), new RegExp(`Sócios S15 ${SUFIXO}`));
  await ficha.getByRole('textbox', { name: 'Competência', exact: true }).fill(competenciaBr);
  // O resultado gerencial da competência vem das notas e dos títulos (ao menos os R$ 500.000,00 criados aqui).
  await expect(ficha.getByRole('textbox', { name: 'Resultado gerencial da competência' })).toHaveValue(/^R\$ /);
  await ficha.getByRole('textbox', { name: 'Valor a distribuir' }).fill('400.000,00');
  await ficha.getByRole('button', { name: 'Simular' }).click();
  await expect(mensagem(page)).toContainText('simulada');
  await expect(ficha.getByText('Simulada', { exact: true })).toBeVisible();

  // 90% de R$ 400.000,00 = R$ 360.000,00: passa de R$ 50 mil no mês, então 10% do pagamento inteiro.
  const socios = ficha.getByRole('table', { name: 'Sócios da distribuição' });
  await expect(socios).toContainText('R$ 360.000,00');
  await expect(socios).toContainText('R$ 36.000,00');
  await expect(socios).toContainText('R$ 324.000,00');
  // Os R$ 40.000,00 do outro sócio não passam do limite do mês: sem retenção, então o IRRF da execução é só o dele.
  await expect(socios).toContainText('R$ 40.000,00');
  await expect(ficha.getByRole('textbox', { name: 'IRRF retido' })).toHaveValue('R$ 36.000,00');
  await expect(ficha.getByRole('textbox', { name: 'Líquido aos sócios' })).toHaveValue('R$ 364.000,00');
  await foto(page, '03-simulacao');

  // A memória de cálculo diz de onde vem o número e o que fica acima do limite isento.
  await ficha.getByRole('tab', { name: /Memória de cálculo/ }).click();
  await expect(ficha.getByRole('textbox', { name: 'Receita das notas de saída' })).toHaveValue(/^R\$ /);
  await expect(ficha.getByRole('textbox', { name: 'Despesas dos títulos a pagar' })).toHaveValue(/^R\$ /);
  await expect(ficha).toContainText('não o lucro contábil');
  await foto(page, '04-memoria');

  // ───────── Conferir e confirmar: um título por sócio e o DARF do IRRF ─────────
  await ficha.getByRole('button', { name: 'Conferir' }).click();
  await expect(ficha.getByText('Conferida', { exact: true })).toBeVisible();
  await ficha.getByRole('button', { name: 'Confirmar' }).click();
  const confirmacao = page.getByRole('alertdialog', { name: 'Confirmar distribuição' });
  await expect(confirmacao).toContainText('DARF do IRRF de R$ 36.000,00');
  await confirmacao.getByRole('button', { name: 'Confirmar', exact: true }).click();
  await expect(ficha.getByText('Confirmada', { exact: true })).toBeVisible();
  await expect(mensagem(page)).toContainText('títulos a pagar e o DARF do IRRF');
  await foto(page, '05-confirmada');

  // Ajuste com motivo numa execução confirmada.
  await ficha.getByRole('button', { name: 'Registrar ajuste' }).click();
  const ajuste = page.getByRole('alertdialog', { name: 'Registrar ajuste' });
  await ajuste.getByLabel('Diferença').fill('1.500,00');
  await ajuste.getByLabel('Motivo').fill('Erro no percentual da ata');
  await ajuste.getByRole('button', { name: 'Registrar', exact: true }).click();
  await expect(mensagem(page)).toContainText('registrado na distribuição');
  await ficha.getByRole('tab', { name: /Ajustes/ }).click();
  await expect(ficha.getByRole('table', { name: 'Ajustes da distribuição' })).toContainText('Erro no percentual da ata');
  await ficha.getByRole('button', { name: 'OK', exact: true }).click();
  await distribuicoes.getByRole('button', { name: 'Fechar' }).click();

  // ───────── Contas a pagar: os títulos dos sócios e o DARF ─────────
  await abrirMenu(page, 'Financeiro', 'Contas a Pagar');
  const pagar = page.getByRole('dialog', { name: 'Contas a pagar', exact: true });
  await pagar.getByRole('searchbox', { name: 'Localizar' }).fill('Distribuição de lucros');
  await expect(pagar).toContainText('R$ 324.000,00');
  await pagar.getByRole('searchbox', { name: 'Localizar' }).fill('IRRF');
  await expect(pagar).toContainText('R$ 36.000,00');
  await foto(page, '06-titulos');
  await pagar.getByRole('button', { name: 'Fechar' }).click();

  // ───────── Painel de lucros: o ano, os sócios e o aviso do limite isento ─────────
  await abrirMenu(page, 'Contabilidade / Controladoria', 'Painel de Lucros');
  const painel = page.getByRole('dialog', { name: 'Painel de lucros', exact: true });
  await expect(painel).toContainText('Resultado gerencial do ano');
  await expect(painel.getByRole('table', { name: 'Sócios no ano' })).toContainText(`Edson S15 ${SUFIXO}`);
  await expect(painel.getByRole('table', { name: 'Sócios no ano' })).toContainText('R$ 324.000,00');
  await expect(painel).toContainText('O ERP calcula o resultado gerencial');
  await foto(page, '07-painel');
  await painel.getByRole('button', { name: 'Fechar' }).click();

  // ───────── Meu cockpit: o cartão de lucros distribuídos ─────────
  await page.getByRole('tab', { name: 'Meu cockpit' }).click();
  const cockpit = page.getByRole('dialog', { name: 'Meu cockpit', exact: true });
  await expect(cockpit.getByText('Lucros distribuídos no período')).toBeVisible();
  await foto(page, '08-cockpit');
});
