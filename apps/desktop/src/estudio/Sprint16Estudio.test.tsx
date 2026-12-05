import { render, screen, waitFor, within, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { setTransport, type TransportRequest, type TransportResponse } from '../api/client';
import type { SessionUser } from '../api/types';
import { Linha, Campo } from '../screens/comum/Ficha';
import { SessionContext, sessionOf } from '../shell/SessionContext';
import { consumirBusca } from '../windows/buscaPendente';
import { WindowContext, type WindowApi } from '../windows/WindowContext';
import { DEFINICAO_PUBLICADA, ProvedorDefinicao, valorParaApi, valorParaTela, type Definicao, type Elemento } from './definicao';
import { BotoesPersonalizados, CamposPersonalizados } from './Personalizados';
import { StudioWindow } from './StudioWindow';

const ADMIN: SessionUser = {
  id: 'u-1', username: 'ana', displayName: 'Ana', profile: 'ADMINISTRADOR', profileLabel: 'Administrador',
  permissions: ['partner.read', 'partner.create', 'partner.update', 'financial_title.read', 'form_definition.edit', 'form_definition.publish'],
};
const SEM_PUBLICAR: SessionUser = { ...ADMIN, permissions: ADMIN.permissions.filter((p) => p !== 'form_definition.publish') };
const SEM_FINANCEIRO: SessionUser = { ...ADMIN, permissions: ['partner.read'] };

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

const el = (x: Partial<Elemento>): Elemento => ({
  kind: 'CAMPO', origin: 'PERSONALIZADO', key: 'x_campo', label: 'Campo', hidden: false, position: 0, section: null, fieldType: 'TEXTO',
  required: false, maxLength: 100, minValue: null, maxValue: null, decimals: null, options: [], hint: null, action: null, target: null,
  sourceField: null, ...x,
});

const definicao = (elements: Elemento[], extra: Partial<Definicao> = {}): Definicao => ({
  id: 'd-1', formKey: 'clientes', revision: 1, status: 'PUBLICADA', notes: null, basedOn: null, elements, publishedAt: '2026-12-05T12:00:00Z',
  publishedBy: 'ana', version: '2', createdAt: '2026-12-05T11:00:00Z', createdBy: 'ana', updatedAt: null, updatedBy: null, ...extra,
});

describe('Estúdio: a definição publicada nas fichas', () => {
  it('a linha do campo do sistema troca o rótulo e some quando escondida', () => {
    const d = definicao([
      el({ origin: 'SISTEMA', key: 'stateRegistration', label: 'IE', fieldType: null }),
      el({ origin: 'SISTEMA', key: 'phone2', label: null, hidden: true, fieldType: null }),
    ]);
    abrir(
      <ProvedorDefinicao definicao={d} windowId="w1">
        <Linha id="w1-stateRegistration" rotulo="Inscrição estadual"><Campo id="w1-stateRegistration" valor="" /></Linha>
        <Linha id="w1-phone2" rotulo="Telefone 2"><Campo id="w1-phone2" valor="" /></Linha>
        <Linha id="w1-phone1" rotulo="Telefone 1"><Campo id="w1-phone1" valor="" /></Linha>
      </ProvedorDefinicao>,
    );
    expect(screen.getByText('IE')).toBeInTheDocument();
    expect(screen.queryByText('Inscrição estadual')).toBeNull();
    expect(screen.queryByText('Telefone 2')).toBeNull();
    expect(screen.getByText('Telefone 1')).toBeInTheDocument();
  });

  it('sem definição (ou com uma resposta fora do formato) a ficha fica como o sistema desenhou', () => {
    abrir(
      <ProvedorDefinicao definicao={{} as Definicao} windowId="w1">
        <Linha id="w1-phone2" rotulo="Telefone 2"><Campo id="w1-phone2" valor="" /></Linha>
        <CamposPersonalizados valores={{}} onChange={vi.fn()} ro={false} erros={{}} fid={(k) => `w1-${k}`} />
      </ProvedorDefinicao>,
    );
    expect(screen.getByText('Telefone 2')).toBeInTheDocument();
  });

  it('os campos personalizados aparecem por seção, com o tipo, o obrigatório e o erro do servidor', async () => {
    const onChange = vi.fn();
    const d = definicao([
      el({ key: 'x_data', label: 'Data da visita', fieldType: 'DATA', required: true, section: 'Visita técnica' }),
      el({ key: 'x_porte', label: 'Porte', fieldType: 'LISTA', options: ['Pequeno', 'Médio'], position: 1 }),
      el({ key: 'x_oculto', label: 'Oculto', hidden: true, position: 2 }),
      el({ key: 'x_vip', label: 'Cliente VIP', fieldType: 'SIM_NAO', position: 3 }),
    ]);
    abrir(
      <ProvedorDefinicao definicao={d} windowId="w1">
        <CamposPersonalizados valores={{ x_data: '01/12/2026' }} onChange={onChange} ro={false} erros={{ 'profile.x_porte': 'Opção inválida.' }}
          fid={(k) => `w1-${k}`} />
      </ProvedorDefinicao>,
    );
    expect(screen.getByRole('region', { name: 'Visita técnica' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: 'Complementos' })).toBeInTheDocument();
    expect(screen.getByLabelText('Data da visita')).toHaveValue('01/12/2026');
    expect(screen.queryByText('Oculto')).toBeNull();
    expect(screen.getByText('Opção inválida.')).toBeInTheDocument();
    await userEvent.click(screen.getByLabelText('Cliente VIP'));
    expect(onChange).toHaveBeenCalledWith('x_vip', 'true');
  });

  it('os valores vão e voltam pelo tipo publicado', () => {
    expect(valorParaTela('DINHEIRO', 150000)).toBe('1.500,00');
    expect(valorParaApi('DINHEIRO', '1.500,00')).toBe('150000');
    expect(valorParaTela('DATA', '2026-12-01')).toBe('01/12/2026');
    expect(valorParaApi('DATA', '01/12/2026')).toBe('2026-12-01');
    expect(valorParaApi('DECIMAL', '1,5')).toBe('1.5');
    expect(valorParaApi('SIM_NAO', 'true')).toBe(true);
    expect(valorParaApi('INTEIRO', '40')).toBe('40');
    expect(valorParaApi('TEXTO', '  ')).toBeNull();
  });

  it('o botão de lista abre a tela pedindo a busca pelo código; sem permissão, fica desabilitado', async () => {
    const d = definicao([
      el({ kind: 'BOTAO', key: 'titulos', label: 'Títulos do cliente', action: 'ABRIR_LISTA', target: 'receivables', fieldType: null }),
      el({ kind: 'BOTAO', key: 'email', label: 'Escrever', action: 'ENVIAR_EMAIL', sourceField: 'email', fieldType: null, position: 1 }),
    ]);
    const win = abrir(<ProvedorDefinicao definicao={d} windowId="w1"><BotoesPersonalizados codigo="C00012" valores={{}} adicao={false} /></ProvedorDefinicao>);
    await userEvent.click(screen.getByRole('button', { name: 'Títulos do cliente' }));
    expect(win.open).toHaveBeenCalledWith('receivables', 'singleton');
    expect(consumirBusca('receivables', 'singleton')).toBe('C00012');
    // E-mail sem endereço preenchido: avisa em vez de abrir o programa de e-mail.
    await userEvent.click(screen.getByRole('button', { name: 'Escrever' }));
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ tone: 'aviso', text: expect.stringContaining('e-mail') }));
  });

  it('o botão para uma tela que o perfil não abre aparece desabilitado', () => {
    const d = definicao([el({ kind: 'BOTAO', key: 'titulos', label: 'Títulos do cliente', action: 'ABRIR_LISTA', target: 'receivables', fieldType: null })]);
    abrir(<ProvedorDefinicao definicao={d} windowId="w1"><BotoesPersonalizados codigo="C00012" valores={{}} adicao={false} /></ProvedorDefinicao>, SEM_FINANCEIRO);
    expect(screen.getByRole('button', { name: 'Títulos do cliente' })).toBeDisabled();
  });
});

