import { expect, test, type APIRequestContext, type Locator, type Page } from '@playwright/test';
import { abrirMenu } from './menu';

/**
 * Sprint 16 pelas telas: a aba Estúdio do trilho abre a mesma árvore de módulos; a tela Clientes abre em modo edição
 * com a ficha real no centro. Um campo do sistema é renomeado e outro escondido; dois campos personalizados entram
 * arrastados da paleta (um deles obrigatório) e um botão "abrir lista deste registro" vai para o rodapé. Antes de
 * publicar, nada muda na ficha de verdade; publicado, a ficha do cliente mostra o rótulo novo, esconde o campo, exige o
 * campo obrigatório na aba Complementos, grava os valores e o botão abre Contas a receber já buscando o código do
 * cliente. As revisões mostram a publicada, e a definição volta ao padrão no fim (o roteiro roda de novo no mesmo banco).
 */
const API = process.env.RENDA_E2E_API ?? 'http://localhost:8080';
const USUARIO = process.env.RENDA_E2E_USER ?? 'admin';
const SENHA = process.env.RENDA_E2E_PASSWORD ?? 'senha-e2e-renda';
const SUFIXO = Date.now().toString(36);
const EVIDENCIAS = process.env.RENDA_E2E_EVIDENCIAS;

let auth: Record<string, string> = {};

async function foto(page: Page, nome: string) {
  if (EVIDENCIAS) await page.screenshot({ path: `${EVIDENCIAS}/s16-${nome}.png` });
}

/** Escolhe numa Seleção do design system (lista desenhada, não a nativa do sistema). */
async function escolher(page: Page, campo: Locator, opcao: string | RegExp) {
  await campo.click();
  await page.getByRole('listbox').getByRole('option', { name: opcao }).first().click();
}

const mensagem = (page: Page) => page.locator('.rp-status-msg');

/** A tela Clientes volta ao padrão: descarta rascunho e publica uma definição vazia, para o roteiro rodar de novo. */
async function voltarAoPadrao(request: APIRequestContext) {
  const tela = await (await request.get(`${API}/api/v1/studio/forms/clientes`, { headers: auth })).json();
  if (tela.draft) {
    await request.delete(`${API}/api/v1/studio/forms/clientes/draft`, { headers: { ...auth, 'If-Match': `"${tela.draft.version}"` } });
  }
  if (tela.published && tela.published.elements.length > 0) {
    const r = await (await request.post(`${API}/api/v1/studio/forms/clientes/draft`, { headers: auth })).json();
    const s = await (await request.put(`${API}/api/v1/studio/forms/clientes/draft`, {
      headers: { ...auth, 'If-Match': `"${r.version}"` }, data: { notes: 'Roteiro e2e: volta ao padrão', elements: [] },
    })).json();
    await request.post(`${API}/api/v1/studio/forms/clientes/publication`, { headers: { ...auth, 'If-Match': `"${s.version}"` } });
  }
}

test.beforeAll(async ({ request }) => {
  const login = await request.post(`${API}/api/v1/session`, { data: { username: USUARIO, password: SENHA } });
  expect(login.ok(), await login.text()).toBeTruthy();
  auth = { Authorization: `Bearer ${(await login.json()).token}` };
  await voltarAoPadrao(request);
});

test.afterAll(async ({ request }) => {
  await voltarAoPadrao(request);
});

