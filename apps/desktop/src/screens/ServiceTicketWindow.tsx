import { useCallback, useEffect, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { api, type ApiError } from '../api/client';
import type { HistoryEntry, ServicePart, ServiceTicket, ServiceVisit } from '../api/types';
import { dataDaApi, dataHora, dataParaApi, decimalDaApi, decimalParaApi, hojeIso } from '../format';
import { Dialog } from '../shell/Dialog';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { novaChave } from './comum/Cadastros';
import { CampoData } from './comum/CampoData';
import { DialogoConflito, DialogoMotivo } from './comum/Dialogos';
import { GradeHistorico } from './comum/GradeHistorico';
import { Selecao } from './comum/Selecao';
import { CANAL, CAUSA, PRIORIDADE, seloChamado, seloGarantia, seloPrioridade } from './comum/Selos';
import { CHAMADOS_ALTERADOS } from './ServiceTicketsWindow';

type Tab = 'geral' | 'atendimentos' | 'pecas' | 'historico';

/**
 * Ficha do chamado de assistência (formulário "assistencia"): o atendimento de um equipamento, com a garantia avaliada
 * na abertura pelo aceite registrado (PD-015), os atendimentos (remotos e presenciais), as peças usadas e o
 * encerramento com a causa e a solução. As peças de um chamado em garantia são custo da empresa.
 */
export function ServiceTicketWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const [chamado, setChamado] = useState<ServiceTicket | null>(null);
  const [atendimentos, setAtendimentos] = useState<ServiceVisit[] | null>(null);
  const [pecas, setPecas] = useState<ServicePart[] | null>(null);
  const [historico, setHistorico] = useState<HistoryEntry[] | null>(null);
  const [tab, setTab] = useState<Tab>('geral');
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [atendendo, setAtendendo] = useState(false);
  const [lancandoPeca, setLancandoPeca] = useState(false);
  const [encerrando, setEncerrando] = useState(false);
  const [cancelar, setCancelar] = useState(false);
  const [conflito, setConflito] = useState(false);

  const carregar = useCallback(async () => {
    setErroCarga(null);
    try {
      const [t, v, p] = await Promise.all([
        api.get<ServiceTicket>(`/api/v1/service-tickets/${recordKey}`),
        api.get<ServiceVisit[]>(`/api/v1/service-tickets/${recordKey}/visits`),
        api.get<ServicePart[]>(`/api/v1/service-tickets/${recordKey}/parts`),
      ]);
      setChamado(t.data);
      setAtendimentos(v.data);
      setPecas(p.data);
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
      .get<HistoryEntry[]>(`/api/v1/service-tickets/${recordKey}/history`)
      .then((r) => setHistorico(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [tab, recordKey, historico]);

  const aberto = !!chamado && ['ABERTO', 'EM_ATENDIMENTO'].includes(chamado.status);
  const podeAtender = aberto && can('service_order.execute');
  const podeEncerrar = aberto && can('service_ticket.close');
  const podeCancelar = aberto && can('service_ticket.create');

  const alterado = async (texto: string) => {
    winRef.current.notify({ tone: 'sucesso', text: texto });
    window.dispatchEvent(new Event(CHAMADOS_ALTERADOS));
    await carregar();
  };

  const falha = (e: unknown) => {
    const x = e as ApiError;
    if (x.isConflict) setConflito(true);
    winRef.current.notify({ tone: x.isConflict ? 'aviso' : 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
  };

  const comando = async (caminho: string, corpo: unknown, sucesso: (t: ServiceTicket) => string) => {
    if (!chamado) return;
    try {
      const r = await api.post<ServiceTicket>(`/api/v1/service-tickets/${chamado.id}/${caminho}`, corpo, { 'If-Match': `"${chamado.version}"` });
      await alterado(sucesso(r.data));
    } catch (e) {
      falha(e);
    }
  };

  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (atendendo || lancandoPeca || encerrando || cancelar || conflito) return;
    if (e.altKey) {
      const alvo: Record<string, Tab> = { g: 'geral', a: 'atendimentos', p: 'pecas', h: 'historico' };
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
    ['atendimentos', <span><u>A</u>tendimentos ({atendimentos?.length ?? 0})</span>],
    ['pecas', <span><u>P</u>eças ({pecas?.length ?? 0})</span>],
    ['historico', <span><u>H</u>istórico</span>],
  ];

  return (
    <>
      <div className="rp-window-body rp-janela-mdi__corpo" onKeyDown={onKeyDown}>
        {erroCarga ? (
          <p className="rp-janela-mdi__aviso">
            <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erroCarga}
          </p>
        ) : !chamado ? (
          <p className="rp-janela-mdi__aviso">Carregando</p>
        ) : (
          <>
            <div className="rp-janela-mdi__cabecalho rp-ficha__cabecalho">
              <div className="rp-form rp-ficha__principal">
                {campo('Chamado', chamado.code)}
                <span className="rp-label">Cliente</span>
                <span />
                <span className="rp-ficha__ref">
                  {seta(`Abrir cliente ${chamado.customerCode}`, () => win.open('customer', chamado.customerId))}
                  <input className="rp-field rp-field--readonly" readOnly aria-label="Cliente" value={`${chamado.customerCode} — ${chamado.customerName}`} />
                </span>
                <span className="rp-label">Equipamento</span>
                <span />
                <span className="rp-ficha__ref">
                  {seta(`Abrir equipamento ${chamado.equipmentCode}`, () => win.open('equipment', chamado.equipmentId))}
                  <input className="rp-field rp-field--readonly" readOnly aria-label="Equipamento" value={`${chamado.equipmentCode} — ${chamado.model}`} />
                </span>
                {campo('Nº de série', chamado.serialNumber ?? '', 'rp-field--curto')}
                {campo('Sintoma', chamado.symptom)}
              </div>
              <div className="rp-form rp-ficha__situacao">
                <span className="rp-label">Situação</span>
                <span>{seloChamado(chamado)}</span>
                <span className="rp-label">Prioridade</span>
                <span>{seloPrioridade(chamado.priority)}</span>
                <span className="rp-label">Garantia</span>
                <span>{seloGarantia(chamado.warranty)}</span>
                <span className="rp-label">Prazo</span>
                <input className="rp-field rp-field--readonly rp-field--curto" readOnly aria-label="Prazo" value={dataDaApi(chamado.dueDate)} />
                <span className="rp-label">Versão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Versão" value={chamado.version} />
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
                  {campo('Tipo', chamado.kind === 'CORRETIVO' ? 'Corretivo' : 'Preventivo')}
                  {campo('Unidade', chamado.unitName)}
                  {campo('Abertura', dataDaApi(chamado.openedOn), 'rp-field--curto')}
                  {campo('Canal', CANAL[chamado.channel])}
                  {campo('Contato do cliente', chamado.contactName ?? '')}
                  {campo('Responsável', chamado.responsible ?? '')}
                  {campo('Horas de atendimento', decimalDaApi(chamado.hours), 'rp-field--num rp-field--curto')}
                  {chamado.late && (
                    <>
                      <span className="rp-label">Prazo</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> O prazo de atendimento ({PRIORIDADE[chamado.priority].toLowerCase()}) já venceu.
                      </span>
                    </>
                  )}
                  {chamado.planCode && (
                    <>
                      <span className="rp-label">Preventiva</span>
                      <span />
                      <span className="rp-ficha__ref">
                        {seta(`Abrir plano ${chamado.planCode}`, () => chamado.planId && win.open('preventive-plan', chamado.planId))}
                        <input className="rp-field rp-field--readonly" readOnly aria-label="Preventiva"
                          value={`${chamado.planCode} — programada para ${dataDaApi(chamado.planDue)}`} />
                      </span>
                    </>
                  )}
                  {chamado.warranty === 'A_AVALIAR' && (
                    <>
                      <span className="rp-label">Garantia</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> O equipamento ainda não tem aceite registrado: a garantia é avaliada no aceite da instalação.
                      </span>
                    </>
                  )}
                  {chamado.failureCode && campo('Causa', CAUSA[chamado.failureCode])}
                  {chamado.solution && campo('Solução', chamado.solution)}
                  {chamado.closedOn && campo('Encerrado em', dataDaApi(chamado.closedOn), 'rp-field--curto')}
                  {campo('Aberto em', `${dataHora(chamado.createdAt)} por ${chamado.createdBy}`)}
                  {chamado.statusReason && (
                    <>
                      <span className="rp-label">Motivo do cancelamento</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> {chamado.statusReason}
                      </span>
                    </>
                  )}
                </div>
              ) : tab === 'atendimentos' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Atendimentos do chamado">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Data</th>
                        <th>Técnico</th>
                        <th>Forma</th>
                        <th className="num">Horas</th>
                        <th>Diagnóstico e o que foi feito</th>
                        <th>Registrado</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(atendimentos ?? []).map((v, i) => (
                        <tr key={v.id}>
                          <td className="rownum">{i + 1}</td>
                          <td>{dataDaApi(v.visitDate)}</td>
                          <td>{v.technician}</td>
                          <td>{v.mode === 'REMOTO' ? 'Remoto' : 'Presencial'}</td>
                          <td className="num">{decimalDaApi(v.hours)}</td>
                          <td>{v.description}</td>
                          <td>{`${dataHora(v.createdAt)} por ${v.createdBy}`}</td>
                        </tr>
                      ))}
                      <tr className="rp-grid-resto" aria-hidden="true"><td /><td /><td /><td /><td /><td /><td /></tr>
                    </tbody>
                    {(atendimentos ?? []).length > 0 && (
                      <tfoot>
                        <tr>
                          <td colSpan={4}>Total de horas</td>
                          <td className="num">{decimalDaApi(chamado.hours)}</td>
                          <td colSpan={2} />
                        </tr>
                      </tfoot>
                    )}
                  </table>
                  {atendimentos?.length === 0 && <p className="rp-jlista__vazio">Nenhum atendimento registrado neste chamado.</p>}
                </div>
              ) : tab === 'pecas' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Peças usadas no chamado">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Código</th>
                        <th>Peça</th>
                        <th className="num">Quantidade</th>
                        <th>Garantia</th>
                        <th>Registrado</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(pecas ?? []).map((p, i) => (
                        <tr key={p.id}>
                          <td className="rownum">{i + 1}</td>
                          <td>{p.itemCode ?? ''}</td>
                          <td>{p.description}</td>
                          <td className="num">{decimalDaApi(p.quantity, 0)}</td>
                          <td>
                            {p.underWarranty ? (
                              <span className="rp-badge rp-badge--aprovado">Em garantia</span>
                            ) : (
                              <span className="rp-badge">Cobrada do cliente</span>
                            )}
                          </td>
                          <td>{`${dataHora(p.createdAt)} por ${p.createdBy}`}</td>
                        </tr>
                      ))}
                      <tr className="rp-grid-resto" aria-hidden="true"><td /><td /><td /><td /><td /><td /></tr>
                    </tbody>
                  </table>
                  {pecas?.length === 0 && <p className="rp-jlista__vazio">Nenhuma peça usada neste chamado.</p>}
                </div>
              ) : (
                <GradeHistorico historico={historico} rotulo="Histórico do chamado" />
              )}
            </div>
          </>
        )}
      </div>
      <div className="rp-window-foot rp-ficha-foot">
        <div className="rp-btn-row">
          <button type="button" className={`rp-btn${podeAtender ? '' : ' rp-btn--default'}`} onClick={win.requestClose}>
            OK
          </button>
          {podeAtender && (
            <button type="button" className="rp-btn" onClick={() => setLancandoPeca(true)}>
              Registrar peça
            </button>
          )}
          {podeCancelar && (
            <button type="button" className="rp-btn" onClick={() => setCancelar(true)}>
              Cancelar chamado
            </button>
          )}
        </div>
        <div className="rp-btn-row">
          {podeAtender && (
            <button type="button" className="rp-btn rp-btn--default" onClick={() => setAtendendo(true)}>
              <span>Registrar <u>a</u>tendimento</span>
            </button>
          )}
          {podeEncerrar && (
            <button
              type="button"
              className="rp-btn"
              disabled={(atendimentos?.length ?? 0) === 0}
              title={(atendimentos?.length ?? 0) === 0 ? 'Registre ao menos um atendimento antes' : undefined}
              onClick={() => setEncerrando(true)}
            >
              <span><u>E</u>ncerrar</span>
            </button>
          )}
        </div>
      </div>
      {atendendo && chamado && (
        <DialogoAtendimento
          chamado={chamado}
          idBase={win.windowId}
          onCancelar={() => setAtendendo(false)}
          onPronto={(v) => {
            setAtendendo(false);
            void alterado(`Atendimento de ${decimalDaApi(v.hours)} h registrado no chamado ${chamado.code}`);
          }}
        />
      )}
      {lancandoPeca && chamado && (
        <DialogoPeca
          chamado={chamado}
          idBase={win.windowId}
          onCancelar={() => setLancandoPeca(false)}
          onPronto={(p) => {
            setLancandoPeca(false);
            void alterado(`Peça ${p.description} registrada no chamado ${chamado.code}${p.underWarranty ? ' (em garantia)' : ''}`);
          }}
        />
      )}
      {encerrando && chamado && (
        <DialogoEncerramento
          chamado={chamado}
          idBase={win.windowId}
          onCancelar={() => setEncerrando(false)}
          onConfirmar={(corpo) => {
            setEncerrando(false);
            void comando('closure', corpo, (t) => `Chamado ${t.code} encerrado em ${dataDaApi(t.closedOn)}`);
          }}
        />
      )}
      {cancelar && chamado && (
        <DialogoMotivo
          rotulo="Cancelar chamado"
          texto={`O chamado ${chamado.code} será cancelado. Os atendimentos e as peças continuam consultáveis.`}
          idCampo={`${win.windowId}-motivo-cancelamento`}
          botao="Cancelar chamado"
          voltar="Voltar"
          falta="Informe o motivo do cancelamento."
          onConfirmar={(m) => {
            setCancelar(false);
            void comando('cancellation', { reason: m }, (t) => `Chamado ${t.code} cancelado`);
          }}
          onCancelar={() => setCancelar(false)}
        />
      )}
      {conflito && chamado && (
        <DialogoConflito
          rotulo="Chamado de assistência"
          objeto={`O chamado ${chamado.code}`}
          versao={chamado.version}
          onRecarregar={() => (setConflito(false), void carregar())}
          onContinuar={() => setConflito(false)}
        />
      )}
    </>
  );
}

