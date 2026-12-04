import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { api, type ApiError } from '../api/client';
import type { DistributionRule, DistributionRuleRevision, HistoryEntry } from '../api/types';
import { dataDaApi, dataHora, dataParaApi, hojeIso } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { novaChave } from './comum/Cadastros';
import { CampoData } from './comum/CampoData';
import { DialogoConflito, DialogoInativar } from './comum/Dialogos';
import { GradeHistorico } from './comum/GradeHistorico';
import { LinhaResto } from './comum/LinhaResto';
import { Selecao } from './comum/Selecao';
import { tratarFalha } from './comum/Falhas';
import { BASE_DISTRIBUICAO } from './comum/Selos';
import { REGRAS_ALTERADAS } from './DistributionRulesWindow';

type Tab = 'socios' | 'revisoes' | 'historico';
type Socio = { id: string; code: string; legalName: string; status: string };
type Linha = { partnerId: string; percent: string };
type Form = { name: string; validFrom: string; reservePercent: string; notes: string; lines: Linha[] };

const vazio = (): Form => ({ name: '', validFrom: dataDaApi(hojeIso()), reservePercent: '0', lines: [{ partnerId: '', percent: '' }], notes: '' });

const toForm = (r: DistributionRule): Form => ({
  name: r.name,
  validFrom: dataDaApi(r.validFrom),
  reservePercent: r.reservePercent ?? '0',
  notes: r.notes ?? '',
  lines: r.lines.map((l) => ({ partnerId: l.partnerId, percent: l.percent })),
});

/** Soma dos percentuais com a reserva, como a tela mostra enquanto o usuário digita. */
const soma = (f: Form) => {
  const n = (v: string) => Number(v.replace(',', '.')) || 0;
  return f.lines.reduce((t, l) => t + n(l.percent), 0) + n(f.reservePercent);
};

/**
 * Ficha da regra de distribuição (formulário "repasses"): os sócios e o percentual de cada um, mais a reserva que fica
 * na empresa. A soma dos percentuais com a reserva tem de fechar 100%. Gravar uma regra que já existe cria uma revisão
 * nova, válida da data informada em diante; as revisões anteriores ficam, porque é por elas que se confere uma
 * competência já distribuída.
 */
