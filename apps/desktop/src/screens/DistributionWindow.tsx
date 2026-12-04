import { useCallback, useEffect, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { api, type ApiError } from '../api/client';
import type { DistributionAdjustment, DistributionPeriod, DistributionPolicy, DistributionRule, DistributionRun, HistoryEntry } from '../api/types';
import { centavos, centavosParaApi, competenciaDaApi, competenciaParaApi, dataDaApi, dataHora, dataParaApi, hojeIso, reais } from '../format';
import { Dialog } from '../shell/Dialog';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { novaChave } from './comum/Cadastros';
import { CampoData } from './comum/CampoData';
import { CampoDinheiro } from './comum/CampoDinheiro';
import { DialogoConflito, DialogoMotivo } from './comum/Dialogos';
import { GradeHistorico } from './comum/GradeHistorico';
import { LinhaResto } from './comum/LinhaResto';
import { Selecao } from './comum/Selecao';
import { BASE_DISTRIBUICAO, seloDistribuicao } from './comum/Selos';
import { DISTRIBUICOES_ALTERADAS } from './DistributionsWindow';

type Tab = 'socios' | 'memoria' | 'ajustes' | 'historico';

/** Valores em reais da memória de cálculo, na ordem em que a tela mostra. */
const MEMORIA: [string, string][] = [
  ['receita', 'Receita das notas de saída'],
  ['receitaMercadoria', 'Receita de mercadoria'],
  ['receitaServico', 'Receita de serviço'],
  ['despesas', 'Despesas dos títulos a pagar'],
  ['das', 'DAS do período'],
  ['resultado', 'Resultado da competência'],
  ['limiteIsencaoCompetencia', 'Limite isento da competência'],
  ['limiteIsencao', 'Limite isento do ano'],
  ['isencaoJaUsada', 'Já distribuído no ano'],
  ['resultadoDisponivel', 'Disponível a distribuir'],
  ['valorDistribuido', 'Valor distribuído'],
  ['reserva', 'Reserva da empresa'],
  ['retencaoLimiteMensal', 'Limite da retenção no mês'],
];

/**
 * Ficha da distribuição de lucros (formulário "repasses"): a execução de uma competência, com o resultado gerencial que
 * a origina, o rateio por sócio, o IRRF retido de quem passa de R$ 50.000,00 no mês (Lei 15.270/2025, DARF 1841) e a
 * parte que fica acima do limite isento. Simulada não gera obrigação nenhuma; conferida fica reservada para a
 * competência; confirmada gera um título a pagar por sócio e o DARF do IRRF, e cancelar cancela esses títulos.
 */
export function DistributionWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const nova = recordKey === 'nova';
  // Simulada na própria janela, a execução passa a ter id: é por ele que a ficha recarrega, não pela chave de abertura.
  const [id, setId] = useState<string | null>(nova ? null : recordKey);
  const [run, setRun] = useState<DistributionRun | null>(null);
  const [politica, setPolitica] = useState<DistributionPolicy | null>(null);
  const [regras, setRegras] = useState<DistributionRule[] | null>(null);
  const [competencia, setCompetencia] = useState(competenciaDaApi(hojeIso()));
  const [valor, setValor] = useState('');
  const [periodo, setPeriodo] = useState<DistributionPeriod | null>(null);
  const [regraId, setRegraId] = useState('');
  const [ajustes, setAjustes] = useState<DistributionAdjustment[] | null>(null);
  const [historico, setHistorico] = useState<HistoryEntry[] | null>(null);
  const [tab, setTab] = useState<Tab>('socios');
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [erros, setErros] = useState<Record<string, string>>({});
  const [simulando, setSimulando] = useState(false);
  const [confirmando, setConfirmando] = useState(false);
  const [ajustando, setAjustando] = useState(false);
  const [cancelar, setCancelar] = useState(false);
  const [conflito, setConflito] = useState(false);
  const chave = useRef(novaChave());

  const carregar = useCallback(async () => {
    setErroCarga(null);
    try {
      if (id) {
        const [r, a] = await Promise.all([
          api.get<DistributionRun>(`/api/v1/distributions/${id}`),
          api.get<DistributionAdjustment[]>(`/api/v1/distributions/${id}/adjustments`),
        ]);
        setRun(r.data);
        setAjustes(a.data);
      }
      setHistorico(null);
    } catch (e) {
      const x = e as ApiError;
      setErroCarga(x.isNetwork ? 'Sem conexão com o servidor. Tente de novo quando a conexão voltar.' : `${x.message} (${x.code})`);
      winRef.current.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    }
  }, [id]);

  useEffect(() => void carregar(), [carregar]);

  useEffect(() => {
    api
      .get<DistributionPolicy>('/api/v1/distribution-policy')
      .then((r) => setPolitica(r.data))
      .catch(() => setPolitica(null));
  }, []);

  // As regras só são necessárias na execução nova (depois, a regra e a revisão ficam congeladas na execução).
  useEffect(() => {
    if (!nova) return;
    api
      .get<DistributionRule[]>('/api/v1/distribution-rules')
      .then((r) => {
        setRegras(r.data);
        if (r.data.length === 1) setRegraId(r.data[0].id);
      })
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [nova]);

  // Resultado da competência digitada, para o usuário ver quanto há antes de simular.
  useEffect(() => {
    if (!nova) return;
    const comp = competenciaParaApi(competencia);
    if (!/^\d{4}-\d{2}$/.test(comp)) {
      setPeriodo(null);
      return;
    }
    let vivo = true;
    api
      .get<DistributionPeriod>(`/api/v1/distributions/period?competence=${comp}`)
      .then((r) => vivo && setPeriodo(r.data))
      .catch(() => vivo && setPeriodo(null));
    return () => {
      vivo = false;
    };
  }, [nova, competencia]);

  useEffect(() => {
    if (tab !== 'historico' || historico !== null || !id) return;
    api
      .get<HistoryEntry[]>(`/api/v1/distributions/${id}/history`)
      .then((r) => setHistorico(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [tab, id, historico]);

  const alterado = async (texto: string) => {
    winRef.current.notify({ tone: 'sucesso', text: texto });
    window.dispatchEvent(new Event(DISTRIBUICOES_ALTERADAS));
    await carregar();
  };

  const falha = (e: unknown) => {
    const x = e as ApiError;
    if (x.isConflict) setConflito(true);
    setErros(Object.fromEntries((x.details ?? []).filter((d) => d.field).map((d) => [d.field, d.message])));
    winRef.current.notify({ tone: x.isConflict ? 'aviso' : 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
  };

  const simular = async () => {
    if (simulando) return;
    setSimulando(true);
    try {
      const r = await api.post<DistributionRun>(
        '/api/v1/distributions',
        { ruleId: regraId || null, competence: competenciaParaApi(competencia), amountCents: centavosParaApi(valor) },
        { 'Idempotency-Key': chave.current },
      );
      setId(r.data.id);
      setRun(r.data);
      setAjustes([]);
      setErros({});
      chave.current = novaChave();
      winRef.current.setTitle?.(`Distribuição ${r.data.code}`);
      await alterado(`Distribuição ${r.data.code} simulada: ${reais(r.data.grossCents)} entre ${r.data.lines.length} ${r.data.lines.length === 1 ? 'sócio' : 'sócios'}`);
    } catch (e) {
      chave.current = novaChave();
      falha(e);
    } finally {
      setSimulando(false);
    }
  };

  const comando = async (caminho: string, corpo: unknown, sucesso: (r: DistributionRun) => string) => {
    if (!run) return;
    try {
      const r = await api.post<DistributionRun>(`/api/v1/distributions/${run.id}/${caminho}`, corpo, { 'If-Match': `"${run.version}"` });
      setRun(r.data);
      await alterado(sucesso(r.data));
    } catch (e) {
      falha(e);
    }
  };

  const descartar = async () => {
    if (!run) return;
    try {
      await api.del(`/api/v1/distributions/${run.id}`);
      winRef.current.notify({ tone: 'sucesso', text: `Simulação ${run.code} descartada` });
      window.dispatchEvent(new Event(DISTRIBUICOES_ALTERADAS));
      win.requestClose();
    } catch (e) {
      falha(e);
    }
  };

  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (confirmando || ajustando || cancelar || conflito) return;
    if (e.altKey) {
      const alvo: Record<string, Tab> = { s: 'socios', m: 'memoria', a: 'ajustes', h: 'historico' };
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
  const campo = (rotulo: string, valorCampo: string, extra?: string) => (
    <>
      <span className="rp-label">{rotulo}</span>
      <span />
      <input className={`rp-field rp-field--readonly${extra ? ` ${extra}` : ''}`} readOnly aria-label={rotulo} value={valorCampo} />
    </>
  );
  /** Par rótulo/valor do cabeçalho de situação, que é uma grade de duas colunas. */
  const par = (rotulo: string, valorCampo: string) => (
    <>
      <span className="rp-label">{rotulo}</span>
      <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label={rotulo} value={valorCampo} />
    </>
  );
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
  const seta = (rotulo: string, fn: () => void) => (
    <span className="rp-link" role="link" tabIndex={0} aria-label={rotulo} title={rotulo} onClick={fn} onKeyDown={(k) => k.key === 'Enter' && fn()} />
  );

  const simulada = run?.status === 'SIMULADA';
  const conferida = run?.status === 'CONFERIDA';
  const confirmada = run?.status === 'CONFIRMADA';
  const tabs: [Tab, ReactNode][] = [
    ['socios', <span><u>S</u>ócios ({run?.lines.length ?? 0})</span>],
    ['memoria', <span><u>M</u>emória de cálculo</span>],
    ['ajustes', <span><u>A</u>justes ({ajustes?.length ?? 0})</span>],
    ['historico', <span><u>H</u>istórico</span>],
  ];

  return (
    <>
      <div className="rp-window-body rp-janela-mdi__corpo" onKeyDown={onKeyDown}>
        {erroCarga ? (
          <p className="rp-janela-mdi__aviso">
            <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erroCarga}
          </p>
        ) : !run ? (
          <div className="rp-form rp-janela-mdi__form">
            <span className="rp-janela-mdi__aviso">
              <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> A simulação não cria obrigação nenhuma: ela mostra quanto cabe a cada sócio
              e quanto o IRRF retém, para conferir antes de confirmar.
            </span>
            <label className="rp-label" htmlFor={fid('regra')}>Regra</label>
            <span />
            <Selecao
              id={fid('regra')}
              valor={regraId}
              onChange={setRegraId}
              aria-invalid={!!erros.ruleId}
              opcoes={[
                { valor: '', rotulo: '—' },
                ...(regras ?? []).map((r) => ({
                  valor: r.id,
                  rotulo: `${r.code} — ${r.name} (revisão ${r.revision ?? 1}, reserva ${r.reservePercent ?? '0'}%)`,
                })),
              ]}
            />
            {erro('ruleId')}
            <label className="rp-label" htmlFor={fid('comp')}>Competência</label>
            <span />
            <input
              id={fid('comp')}
              className="rp-field rp-field--curto"
              maxLength={7}
              placeholder="MM/AAAA"
              value={competencia}
              aria-invalid={!!erros.competence}
              onChange={(e) => setCompetencia(e.target.value)}
            />
            {erro('competence')}
            {periodo && (
              <>
                {campo('Resultado gerencial da competência', reais(periodo.resultCents), 'rp-field--num')}
                {campo('Limite isento de IRPF', reais(periodo.exemptLimitCents), 'rp-field--num')}
                {campo('Já distribuído nesta competência', reais(periodo.distributedCents), 'rp-field--num')}
              </>
            )}
            <label className="rp-label" htmlFor={fid('valor')}>Valor a distribuir</label>
            <span />
            <CampoDinheiro id={fid('valor')} className="rp-field rp-field--num rp-field--curto" value={valor} maxLength={20}
              aria-label="Valor a distribuir" aria-invalid={!!erros.amountCents} onChange={(e) => setValor(e.target.value)} />
            {erro('amountCents')}
            {periodo && periodo.resultCents !== '0' && (
              <>
                <span className="rp-label" />
                <span />
                <span>
                  <button type="button" className="rp-btn" onClick={() => setValor(centavos(periodo.resultCents))}>
                    Usar o resultado inteiro
                  </button>
                </span>
              </>
            )}
            {politica && !politica.withholdingEnabled && (
              <span className="rp-janela-mdi__aviso">
                <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> A retenção do IRRF está desligada na política de distribuição: nada será
                retido, mesmo acima de {reais(politica.withholdingThresholdCents)} no mês.
              </span>
            )}
          </div>
        ) : (
          <>
            <div className="rp-janela-mdi__cabecalho rp-ficha__cabecalho">
              <div className="rp-form rp-ficha__principal">
                {campo('Execução', run.code, 'rp-field--curto')}
                <span className="rp-label">Regra</span>
                <span />
                <span className="rp-ficha__ref">
                  {seta(`Abrir regra ${run.ruleCode}`, () => win.open('distribution-rule', run.ruleId))}
                  <input className="rp-field rp-field--readonly" readOnly aria-label="Regra"
                    value={`${run.ruleCode} — ${run.ruleName} (revisão ${run.revision})`} />
                </span>
                {campo('Competência', competenciaDaApi(`${run.competence}-01`), 'rp-field--curto')}
                {campo('Base do rateio', `${BASE_DISTRIBUICAO[run.base]}: ${reais(run.baseCents)}`)}
              </div>
              <div className="rp-form rp-ficha__situacao">
                <span className="rp-label">Situação</span>
                <span>{seloDistribuicao(run.status)}</span>
                {par('Bruto', reais(run.grossCents))}
                {par('IRRF retido', reais(run.withholdingCents))}
                {par('Líquido aos sócios', reais(run.netCents))}
                <span className="rp-label">Versão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Versão" value={run.version} />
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
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Sócios da distribuição">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th aria-label="Abrir" style={{ width: '22px' }} />
                        <th>Sócio</th>
                        <th className="num">Percentual</th>
                        <th className="num">Bruto</th>
                        <th className="num">Já no mês</th>
                        <th className="num">IRRF</th>
                        <th className="num">Líquido</th>
                      </tr>
                    </thead>
                    <tbody>
                      {run.lines.map((l, i) => (
                        <tr key={l.partnerId}>
                          <td className="rownum">{i + 1}</td>
                          <td>{seta(`Abrir sócio ${l.partnerCode ?? ''}`, () => win.open('partner', `SOCIO:${l.partnerId}`))}</td>
                          <td>{`${l.partnerCode ?? ''} — ${l.partnerName ?? ''}`}</td>
                          <td className="num">{`${l.percent}%`}</td>
                          <td className="num">{reais(l.grossCents)}</td>
                          <td className="num">{reais(l.monthBeforeCents)}</td>
                          <td className="num">{reais(l.withholdingCents)}</td>
                          <td className="num">{reais(l.netCents)}</td>
                        </tr>
                      ))}
                      <LinhaResto colunas={8} />
                    </tbody>
                    <tfoot>
                      <tr>
                        <td colSpan={4}>Total</td>
                        <td className="num">{reais(run.grossCents)}</td>
                        <td />
                        <td className="num">{reais(run.withholdingCents)}</td>
                        <td className="num">{reais(run.netCents)}</td>
                      </tr>
                    </tfoot>
                  </table>
                </div>
              ) : tab === 'memoria' ? (
                <div className="rp-form rp-janela-mdi__form">
                  {MEMORIA.filter(([k]) => run.memory[k] != null).map(([k, rotulo]) => (
                    <span key={k} style={{ display: 'contents' }}>
                      {campo(rotulo, reais(String(run.memory[k])), 'rp-field--num')}
                    </span>
                  ))}
                  {campo('Percentual da reserva', `${String(run.memory.reservaPercentual ?? '0')}%`, 'rp-field--num rp-field--curto')}
                  {campo('Retenção do IRRF', run.memory.retencaoLigada === false
                    ? 'Desligada na política de distribuição'
                    : `${String(run.memory.retencaoPercentual ?? '10')}% acima do limite mensal`)}
                  {campo('Escrituração contábil completa', run.memory.escrituracaoContabil ? 'Sim' : 'Não', 'rp-field--curto')}
                  {campo('Acima do limite isento', reais(run.taxableCents), 'rp-field--num')}
                  {BigInt(run.taxableCents) > 0n && (
                    <>
                      <span className="rp-label">Isenção</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> {reais(run.taxableCents)} passam do limite isento calculado
                        pela presunção do art. 14 da LC 123/2006. Com escrituração contábil completa o teto não se aplica (§ 2º); sem ela, a diferença
                        é rendimento tributável na declaração do sócio.
                      </span>
                    </>
                  )}
                  <span className="rp-label">Base do cálculo</span>
                  <span />
                  <span className="rp-janela-mdi__aviso">
                    <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> O ERP calcula o resultado gerencial da competência (receita das notas
                    menos as despesas lançadas), não o lucro contábil. O valor que pode ser distribuído com isenção depende da escrituração da
                    contabilidade.
                  </span>
                  {campo('Simulada em', `${dataHora(run.createdAt)} por ${run.createdBy}`)}
                  {run.confirmedOn && campo('Confirmada em', dataDaApi(run.confirmedOn), 'rp-field--curto')}
                  {run.cancelledOn && campo('Cancelada em', dataDaApi(run.cancelledOn), 'rp-field--curto')}
                  {run.statusReason && (
                    <>
                      <span className="rp-label">Motivo</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> {run.statusReason}
                      </span>
                    </>
                  )}
                  {run.withholdingTitleId && (
                    <>
                      <span className="rp-label">DARF do IRRF</span>
                      <span />
                      <span className="rp-ficha__ref">
                        {seta('Abrir o título do DARF', () => run.withholdingTitleId && win.open('payable', run.withholdingTitleId))}
                        <input className="rp-field rp-field--readonly" readOnly aria-label="DARF do IRRF"
                          value={`DARF ${politica?.darfCode ?? '1841'} — ${reais(run.withholdingCents)}`} />
                      </span>
                    </>
                  )}
                </div>
              ) : tab === 'ajustes' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Ajustes da distribuição">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Ajuste</th>
                        <th>Sócio</th>
                        <th className="num">Diferença</th>
                        <th>Motivo</th>
                        <th>Registrado</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(ajustes ?? []).map((a, i) => (
                        <tr key={a.id}>
                          <td className="rownum">{i + 1}</td>
                          <td>{a.code}</td>
                          <td>{a.partnerName ?? 'Execução inteira'}</td>
                          <td className="num">{reais(a.deltaCents)}</td>
                          <td>{a.reason}</td>
                          <td>{`${dataHora(a.createdAt)} por ${a.createdBy}`}</td>
                        </tr>
                      ))}
                      <LinhaResto colunas={6} />
                    </tbody>
                  </table>
                  {ajustes?.length === 0 && <p className="rp-jlista__vazio">Nenhum ajuste nesta distribuição.</p>}
                </div>
              ) : (
                <GradeHistorico historico={historico} rotulo="Histórico da distribuição" />
              )}
            </div>
          </>
        )}
      </div>
      <div className="rp-window-foot rp-ficha-foot">
        <div className="rp-btn-row">
          <button type="button" className={`rp-btn${run ? ' rp-btn--default' : ''}`} onClick={win.requestClose}>
            {run ? 'OK' : 'Cancelar'}
          </button>
          {run && simulada && can('distribution.simulate') && (
            <button type="button" className="rp-btn" onClick={() => void descartar()}>
              Descartar simulação
            </button>
          )}
          {run && (simulada || conferida || confirmada) && can('distribution.confirm') && (
            <button type="button" className="rp-btn" onClick={() => setCancelar(true)}>
              Cancelar distribuição
            </button>
          )}
          {run && confirmada && can('distribution.adjust') && (
            <button type="button" className="rp-btn" onClick={() => setAjustando(true)}>
              Registrar ajuste
            </button>
          )}
        </div>
        <div className="rp-btn-row">
          {!run && (
            <button type="button" className="rp-btn rp-btn--default" disabled={simulando} onClick={() => void simular()}>
              <span><u>S</u>imular</span>
            </button>
          )}
          {run && simulada && can('distribution.simulate') && (
            <button type="button" className="rp-btn rp-btn--default" onClick={() => void comando('review', null, (r) => `Distribuição ${r.code} conferida`)}>
              <span>Con<u>f</u>erir</span>
            </button>
          )}
          {run && conferida && can('distribution.confirm') && (
            <button type="button" className="rp-btn rp-btn--default" onClick={() => setConfirmando(true)}>
              <span>Con<u>f</u>irmar</span>
            </button>
          )}
        </div>
      </div>
      {confirmando && run && (
        <DialogoConfirmacao
          run={run}
          idBase={win.windowId}
          onCancelar={() => setConfirmando(false)}
          onConfirmar={(corpo) => {
            setConfirmando(false);
            void comando('confirmation', corpo, (r) =>
              `Distribuição ${r.code} confirmada: ${r.lines.length} ${r.lines.length === 1 ? 'título' : 'títulos'} a pagar${BigInt(r.withholdingCents) > 0n ? ' e o DARF do IRRF' : ''}`);
          }}
        />
      )}
      {ajustando && run && (
        <DialogoAjuste
          run={run}
          idBase={win.windowId}
          onCancelar={() => setAjustando(false)}
          onPronto={(a) => {
            setAjustando(false);
            void alterado(`Ajuste ${a.code} de ${reais(a.deltaCents)} registrado na distribuição ${run.code}`);
          }}
        />
      )}
      {cancelar && run && (
        <DialogoMotivo
          rotulo="Cancelar distribuição"
          texto={`A distribuição ${run.code} será cancelada${run.status === 'CONFIRMADA' ? ', e os títulos a pagar dela que ainda estiverem em aberto também' : ''}.`}
          idCampo={`${win.windowId}-motivo-cancelamento`}
          botao="Cancelar distribuição"
          voltar="Voltar"
          falta="Informe o motivo do cancelamento."
          onConfirmar={(m) => {
            setCancelar(false);
            void comando('cancellation', { reason: m }, (r) => `Distribuição ${r.code} cancelada`);
          }}
          onCancelar={() => setCancelar(false)}
        />
      )}
      {conflito && run && (
        <DialogoConflito
          rotulo="Distribuição de lucros"
          objeto={`A distribuição ${run.code}`}
          versao={run.version}
          onRecarregar={() => (setConflito(false), void carregar())}
          onContinuar={() => setConflito(false)}
        />
      )}
    </>
  );
}

/** Caixa "Confirmar": a data de vencimento dos títulos dos sócios; o DARF vence pelo dia da política. */
function DialogoConfirmacao({ run, idBase, onCancelar, onConfirmar }: {
  run: DistributionRun;
  idBase: string;
  onCancelar: () => void;
  onConfirmar: (corpo: { paymentDate: string | null }) => void;
}) {
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  return (
    <Dialog
      icon="aviso"
      label="Confirmar distribuição"
      onEscape={onCancelar}
      buttons={[
        { label: 'Confirmar', primary: true, onClick: () => onConfirmar({ paymentDate: dataParaApi(dia) }) },
        { label: 'Voltar', onClick: onCancelar },
      ]}
    >
      A distribuição {run.code} gera um título a pagar por sócio ({reais(run.netCents)} no total)
      {BigInt(run.withholdingCents) > 0n ? ` e o DARF do IRRF de ${reais(run.withholdingCents)}` : ''}.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={`${idBase}-pagamento`}>Vencimento dos sócios</label>
        <CampoData id={`${idBase}-pagamento`} valor={dia} onChange={setDia} className="rp-field--curto" rotulo="Vencimento dos sócios" />
      </div>
    </Dialog>
  );
}

/** Diferença em centavos com o sinal do efeito escolhido; texto que não é valor vai como veio, para o servidor apontar. */
function assinado(efeito: string, valor: string): string | null {
  const c = centavosParaApi(valor);
  if (c === null) return null;
  return efeito === 'REDUZIR' && /^\d+$/.test(c) ? `-${c}` : c;
}

/** Caixa "Registrar ajuste": sócio (ou a execução inteira), o efeito, a diferença em reais e o motivo, que é obrigatório. */
function DialogoAjuste({ run, idBase, onCancelar, onPronto }: {
  run: DistributionRun;
  idBase: string;
  onCancelar: () => void;
  onPronto: (a: DistributionAdjustment) => void;
}) {
  const win = useWindow();
  const [socio, setSocio] = useState('');
  const [efeito, setEfeito] = useState('REDUZIR');
  const [delta, setDelta] = useState('');
  const [motivo, setMotivo] = useState('');
  const [erros, setErros] = useState<Record<string, string>>({});
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<DistributionAdjustment>(
        `/api/v1/distributions/${run.id}/adjustments`,
        { partnerId: socio || null, deltaCents: assinado(efeito, delta), reason: motivo.trim() },
        { 'Idempotency-Key': chave.current },
      );
      onPronto(r.data);
    } catch (e) {
      const x = e as ApiError;
      chave.current = novaChave();
      setErros(Object.fromEntries((x.details ?? []).filter((d) => d.field).map((d) => [d.field, d.message])));
      win.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    } finally {
      setEnviando(false);
    }
  };

  const fid = (k: string) => `${idBase}-aj-${k}`;
  const erro = (k: string) =>
    erros[k] && (
      <span className="rp-campo-erro">
        <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erros[k]}
      </span>
    );
  return (
    <Dialog
      icon="info"
      label="Registrar ajuste"
      onEscape={onCancelar}
      buttons={[
        { label: 'Registrar', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      Distribuição {run.code}, competência {competenciaDaApi(`${run.competence}-01`)}. O ajuste fica registrado com o motivo; os títulos já emitidos
      não mudam por ele.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('socio')}>Sócio</label>
        <Selecao
          id={fid('socio')}
          valor={socio}
          onChange={setSocio}
          opcoes={[
            { valor: '', rotulo: 'A execução inteira' },
            ...run.lines.map((l) => ({ valor: l.partnerId, rotulo: `${l.partnerCode ?? ''} — ${l.partnerName ?? ''}` })),
          ]}
        />
        {erro('partnerId')}
        <label className="rp-label" htmlFor={fid('efeito')}>Efeito</label>
        <Selecao
          id={fid('efeito')}
          valor={efeito}
          onChange={setEfeito}
          opcoes={[
            { valor: 'REDUZIR', rotulo: 'Reduzir o que cabe ao sócio' },
            { valor: 'AUMENTAR', rotulo: 'Aumentar o que cabe ao sócio' },
          ]}
        />
        <label className="rp-label" htmlFor={fid('delta')}>Diferença</label>
        <CampoDinheiro id={fid('delta')} className="rp-field rp-field--num rp-field--curto" value={delta} maxLength={20}
          aria-label="Diferença" aria-invalid={!!erros.deltaCents} onChange={(e) => setDelta(e.target.value)} />
        {erro('deltaCents')}
        <label className="rp-label" htmlFor={fid('motivo')}>Motivo</label>
        <textarea
          id={fid('motivo')}
          className="rp-field rp-field--note"
          maxLength={500}
          value={motivo}
          aria-invalid={!!erros.reason}
          onChange={(e) => setMotivo(e.target.value)}
        />
        {erro('reason')}
      </div>
    </Dialog>
  );
}
