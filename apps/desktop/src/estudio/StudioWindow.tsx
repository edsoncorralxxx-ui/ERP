import { useCallback, useEffect, useMemo, useRef, useState, type DragEvent, type MouseEvent, type ReactNode, type KeyboardEvent } from 'react';
import { api, type ApiError } from '../api/client';
import type { HistoryEntry } from '../api/types';
import { dataHora } from '../format';
import { PartnerWindow } from '../screens/PartnerWindow';
import { ItemWindow } from '../screens/ItemWindow';
import { GradeHistorico } from '../screens/comum/GradeHistorico';
import { LinhaResto } from '../screens/comum/LinhaResto';
import { Selecao } from '../screens/comum/Selecao';
import { Dialog } from '../shell/Dialog';
import { useSession } from '../shell/SessionContext';
import { WindowContext, useWindow, type WindowApi } from '../windows/WindowContext';
import {
  ACAO_BOTAO, ARRASTO, DEFINICAO_PUBLICADA, ProvedorDefinicao, TIPO_CAMPO, type AcaoBotao, type Definicao, type Elemento, type TipoCampo,
} from './definicao';

type StudioDto = { formKey: string; title: string; draft: Definicao | null; published: Definicao | null };
type Revisao = {
  id: string; revision: number; status: 'RASCUNHO' | 'PUBLICADA' | 'SUBSTITUIDA'; notes: string | null; basedOn: number | null; fields: number;
  custom: number; buttons: number; publishedAt: string | null; publishedBy: string | null; createdAt: string; createdBy: string;
};
type Tela = { window: string; label: string; module: string };
type Tab = 'tela' | 'revisoes' | 'historico';

/** Telas de parceiro e de item: a ficha que o Estúdio desenha em modo edição. */
const FICHA: Record<string, { papel?: string; tipo?: string }> = {
  clientes: { papel: 'CLIENTE' }, fornecedores: { papel: 'FORNECEDOR' }, transportadoras: { papel: 'TRANSPORTADORA' }, socios: { papel: 'SOCIO' },
  produtos: { tipo: 'PRODUTO' }, servicos: { tipo: 'SERVICO' }, materiais: { tipo: 'MATERIAL' },
};
/** Campos do sistema que o cadastro exige: não se escondem (o servidor confere de novo). */
const PROTEGIDOS = new Set(['codigo', 'razao', 'cnpj', 'descricao', 'uom', 'categoria']);
const SITUACAO: Record<Revisao['status'], string> = { RASCUNHO: 'Rascunho', PUBLICADA: 'Publicada', SUBSTITUIDA: 'Substituída' };

const vazioCampo = (key: string, tipo: TipoCampo, label: string): Elemento => ({
  kind: 'CAMPO', origin: 'PERSONALIZADO', key, label, hidden: false, position: 0, section: null, fieldType: tipo, required: false,
  maxLength: tipo === 'TEXTO' ? 100 : null, minValue: null, maxValue: null, decimals: tipo === 'DECIMAL' ? 2 : null,
  options: tipo === 'LISTA' ? ['Opção 1', 'Opção 2'] : [], hint: null, action: null, target: null, sourceField: null,
});
const vazioBotao = (key: string, acao: AcaoBotao, label: string): Elemento => ({
  kind: 'BOTAO', origin: 'PERSONALIZADO', key, label, hidden: false, position: 0, section: null, fieldType: null, required: false,
  maxLength: null, minValue: null, maxValue: null, decimals: null, options: [], hint: null, action: acao, target: null,
  sourceField: acao === 'ENVIAR_EMAIL' ? 'email' : null,
});
const refDe = (e: Elemento) => `${e.kind}:${e.key}`;

/**
 * Estúdio — editor de uma tela (Sprint 16). À esquerda, a paleta: tipos de campo e funções de botão, para arrastar
 * para a ficha (ou clicar). No centro, a própria ficha em modo edição: clicar num campo o escolhe; arrastar reordena; a
 * aba Complementos recebe os campos novos e o rodapé, os botões. À direita, o inspetor do elemento escolhido. Nada muda
 * nas fichas antes de Publicar; cada publicação é uma revisão que pode ser restaurada.
 */