export function DistributionRuleWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const nova = recordKey === 'nova';
  const [regra, setRegra] = useState<DistributionRule | null>(null);
  const [socios, setSocios] = useState<Socio[] | null>(null);
  const [revisoes, setRevisoes] = useState<DistributionRuleRevision[] | null>(null);
  const [historico, setHistorico] = useState<HistoryEntry[] | null>(null);
  const [form, setForm] = useState<Form>(vazio);
  const [tab, setTab] = useState<Tab>('socios');
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [erros, setErros] = useState<Record<string, string>>({});
  const [gravando, setGravando] = useState(false);
  const [inativar, setInativar] = useState(false);
  const [conflito, setConflito] = useState<string | null>(null);
  const [sel, setSel] = useState<number | null>(null);
  const chave = useRef(novaChave());

  const somenteLeitura = !can('distribution_rule.revise') || (!!regra && regra.status === 'INATIVO');
  const original = useMemo(() => (regra ? toForm(regra) : vazio()), [regra]);
  const alterado = !somenteLeitura && JSON.stringify(form) !== JSON.stringify(original);
  useEffect(() => win.setDirty(alterado), [alterado, win]);

  const carregar = useCallback(async () => {
    setErroCarga(null);
    try {
      if (!nova) {
        const r = await api.get<DistributionRule>(`/api/v1/distribution-rules/${recordKey}`);
        setRegra(r.data);
        setForm(toForm(r.data));
      }
      setRevisoes(null);
      setHistorico(null);
    } catch (e) {
      const x = e as ApiError;
      setErroCarga(x.isNetwork ? 'Sem conexão com o servidor. Tente de novo quando a conexão voltar.' : `${x.message} (${x.code})`);
      winRef.current.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    }
  }, [nova, recordKey]);

  useEffect(() => void carregar(), [carregar]);

  useEffect(() => {
    api
      .get<Socio[]>('/api/v1/socios?status=ATIVO')
      .then((r) => setSocios(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, []);

  useEffect(() => {
    if (tab !== 'revisoes' || revisoes !== null || nova) return;
    api
      .get<DistributionRuleRevision[]>(`/api/v1/distribution-rules/${recordKey}/revisions`)
      .then((r) => setRevisoes(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [tab, recordKey, revisoes, nova]);

  useEffect(() => {
    if (tab !== 'historico' || historico !== null || nova) return;
    api
      .get<HistoryEntry[]>(`/api/v1/distribution-rules/${recordKey}/history`)
      .then((r) => setHistorico(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [tab, recordKey, historico, nova]);

  const formRef = useRef(form);
  formRef.current = form;

  const gravar = useCallback(async (): Promise<boolean> => {
    setGravando(true);
    try {
      const f = formRef.current;
      const corpo = {
        name: f.name.trim(),
        validFrom: dataParaApi(f.validFrom),
        reservePercent: f.reservePercent.replace(',', '.') || '0',
        notes: f.notes.trim() || null,
        lines: f.lines
          .filter((l) => l.partnerId || l.percent)
          .map((l) => ({ partnerId: l.partnerId || null, percent: l.percent.replace(',', '.') || '0' })),
      };
      const r = regra
        ? await api.put<DistributionRule>(`/api/v1/distribution-rules/${regra.id}`, corpo, `"${regra.version}"`)
        : await api.post<DistributionRule>('/api/v1/distribution-rules', corpo, { 'Idempotency-Key': chave.current });
      setRegra(r.data);
      setForm(toForm(r.data));
      setRevisoes(null);
      setErros({});
      winRef.current.notify({
        tone: 'sucesso',
        text: regra
          ? `Regra ${r.data.code} gravada na revisão ${r.data.revision}, em vigor desde ${dataDaApi(r.data.validFrom)}`
          : `Regra ${r.data.code} cadastrada com sucesso`,
      });
      window.dispatchEvent(new Event(REGRAS_ALTERADAS));
      if (!regra) {
        chave.current = novaChave();
        winRef.current.setTitle?.(`Regra ${r.data.code}`);
      }
      return true;
    } catch (e) {
      chave.current = novaChave();
      tratarFalha(e, { objeto: 'A regra', notify: winRef.current.notify, setErros, setConflito });
      return false;
    } finally {
      setGravando(false);
    }
  }, [regra]);

  const podeGravar = alterado && !gravando;
  useEffect(() => win.registerCommands({ save: podeGravar ? gravar : undefined }), [podeGravar, gravar, win]);

  const mudarSituacao = async (ativo: boolean) => {
    if (!regra) return;
    setInativar(false);
    try {
      const r = await api.post<DistributionRule>(`/api/v1/distribution-rules/${regra.id}/${ativo ? 'reactivate' : 'deactivate'}`, null, {
        'If-Match': `"${regra.version}"`,
      });
      setRegra(r.data);
      setForm(toForm(r.data));
      winRef.current.notify({ tone: 'sucesso', text: `Regra ${r.data.code} ${ativo ? 'reativada' : 'inativada'} com sucesso` });
      window.dispatchEvent(new Event(REGRAS_ALTERADAS));
    } catch (e) {
      tratarFalha(e, { objeto: 'A regra', notify: winRef.current.notify, setErros, setConflito });
    }
  };

  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (inativar || conflito !== null) return;
    if (e.altKey) {
      const alvo: Record<string, Tab> = { s: 'socios', r: 'revisoes', h: 'historico' };
      const t = alvo[e.key.toLowerCase()];
      if (t) {
        e.preventDefault();
        setTab(t);
      }
    } else if (e.key === 'Escape') {
      e.preventDefault();
      win.requestClose();
    }
  };

  const fid = (k: string) => `${win.windowId}-${k}`;
  const classe = `rp-field${somenteLeitura ? ' rp-field--readonly' : ''}`;
  const erro = (k: string) =>
    erros[k] && (
      <>
        <span />
        <span />
        <span className="rp-campo-erro">
          <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erros[k]}
        </span>
      </>
    );
  const total = soma(form);
  const nomeSocio = (id: string) => {
    const s = (socios ?? []).find((x) => x.id === id);
    const l = regra?.lines.find((x) => x.partnerId === id);
    return s ? `${s.code} — ${s.legalName}` : l ? `${l.partnerCode ?? ''} — ${l.partnerName ?? ''}` : '';
  };
  const mudarLinha = (i: number, campo: keyof Linha, valor: string) =>
    setForm((f) => ({ ...f, lines: f.lines.map((l, j) => (i === j ? { ...l, [campo]: valor } : l)) }));
  const tabs: [Tab, ReactNode][] = [
    ['socios', <span><u>S</u>ócios ({form.lines.length})</span>],
    ['revisoes', <span><u>R</u>evisões ({regra?.revisions ?? 1})</span>],
    ['historico', <span><u>H</u>istórico</span>],
  ];

  return (
    <>
      <div className="rp-window-body rp-janela-mdi__corpo" onKeyDown={onKeyDown}>
        {erroCarga ? (
          <p className="rp-janela-mdi__aviso">
            <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erroCarga}
          </p>
        ) : (
          <>
            <div className="rp-janela-mdi__cabecalho rp-ficha__cabecalho">
              <div className="rp-form rp-ficha__principal">
                <span className="rp-label">Regra</span>
                <span />
                <input className="rp-field rp-field--readonly rp-field--curto" readOnly aria-label="Regra" value={regra?.code ?? 'Nova'} />
                <label className="rp-label" htmlFor={fid('nome')}>Nome</label>
                <span />
                <input
                  id={fid('nome')}
                  className={classe}
                  maxLength={120}
                  readOnly={somenteLeitura || !!regra}
                  value={form.name}
                  aria-invalid={!!erros.name}
                  placeholder="Como a regra é conhecida na empresa"
                  onChange={(e) => setForm((f) => ({ ...f, name: e.target.value }))}
                />
                {erro('name')}
                <label className="rp-label" htmlFor={fid('vigencia')}>Em vigor desde</label>
                <span />
                <CampoData
                  id={fid('vigencia')}
                  valor={form.validFrom}
                  onChange={(v) => setForm((f) => ({ ...f, validFrom: v }))}
                  somenteLeitura={somenteLeitura}
                  className="rp-field--curto"
                  invalido={!!erros.validFrom}
                  rotulo="Em vigor desde"
                />
                {erro('validFrom')}
              </div>
              <div className="rp-form rp-ficha__situacao">
                <span className="rp-label">Situação</span>
                <span>
                  {regra?.status === 'INATIVO' ? (
                    <span className="rp-badge rp-badge--cancelado">Inativa</span>
                  ) : (
                    <span className="rp-badge rp-badge--aprovado">{regra ? 'Ativa' : 'Nova'}</span>
                  )}
                  {alterado && <span className="rp-badge rp-badge--pendente rp-janela-mdi__selo">Alterações não salvas</span>}
                </span>
                <span className="rp-label">Base</span>
                <input className="rp-field rp-field--readonly rp-field--curto" readOnly aria-label="Base"
                  value={BASE_DISTRIBUICAO[regra?.base ?? 'RESULTADO']} />
                <span className="rp-label">Revisão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Revisão" value={regra?.revision ?? 1} />
                <span className="rp-label">Versão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Versão" value={regra?.version ?? ''} />
              </div>
            </div>

            <div className="rp-tabs" role="tablist">
              {tabs.map(([t, rotulo]) => (
                <div key={t} className="rp-tab" role="tab" tabIndex={0} aria-selected={tab === t} onClick={() => setTab(t)}
                  onKeyDown={(e) => e.key === 'Enter' && setTab(t)}>
                  {rotulo}
                </div>
              ))}
            </div>
            <div className="rp-tabpanel" role="tabpanel">
              {tab === 'socios' ? (
                <>
                  <div className="rp-tabela">
                    <div className="rp-tabela-acoes">
                      <span className="rp-tabela-tit">Sócios e percentuais</span>
                      <button type="button" className="rp-btn" disabled={somenteLeitura}
                        onClick={() => (setForm((f) => ({ ...f, lines: [...f.lines, { partnerId: '', percent: '' }] })), setSel(form.lines.length))}>
                        <span><u>A</u>dicionar sócio</span>
                      </button>
                      <button type="button" className="rp-btn" disabled={somenteLeitura || sel === null || form.lines.length === 1}
                        onClick={() => (setForm((f) => ({ ...f, lines: f.lines.filter((_, j) => j !== sel) })), setSel(null))}>
                        <span><u>R</u>emover sócio</span>
                      </button>
                    </div>
                    <div className="rp-grid-rolagem rp-rolagem">
                      <table className="rp-grid rp-grid--edicao rp-janela-mdi__grade" aria-label="Sócios da regra">
                        <thead>
                          <tr>
                            <th className="rownum" style={{ width: '34px' }}>#</th>
                            <th>Sócio</th>
                            <th className="num" style={{ width: '120px' }}>Percentual</th>
                          </tr>
                        </thead>
                        <tbody>
                          {form.lines.map((l, i) => (
                            <tr key={`${i}-${l.partnerId}`} aria-selected={sel === i}>
                              <td className="rownum" onClick={() => setSel(i)} title={`Selecionar linha ${i + 1}`}>{i + 1}</td>
                              <td title={erros[`lines[${i}].partnerId`]}>
                                {somenteLeitura ? (
                                  <input className="rp-field rp-field--readonly" readOnly aria-label={`Sócio, linha ${i + 1}`} value={nomeSocio(l.partnerId)} />
                                ) : (
                                  <Selecao
                                    aria-label={`Sócio, linha ${i + 1}`}
                                    valor={l.partnerId}
                                    onChange={(v) => mudarLinha(i, 'partnerId', v)}
                                    aria-invalid={!!erros[`lines[${i}].partnerId`]}
                                    opcoes={[{ valor: '', rotulo: '—' }, ...(socios ?? []).map((x) => ({ valor: x.id, rotulo: `${x.code} — ${x.legalName}` }))]}
                                  />
                                )}
                              </td>
                              <td className="num" title={erros[`lines[${i}].percent`]}>
                                <input
                                  className={`${classe} rp-field--num`}
                                  inputMode="decimal"
                                  maxLength={8}
                                  readOnly={somenteLeitura}
                                  aria-label={`Percentual, linha ${i + 1}`}
                                  aria-invalid={!!erros[`lines[${i}].percent`]}
                                  value={l.percent}
                                  onFocus={() => setSel(i)}
                                  onChange={(e) => mudarLinha(i, 'percent', e.target.value.replace(/[^0-9,.]/g, ''))}
                                />
                              </td>
                            </tr>
                          ))}
                          <LinhaResto colunas={3} />
                        </tbody>
                        <tfoot>
                          <tr>
                            <td colSpan={2}>Soma dos sócios com a reserva</td>
                            <td className="num">{`${total.toLocaleString('pt-BR', { maximumFractionDigits: 4 })}%`}</td>
                          </tr>
                        </tfoot>
                      </table>
                    </div>
                  </div>
                  <div className="rp-form rp-janela-mdi__form">
                    <label className="rp-label" htmlFor={fid('reserva')}>Reserva da empresa (%)</label>
                    <span />
                    <input
                      id={fid('reserva')}
                      className={`${classe} rp-field--num rp-field--curto`}
                      inputMode="decimal"
                      maxLength={8}
                      readOnly={somenteLeitura}
                      value={form.reservePercent}
                      aria-invalid={!!erros.reservePercent}
                      onChange={(e) => setForm((f) => ({ ...f, reservePercent: e.target.value.replace(/[^0-9,.]/g, '') }))}
                    />
                    {erro('reservePercent')}
                    {erro('lines')}
                    {Math.abs(total - 100) > 0.00005 && !somenteLeitura && (
                      <>
                        <span className="rp-label">Soma</span>
                        <span />
                        <span className="rp-janela-mdi__aviso">
                          <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> Os percentuais dos sócios e a reserva somam{' '}
                          {total.toLocaleString('pt-BR', { maximumFractionDigits: 4 })}%. A regra só é gravada quando fecham 100%.
                        </span>
                      </>
                    )}
                    <label className="rp-label" htmlFor={fid('obs')}>Observações</label>
                    <span />
                    <textarea
                      id={fid('obs')}
                      className={`${classe} rp-field--note`}
                      maxLength={1000}
                      readOnly={somenteLeitura}
                      value={form.notes}
                      placeholder="Ata, contrato social ou acordo que define o rateio"
                      onChange={(e) => setForm((f) => ({ ...f, notes: e.target.value }))}
                    />
                    {regra && (
                      <>
                        <span className="rp-label">Cadastrada em</span>
                        <span />
                        <input className="rp-field rp-field--readonly" readOnly aria-label="Cadastrada em"
                          value={`${dataHora(regra.createdAt)} por ${regra.createdBy}`} />
                      </>
                    )}
                  </div>
                </>
              ) : tab === 'revisoes' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Revisões da regra">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th className="num">Revisão</th>
                        <th>Em vigor desde</th>
                        <th className="num">Reserva</th>
                        <th>Sócios</th>
                        <th>Gravada</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(revisoes ?? []).map((r, i) => (
                        <tr key={r.id}>
                          <td className="rownum">{i + 1}</td>
                          <td className="num">{r.revision}</td>
                          <td>{dataDaApi(r.validFrom)}</td>
                          <td className="num">{`${r.reservePercent}%`}</td>
                          <td>{r.lines.map((l) => `${l.partnerName ?? nomeSocio(l.partnerId)} ${l.percent}%`).join(', ')}</td>
                          <td>{`${dataHora(r.createdAt)} por ${r.createdBy}`}</td>
                        </tr>
                      ))}
                      <LinhaResto colunas={6} />
                    </tbody>
                  </table>
                  {revisoes?.length === 0 && <p className="rp-jlista__vazio">Nenhuma revisão gravada.</p>}
                </div>
              ) : (
                <GradeHistorico historico={historico} rotulo="Histórico da regra" />
              )}
            </div>
          </>
        )}
      </div>
      <div className="rp-window-foot">
        <div className="rp-btn-row">
          {!somenteLeitura && (
            <button type="button" className="rp-btn rp-btn--default" disabled={!podeGravar} onClick={() => void gravar()}>
              {regra ? 'Nova revisão' : 'Adicionar'}
            </button>
          )}
          <button type="button" className={`rp-btn${somenteLeitura ? ' rp-btn--default' : ''}`} onClick={win.requestClose}>
            {somenteLeitura ? 'OK' : 'Cancelar'}
          </button>
          {regra && can('distribution_rule.revise') && (
            <button type="button" className="rp-btn" onClick={() => (regra.status === 'ATIVO' ? setInativar(true) : void mudarSituacao(true))}>
              {regra.status === 'ATIVO' ? 'Inativar' : 'Reativar'}
            </button>
          )}
          {regra && can('distribution.read') && (
            <button type="button" className="rp-btn" onClick={() => win.open('distributions')}>
              Distribuições
            </button>
          )}
        </div>
      </div>
      {inativar && regra && (
        <DialogoInativar
          rotulo="Inativar regra de distribuição"
          texto={`A regra ${regra.code} sai das simulações novas. As execuções já confirmadas continuam como estão.`}
          idCampo={`${win.windowId}-motivo-inativacao`}
          onConfirmar={() => void mudarSituacao(false)}
          onCancelar={() => setInativar(false)}
        />
      )}
      {conflito !== null && regra && (
        <DialogoConflito
          rotulo="Regra de distribuição"
          objeto={`A regra ${regra.code}`}
          versao={conflito}
          onRecarregar={() => (setConflito(null), void carregar())}
          onContinuar={() => setConflito(null)}
        />
      )}
    </>
  );
}