/** Caixa "Registrar atendimento": data, técnico, remoto ou presencial, horas e o diagnóstico. */
function DialogoAtendimento({ chamado, idBase, onCancelar, onPronto }: {
  chamado: ServiceTicket;
  idBase: string;
  onCancelar: () => void;
  onPronto: (v: ServiceVisit) => void;
}) {
  const win = useWindow();
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  const [tecnico, setTecnico] = useState(chamado.responsible ?? '');
  const [forma, setForma] = useState('PRESENCIAL');
  const [horas, setHoras] = useState('');
  const [descricao, setDescricao] = useState('');
  const [erros, setErros] = useState<Record<string, string>>({});
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<ServiceVisit>(
        `/api/v1/service-tickets/${chamado.id}/visits`,
        { visitDate: dataParaApi(dia), technician: tecnico.trim(), mode: forma, hours: decimalParaApi(horas), description: descricao.trim() },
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

  const fid = (k: string) => `${idBase}-at-${k}`;
  const erro = (k: string) =>
    erros[k] && (
      <span className="rp-campo-erro">
        <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erros[k]}
      </span>
    );
  return (
    <Dialog
      icon="info"
      label="Registrar atendimento"
      onEscape={onCancelar}
      buttons={[
        { label: 'Registrar', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      Chamado {chamado.code} — {chamado.equipmentCode} em {chamado.customerName}.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('dia')}>Data</label>
        <CampoData id={fid('dia')} valor={dia} onChange={setDia} className="rp-field--curto" invalido={!!erros.visitDate} rotulo="Data" />
        {erro('visitDate')}
        <label className="rp-label" htmlFor={fid('tec')}>Técnico</label>
        <input id={fid('tec')} className="rp-field" maxLength={120} value={tecnico} aria-invalid={!!erros.technician} onChange={(e) => setTecnico(e.target.value)} />
        {erro('technician')}
        <label className="rp-label" htmlFor={fid('forma')}>Forma</label>
        <Selecao
          id={fid('forma')}
          valor={forma}
          onChange={setForma}
          opcoes={[
            { valor: 'PRESENCIAL', rotulo: 'Presencial' },
            { valor: 'REMOTO', rotulo: 'Remoto' },
          ]}
        />
        {erro('mode')}
        <label className="rp-label" htmlFor={fid('horas')}>Horas</label>
        <input id={fid('horas')} className="rp-field rp-field--num rp-field--curto" inputMode="decimal" maxLength={6} value={horas} placeholder="0,00"
          aria-invalid={!!erros.hours} onChange={(e) => setHoras(e.target.value)} />
        {erro('hours')}
        <label className="rp-label" htmlFor={fid('desc')}>Diagnóstico e o que foi feito</label>
        <textarea id={fid('desc')} className="rp-field rp-field--note" maxLength={1000} value={descricao} aria-invalid={!!erros.description}
          onChange={(e) => setDescricao(e.target.value)} />
        {erro('description')}
      </div>
    </Dialog>
  );
}

/** Caixa "Registrar peça": a peça usada e a quantidade; em garantia segue a situação do chamado. */
function DialogoPeca({ chamado, idBase, onCancelar, onPronto }: {
  chamado: ServiceTicket;
  idBase: string;
  onCancelar: () => void;
  onPronto: (p: ServicePart) => void;
}) {
  const win = useWindow();
  const [descricao, setDescricao] = useState('');
  const [quantidade, setQuantidade] = useState('1');
  const [erros, setErros] = useState<Record<string, string>>({});
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<ServicePart>(
        `/api/v1/service-tickets/${chamado.id}/parts`,
        { description: descricao.trim(), quantity: decimalParaApi(quantidade) },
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

  const fid = (k: string) => `${idBase}-pc-${k}`;
  const erro = (k: string) =>
    erros[k] && (
      <span className="rp-campo-erro">
        <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erros[k]}
      </span>
    );
  return (
    <Dialog
      icon="info"
      label="Registrar peça usada"
      onEscape={onCancelar}
      buttons={[
        { label: 'Registrar', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      {chamado.warranty === 'EM_GARANTIA'
        ? 'O chamado está em garantia: a peça entra como custo da empresa.'
        : 'O chamado está fora da garantia: a peça é cobrada do cliente.'}
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('desc')}>Peça</label>
        <input id={fid('desc')} className="rp-field" maxLength={200} value={descricao} aria-invalid={!!erros.description} onChange={(e) => setDescricao(e.target.value)} />
        {erro('description')}
        <label className="rp-label" htmlFor={fid('qtd')}>Quantidade</label>
        <input id={fid('qtd')} className="rp-field rp-field--num rp-field--curto" inputMode="decimal" maxLength={10} value={quantidade}
          aria-invalid={!!erros.quantity} onChange={(e) => setQuantidade(e.target.value)} />
        {erro('quantity')}
      </div>
    </Dialog>
  );
}

/** Caixa "Encerrar chamado": causa da falha, solução e a data do encerramento. */
function DialogoEncerramento({ chamado, idBase, onCancelar, onConfirmar }: {
  chamado: ServiceTicket;
  idBase: string;
  onCancelar: () => void;
  onConfirmar: (corpo: { failureCode: string; solution: string; closedOn: string | null }) => void;
}) {
  const [causa, setCausa] = useState<string>(chamado.kind === 'PREVENTIVO' ? 'SEM_FALHA' : 'MECANICA');
  const [solucao, setSolucao] = useState('');
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  const fid = (k: string) => `${idBase}-enc-${k}`;
  return (
    <Dialog
      icon="aviso"
      label="Encerrar chamado"
      onEscape={onCancelar}
      buttons={[
        { label: 'Encerrar', primary: true, onClick: () => onConfirmar({ failureCode: causa, solution: solucao.trim(), closedOn: dataParaApi(dia) }) },
        { label: 'Voltar', onClick: onCancelar },
      ]}
    >
      O chamado {chamado.code} será encerrado com a causa e a solução abaixo.
      {chamado.planCode && ' A próxima preventiva do plano passa a contar desta data.'}
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('causa')}>Causa</label>
        <Selecao id={fid('causa')} valor={causa} onChange={setCausa} opcoes={Object.entries(CAUSA).map(([valor, rotulo]) => ({ valor, rotulo }))} />
        <label className="rp-label" htmlFor={fid('sol')}>Solução</label>
        <textarea id={fid('sol')} className="rp-field rp-field--note" maxLength={1000} value={solucao} onChange={(e) => setSolucao(e.target.value)} />
        <label className="rp-label" htmlFor={fid('dia')}>Encerramento</label>
        <CampoData id={fid('dia')} valor={dia} onChange={setDia} className="rp-field--curto" rotulo="Encerramento" />
      </div>
    </Dialog>
  );
}