export function StudioWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const [dto, setDto] = useState<StudioDto | null>(null);
  const [elementos, setElementos] = useState<Elemento[]>([]);
  const [notas, setNotas] = useState('');
  const [versao, setVersao] = useState<string | null>(null);
  const [alterado, setAlterado] = useState(false);
  const [sel, setSel] = useState<string | null>(null);
  const [infoSistema, setInfoSistema] = useState<Record<string, { rotulo: string; req: boolean }>>({});
  const [telas, setTelas] = useState<Tela[]>([]);
  const [tab, setTab] = useState<Tab>('tela');
  const [revisoes, setRevisoes] = useState<Revisao[] | null>(null);
  const [historico, setHistorico] = useState<HistoryEntry[] | null>(null);
  const [problemas, setProblemas] = useState<{ ref: string | null; texto: string }[]>([]);
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [ocupado, setOcupado] = useState(false);
  const [descartar, setDescartar] = useState(false);
  const novos = useRef(0);
  // Chaves provisórias dos elementos ainda não gravados: vão sem chave, e o servidor a tira do rótulo.
  const provisorias = useRef(new Set<string>());

  const rascunho = dto?.draft ?? null;
  const publicada = dto?.published ?? null;
  const emEdicao = !!rascunho;
  const podePublicar = can('form_definition.publish');
  const chavesPublicadas = useMemo(() => new Set((publicada?.elements ?? []).filter((e) => e.origin === 'PERSONALIZADO').map(refDe)), [publicada]);

  useEffect(() => win.setDirty(alterado), [alterado, win]);
  useEffect(() => win.setTitle?.(`Estúdio — ${dto?.title ?? recordKey}`), [dto, recordKey, win]);

  const aplicar = (d: StudioDto) => {
    setDto(d);
    const base = d.draft ?? d.published;
    setElementos(base?.elements ?? []);
    setNotas(base?.notes ?? '');
    setVersao(d.draft?.version ?? null);
    setAlterado(false);
    setProblemas([]);
    provisorias.current.clear();
    setRevisoes(null);
    setHistorico(null);
  };

  const carregar = useCallback(async () => {
    setErroCarga(null);
    try {
      const [f, t] = await Promise.all([
        api.get<StudioDto>(`/api/v1/studio/forms/${recordKey}`),
        api.get<Tela[]>('/api/v1/studio/screens'),
      ]);
      aplicar(f.data);
      setTelas(t.data);
    } catch (e) {
      const x = e as ApiError;
      setErroCarga(x.isNetwork ? 'Sem conexão com o servidor. Tente de novo quando a conexão voltar.' : `${x.message} (${x.code})`);
    }
  }, [recordKey]);

  useEffect(() => void carregar(), [carregar]);

  useEffect(() => {
    if (tab === 'revisoes' && revisoes === null) {
      api.get<Revisao[]>(`/api/v1/studio/forms/${recordKey}/revisions`).then((r) => setRevisoes(r.data)).catch(() => setRevisoes([]));
    }
    if (tab === 'historico' && historico === null) {
      api.get<HistoryEntry[]>(`/api/v1/studio/forms/${recordKey}/history`).then((r) => setHistorico(r.data)).catch(() => setHistorico([]));
    }
  }, [tab, recordKey, revisoes, historico]);

  const falha = (e: unknown, enviados?: Elemento[]) => {
    const x = e as ApiError;
    if (x.status === 422) {
      setProblemas((x.details ?? []).map((d) => {
        const m = /^elements\[(\d+)]/.exec(d.field ?? '');
        const alvo = m && enviados ? enviados[Number(m[1])] : undefined;
        return { ref: alvo ? refDe(alvo) : null, texto: `${alvo?.label ?? (d.field === 'notes' ? 'Observações' : 'Tela')}: ${d.message}` };
      }));
    }
    winRef.current.notify({
      tone: x.isConflict || x.status === 412 ? 'aviso' : 'erro',
      text: x.status === 412 ? `O rascunho foi alterado por outra pessoa; recarregue a tela (${x.code})` : `${x.message} (${x.code}) [${x.correlationId ?? '—'}]`,
    });
  };

  // ───────────── Comandos ─────────────

  const abrirEdicao = async () => {
    setOcupado(true);
    try {
      await api.post<Definicao>(`/api/v1/studio/forms/${recordKey}/draft`, null);
      await carregar();
      winRef.current.notify({ tone: 'sucesso', text: `Edição da tela ${dto?.title ?? ''} aberta: as fichas só mudam ao publicar` });
    } catch (e) {
      falha(e);
    } finally {
      setOcupado(false);
    }
  };

  /** A lista na ordem que o servidor guarda: campos do sistema, personalizados e botões; a posição é o índice. */
  const ordenados = (lista: Elemento[]) => [
    ...lista.filter((e) => e.kind === 'CAMPO' && e.origin === 'SISTEMA'),
    ...lista.filter((e) => e.kind === 'CAMPO' && e.origin === 'PERSONALIZADO'),
    ...lista.filter((e) => e.kind === 'BOTAO'),
  ];

  const salvar = async (): Promise<boolean> => {
    if (!versao) return false;
    setOcupado(true);
    const enviados = ordenados(elementos);
    try {
      const r = await api.put<Definicao>(`/api/v1/studio/forms/${recordKey}/draft`, {
        notes: notas.trim() || null,
        elements: enviados.map((e) => ({ ...e, key: provisorias.current.has(refDe(e)) ? null : e.key })),
      }, `"${versao}"`);
      setDto((d) => (d ? { ...d, draft: r.data } : d));
      // As chaves geradas pelo servidor substituem as provisórias, na mesma ordem.
      setElementos(r.data.elements);
      setVersao(r.data.version);
      setAlterado(false);
      setProblemas([]);
      if (sel && provisorias.current.has(sel)) {
        const i = enviados.findIndex((e) => refDe(e) === sel);
        const novo = r.data.elements.find((e) => e.position === i);
        setSel(novo ? refDe(novo) : null);
      }
      provisorias.current.clear();
      winRef.current.notify({ tone: 'sucesso', text: `Rascunho da tela ${dto?.title ?? ''} gravado (revisão ${r.data.revision})` });
      return true;
    } catch (e) {
      falha(e, enviados);
      return false;
    } finally {
      setOcupado(false);
    }
  };

  // Cmd+S grava o rascunho. A função registrada é estável (lê o estado por referência): registrar uma nova a cada
  // desenho faria o app redesenhar o Estúdio em laço.
  const salvarRef = useRef(salvar);
  salvarRef.current = salvar;
  const salvarEstavel = useCallback(() => salvarRef.current(), []);
  const podeSalvar = emEdicao && alterado && !ocupado;
  useEffect(() => win.registerCommands({ save: podeSalvar ? salvarEstavel : undefined }), [podeSalvar, salvarEstavel, win]);

  const publicar = async () => {
    if (alterado && !(await salvar())) return;
    setOcupado(true);
    try {
      const atual = await api.get<StudioDto>(`/api/v1/studio/forms/${recordKey}`);
      const r = await api.post<Definicao>(`/api/v1/studio/forms/${recordKey}/publication`, null, { 'If-Match': `"${atual.data.draft?.version}"` });
      window.dispatchEvent(new CustomEvent(DEFINICAO_PUBLICADA, { detail: recordKey }));
      winRef.current.notify({ tone: 'sucesso', text: `Tela ${dto?.title ?? ''} publicada na revisão ${r.data.revision}: as fichas já usam a nova versão` });
      await carregar();
    } catch (e) {
      falha(e);
    } finally {
      setOcupado(false);
    }
  };

  const confirmarDescarte = async () => {
    setDescartar(false);
    setOcupado(true);
    try {
      await api.del(`/api/v1/studio/forms/${recordKey}/draft`, { 'If-Match': `"${versao}"` });
      winRef.current.notify({ tone: 'sucesso', text: `Rascunho da tela ${dto?.title ?? ''} descartado; a versão publicada continua valendo` });
      setSel(null);
      await carregar();
    } catch (e) {
      falha(e);
    } finally {
      setOcupado(false);
    }
  };

  const restaurar = async (rev: number) => {
    setOcupado(true);
    try {
      await api.post<Definicao>(`/api/v1/studio/forms/${recordKey}/revisions/${rev}/restoration`, null);
      winRef.current.notify({ tone: 'sucesso', text: `Revisão ${rev} restaurada como rascunho: confira e publique` });
      setTab('tela');
      await carregar();
    } catch (e) {
      falha(e);
    } finally {
      setOcupado(false);
    }
  };

  // ───────────── Edição local ─────────────

  const mudar = (fn: (lista: Elemento[]) => Elemento[]) => {
    if (!emEdicao) return;
    setElementos((l) => fn(l));
    setAlterado(true);
  };

  const adicionar = (dados: string, antesDe: string | null) => {
    const n = ++novos.current;
    let novo: Elemento | null = null;
    if (dados.startsWith('novo:')) {
      const tipo = dados.slice(5) as TipoCampo;
      novo = vazioCampo(`x_novo_${n}`, tipo, `${TIPO_CAMPO[tipo]} ${n}`);
    } else if (dados.startsWith('novo-botao:')) {
      const acao = dados.slice(11) as AcaoBotao;
      novo = vazioBotao(`novo_${n}`, acao, acao === 'ENVIAR_EMAIL' ? 'Escrever e-mail' : acao === 'ABRIR_LISTA' ? 'Ver lista' : 'Abrir tela');
    }
    if (!novo) return;
    const e = novo;
    provisorias.current.add(refDe(e));
    mudar((l) => inserir(l, e, antesDe));
    setSel(refDe(e));
  };

  const inserir = (l: Elemento[], e: Elemento, antesDe: string | null) => {
    const resto = l.filter((x) => refDe(x) !== refDe(e));
    const i = antesDe ? resto.findIndex((x) => refDe(x) === antesDe) : -1;
    return i < 0 ? [...resto, e] : [...resto.slice(0, i), e, ...resto.slice(i)];
  };

  const soltar = (zona: 'CAMPO' | 'BOTAO', dados: string, antesDe: string | null) => {
    if (!emEdicao) {
      winRef.current.notify({ tone: 'aviso', text: 'Abra a edição da tela antes de mudar.' });
      return;
    }
    if (dados.startsWith('mover:')) {
      const ref = dados.slice(6);
      const e = elementos.find((x) => refDe(x) === ref);
      if (!e || !ref.startsWith(`${zona}:`)) return;
      if (antesDe !== ref) mudar((l) => inserir(l, e, antesDe));
      return;
    }
    if ((zona === 'CAMPO') !== dados.startsWith('novo:')) {
      winRef.current.notify({ tone: 'aviso', text: zona === 'CAMPO' ? 'Botões vão para o rodapé da ficha.' : 'Campos vão para a aba Complementos.' });
      return;
    }
    adicionar(dados, antesDe);
  };

  const selecionar = (ref: string, info?: { rotulo: string; req: boolean }) => {
    setSel(ref);
    if (info) setInfoSistema((m) => ({ ...m, [ref]: info }));
  };

  const atual = sel ? elementos.find((e) => refDe(e) === sel) : undefined;
  const sistemaSel = sel?.startsWith('CAMPO:') && !sel.startsWith('CAMPO:x_') ? sel.slice(6) : null;

  const setAtual = (patch: Partial<Elemento>) => {
    if (!sel) return;
    if (!atual && sistemaSel) {
      // Primeira mudança num campo do sistema: ele entra na definição.
      mudar((l) => [...l, { ...vazioCampo(sistemaSel, 'TEXTO', ''), origin: 'SISTEMA', fieldType: null, maxLength: null, label: null, options: [], ...patch }]);
      return;
    }
    mudar((l) => l.map((e) => (refDe(e) === sel ? { ...e, ...patch } : e)));
  };

  const mover = (delta: number) => {
    if (!atual) return;
    mudar((l) => {
      const mesmos = l.filter((e) => e.kind === atual.kind && e.origin === atual.origin);
      const i = mesmos.findIndex((e) => refDe(e) === sel);
      const j = i + delta;
      if (j < 0 || j >= mesmos.length) return l;
      const reord = [...mesmos];
      [reord[i], reord[j]] = [reord[j], reord[i]];
      return [...l.filter((e) => !(e.kind === atual.kind && e.origin === atual.origin)), ...reord];
    });
  };

  const remover = () => {
    if (!sel) return;
    mudar((l) => l.filter((e) => refDe(e) !== sel));
    setSel(null);
  };

  // ───────────── A ficha em modo edição ─────────────

  const definicaoTela = useMemo<Definicao | null>(() => (dto
    ? { ...(dto.draft ?? dto.published ?? ({} as Definicao)), formKey: recordKey, elements: ordenados(elementos).map((e, i) => ({ ...e, position: i })) }
    : null), [dto, elementos, recordKey]); // eslint-disable-line react-hooks/exhaustive-deps
  const modoEstudio = useMemo(() => ({ selecionado: sel, selecionar, soltar }), [sel, elementos, emEdicao]); // eslint-disable-line react-hooks/exhaustive-deps
  const winFicha = useMemo<WindowApi>(() => ({
    windowId: `${win.windowId}-tela`,
    setDirty: () => undefined,
    registerCommands: () => undefined,
    setTitle: () => undefined,
    notify: (m) => winRef.current.notify(m),
    requestClose: () => undefined,
    open: () => undefined,
  }), [win.windowId]);
  // Na ficha de amostra, só as abas e os alvos do Estúdio respondem: nenhum botão dela grava ou abre nada.
  const bloquear = (e: MouseEvent | KeyboardEvent) => {
    const t = e.target as HTMLElement;
    if (t.closest('[role="tab"], .rp-estudio__alvo, .rp-estudio__soltar, [data-estudio]')) return;
    if ('key' in e && e.key !== 'Enter' && e.key !== ' ') return;
    e.preventDefault();
    e.stopPropagation();
  };
  const ficha = FICHA[recordKey];

  const peca = (dados: string, rotulo: string, icone: string) => (
    <button key={dados} type="button" className="rp-estudio__peca" draggable disabled={!emEdicao}
      onDragStart={(e: DragEvent) => { e.dataTransfer.setData(ARRASTO, dados); e.dataTransfer.effectAllowed = 'copyMove'; }}
      onClick={() => adicionar(dados, null)} title={`Arraste para a ficha (ou clique para pôr no fim): ${rotulo}`}>
      <i className={`rp-ico rp-ico-${icone}`} aria-hidden="true" /> {rotulo}
    </button>
  );

  const campoForm = (rotulo: string, controle: ReactNode, id?: string) => (
    <>
      {id ? <label className="rp-label" htmlFor={id}>{rotulo}</label> : <span className="rp-label">{rotulo}</span>}
      <span />
      {controle}
    </>
  );
  const fid = (k: string) => `${win.windowId}-insp-${k}`;
  const ro = !emEdicao;

  const inspetor = () => {
    if (!sel) return <p className="rp-estudio__aviso">Clique num campo ou botão da ficha para ver e mudar as propriedades dele. Arraste da paleta para criar.</p>;
    if (sistemaSel) {
      const info = infoSistema[sel];
      const protegido = PROTEGIDOS.has(sistemaSel) || !!info?.req;
      return (
        <div className="rp-form">
          {campoForm('Campo', <input className="rp-field rp-field--readonly" readOnly value={info?.rotulo ?? sistemaSel} aria-label="Campo do sistema" />)}
          {campoForm('Rótulo', (
            <input id={fid('rot')} className={`rp-field${ro ? ' rp-field--readonly' : ''}`} readOnly={ro} maxLength={60} placeholder={info?.rotulo ?? ''}
              value={atual?.label ?? ''} onChange={(e) => setAtual({ label: e.target.value || null })} />
          ), fid('rot'))}
          {campoForm('Esconder', (
            <input id={fid('esc')} type="checkbox" checked={!!atual?.hidden} disabled={ro || protegido}
              onChange={(e) => setAtual({ hidden: e.target.checked })} />
          ), fid('esc'))}
          {protegido && <><span /><span /><p className="rp-estudio__aviso">Obrigatório no cadastro: não pode ser escondido.</p></>}
          <span /><span />
          <p className="rp-estudio__aviso">Campo do sistema: a regra dele (tipo, tamanho, validação) fica no cadastro. Aqui só o rótulo e a visibilidade.</p>
          {atual && !ro && <><span /><span /><span><button type="button" className="rp-btn" onClick={remover}>Voltar ao padrão</button></span></>}
        </div>
      );
    }
    if (!atual) return <p className="rp-estudio__aviso">Elemento não encontrado.</p>;
    const publicado = chavesPublicadas.has(sel);
    if (atual.kind === 'CAMPO') {
      const t = atual.fieldType ?? 'TEXTO';
      return (
        <div className="rp-form">
          {campoForm('Rótulo', <input id={fid('rot')} className="rp-field" readOnly={ro} maxLength={60} value={atual.label ?? ''} onChange={(e) => setAtual({ label: e.target.value })} />, fid('rot'))}
          {campoForm('Tipo', (
            <Selecao id={fid('tipo')} valor={t} disabled={ro || publicado} onChange={(v) => setAtual({ fieldType: v as TipoCampo })}
              opcoes={(Object.keys(TIPO_CAMPO) as TipoCampo[]).map((k) => ({ valor: k, rotulo: TIPO_CAMPO[k] }))} largura="100%" />
          ), fid('tipo'))}
          {publicado && <><span /><span /><p className="rp-estudio__aviso">Já publicado: o tipo não muda (os valores gravados são deste tipo).</p></>}
          {campoForm('Seção', <input id={fid('sec')} className="rp-field" readOnly={ro} maxLength={40} placeholder="Complementos" value={atual.section ?? ''} onChange={(e) => setAtual({ section: e.target.value || null })} />, fid('sec'))}
          {campoForm('Obrigatório', <input id={fid('req')} type="checkbox" checked={atual.required} disabled={ro} onChange={(e) => setAtual({ required: e.target.checked })} />, fid('req'))}
          {t === 'TEXTO' && campoForm('Tamanho', <input id={fid('max')} className="rp-field rp-field--num" readOnly={ro} inputMode="numeric" value={atual.maxLength ?? ''} onChange={(e) => setAtual({ maxLength: Number(e.target.value.replace(/\D/g, '')) || null })} />, fid('max'))}
          {(t === 'INTEIRO' || t === 'DECIMAL') && (
            <>
              {campoForm('Mínimo', <input id={fid('min')} className="rp-field rp-field--num" readOnly={ro} value={atual.minValue ?? ''} onChange={(e) => setAtual({ minValue: e.target.value.replace(',', '.') || null })} />, fid('min'))}
              {campoForm('Máximo', <input id={fid('maxv')} className="rp-field rp-field--num" readOnly={ro} value={atual.maxValue ?? ''} onChange={(e) => setAtual({ maxValue: e.target.value.replace(',', '.') || null })} />, fid('maxv'))}
            </>
          )}
          {t === 'DECIMAL' && campoForm('Casas', <input id={fid('casas')} className="rp-field rp-field--num" readOnly={ro} value={atual.decimals ?? ''} onChange={(e) => setAtual({ decimals: Number(e.target.value.replace(/\D/g, '')) })} />, fid('casas'))}
          {t === 'LISTA' && campoForm('Opções', (
            <textarea id={fid('op')} className="rp-field rp-field--note" readOnly={ro} rows={4} aria-describedby={fid('op-dica')}
              value={atual.options.join('\n')} onChange={(e) => setAtual({ options: e.target.value.split('\n') })} />
          ), fid('op'))}
          {t === 'LISTA' && <><span /><span /><p id={fid('op-dica')} className="rp-estudio__aviso">Uma opção por linha.</p></>}
          {campoForm('Dica', <input id={fid('dica')} className="rp-field" readOnly={ro} maxLength={200} value={atual.hint ?? ''} onChange={(e) => setAtual({ hint: e.target.value || null })} />, fid('dica'))}
          {campoForm('Esconder', <input id={fid('esc')} type="checkbox" checked={atual.hidden} disabled={ro} onChange={(e) => setAtual({ hidden: e.target.checked })} />, fid('esc'))}
          {campoForm('Chave', <input className="rp-field rp-field--readonly" readOnly aria-label="Chave" value={provisorias.current.has(sel) ? 'definida ao gravar' : atual.key} />)}
          {!ro && <><span /><span /><span className="rp-btn-row">
            <button type="button" className="rp-btn" onClick={() => mover(-1)}>Subir</button>
            <button type="button" className="rp-btn" onClick={() => mover(1)}>Descer</button>
            <button type="button" className="rp-btn" onClick={remover}>Remover</button>
          </span></>}
          {publicado && !ro && <><span /><span /><p className="rp-estudio__aviso">Remover não apaga os valores já gravados: eles ficam guardados no registro.</p></>}
        </div>
      );
    }
    const emails = [{ valor: 'email', rotulo: 'E-mail' }, { valor: 'nfeEmail', rotulo: 'E-mail da NF-e' },
      ...elementos.filter((e) => e.kind === 'CAMPO' && e.fieldType === 'EMAIL').map((e) => ({ valor: e.key, rotulo: e.label ?? e.key }))];
    return (
      <div className="rp-form">
        {campoForm('Rótulo', <input id={fid('rot')} className="rp-field" readOnly={ro} maxLength={60} value={atual.label ?? ''} onChange={(e) => setAtual({ label: e.target.value })} />, fid('rot'))}
        {campoForm('Função', (
          <Selecao id={fid('acao')} valor={atual.action ?? 'ABRIR_TELA'} disabled={ro} largura="100%"
            onChange={(v) => setAtual({ action: v as AcaoBotao, sourceField: v === 'ENVIAR_EMAIL' ? atual.sourceField ?? 'email' : null })}
            opcoes={(Object.keys(ACAO_BOTAO) as AcaoBotao[]).map((k) => ({ valor: k, rotulo: ACAO_BOTAO[k] }))} />
        ), fid('acao'))}
        {atual.action === 'ENVIAR_EMAIL'
          ? campoForm('E-mail de', <Selecao id={fid('src')} valor={atual.sourceField ?? 'email'} disabled={ro} largura="100%" onChange={(v) => setAtual({ sourceField: v })} opcoes={emails} />, fid('src'))
          : campoForm('Tela', (
            <Selecao id={fid('alvo')} valor={atual.target ?? ''} disabled={ro} largura="100%" onChange={(v) => setAtual({ target: v || null })}
              opcoes={[{ valor: '', rotulo: '—' }, ...telas.map((s) => ({ valor: s.window, rotulo: `${s.module} → ${s.label}` }))]} />
          ), fid('alvo'))}
        {atual.action === 'ABRIR_LISTA' && <><span /><span /><p className="rp-estudio__aviso">A lista abre já buscando pelo código deste registro.</p></>}
        {campoForm('Esconder', <input id={fid('esc')} type="checkbox" checked={atual.hidden} disabled={ro} onChange={(e) => setAtual({ hidden: e.target.checked })} />, fid('esc'))}
        <span /><span />
        <p className="rp-estudio__aviso">O botão só abre e propõe: nada é gravado por ele sem uma pessoa confirmar na tela de destino.</p>
        {!ro && <><span /><span /><span className="rp-btn-row">
          <button type="button" className="rp-btn" onClick={() => mover(-1)}>Antes</button>
          <button type="button" className="rp-btn" onClick={() => mover(1)}>Depois</button>
          <button type="button" className="rp-btn" onClick={remover}>Remover</button>
        </span></>}
      </div>
    );
  };

  if (erroCarga) {
    return (
      <div className="rp-window-body rp-janela-mdi__corpo">
        <p className="rp-janela-mdi__aviso"><i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erroCarga}</p>
        <button type="button" className="rp-btn" onClick={() => void carregar()}>Tentar de novo</button>
      </div>
    );
  }

  const situacao = !dto ? 'Carregando' : emEdicao
    ? `Rascunho (revisão ${rascunho?.revision}${rascunho?.basedOn ? `, a partir da ${rascunho.basedOn}` : ''})${alterado ? ' — alterações não gravadas' : ''}`
    : publicada ? `Publicada na revisão ${publicada.revision} em ${dataHora(publicada.publishedAt)} por ${publicada.publishedBy}` : 'Como o sistema desenhou (nada publicado)';

  return (
    <>
      <div className="rp-window-body rp-janela-mdi__corpo">
        <div className="rp-janela-mdi__cabecalho">
          <span className={`rp-badge${emEdicao ? ' rp-badge--pendente' : publicada ? ' rp-badge--aprovado' : ''}`}>{emEdicao ? 'Em edição' : publicada ? 'Publicada' : 'Padrão'}</span>
          <span className="rp-estudio__aviso">{situacao}</span>
        </div>
        <div className="rp-tabs" role="tablist" aria-label="Estúdio">
          {([['tela', 'Tela'], ['revisoes', 'Revisões'], ['historico', 'Histórico']] as [Tab, string][]).map(([t, r]) => (
            <div key={t} className="rp-tab" role="tab" tabIndex={0} aria-selected={tab === t} onClick={() => setTab(t)} onKeyDown={(e) => e.key === 'Enter' && setTab(t)}>{r}</div>
          ))}
        </div>
        <div className="rp-tabpanel" role="tabpanel">
          {tab === 'tela' ? (
            <div className="rp-estudio">
              <aside className="rp-estudio__paleta" aria-label="Paleta">
                <h3>Campos novos</h3>
                {(Object.keys(TIPO_CAMPO) as TipoCampo[]).map((t) => peca(`novo:${t}`, TIPO_CAMPO[t], 'novo'))}
                <h3>Botões</h3>
                {(Object.keys(ACAO_BOTAO) as AcaoBotao[]).map((a) => peca(`novo-botao:${a}`, ACAO_BOTAO[a], 'executar'))}
                {!emEdicao && <p className="rp-estudio__aviso">Abra a edição para arrastar.</p>}
              </aside>
              <section className="rp-estudio__tela" aria-label="Ficha em modo edição" onClickCapture={bloquear} onKeyDownCapture={bloquear}>
                {dto && ficha && (
                  <WindowContext.Provider value={winFicha}>
                    <ProvedorDefinicao definicao={definicaoTela} windowId={winFicha.windowId} estudio={modoEstudio}>
                      {ficha.papel ? <PartnerWindow recordKey={`novo-${ficha.papel}-estudio`} /> : <ItemWindow recordKey={`novo-${ficha.tipo}-estudio`} />}
                    </ProvedorDefinicao>
                  </WindowContext.Provider>
                )}
              </section>
              <aside className="rp-estudio__inspetor" aria-label="Inspetor">
                <h3>Propriedades</h3>
                {problemas.length > 0 && (
                  <ul className="rp-estudio__aviso" aria-label="Problemas do rascunho">
                    {problemas.map((p, i) => (
                      <li key={i}>
                        <span className="rp-campo-erro" role={p.ref ? 'link' : undefined} tabIndex={p.ref ? 0 : -1}
                          onClick={() => p.ref && setSel(p.ref)}>
                          <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {p.texto}
                        </span>
                      </li>
                    ))}
                  </ul>
                )}
                {inspetor()}
                <h3>Observações</h3>
                <textarea className="rp-field rp-field--note" aria-label="Observações da revisão" readOnly={ro} maxLength={500} rows={3}
                  placeholder="O que muda nesta revisão" value={notas} onChange={(e) => { setNotas(e.target.value); setAlterado(true); }} />
              </aside>
            </div>
          ) : tab === 'revisoes' ? (
            <div className="rp-grid-rolagem rp-rolagem">
              <table className="rp-grid rp-janela-mdi__grade" aria-label="Revisões da tela">
                <thead>
                  <tr>
                    <th className="rownum">#</th>
                    <th className="num">Revisão</th>
                    <th>Situação</th>
                    <th className="num">Personalizados</th>
                    <th className="num">Botões</th>
                    <th>Observações</th>
                    <th>Publicada</th>
                    <th aria-label="Restaurar" />
                  </tr>
                </thead>
                <tbody>
                  {(revisoes ?? []).map((r, i) => (
                    <tr key={r.id}>
                      <td className="rownum">{i + 1}</td>
                      <td className="num">{r.revision}</td>
                      <td>{SITUACAO[r.status]}</td>
                      <td className="num">{r.custom}</td>
                      <td className="num">{r.buttons}</td>
                      <td>{r.notes ?? ''}</td>
                      <td>{r.publishedAt ? `${dataHora(r.publishedAt)} por ${r.publishedBy}` : '—'}</td>
                      <td>
                        {r.status !== 'RASCUNHO' && (
                          <button type="button" className="rp-btn" disabled={emEdicao || ocupado}
                            title={emEdicao ? 'Descarte o rascunho antes de restaurar' : `Restaurar a revisão ${r.revision} como rascunho`}
                            onClick={() => void restaurar(r.revision)}>Restaurar</button>
                        )}
                      </td>
                    </tr>
                  ))}
                  <LinhaResto colunas={8} />
                </tbody>
              </table>
              {revisoes?.length === 0 && <p className="rp-jlista__vazio">Nenhuma revisão desta tela ainda.</p>}
            </div>
          ) : (
            <GradeHistorico historico={historico} rotulo="Histórico da tela no Estúdio" />
          )}
        </div>
      </div>
      <div className="rp-window-foot rp-ficha-foot">
        <div className="rp-btn-row">
          {emEdicao ? (
            <>
              <button type="button" className="rp-btn" disabled={!alterado || ocupado} onClick={() => void salvar()}>Gravar rascunho</button>
              <button type="button" className="rp-btn" disabled={ocupado} onClick={() => setDescartar(true)}>Descartar rascunho</button>
            </>
          ) : (
            <button type="button" className="rp-btn rp-btn--default" disabled={ocupado || !dto} onClick={() => void abrirEdicao()}>Abrir edição</button>
          )}
        </div>
        <div className="rp-btn-row">
          <button type="button" className="rp-btn" onClick={win.requestClose}>Fechar</button>
          {emEdicao && podePublicar && (
            <button type="button" className="rp-btn rp-btn--default" disabled={ocupado} onClick={() => void publicar()}>Publicar</button>
          )}
        </div>
      </div>
      {descartar && (
        <Dialog icon="aviso" label="Descartar rascunho" onEscape={() => setDescartar(false)}
          buttons={[{ label: 'Descartar', primary: true, onClick: () => void confirmarDescarte() }, { label: 'Voltar', onClick: () => setDescartar(false) }]}>
          O rascunho da tela {dto?.title} será apagado. A versão publicada continua valendo nas fichas.
        </Dialog>
      )}
    </>
  );
}