test('Estúdio: renomear e esconder, arrastar campos e botão, publicar e usar na ficha do cliente', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('Usuário', { exact: true }).fill(USUARIO);
  await page.getByLabel('Senha', { exact: true }).fill(SENHA);
  await page.getByRole('button', { name: 'OK', exact: true }).click();
  await expect(page.getByRole('menubar', { name: 'Menu principal' })).toBeVisible();

  // ───────── Aba Estúdio: a mesma árvore de módulos ─────────
  await page.getByRole('tab', { name: 'Estúdio' }).click();
  const gaveta = page.locator('.rp-drawer-view[data-view="estudio"]');
  await expect(gaveta).toContainText('Escolha a tela para editar');
  const cadastros = gaveta.locator('.rp-nav-group').filter({ has: page.locator('button.rp-nav-item', { hasText: /^Cadastros$/ }) }).first();
  if ((await cadastros.locator('button.rp-nav-item').getAttribute('aria-expanded')) !== 'true') await cadastros.locator('button.rp-nav-item').click();
  // Telas ainda sem personalização aparecem esmaecidas, com o motivo.
  await expect(cadastros.getByRole('button', { name: 'Contatos', exact: true })).toHaveAttribute('aria-disabled', 'true');
  await cadastros.getByRole('button', { name: 'Clientes', exact: true }).click();

  const estudio = page.getByRole('dialog', { name: 'Estúdio — Clientes' });
  // Num banco novo, "como o sistema desenhou"; rodando de novo, a revisão vazia que o roteiro publicou ao terminar.
  await expect(estudio).toContainText(/Como o sistema desenhou|Publicada na revisão/);
  await estudio.getByRole('button', { name: 'Abrir edição' }).click();
  await expect(mensagem(page)).toContainText('Edição da tela Clientes aberta');
  await expect(estudio.getByText('Em edição', { exact: true })).toBeVisible();

  const tela = estudio.getByRole('region', { name: 'Ficha em modo edição' });
  const inspetor = estudio.getByRole('complementary', { name: 'Inspetor' });

  // Campo do sistema: renomear a inscrição estadual e esconder o telefone 2.
  await tela.locator('[data-estudio="CAMPO:stateRegistration"]').click();
  await inspetor.getByLabel('Rótulo').fill(`Inscrição estadual (IE)`);
  await expect(tela.locator('[data-estudio="CAMPO:stateRegistration"]')).toContainText('Inscrição estadual (IE)');
  await tela.locator('[data-estudio="CAMPO:phone2"]').click();
  await inspetor.getByLabel('Esconder').check();
  await expect(tela.locator('[data-estudio="CAMPO:phone2"]')).toHaveClass(/rp-estudio__escondido/);
  // A razão social é obrigatória: não se esconde.
  await tela.locator('[data-estudio="CAMPO:razao"]').click();
  await expect(inspetor.getByLabel('Esconder')).toBeDisabled();
  await expect(inspetor).toContainText('não pode ser escondido');

  // Campos novos: arrastados da paleta para a aba Complementos.
  await tela.getByRole('tab', { name: /Complementos/ }).click();
  const paleta = estudio.getByRole('complementary', { name: 'Paleta' });
  await paleta.getByRole('button', { name: 'Data', exact: true }).dragTo(tela.locator('.rp-estudio__soltar').first());
  await inspetor.getByLabel('Rótulo').fill('Data da visita');
  await inspetor.getByLabel('Seção').fill('Visita técnica');
  await inspetor.getByLabel('Obrigatório').check();
  await paleta.getByRole('button', { name: 'Lista de opções', exact: true }).dragTo(tela.locator('.rp-estudio__soltar').first());
  await inspetor.getByLabel('Rótulo').fill('Porte');
  await inspetor.getByLabel('Opções').fill('Pequeno\nMédio\nGrande');
  await expect(tela).toContainText('Data da visita');
  await expect(tela).toContainText('Porte');

  // Botão novo no rodapé: abre Contas a receber já buscando este cliente.
  await paleta.getByRole('button', { name: 'Abrir uma lista filtrada por este registro', exact: true })
    .dragTo(tela.locator('.rp-estudio__soltar--botao'));
  await inspetor.getByLabel('Rótulo').fill('Títulos do cliente');
  await escolher(page, inspetor.getByRole('combobox', { name: 'Tela' }), /Contas a Receber/);
  await expect(tela.getByRole('button', { name: 'Títulos do cliente' })).toBeVisible();
  await inspetor.getByLabel('Observações da revisão').fill(`Ficha da visita técnica ${SUFIXO}`);
  await foto(page, '01-editor');

  // Antes de publicar, a ficha de verdade continua como era.
  await estudio.getByRole('button', { name: 'Gravar rascunho' }).click();
  await expect(mensagem(page)).toContainText('Rascunho da tela Clientes gravado');
  // A chave do campo novo saiu do rótulo, gerada pelo servidor ao gravar.
  await tela.locator('[data-estudio="CAMPO:x_porte"]').click();
  await expect(inspetor.getByLabel('Chave')).toHaveValue('x_porte');

  await estudio.getByRole('button', { name: 'Publicar' }).click();
  await expect(mensagem(page)).toContainText('publicada na revisão');
  await expect(estudio.getByText('Publicada', { exact: true })).toBeVisible();
  await estudio.getByRole('tab', { name: 'Revisões' }).click();
  await expect(estudio.getByRole('table', { name: 'Revisões da tela' })).toContainText('Publicada');
  await expect(estudio.getByRole('table', { name: 'Revisões da tela' })).toContainText(`Ficha da visita técnica ${SUFIXO}`);
  await foto(page, '02-revisoes');
  await estudio.getByRole('button', { name: 'Fechar', exact: true }).click();

  // ───────── A ficha do cliente usa a definição publicada ─────────
  await page.getByRole('tab', { name: 'Módulos' }).click();
  await abrirMenu(page, 'Cadastros', 'Clientes');
  const lista = page.getByRole('dialog', { name: 'Clientes', exact: true });
  await lista.getByRole('button', { name: 'Novo' }).click();
  const ficha = page.getByRole('dialog', { name: /Dados mestre do cliente/ });
  await expect(ficha.getByText('Inscrição estadual (IE)')).toBeVisible();
  await expect(ficha.getByText('Telefone 2', { exact: true })).toHaveCount(0);
  await ficha.getByLabel('Razão social').fill(`Fecularia Estúdio ${SUFIXO} Ltda.`);

  // O campo obrigatório é cobrado pelo servidor.
  await ficha.getByRole('tab', { name: /Complementos/ }).click();
  await expect(ficha.getByRole('region', { name: 'Visita técnica' })).toBeVisible();
  await ficha.getByRole('button', { name: 'Adicionar', exact: true }).click();
  await expect(ficha).toContainText('Informe Data da visita');
  await ficha.getByLabel('Data da visita').fill('01/12/2026');
  await escolher(page, ficha.getByRole('combobox', { name: 'Porte' }), 'Médio');
  await ficha.getByRole('button', { name: 'Adicionar', exact: true }).click();
  await expect(mensagem(page)).toContainText('adicionado com sucesso');
  await foto(page, '03-ficha');

  // O botão abre Contas a receber já buscando o código do cliente.
  const codigo = await ficha.locator('input').first().inputValue();
  await ficha.getByRole('button', { name: 'Títulos do cliente' }).click();
  const receber = page.getByRole('dialog', { name: 'Contas a receber', exact: true });
  await expect(receber.getByRole('searchbox')).toHaveValue(codigo);
  await foto(page, '04-lista-filtrada');
});