describe('Estúdio: o editor', () => {
  const estudio = (draft: Definicao | null, published: Definicao | null = null) => ({ formKey: 'clientes', title: 'Clientes', draft, published });
  const transporte = (estado: { draft: Definicao | null }, posts: TransportRequest[]) => async (req: TransportRequest) => {
    if (req.path === '/api/v1/studio/forms/clientes' && req.method === 'GET') return resposta(200, estudio(estado.draft));
    if (req.path === '/api/v1/studio/screens') return resposta(200, [{ window: 'receivables', label: 'Contas a Receber', module: 'Financeiro' }]);
    if (req.path === '/api/v1/studio/forms/clientes/draft' && req.method === 'POST') {
      posts.push(req);
      estado.draft = definicao([], { status: 'RASCUNHO', version: '1' });
      return resposta(200, estado.draft, { etag: '"1"' });
    }
    if (req.path === '/api/v1/studio/forms/clientes/draft' && req.method === 'PUT') {
      posts.push(req);
      const corpo = JSON.parse(req.body!);
      estado.draft = definicao(corpo.elements.map((e: Elemento, i: number) => ({ ...e, key: e.key ?? 'x_data_da_visita', position: i })),
        { status: 'RASCUNHO', version: '2' });
      return resposta(200, estado.draft, { etag: '"2"' });
    }
    if (req.path === '/api/v1/studio/forms/clientes/publication') {
      posts.push(req);
      estado.draft = null;
      return resposta(200, definicao([], { status: 'PUBLICADA', revision: 1 }));
    }
    if (req.method === 'GET') return resposta(200, req.path.includes('?') || req.path.endsWith('s') ? [] : {});
    return resposta(404, { code: 'NOT_FOUND', message: 'x', details: [] });
  };

  it('abre a edição, cria um campo pela paleta, grava o rascunho com a versão e publica', async () => {
    const estado = { draft: null as Definicao | null };
    const posts: TransportRequest[] = [];
    setTransport(transporte(estado, posts));
    const publicada = vi.fn();
    window.addEventListener(DEFINICAO_PUBLICADA, publicada);
    const win = abrir(<StudioWindow recordKey="clientes" />);

    await waitFor(() => expect(screen.getByRole('button', { name: 'Abrir edição' })).toBeEnabled());
    // Fora da edição, a paleta fica desabilitada.
    expect(within(screen.getByRole('complementary', { name: 'Paleta' })).getByRole('button', { name: /Data/ })).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: 'Abrir edição' }));
    await waitFor(() => expect(screen.getByText('Em edição')).toBeInTheDocument());

    // Clicar na peça da paleta põe o campo no fim e o escolhe no inspetor.
    await userEvent.click(within(screen.getByRole('complementary', { name: 'Paleta' })).getByRole('button', { name: /^.*Data$/ }));
    const inspetor = screen.getByRole('complementary', { name: 'Inspetor' });
    expect(within(inspetor).getByLabelText('Chave')).toHaveValue('definida ao gravar');
    fireEvent.change(within(inspetor).getByLabelText('Rótulo'), { target: { value: 'Data da visita' } });
    await userEvent.click(within(inspetor).getByLabelText('Obrigatório'));

    await userEvent.click(screen.getByRole('button', { name: 'Gravar rascunho' }));
    await waitFor(() => expect(posts.some((p) => p.method === 'PUT')).toBe(true));
    const put = posts.find((p) => p.method === 'PUT')!;
    expect(put.headers?.['If-Match']).toBe('"1"');
    // O campo novo vai sem chave: o servidor a tira do rótulo.
    expect(JSON.parse(put.body!).elements).toEqual([expect.objectContaining({ key: null, label: 'Data da visita', fieldType: 'DATA', required: true })]);
    await waitFor(() => expect(within(inspetor).getByLabelText('Chave')).toHaveValue('x_data_da_visita'));

    await userEvent.click(screen.getByRole('button', { name: 'Publicar' }));
    await waitFor(() => expect(posts.some((p) => p.path.endsWith('/publication'))).toBe(true));
    expect(posts.find((p) => p.path.endsWith('/publication'))!.headers?.['If-Match']).toBe('"2"');
    expect(publicada).toHaveBeenCalled();
    expect(win.notify).toHaveBeenCalledWith(expect.objectContaining({ tone: 'sucesso', text: expect.stringContaining('publicada na revisão 1') }));
    window.removeEventListener(DEFINICAO_PUBLICADA, publicada);
  });

  it('sem form_definition.publish, edita o rascunho mas não vê Publicar', async () => {
    const estado = { draft: definicao([], { status: 'RASCUNHO', version: '1' }) as Definicao | null };
    setTransport(transporte(estado, []));
    abrir(<StudioWindow recordKey="clientes" />, SEM_PUBLICAR);
    await waitFor(() => expect(screen.getByText('Em edição')).toBeInTheDocument());
    expect(screen.getByRole('button', { name: 'Gravar rascunho' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Publicar' })).toBeNull();
  });

  it('o erro do servidor aparece no inspetor, ligado ao elemento', async () => {
    const estado = { draft: definicao([el({ key: 'x_porte', label: 'Porte', fieldType: 'LISTA', options: [] })], { status: 'RASCUNHO', version: '1' }) as Definicao | null };
    setTransport(async (req) => {
      if (req.method === 'PUT') {
        return resposta(422, { code: 'FORM_DEFINITION_INVALID', message: 'Corrija os campos indicados.',
          details: [{ field: 'elements[0].options', message: 'Informe ao menos uma opção da lista.' }] });
      }
      return transporte(estado, [])(req);
    });
    abrir(<StudioWindow recordKey="clientes" />);
    await waitFor(() => expect(screen.getByText('Em edição')).toBeInTheDocument());
    fireEvent.change(screen.getByLabelText('Observações da revisão'), { target: { value: 'Teste' } });
    await userEvent.click(screen.getByRole('button', { name: 'Gravar rascunho' }));
    await waitFor(() => expect(screen.getByRole('list', { name: 'Problemas do rascunho' })).toHaveTextContent('Porte: Informe ao menos uma opção da lista.'));
  });
});
