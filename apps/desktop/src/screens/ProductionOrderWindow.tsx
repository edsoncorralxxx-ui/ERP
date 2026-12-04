import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { api, type ApiError } from '../api/client';
import type { HistoryEntry, ProductionEntry, ProductionOrder, ProductionStep } from '../api/types';
import { dataDaApi, dataHora, dataParaApi, decimalDaApi, decimalParaApi, hojeIso, numero } from '../format';
import { Dialog } from '../shell/Dialog';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { novaChave } from './comum/Cadastros';
import { CampoData } from './comum/CampoData';
import { DialogoConflito, DialogoMotivo } from './comum/Dialogos';
import { GradeHistorico } from './comum/GradeHistorico';
import { Selecao } from './comum/Selecao';
import { seloEtapa, seloOrdem } from './comum/Selos';
import { ORDENS_ALTERADAS } from './ProductionOrdersWindow';

type Tab = 'geral' | 'etapas' | 'apontamentos' | 'historico';

/**
 * Ficha da ordem de produção (formulário "producao"): a fabricação de um equipamento. Liberar exige a BOM aplicada ao
 * equipamento e leva o projeto a Produção; os apontamentos de horas e as etapas concluídas levam a ordem a Em produção;
 * Concluir, com todas as etapas prontas, grava a data de produção no equipamento. Suspender, Retomar e Cancelar pedem
 * motivo quando tiram a ordem do caminho normal.
 */
