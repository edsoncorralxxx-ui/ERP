import { useCallback, useEffect, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { api, type ApiError } from '../api/client';
import type { HistoryEntry, Installation, InstallationExpense, InstallationLog, InstallationPending } from '../api/types';
import { centavosParaApi, dataDaApi, dataHora, dataParaApi, decimalDaApi, decimalParaApi, hojeIso, numero, reais } from '../format';
import { Dialog } from '../shell/Dialog';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { novaChave } from './comum/Cadastros';
import { CampoData } from './comum/CampoData';
import { CampoDinheiro } from './comum/CampoDinheiro';
import { DialogoConflito, DialogoMotivo } from './comum/Dialogos';
import { GradeHistorico } from './comum/GradeHistorico';
import { Selecao } from './comum/Selecao';
import { CATEGORIA_DESPESA, ETAPA_INSTALACAO, seloInstalacao } from './comum/Selos';
import { INSTALACOES_ALTERADAS } from './InstallationsWindow';

type Tab = 'geral' | 'diario' | 'despesas' | 'pendencias' | 'historico';

/**
 * Ficha da instalação (formulário "instalacao"): a entrega técnica do equipamento na planta do cliente. Iniciar e o
 * primeiro dia de diário levam o projeto a Instalação; Confirmar aceite exige a produção concluída e nenhuma pendência
 * aberta, e é o aceite que inicia a garantia do equipamento (PD-015), com o prazo em meses dos termos do contrato.
 */
export function InstallationWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const [inst, setInst] = useState<Installation | null>(null);
  const [diario, setDiario] = useState<InstallationLog[] | null>(null);
  const [despesas, setDespesas] = useState<InstallationExpense[] | null>(null);
  const [pendencias, setPendencias] = useState<InstallationPending[] | null>(null);
  const [historico, setHistorico] = useState<HistoryEntry[] | null>(null);
  const [tab, setTab] = useState<Tab>('geral');
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [registrando, setRegistrando] = useState(false);
  const [lancando, setLancando] = useState(false);
  const [abrindoPendencia, setAbrindoPendencia] = useState(false);
  const [aceitando, setAceitando] = useState(false);
  const [cancelar, setCancelar] = useState(false);
  const [conflito, setConflito] = useState(false);

  const carregar = useCallback(async () => {
    setErroCarga(null);
    try {
      const [i, l, x, p] = await Promise.all([
        api.get<Installation>(`/api/v1/installations/${recordKey}`),
        api.get<InstallationLog[]>(`/api/v1/installations/${recordKey}/logs`),
        api.get<InstallationExpense[]>(`/api/v1/installations/${recordKey}/expenses`),
        api.get<InstallationPending[]>(`/api/v1/installations/${recordKey}/pendings`),
      ]);
      setInst(i.data);
      setDiario(l.data);
      setDespesas(x.data);
      setPendencias(p.data);
      setHistorico(null);
    } catch (e) {
      const err = e as ApiError;
      setErroCarga(err.isNetwork ? 'Sem conexão com o servidor. Tente de novo quando a conexão voltar.' : `${err.message} (${err.code})`);
      winRef.current.notify({ tone: 'erro', text: `${err.message} (${err.code}) [${err.correlationId ?? '—'}]` });
    }
  }, [recordKey]);

  useEffect(() => void carregar(), [carregar]);

  useEffect(() => {
    if (tab !== 'historico' || historico !== null) return;
    api
      .get<HistoryEntry[]>(`/api/v1/installations/${recordKey}/history`)
      .then((r) => setHistorico(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [tab, recordKey, historico]);

  const emExecucao = !!inst && ['PROGRAMADA', 'EM_ANDAMENTO'].includes(inst.status);
  const aberta = !!inst && inst.status !== 'ACEITA' && inst.status !== 'CANCELADA';
  const podeIniciar = !!inst && inst.status === 'PROGRAMADA' && can('installation.record');
  const podeRegistrar = emExecucao && can('installation.record');
  const podeConcluir = !!inst && inst.status === 'EM_ANDAMENTO' && can('installation.record');
  const podeAceitar = !!inst && ['EM_ANDAMENTO', 'CONCLUIDA'].includes(inst.status) && can('acceptance.confirm');
  const podeDespesa = aberta && can('installation.expense');
  const podeCancelar = emExecucao && can('installation.schedule');
  const abertas = (pendencias ?? []).filter((p) => !p.resolvedOn).length;

  const alterado = async (texto: string) => {
    winRef.current.notify({ tone: 'sucesso', text: texto });
    window.dispatchEvent(new Event(INSTALACOES_ALTERADAS));
    await carregar();
  };

  const falha = (e: unknown) => {
    const x = e as ApiError;
    if (x.isConflict) setConflito(true);
    winRef.current.notify({ tone: x.isConflict ? 'aviso' : 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
  };

  const comando = async (caminho: string, corpo: unknown, sucesso: (i: Installation) => string) => {
    if (!inst) return;
    try {
      const r = await api.post<Installation>(`/api/v1/installations/${inst.id}/${caminho}`, corpo, { 'If-Match': `"${inst.version}"` });
      await alterado(sucesso(r.data));
    } catch (e) {
      falha(e);
    }
  };

  const resolver = async (p: InstallationPending) => {
    if (!inst) return;
    try {
      await api.post(`/api/v1/installations/${inst.id}/pendings/${p.id}/resolution`, null);
      await alterado(`Pendência "${p.description}" resolvida na instalação ${inst.code}`);
    } catch (e) {
      falha(e);
    }
  };

  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (registrando || lancando || abrindoPendencia || aceitando || cancelar || conflito) return;
    if (e.altKey) {
      const alvo: Record<string, Tab> = { g: 'geral', d: 'diario', e: 'despesas', p: 'pendencias', h: 'historico' };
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
    ['diario', <span><u>D</u>iário ({diario?.length ?? 0})</span>],
    ['despesas', <span>D<u>e</u>spesas ({despesas?.length ?? 0})</span>],
    ['pendencias', <span><u>P</u>endências ({abertas} de {pendencias?.length ?? 0})</span>],
    ['historico', <span><u>H</u>istórico</span>],
  ];

  return (
    <>
      <div className="rp-window-body rp-janela-mdi__corpo" onKeyDown={onKeyDown}>
        {erroCarga ? (
          <p className="rp-janela-mdi__aviso">
            <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erroCarga}
          </p>
        ) : !inst ? (
          <p className="rp-janela-mdi__aviso">Carregando</p>
        ) : (
          <>
            <div className="rp-janela-mdi__cabecalho rp-ficha__cabecalho">
              <div className="rp-form rp-ficha__principal">
                {campo('Instalação', inst.code)}
                <span className="rp-label">Equipamento</span>
                <span />
                <span className="rp-ficha__ref">
                  {seta(`Abrir equipamento ${inst.equipmentCode}`, () => win.open('equipment', inst.equipmentId))}
                  <input className="rp-field rp-field--readonly" readOnly aria-label="Equipamento" value={`${inst.equipmentCode} — ${inst.model}`} />
                </span>
                {campo('Cliente', `${inst.customerCode} — ${inst.customerName}`)}
                {campo('Unidade', `${inst.unitName}${inst.city ? ` — ${inst.city}` : ''}`)}
                <span className="rp-label">Projeto</span>
                <span />
                <span className="rp-ficha__ref">
                  {seta(`Abrir projeto ${inst.projectCode}`, () => win.open('project', inst.projectId))}
                  <input className="rp-field rp-field--readonly" readOnly aria-label="Projeto" value={inst.projectCode} />
                </span>
              </div>
              <div className="rp-form rp-ficha__situacao">
                <span className="rp-label">Situação</span>
                <span>{seloInstalacao(inst)}</span>
                <span className="rp-label">Horas em campo</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Horas em campo" value={decimalDaApi(inst.hours)} />
                <span className="rp-label">Despesas</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Despesas" value={reais(inst.expenseCents)} />
                <span className="rp-label">Versão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Versão" value={inst.version} />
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
                  {campo('Início previsto', dataDaApi(inst.plannedStart), 'rp-field--curto')}
                  {campo('Término previsto', dataDaApi(inst.plannedEnd), 'rp-field--curto')}
                  {campo('Equipe', inst.team)}
                  {inst.late && (
                    <>
                      <span className="rp-label">Prazo</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> O término previsto já passou e a instalação não foi concluída.
                      </span>
                    </>
                  )}
                  {inst.startedOn && campo('Início real', dataDaApi(inst.startedOn), 'rp-field--curto')}
                  {inst.completedOn && campo('Execução concluída em', dataDaApi(inst.completedOn), 'rp-field--curto')}
                  {inst.acceptedOn && campo('Aceite do cliente', dataDaApi(inst.acceptedOn), 'rp-field--curto')}
                  {inst.acceptedBy && campo('Aceito por', inst.acceptedBy)}
                  {inst.acceptanceEvidence && campo('Evidência do aceite', inst.acceptanceEvidence)}
                  {inst.warrantyMonths != null && campo('Garantia', `${numero(inst.warrantyMonths)} meses, até ${dataDaApi(inst.warrantyEnd)}`)}
                  {inst.notes && campo('Observações', inst.notes)}
                  {campo('Programada em', `${dataHora(inst.createdAt)} por ${inst.createdBy}`)}
                  {inst.statusReason && (
                    <>
                      <span className="rp-label">Motivo do cancelamento</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-aviso" aria-hidden="true" /> {inst.statusReason}
                      </span>
                    </>
                  )}
                  {inst.status === 'CONCLUIDA' && abertas === 0 && (
                    <>
                      <span className="rp-label">Aceite</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> A execução terminou e a instalação aguarda o aceite do cliente, que inicia a garantia.
                      </span>
                    </>
                  )}
                </div>
              ) : tab === 'diario' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Diário de execução">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Dia</th>
                        <th>Etapa</th>
                        <th className="num">Horas</th>
                        <th>Equipe do dia</th>
                        <th>O que foi feito</th>
                        <th>Registrado</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(diario ?? []).map((l, i) => (
                        <tr key={l.id}>
                          <td className="rownum">{i + 1}</td>
                          <td>{dataDaApi(l.workDate)}</td>
                          <td>{ETAPA_INSTALACAO[l.stage]}</td>
                          <td className="num">{decimalDaApi(l.hours)}</td>
                          <td>{l.team ?? ''}</td>
                          <td>{l.description}</td>
                          <td>{`${dataHora(l.createdAt)} por ${l.createdBy}`}</td>
                        </tr>
                      ))}
                      <tr className="rp-grid-resto" aria-hidden="true"><td /><td /><td /><td /><td /><td /><td /></tr>
                    </tbody>
                  </table>
                  {diario?.length === 0 && <p className="rp-jlista__vazio">Nenhum dia registrado nesta instalação.</p>}
                </div>
              ) : tab === 'despesas' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Despesas da instalação">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Data</th>
                        <th>Categoria</th>
                        <th>Descrição</th>
                        <th className="num">Valor</th>
                        <th>Comprovante</th>
                        <th>Registrado</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(despesas ?? []).map((x, i) => (
                        <tr key={x.id}>
                          <td className="rownum">{i + 1}</td>
                          <td>{dataDaApi(x.expenseDate)}</td>
                          <td>{CATEGORIA_DESPESA[x.category]}</td>
                          <td>{x.description}</td>
                          <td className="num">{reais(x.amountCents)}</td>
                          <td>{x.receipt ?? ''}</td>
                          <td>{`${dataHora(x.createdAt)} por ${x.createdBy}`}</td>
                        </tr>
                      ))}
                      <tr className="rp-grid-resto" aria-hidden="true"><td /><td /><td /><td /><td /><td /><td /></tr>
                    </tbody>
                    {(despesas ?? []).length > 0 && (
                      <tfoot>
                        <tr>
                          <td colSpan={4}>Total das despesas</td>
                          <td className="num">{reais(inst.expenseCents)}</td>
                          <td colSpan={2} />
                        </tr>
                      </tfoot>
                    )}
                  </table>
                  {despesas?.length === 0 && <p className="rp-jlista__vazio">Nenhuma despesa registrada nesta instalação.</p>}
                </div>
              ) : tab === 'pendencias' ? (
                <div className="rp-grid-rolagem rp-rolagem rp-ficha__grade">
                  <table className="rp-grid rp-janela-mdi__grade" aria-label="Pendências da instalação">
                    <thead>
                      <tr>
                        <th className="rownum">#</th>
                        <th>Pendência</th>
                        <th>Responsável</th>
                        <th>Prazo</th>
                        <th>Resolvida</th>
                        <th>Situação</th>
                        <th aria-label="Ações" />
                      </tr>
                    </thead>
                    <tbody>
                      {(pendencias ?? []).map((p, i) => (
                        <tr key={p.id}>
                          <td className="rownum">{i + 1}</td>
                          <td>{p.description}</td>
                          <td>{p.responsible ?? ''}</td>
                          <td>{dataDaApi(p.dueDate)}</td>
                          <td>{p.resolvedOn ? `${dataDaApi(p.resolvedOn)} por ${p.resolvedBy}` : ''}</td>
                          <td>
                            {p.resolvedOn ? (
                              <span className="rp-badge rp-badge--aprovado">Resolvida</span>
                            ) : (
                              <span className="rp-badge rp-badge--pendente">Aberta</span>
                            )}
                          </td>
                          <td>
                            {!p.resolvedOn && podeRegistrar && (
                              <button type="button" className="rp-btn" aria-label={`Resolver pendência ${p.description}`} onClick={() => void resolver(p)}>
                                Resolver
                              </button>
                            )}
                          </td>
                        </tr>
                      ))}
                      <tr className="rp-grid-resto" aria-hidden="true"><td /><td /><td /><td /><td /><td /><td /></tr>
                    </tbody>
                  </table>
                  {pendencias?.length === 0 && <p className="rp-jlista__vazio">Nenhuma pendência levantada nesta instalação.</p>}
                </div>
              ) : (
                <GradeHistorico historico={historico} rotulo="Histórico da instalação" />
              )}
            </div>
          </>
        )}
      </div>
      <div className="rp-window-foot rp-ficha-foot">
        <div className="rp-btn-row">
          <button type="button" className={`rp-btn${podeAceitar || podeIniciar ? '' : ' rp-btn--default'}`} onClick={win.requestClose}>
            OK
          </button>
          {podeDespesa && (
            <button type="button" className="rp-btn" onClick={() => setLancando(true)}>
              Registrar despesa
            </button>
          )}
          {podeRegistrar && (
            <button type="button" className="rp-btn" onClick={() => setAbrindoPendencia(true)}>
              Abrir pendência
            </button>
          )}
          {podeCancelar && (
            <button type="button" className="rp-btn" onClick={() => setCancelar(true)}>
              Cancelar instalação
            </button>
          )}
        </div>
        <div className="rp-btn-row">
          {podeIniciar && (
            <button type="button" className="rp-btn rp-btn--default" onClick={() => void comando('start', {}, (i) => `Instalação ${i.code} iniciada em ${dataDaApi(i.startedOn)}`)}>
              <span><u>I</u>niciar</span>
            </button>
          )}
          {podeRegistrar && inst && inst.status === 'EM_ANDAMENTO' && (
            <button type="button" className="rp-btn" onClick={() => setRegistrando(true)}>
              Registrar dia
            </button>
          )}
          {podeConcluir && (
            <button type="button" className="rp-btn" onClick={() => void comando('completion', {}, (i) => `Execução da instalação ${i.code} concluída; aguardando o aceite do cliente`)}>
              Concluir execução
            </button>
          )}
          {podeAceitar && (
            <button type="button" className="rp-btn rp-btn--default" onClick={() => setAceitando(true)}>
              <span>Confirmar <u>a</u>ceite</span>
            </button>
          )}
        </div>
      </div>
      {registrando && inst && (
        <DialogoDiario
          inst={inst}
          idBase={win.windowId}
          onCancelar={() => setRegistrando(false)}
          onPronto={(l) => {
            setRegistrando(false);
            void alterado(`${decimalDaApi(l.hours)} h de ${ETAPA_INSTALACAO[l.stage].toLowerCase()} registradas em ${dataDaApi(l.workDate)} na instalação ${inst.code}`);
          }}
        />
      )}
      {lancando && inst && (
        <DialogoDespesa
          inst={inst}
          idBase={win.windowId}
          onCancelar={() => setLancando(false)}
          onPronto={(x) => {
            setLancando(false);
            void alterado(`Despesa de ${reais(x.amountCents)} (${CATEGORIA_DESPESA[x.category].toLowerCase()}) registrada na instalação ${inst.code}`);
          }}
        />
      )}
      {abrindoPendencia && inst && (
        <DialogoPendencia
          inst={inst}
          idBase={win.windowId}
          onCancelar={() => setAbrindoPendencia(false)}
          onPronto={(p) => {
            setAbrindoPendencia(false);
            void alterado(`Pendência "${p.description}" aberta na instalação ${inst.code}; o aceite exige todas resolvidas`);
          }}
        />
      )}
      {aceitando && inst && (
        <DialogoAceite
          inst={inst}
          idBase={win.windowId}
          onCancelar={() => setAceitando(false)}
          onConfirmar={(corpo) => {
            setAceitando(false);
            void comando('acceptance', corpo, (i) =>
              `Aceite do cliente registrado em ${dataDaApi(i.acceptedOn)}: a garantia do equipamento ${i.equipmentCode} vai até ${dataDaApi(i.warrantyEnd)}`);
          }}
        />
      )}
      {cancelar && inst && (
        <DialogoMotivo
          rotulo="Cancelar instalação"
          texto={`A instalação ${inst.code} será cancelada. O diário, as despesas e as pendências continuam consultáveis e o equipamento ${inst.equipmentCode} pode ser reprogramado.`}
          idCampo={`${win.windowId}-motivo-cancelamento`}
          botao="Cancelar instalação"
          voltar="Voltar"
          falta="Informe o motivo do cancelamento."
          onConfirmar={(m) => {
            setCancelar(false);
            void comando('cancellation', { reason: m }, (i) => `Instalação ${i.code} cancelada`);
          }}
          onCancelar={() => setCancelar(false)}
        />
      )}
      {conflito && inst && (
        <DialogoConflito
          rotulo="Instalação"
          objeto={`A instalação ${inst.code}`}
          versao={inst.version}
          onRecarregar={() => (setConflito(false), void carregar())}
          onContinuar={() => setConflito(false)}
        />
      )}
    </>
  );
}