export function ProductionOrderWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const [ordem, setOrdem] = useState<ProductionOrder | null>(null);
  const [etapas, setEtapas] = useState<ProductionStep[] | null>(null);
  const [apontamentos, setApontamentos] = useState<ProductionEntry[] | null>(null);
  const [historico, setHistorico] = useState<HistoryEntry[] | null>(null);
  const [tab, setTab] = useState<Tab>('geral');
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [apontando, setApontando] = useState(false);
  const [suspender, setSuspender] = useState(false);
  const [cancelar, setCancelar] = useState(false);
  const [concluir, setConcluir] = useState(false);
  const [conflito, setConflito] = useState(false);

  const carregar = useCallback(async () => {
    setErroCarga(null);
    try {
      const [o, e, a] = await Promise.all([
        api.get<ProductionOrder>(`/api/v1/production-orders/${recordKey}`),
        api.get<ProductionStep[]>(`/api/v1/production-orders/${recordKey}/steps`),
        api.get<ProductionEntry[]>(`/api/v1/production-orders/${recordKey}/entries`),
      ]);
      setOrdem(o.data);
      setEtapas(e.data);
      setApontamentos(a.data);
      setHistorico(null);
    } catch (e) {
      const x = e as ApiError;
      setErroCarga(x.isNetwork ? 'Sem conexão com o servidor. Tente de novo quando a conexão voltar.' : `${x.message} (${x.code})`);
      winRef.current.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    }
  }, [recordKey]);

  useEffect(() => void carregar(), [carregar]);

  useEffect(() => {
    if (tab !== 'historico' || historico !== null) return;
    api
      .get<HistoryEntry[]>(`/api/v1/production-orders/${recordKey}/history`)
      .then((r) => setHistorico(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [tab, recordKey, historico]);

  const aberta = !!ordem && !['CONCLUIDA', 'CANCELADA'].includes(ordem.status);
  const podeLiberar = !!ordem && ordem.status === 'PLANEJADA' && can('production_order.release');
  const podeApontar = !!ordem && ['LIBERADA', 'EM_PRODUCAO'].includes(ordem.status) && can('production_entry.post');
  const podeConcluir = !!ordem && ordem.status === 'EM_PRODUCAO' && can('production_order.complete');
  const podeSituacao = aberta && can('production_order.create');
  const etapasPendentes = (etapas ?? []).filter((e) => e.status !== 'CONCLUIDA').length;
  const proxima = useMemo(() => (etapas ?? []).find((e) => e.status !== 'CONCLUIDA')?.position ?? 1, [etapas]);

  const alterado = async (texto: string) => {
    winRef.current.notify({ tone: 'sucesso', text: texto });
    window.dispatchEvent(new Event(ORDENS_ALTERADAS));
    await carregar();
  };

  const falha = (e: unknown) => {
    const x = e as ApiError;
    if (x.isConflict) setConflito(true);
    winRef.current.notify({ tone: x.isConflict ? 'aviso' : 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
  };

  /** Comando com If-Match; o servidor devolve a ordem nova. */
  const comando = async (caminho: string, corpo: unknown, sucesso: (o: ProductionOrder) => string) => {
    if (!ordem) return;
    try {
      const r = await api.post<ProductionOrder>(`/api/v1/production-orders/${ordem.id}/${caminho}`, corpo, { 'If-Match': `"${ordem.version}"` });
      await alterado(sucesso(r.data));
    } catch (e) {
      falha(e);
    }
  };

  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (apontando || suspender || cancelar || concluir || conflito) return;
    if (e.altKey) {
      const alvo: Record<string, Tab> = { g: 'geral', e: 'etapas', a: 'apontamentos', h: 'historico' };
      const t = alvo[e.key.toLowerCase()];
      if (t) {
        e.preventDefault();
        setTab(t);
      } else if (e.key.toLowerCase() === 'p' && podeApontar) {
        e.preventDefault();
        setApontando(true);
      }
    } else if (e.key === 'Escape') {
      e.preventDefault();
      win.requestClose();
    }
  };

  const seta = (rotulo: string, fn: () => void) => (
    <span className="rp-link" role="link" tabIndex={0} aria-label={rotulo} title={rotulo} onClick={fn} onKeyDown={(k) => k.key === 'Enter' && fn()} />
  );
  const campo = (rotulo: string, valor: string, extra?: string) => (
    <>
      <span className="rp-label">{rotulo}</span>
      <span />
      <input className={`rp-field rp-field--readonly${extra ? ` ${extra}` : ''}`} readOnly aria-label={rotulo} value={valor} />
    </>
  );
  const tabs: [Tab, ReactNode][] = [
    ['geral', <span><u>G</u>eral</span>],
    ['etapas', <span><u>E</u>tapas ({etapas?.filter((e) => e.status === 'CONCLUIDA').length ?? 0} de {etapas?.length ?? 0})</span>],
    ['apontamentos', <span><u>A</u>pontamentos ({apontamentos?.length ?? 0})</span>],
    ['historico', <span><u>H</u>istórico</span>],
  ];

  return (
    <>
      <div className="rp-window-body rp-janela-mdi__corpo" onKeyDown={onKeyDown}>
        {erroCarga ? (
          <p className="rp-janela-mdi__aviso">
            <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erroCarga}
          </p>
        ) : !ordem ? (
          <p className="rp-janela-mdi__aviso">Carregando</p>
        ) : (
          <>
            <div className="rp-janela-mdi__cabecalho rp-ficha__cabecalho">
              <div className="rp-form rp-ficha__principal">
                {campo('Ordem', ordem.code)}
                <span className="rp-label">Equipamento</span>
                <span />
                <span className="rp-ficha__ref">
                  {seta(`Abrir equipamento ${ordem.equipmentCode}`, () => win.open('equipment', ordem.equipmentId))}
                  <input className="rp-field rp-field--readonly" readOnly aria-label="Equipamento" value={`${ordem.equipmentCode} — ${ordem.model}`} />
                </span>
                {campo('Nº de série', ordem.serialNumber ?? '', 'rp-field--curto')}
                <span className="rp-label">Projeto</span>
                <span />
                <span className="rp-ficha__ref">
                  {seta(`Abrir projeto ${ordem.projectCode}`, () => win.open('project', ordem.projectId))}
                  <input className="rp-field rp-field--readonly" readOnly aria-label="Projeto" value={ordem.projectCode} />
                </span>
                {campo('Cliente', `${ordem.customerCode} — ${ordem.customerName}`)}
              </div>
              <div className="rp-form rp-ficha__situacao">
                <span className="rp-label">Situação</span>
                <span>{seloOrdem(ordem)}</span>
                <span className="rp-label">Etapas concluídas</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Etapas concluídas" value={`${ordem.stepsDone} de ${ordem.stepsTotal}`} />
                <span className="rp-label">Horas apontadas</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Horas apontadas" value={decimalDaApi(ordem.hours)} />
                <span className="rp-label">Versão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Versão" value={ordem.version} />
              </div>
            </div>

            <div className="rp-tabs" role="tablist">
              {tabs.map(([t, rotulo]) => (
                <div key={t} className="rp-tab" role="tab" tabIndex={0} aria-selected={tab === t} onClick={() => setTab(t)} onKeyDown={(e) => e.key === 'Enter' && setTab(t)}>
                  {rotulo}
                </div>
              ))}
            </div>
            <div className="rp-tabpanel" role="tabpanel">
              {tab === 'geral' ? (
                <div className="rp-form rp-janela-mdi__form">
                  {campo('Unidade do cliente', ordem.unitName)}
                  {campo('Executor', ordem.executor === 'PROPRIO' ? 'Fabricação própria' : `Terceiro — ${ordem.supplierName ?? ''}`)}
                  {campo('Responsável', ordem.responsible ?? '')}
                  {campo('Início previsto', dataDaApi(ordem.plannedStart), 'rp-field--curto')}
                  {campo('Término previsto', dataDaApi(ordem.plannedEnd), 'rp-field--curto')}
                  {ordem.late && (
                    <>
                      <span className="rp-label">Prazo</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> O término previsto já passou e a ordem não foi concluída.
                      </span>
                    </>
                  )}
                  {campo('BOM aplicada', ordem.bomLabel ?? 'Aplicada na liberação')}
                  {ordem.releasedOn && campo('Liberada em', dataDaApi(ordem.releasedOn), 'rp-field--curto')}
                  {ordem.startedOn && campo('Produção iniciada em', dataDaApi(ordem.startedOn), 'rp-field--curto')}
                  {ordem.completedOn && campo('Produção concluída em', dataDaApi(ordem.completedOn), 'rp-field--curto')}
                  {ordem.cancelledOn && campo('Cancelada em', dataDaApi(ordem.cancelledOn), 'rp-field--curto')}
                  {ordem.notes && campo('Observações', ordem.notes)}
                  {campo('Criada em', `${dataHora(ordem.createdAt)} por ${ordem.createdBy}`)}
                  {ordem.statusReason && (
                    <>
                      <span className="rp-label">{ordem.status === 'CANCELADA' ? 'Motivo do cancelamento' : 'Motivo da suspensão'}</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> {ordem.statusReason}
                      </span>
                    </>
                  )}
                </div>
              ) : tab === 'etapas' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Etapas de fabricação">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Etapa</th>
                        <th className="num">Horas</th>
                        <th>Conclusão</th>
                        <th>Concluída por</th>
                        <th>Situação</th>
                        <th aria-label="Ações" />
                      </tr>
                    </thead>
                    <tbody>
                      {(etapas ?? []).map((e) => (
                        <tr key={e.position}>
                          <td className="rownum">{e.position}</td>
                          <td>{e.name}</td>
                          <td className="num">{decimalDaApi(e.hours)}</td>
                          <td>{dataDaApi(e.completedOn)}</td>
                          <td>{e.completedBy ?? ''}</td>
                          <td>{seloEtapa(e.status)}</td>
                          <td>
                            {e.status !== 'CONCLUIDA' && podeApontar && (
                              <button
                                type="button"
                                className="rp-btn"
                                aria-label={`Concluir etapa ${e.name}`}
                                onClick={() => void comando(`steps/${e.position}/completion`, null, () => `Etapa ${e.name} concluída na ordem ${ordem.code}`)}
                              >
                                Concluir
                              </button>
                            )}
                          </td>
                        </tr>
                      ))}
                      <tr className="rp-grid-resto" aria-hidden="true"><td /><td /><td /><td /><td /><td /><td /></tr>
                    </tbody>
                  </table>
                </div>
              ) : tab === 'apontamentos' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Apontamentos da ordem">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Dia</th>
                        <th>Etapa</th>
                        <th>Quem trabalhou</th>
                        <th className="num">Horas</th>
                        <th>Perdas</th>
                        <th>Observações</th>
                        <th>Registrado</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(apontamentos ?? []).map((a, i) => (
                        <tr key={a.id}>
                          <td className="rownum">{i + 1}</td>
                          <td>{dataDaApi(a.workDate)}</td>
                          <td>{a.stepName}</td>
                          <td>{a.worker}</td>
                          <td className="num">{decimalDaApi(a.hours)}</td>
                          <td>{a.losses ?? ''}</td>
                          <td>{a.notes ?? ''}</td>
                          <td>{`${dataHora(a.createdAt)} por ${a.createdBy}`}</td>
                        </tr>
                      ))}
                      <tr className="rp-grid-resto" aria-hidden="true"><td /><td /><td /><td /><td /><td /><td /><td /></tr>
                    </tbody>
                    {(apontamentos ?? []).length > 0 && (
                      <tfoot>
                        <tr>
                          <td colSpan={4}>Total de horas</td>
                          <td className="num">{decimalDaApi(ordem.hours)}</td>
                          <td colSpan={3} />
                        </tr>
                      </tfoot>
                    )}
                  </table>
                  {apontamentos?.length === 0 && <p className="rp-jlista__vazio">Nenhuma hora apontada nesta ordem.</p>}
                </div>
              ) : (
                <GradeHistorico historico={historico} rotulo="Histórico da ordem" />
              )}
            </div>
          </>
        )}
      </div>
      <div className="rp-window-foot rp-ficha-foot">
        <div className="rp-btn-row">
          <button type="button" className={`rp-btn${podeLiberar || podeConcluir ? '' : ' rp-btn--default'}`} onClick={win.requestClose}>
            OK
          </button>
          {podeSituacao && ordem.status !== 'SUSPENSA' && ordem.status !== 'PLANEJADA' && (
            <button type="button" className="rp-btn" onClick={() => setSuspender(true)}>
              <span><u>S</u>uspender</span>
            </button>
          )}
          {podeSituacao && ordem.status === 'SUSPENSA' && (
            <button type="button" className="rp-btn" onClick={() => void comando('resumption', null, (o) => `Ordem ${o.code} retomada`)}>
              <span><u>R</u>etomar</span>
            </button>
          )}
          {podeSituacao && (
            <button type="button" className="rp-btn" onClick={() => setCancelar(true)}>
              Cancelar ordem
            </button>
          )}
        </div>
        <div className="rp-btn-row">
          {podeApontar && (
            <button type="button" className="rp-btn" onClick={() => setApontando(true)}>
              <span>A<u>p</u>ontar horas</span>
            </button>
          )}
          {podeLiberar && (
            <button
              type="button"
              className="rp-btn rp-btn--default"
              onClick={() => void comando('release', null, (o) => `Ordem ${o.code} liberada para a fábrica com a ${o.bomLabel ?? 'BOM aplicada'}`)}
            >
              <span><u>L</u>iberar</span>
            </button>
          )}
          {podeConcluir && (
            <button type="button" className="rp-btn rp-btn--default" disabled={etapasPendentes > 0} title={etapasPendentes > 0 ? 'Conclua todas as etapas antes' : undefined} onClick={() => setConcluir(true)}>
              <span><u>C</u>oncluir produção</span>
            </button>
          )}
        </div>
      </div>
      {apontando && ordem && (
        <DialogoApontamento
          ordem={ordem}
          etapas={etapas ?? []}
          etapaInicial={proxima}
          idBase={win.windowId}
          onCancelar={() => setApontando(false)}
          onPronto={(a) => {
            setApontando(false);
            void alterado(`${decimalDaApi(a.hours)} h apontadas em ${a.stepName} na ordem ${ordem.code}`);
          }}
        />
      )}
      {concluir && ordem && (
        <DialogoConclusao
          ordem={ordem}
          idBase={win.windowId}
          onCancelar={() => setConcluir(false)}
          onConfirmar={(dia) => {
            setConcluir(false);
            void comando('completion', { completedOn: dia }, (o) => `Ordem ${o.code} concluída: a produção do equipamento ${o.equipmentCode} foi gravada em ${dataDaApi(o.completedOn)}`);
          }}
        />
      )}
      {suspender && ordem && (
        <DialogoMotivo
          rotulo="Suspender ordem de produção"
          texto={`A ordem ${ordem.code} fica suspensa e não recebe apontamentos até ser retomada. Os apontamentos já registrados continuam.`}
          idCampo={`${win.windowId}-motivo-suspensao`}
          botao="Suspender"
          voltar="Voltar"
          falta="Informe o motivo da suspensão."
          onConfirmar={(m) => {
            setSuspender(false);
            void comando('suspension', { reason: m }, (o) => `Ordem ${o.code} suspensa`);
          }}
          onCancelar={() => setSuspender(false)}
        />
      )}
      {cancelar && ordem && (
        <DialogoMotivo
          rotulo="Cancelar ordem de produção"
          texto={`A ordem ${ordem.code} será cancelada. Os apontamentos continuam consultáveis e o equipamento ${ordem.equipmentCode} pode receber outra ordem.`}
          idCampo={`${win.windowId}-motivo-cancelamento`}
          botao="Cancelar ordem"
          voltar="Voltar"
          falta="Informe o motivo do cancelamento."
          onConfirmar={(m) => {
            setCancelar(false);
            void comando('cancellation', { reason: m }, (o) => `Ordem ${o.code} cancelada`);
          }}
          onCancelar={() => setCancelar(false)}
        />
      )}
      {conflito && ordem && (
        <DialogoConflito
          rotulo="Ordem de produção"
          objeto={`A ordem ${ordem.code}`}
          versao={ordem.version}
          onRecarregar={() => (setConflito(false), void carregar())}
          onContinuar={() => setConflito(false)}
        />
      )}
    </>
  );
}

/** Caixa "Apontar horas": etapa, dia (hoje), quem trabalhou, horas e as perdas observadas. */
function DialogoApontamento({ ordem, etapas, etapaInicial, idBase, onCancelar, onPronto }: {
  ordem: ProductionOrder;
  etapas: ProductionStep[];
  etapaInicial: number;
  idBase: string;
  onCancelar: () => void;
  onPronto: (a: ProductionEntry) => void;
}) {
  const win = useWindow();
  const [etapa, setEtapa] = useState(String(etapaInicial));
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  const [quem, setQuem] = useState(ordem.responsible ?? '');
  const [horas, setHoras] = useState('');
  const [perdas, setPerdas] = useState('');
  const [erros, setErros] = useState<Record<string, string>>({});
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<ProductionEntry>(
        `/api/v1/production-orders/${ordem.id}/entries`,
        { position: Number(etapa), workDate: dataParaApi(dia), worker: quem.trim(), hours: decimalParaApi(horas), losses: perdas.trim() || null },
        { 'Idempotency-Key': chave.current },
      );
      onPronto(r.data);
    } catch (e) {
      const x = e as ApiError;
      chave.current = novaChave();
      setErros(Object.fromEntries((x.details ?? []).map((d) => [d.field, d.message])));
      win.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    } finally {
      setEnviando(false);
    }
  };

  const fid = (k: string) => `${idBase}-ap-${k}`;
  const erro = (k: string) =>
    erros[k] && (
      <span className="rp-campo-erro">
        <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erros[k]}
      </span>
    );

  return (
    <Dialog
      icon="info"
      label="Apontar horas"
      onEscape={onCancelar}
      buttons={[
        { label: 'Apontar', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      Ordem {ordem.code} — {ordem.equipmentCode} ({ordem.model}).
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('etapa')}>Etapa</label>
        <Selecao
          id={fid('etapa')}
          valor={etapa}
          onChange={setEtapa}
          opcoes={etapas.filter((e) => e.status !== 'CONCLUIDA').map((e) => ({ valor: String(e.position), rotulo: e.name }))}
        />
        {erro('position')}
        <label className="rp-label" htmlFor={fid('dia')}>Dia</label>
        <CampoData id={fid('dia')} valor={dia} onChange={setDia} className="rp-field--curto" invalido={!!erros.workDate} rotulo="Dia" />
        {erro('workDate')}
        <label className="rp-label" htmlFor={fid('quem')}>Quem trabalhou</label>
        <input id={fid('quem')} className="rp-field" maxLength={120} value={quem} aria-invalid={!!erros.worker} onChange={(e) => setQuem(e.target.value)} />
        {erro('worker')}
        <label className="rp-label" htmlFor={fid('horas')}>Horas</label>
        <input
          id={fid('horas')}
          className="rp-field rp-field--num rp-field--curto"
          inputMode="decimal"
          maxLength={6}
          value={horas}
          aria-invalid={!!erros.hours}
          placeholder="0,00"
          onChange={(e) => setHoras(e.target.value)}
        />
        {erro('hours')}
        <label className="rp-label" htmlFor={fid('perdas')}>Perdas</label>
        <input id={fid('perdas')} className="rp-field rp-field--note" maxLength={300} value={perdas} aria-invalid={!!erros.losses} onChange={(e) => setPerdas(e.target.value)} />
        {erro('losses')}
      </div>
    </Dialog>
  );
}

/** Caixa "Concluir produção": o dia em que a fabricação terminou (hoje), que vai para o equipamento. */
function DialogoConclusao({ ordem, idBase, onCancelar, onConfirmar }: {
  ordem: ProductionOrder;
  idBase: string;
  onCancelar: () => void;
  onConfirmar: (dia: string | null) => void;
}) {
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  return (
    <Dialog
      icon="info"
      label="Concluir produção"
      onEscape={onCancelar}
      buttons={[
        { label: 'Concluir', primary: true, onClick: () => onConfirmar(dataParaApi(dia)) },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      As {numero(Number(ordem.stepsTotal))} etapas da ordem {ordem.code} estão concluídas. A data abaixo fica como a produção do equipamento{' '}
      {ordem.equipmentCode} e o projeto {ordem.projectCode} passa a aguardar instalação quando todos os equipamentos estiverem produzidos.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={`${idBase}-conclusao`}>Conclusão</label>
        <CampoData id={`${idBase}-conclusao`} valor={dia} onChange={setDia} className="rp-field--curto" rotulo="Conclusão" />
      </div>
    </Dialog>
  );
}