/** Erros por campo devolvidos pelo servidor. */
function useErros() {
  const [erros, setErros] = useState<Record<string, string>>({});
  const mostrar = (k: string) =>
    erros[k] && (
      <span className="rp-campo-erro">
        <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erros[k]}
      </span>
    );
  return { erros, setErros, mostrar };
}

/** Caixa "Registrar dia": etapa, dia, horas, equipe e o que foi feito. */
function DialogoDiario({ inst, idBase, onCancelar, onPronto }: {
  inst: Installation;
  idBase: string;
  onCancelar: () => void;
  onPronto: (l: InstallationLog) => void;
}) {
  const win = useWindow();
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  const [etapa, setEtapa] = useState('MECANICA');
  const [horas, setHoras] = useState('');
  const [equipe, setEquipe] = useState(inst.team);
  const [feito, setFeito] = useState('');
  const { erros, setErros, mostrar } = useErros();
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<InstallationLog>(
        `/api/v1/installations/${inst.id}/logs`,
        { workDate: dataParaApi(dia), stage: etapa, hours: decimalParaApi(horas), team: equipe.trim() || null, description: feito.trim() },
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

  const fid = (k: string) => `${idBase}-log-${k}`;
  return (
    <Dialog
      icon="info"
      label="Registrar dia de instalação"
      onEscape={onCancelar}
      buttons={[
        { label: 'Registrar', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      Instalação {inst.code} — {inst.equipmentCode} em {inst.customerName}.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('dia')}>Dia</label>
        <CampoData id={fid('dia')} valor={dia} onChange={setDia} className="rp-field--curto" invalido={!!erros.workDate} rotulo="Dia" />
        {mostrar('workDate')}
        <label className="rp-label" htmlFor={fid('etapa')}>Etapa</label>
        <Selecao id={fid('etapa')} valor={etapa} onChange={setEtapa} opcoes={Object.entries(ETAPA_INSTALACAO).map(([valor, rotulo]) => ({ valor, rotulo }))} />
        {mostrar('stage')}
        <label className="rp-label" htmlFor={fid('horas')}>Horas</label>
        <input id={fid('horas')} className="rp-field rp-field--num rp-field--curto" inputMode="decimal" maxLength={6} value={horas} placeholder="0,00"
          aria-invalid={!!erros.hours} onChange={(e) => setHoras(e.target.value)} />
        {mostrar('hours')}
        <label className="rp-label" htmlFor={fid('equipe')}>Equipe do dia</label>
        <input id={fid('equipe')} className="rp-field" maxLength={300} value={equipe} aria-invalid={!!erros.team} onChange={(e) => setEquipe(e.target.value)} />
        {mostrar('team')}
        <label className="rp-label" htmlFor={fid('feito')}>O que foi feito</label>
        <textarea id={fid('feito')} className="rp-field rp-field--note" maxLength={1000} value={feito} aria-invalid={!!erros.description}
          onChange={(e) => setFeito(e.target.value)} />
        {mostrar('description')}
      </div>
    </Dialog>
  );
}

/** Caixa "Registrar despesa": data, categoria, descrição, valor e o comprovante. */
function DialogoDespesa({ inst, idBase, onCancelar, onPronto }: {
  inst: Installation;
  idBase: string;
  onCancelar: () => void;
  onPronto: (x: InstallationExpense) => void;
}) {
  const win = useWindow();
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  const [categoria, setCategoria] = useState('HOSPEDAGEM');
  const [descricao, setDescricao] = useState('');
  const [valor, setValor] = useState('');
  const [comprovante, setComprovante] = useState('');
  const { erros, setErros, mostrar } = useErros();
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<InstallationExpense>(
        `/api/v1/installations/${inst.id}/expenses`,
        {
          expenseDate: dataParaApi(dia),
          category: categoria,
          description: descricao.trim(),
          amountCents: centavosParaApi(valor),
          receipt: comprovante.trim() || null,
        },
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

  const fid = (k: string) => `${idBase}-desp-${k}`;
  return (
    <Dialog
      icon="info"
      label="Registrar despesa de instalação"
      onEscape={onCancelar}
      buttons={[
        { label: 'Registrar', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      A despesa entra no custo da instalação {inst.code}; ela não gera título a pagar.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('dia')}>Data</label>
        <CampoData id={fid('dia')} valor={dia} onChange={setDia} className="rp-field--curto" invalido={!!erros.expenseDate} rotulo="Data" />
        {mostrar('expenseDate')}
        <label className="rp-label" htmlFor={fid('cat')}>Categoria</label>
        <Selecao id={fid('cat')} valor={categoria} onChange={setCategoria} opcoes={Object.entries(CATEGORIA_DESPESA).map(([valor, rotulo]) => ({ valor, rotulo }))} />
        {mostrar('category')}
        <label className="rp-label" htmlFor={fid('desc')}>Descrição</label>
        <input id={fid('desc')} className="rp-field" maxLength={300} value={descricao} aria-invalid={!!erros.description} onChange={(e) => setDescricao(e.target.value)} />
        {mostrar('description')}
        <label className="rp-label" htmlFor={fid('valor')}>Valor</label>
        <CampoDinheiro id={fid('valor')} className="rp-field rp-field--num rp-field--curto" value={valor} maxLength={20} aria-label="Valor"
          aria-invalid={!!erros.amountCents} onChange={(e) => setValor(e.target.value)} />
        {mostrar('amountCents')}
        <label className="rp-label" htmlFor={fid('comp')}>Comprovante</label>
        <input id={fid('comp')} className="rp-field" maxLength={120} value={comprovante} aria-invalid={!!erros.receipt} placeholder="Nota, recibo"
          onChange={(e) => setComprovante(e.target.value)} />
        {mostrar('receipt')}
      </div>
    </Dialog>
  );
}

/** Caixa "Abrir pendência": o que falta, quem resolve e até quando. */
function DialogoPendencia({ inst, idBase, onCancelar, onPronto }: {
  inst: Installation;
  idBase: string;
  onCancelar: () => void;
  onPronto: (p: InstallationPending) => void;
}) {
  const win = useWindow();
  const [descricao, setDescricao] = useState('');
  const [responsavel, setResponsavel] = useState('');
  const [prazo, setPrazo] = useState('');
  const { erros, setErros, mostrar } = useErros();
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<InstallationPending>(
        `/api/v1/installations/${inst.id}/pendings`,
        { description: descricao.trim(), responsible: responsavel.trim() || null, dueDate: dataParaApi(prazo) },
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

  const fid = (k: string) => `${idBase}-pend-${k}`;
  return (
    <Dialog
      icon="aviso"
      label="Abrir pendência da instalação"
      onEscape={onCancelar}
      buttons={[
        { label: 'Abrir pendência', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      O aceite do cliente exige todas as pendências resolvidas.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('desc')}>Pendência</label>
        <input id={fid('desc')} className="rp-field" maxLength={300} value={descricao} aria-invalid={!!erros.description} onChange={(e) => setDescricao(e.target.value)} />
        {mostrar('description')}
        <label className="rp-label" htmlFor={fid('resp')}>Responsável</label>
        <input id={fid('resp')} className="rp-field" maxLength={120} value={responsavel} aria-invalid={!!erros.responsible} onChange={(e) => setResponsavel(e.target.value)} />
        {mostrar('responsible')}
        <label className="rp-label" htmlFor={fid('prazo')}>Prazo</label>
        <CampoData id={fid('prazo')} valor={prazo} onChange={setPrazo} className="rp-field--curto" invalido={!!erros.dueDate} rotulo="Prazo" />
        {mostrar('dueDate')}
      </div>
    </Dialog>
  );
}

/** Caixa "Confirmar aceite": data real, quem aceitou, a evidência e o prazo de garantia em meses. */
function DialogoAceite({ inst, idBase, onCancelar, onConfirmar }: {
  inst: Installation;
  idBase: string;
  onCancelar: () => void;
  onConfirmar: (corpo: { acceptedOn: string | null; acceptedBy: string; acceptanceEvidence: string; warrantyMonths: number }) => void;
}) {
  const [dia, setDia] = useState(dataDaApi(hojeIso()));
  const [quem, setQuem] = useState('');
  const [evidencia, setEvidencia] = useState('');
  const [meses, setMeses] = useState('12');
  const fid = (k: string) => `${idBase}-aceite-${k}`;
  return (
    <Dialog
      icon="aviso"
      label="Confirmar aceite do cliente"
      onEscape={onCancelar}
      buttons={[
        {
          label: 'Confirmar aceite',
          primary: true,
          onClick: () =>
            onConfirmar({
              acceptedOn: dataParaApi(dia),
              acceptedBy: quem.trim(),
              acceptanceEvidence: evidencia.trim(),
              warrantyMonths: Number(meses) || 0,
            }),
        },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      O aceite é o marco real da entrega: a data abaixo inicia a garantia do equipamento {inst.equipmentCode} e não pode ser a prevista.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('dia')}>Data do aceite</label>
        <CampoData id={fid('dia')} valor={dia} onChange={setDia} className="rp-field--curto" rotulo="Data do aceite" />
        <label className="rp-label" htmlFor={fid('quem')}>Aceito por</label>
        <input id={fid('quem')} className="rp-field" maxLength={120} value={quem} placeholder="Quem assinou pelo cliente" onChange={(e) => setQuem(e.target.value)} />
        <label className="rp-label" htmlFor={fid('ev')}>Evidência</label>
        <input id={fid('ev')} className="rp-field" maxLength={500} value={evidencia} placeholder="Termo assinado, relatório de comissionamento"
          onChange={(e) => setEvidencia(e.target.value)} />
        <label className="rp-label" htmlFor={fid('meses')}>Garantia (meses)</label>
        <input id={fid('meses')} className="rp-field rp-field--num rp-field--curto" inputMode="numeric" maxLength={3} value={meses}
          onChange={(e) => setMeses(e.target.value.replace(/\D/g, ''))} />
      </div>
    </Dialog>
  );
}
