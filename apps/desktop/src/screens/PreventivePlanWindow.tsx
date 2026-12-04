import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { api, type ApiError } from '../api/client';
import type { Equipment, HistoryEntry, PreventivePlan } from '../api/types';
import { dataDaApi, dataHora, dataParaApi, hojeIso, numero } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { novaChave } from './comum/Cadastros';
import { CampoData } from './comum/CampoData';
import { DialogoConflito, DialogoInativar } from './comum/Dialogos';
import { GradeHistorico } from './comum/GradeHistorico';
import { Selecao } from './comum/Selecao';
import { tratarFalha } from './comum/Falhas';
import { PLANOS_ALTERADOS } from './PreventivePlansWindow';

type Tab = 'geral' | 'historico';
type Form = { equipmentId: string; description: string; intervalDays: string; nextDue: string };

const vazio: Form = { equipmentId: '', description: '', intervalDays: '180', nextDue: dataDaApi(hojeIso()) };

const toForm = (p: PreventivePlan): Form => ({
  equipmentId: p.equipmentId,
  description: p.description,
  intervalDays: String(p.intervalDays),
  nextDue: dataDaApi(p.nextDue),
});

/**
 * Ficha do plano de manutenção preventiva (formulário "preventiva"): um plano por equipamento, com a periodicidade em
 * dias e a próxima data. Gravar o plano existente cria uma revisão nova; a data anterior fica no histórico. Cada data
 * programada gera no máximo um chamado preventivo, e encerrar esse chamado adia a próxima data.
 */
export function PreventivePlanWindow({ recordKey }: { recordKey: string }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const novo = recordKey === 'novo';
  const [plano, setPlano] = useState<PreventivePlan | null>(null);
  const [equipamentos, setEquipamentos] = useState<Equipment[] | null>(null);
  const [form, setForm] = useState<Form>(vazio);
  const [tab, setTab] = useState<Tab>('geral');
  const [historico, setHistorico] = useState<HistoryEntry[] | null>(null);
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [erros, setErros] = useState<Record<string, string>>({});
  const [gravando, setGravando] = useState(false);
  const [inativar, setInativar] = useState(false);
  const [conflito, setConflito] = useState<string | null>(null);
  const chave = useRef(novaChave());

  const somenteLeitura = !can('preventive_plan.revise') || (!!plano && plano.status === 'INATIVO');
  const original = useMemo(() => (plano ? toForm(plano) : vazio), [plano]);
  const alterado = !somenteLeitura && JSON.stringify(form) !== JSON.stringify(original);
  useEffect(() => win.setDirty(alterado), [alterado, win]);

  const carregar = useCallback(async () => {
    setErroCarga(null);
    try {
      if (!novo) {
        const r = await api.get<PreventivePlan>(`/api/v1/preventive-plans/${recordKey}`);
        setPlano(r.data);
        setForm(toForm(r.data));
      }
      setHistorico(null);
    } catch (e) {
      const x = e as ApiError;
      setErroCarga(x.isNetwork ? 'Sem conexão com o servidor. Tente de novo quando a conexão voltar.' : `${x.message} (${x.code})`);
      winRef.current.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    }
  }, [novo, recordKey]);

  useEffect(() => void carregar(), [carregar]);

  // A lista de equipamentos só é necessária no plano novo (depois, o equipamento não muda).
  useEffect(() => {
    if (!novo) return;
    api
      .get<Equipment[]>('/api/v1/equipment')
      .then((r) => setEquipamentos(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [novo]);

  useEffect(() => {
    if (tab !== 'historico' || historico !== null || novo) return;
    api
      .get<HistoryEntry[]>(`/api/v1/preventive-plans/${recordKey}/history`)
      .then((r) => setHistorico(r.data))
      .catch((e: ApiError) => winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` }));
  }, [tab, recordKey, historico, novo]);

  const formRef = useRef(form);
  formRef.current = form;

  const gravar = useCallback(async (): Promise<boolean> => {
    setGravando(true);
    try {
      const f = formRef.current;
      const corpo = {
        equipmentId: f.equipmentId || null,
        description: f.description.trim(),
        intervalDays: Number(f.intervalDays) || 0,
        nextDue: dataParaApi(f.nextDue),
      };
      const r = plano
        ? await api.put<PreventivePlan>(`/api/v1/preventive-plans/${plano.id}`, corpo, `"${plano.version}"`)
        : await api.post<PreventivePlan>('/api/v1/preventive-plans', corpo, { 'Idempotency-Key': chave.current });
      setPlano(r.data);
      setForm(toForm(r.data));
      setErros({});
      winRef.current.notify({
        tone: 'sucesso',
        text: plano
          ? `Plano ${r.data.code} gravado na revisão ${r.data.revision}; a próxima preventiva é ${dataDaApi(r.data.nextDue)}`
          : `Plano ${r.data.code} cadastrado com sucesso`,
      });
      window.dispatchEvent(new Event(PLANOS_ALTERADOS));
      if (!plano) {
        chave.current = novaChave();
        winRef.current.setTitle?.(`Plano ${r.data.code}`);
      }
      return true;
    } catch (e) {
      chave.current = novaChave();
      tratarFalha(e, { objeto: 'O plano', notify: winRef.current.notify, setErros, setConflito });
      return false;
    } finally {
      setGravando(false);
    }
  }, [plano]);

  const podeGravar = alterado && !gravando;
  useEffect(() => win.registerCommands({ save: podeGravar ? gravar : undefined }), [podeGravar, gravar, win]);

  const mudarSituacao = async (ativo: boolean, motivo?: string) => {
    if (!plano) return;
    setInativar(false);
    try {
      const r = await api.post<PreventivePlan>(
        `/api/v1/preventive-plans/${plano.id}/${ativo ? 'reactivate' : 'deactivate'}`,
        motivo ? { reason: motivo } : null,
        { 'If-Match': `"${plano.version}"` },
      );
      setPlano(r.data);
      setForm(toForm(r.data));
      winRef.current.notify({ tone: 'sucesso', text: `Plano ${r.data.code} ${ativo ? 'reativado' : 'inativado'} com sucesso` });
      window.dispatchEvent(new Event(PLANOS_ALTERADOS));
    } catch (e) {
      tratarFalha(e, { objeto: 'O plano', notify: winRef.current.notify, setErros, setConflito });
    }
  };

  const onKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (inativar || conflito !== null) return;
    if (e.altKey) {
      const alvo: Record<string, Tab> = { g: 'geral', h: 'historico' };
      const t = alvo[e.key.toLowerCase()];
      if (t) {
        e.preventDefault();
        setTab(t);
      }
    } else if (e.key === 'Enter' && (e.target as HTMLElement).tagName === 'INPUT' && podeGravar) {
      e.preventDefault();
      void gravar();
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
  const tabs: [Tab, ReactNode][] = [
    ['geral', <span><u>G</u>eral</span>],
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
                <span className="rp-label">Plano</span>
                <span />
                <input className="rp-field rp-field--readonly" readOnly aria-label="Plano" value={plano?.code ?? 'Novo'} />
                {novo ? (
                  <>
                    <label className="rp-label" htmlFor={fid('equip')}>Equipamento</label>
                    <span />
                    <Selecao
                      id={fid('equip')}
                      valor={form.equipmentId}
                      onChange={(v) => setForm((f) => ({ ...f, equipmentId: v }))}
                      opcoes={(equipamentos ?? []).map((e) => ({
                        valor: e.id,
                        rotulo: `${e.code} — ${e.modelName}${e.serialNumber ? ` nº ${e.serialNumber}` : ''} (${e.customerName})`,
                      }))}
                    />
                    {erro('equipmentId')}
                  </>
                ) : (
                  <>
                    <span className="rp-label">Equipamento</span>
                    <span />
                    <span className="rp-ficha__ref">
                      <span
                        className="rp-link"
                        role="link"
                        tabIndex={0}
                        aria-label={`Abrir equipamento ${plano?.equipmentCode ?? ''}`}
                        title={`Abrir equipamento ${plano?.equipmentCode ?? ''}`}
                        onClick={() => plano && win.open('equipment', plano.equipmentId)}
                        onKeyDown={(e) => e.key === 'Enter' && plano && win.open('equipment', plano.equipmentId)}
                      />
                      <input className="rp-field rp-field--readonly" readOnly aria-label="Equipamento"
                        value={plano ? `${plano.equipmentCode} — ${plano.model}` : ''} />
                    </span>
                    <span className="rp-label">Cliente</span>
                    <span />
                    <input className="rp-field rp-field--readonly" readOnly aria-label="Cliente"
                      value={plano ? `${plano.customerCode} — ${plano.customerName}` : ''} />
                  </>
                )}
              </div>
              <div className="rp-form rp-ficha__situacao">
                <span className="rp-label">Situação</span>
                <span>
                  {plano?.status === 'INATIVO' ? (
                    <span className="rp-badge rp-badge--cancelado">Inativo</span>
                  ) : plano?.openTicketCode ? (
                    <span className="rp-badge rp-badge--pendente">Chamado {plano.openTicketCode} aberto</span>
                  ) : plano?.overdue ? (
                    <span className="rp-badge rp-badge--cancelado">Vencida</span>
                  ) : (
                    <span className="rp-badge rp-badge--aprovado">{plano ? 'Em dia' : 'Novo'}</span>
                  )}
                  {alterado && <span className="rp-badge rp-badge--pendente rp-janela-mdi__selo">Alterações não salvas</span>}
                </span>
                <span className="rp-label">Revisão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Revisão" value={plano?.revision ?? 1} />
                <span className="rp-label">Versão</span>
                <input className="rp-field rp-field--readonly rp-field--num" readOnly aria-label="Versão" value={plano?.version ?? ''} />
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
                  <label className="rp-label" htmlFor={fid('desc')}>Plano de manutenção</label>
                  <span />
                  <textarea
                    id={fid('desc')}
                    className={`${classe} rp-field--note`}
                    maxLength={300}
                    readOnly={somenteLeitura}
                    value={form.description}
                    aria-invalid={!!erros.description}
                    placeholder="O que se verifica e troca em cada preventiva"
                    onChange={(e) => setForm((f) => ({ ...f, description: e.target.value }))}
                  />
                  {erro('description')}
                  <label className="rp-label" htmlFor={fid('dias')}>Periodicidade (dias)</label>
                  <span />
                  <input
                    id={fid('dias')}
                    className={`${classe} rp-field--num rp-field--curto`}
                    inputMode="numeric"
                    maxLength={4}
                    readOnly={somenteLeitura}
                    value={form.intervalDays}
                    aria-invalid={!!erros.intervalDays}
                    onChange={(e) => setForm((f) => ({ ...f, intervalDays: e.target.value.replace(/\D/g, '') }))}
                  />
                  {erro('intervalDays')}
                  <label className="rp-label" htmlFor={fid('proxima')}>Próxima preventiva</label>
                  <span />
                  <CampoData
                    id={fid('proxima')}
                    valor={form.nextDue}
                    onChange={(v) => setForm((f) => ({ ...f, nextDue: v }))}
                    somenteLeitura={somenteLeitura}
                    className="rp-field--curto"
                    invalido={!!erros.nextDue}
                    rotulo="Próxima preventiva"
                  />
                  {erro('nextDue')}
                  {plano?.lastDone && (
                    <>
                      <span className="rp-label">Última feita</span>
                      <span />
                      <input className="rp-field rp-field--readonly rp-field--curto" readOnly aria-label="Última feita" value={dataDaApi(plano.lastDone)} />
                    </>
                  )}
                  {plano && (
                    <>
                      <span className="rp-label">Geração de chamados</span>
                      <span />
                      <span className="rp-janela-mdi__aviso">
                        <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> Gerar chamados, na lista de preventivas, abre um chamado para cada plano
                        que vence em até 30 dias. Cada data programada gera no máximo um chamado.
                      </span>
                      <span className="rp-label">Cadastrado em</span>
                      <span />
                      <input className="rp-field rp-field--readonly" readOnly aria-label="Cadastrado em" value={`${dataHora(plano.createdAt)} por ${plano.createdBy}`} />
                      {plano.openTicketCode && (
                        <>
                          <span className="rp-label">Chamado aberto</span>
                          <span />
                          <span className="rp-ficha__ref">
                            <span
                              className="rp-link"
                              role="link"
                              tabIndex={0}
                              aria-label={`Abrir chamado ${plano.openTicketCode}`}
                              title={`Abrir chamado ${plano.openTicketCode}`}
                              onClick={() => win.open('service-tickets', 'todos')}
                              onKeyDown={(e) => e.key === 'Enter' && win.open('service-tickets', 'todos')}
                            />
                            <input className="rp-field rp-field--readonly" readOnly aria-label="Chamado aberto" value={plano.openTicketCode} />
                          </span>
                        </>
                      )}
                    </>
                  )}
                  <span className="rp-label">Periodicidade</span>
                  <span />
                  <input
                    className="rp-field rp-field--readonly"
                    readOnly
                    aria-label="Periodicidade em meses"
                    value={form.intervalDays ? `A cada ${numero(Number(form.intervalDays))} dias (cerca de ${numero(Math.round(Number(form.intervalDays) / 30))} ${Math.round(Number(form.intervalDays) / 30) === 1 ? 'mês' : 'meses'})` : ''}
                  />
                </div>
              ) : (
                <GradeHistorico historico={historico} rotulo="Histórico do plano" />
              )}
            </div>
          </>
        )}
      </div>
      <div className="rp-window-foot">
        <div className="rp-btn-row">
          {!somenteLeitura && (
            <button type="button" className="rp-btn rp-btn--default" disabled={!podeGravar} onClick={() => void gravar()}>
              {plano ? 'Nova revisão' : 'Adicionar'}
            </button>
          )}
          <button type="button" className={`rp-btn${somenteLeitura ? ' rp-btn--default' : ''}`} onClick={win.requestClose}>
            {somenteLeitura ? 'OK' : 'Cancelar'}
          </button>
          {plano && can('preventive_plan.revise') && (
            <button type="button" className="rp-btn" onClick={() => (plano.status === 'ATIVO' ? setInativar(true) : void mudarSituacao(true))}>
              {plano.status === 'ATIVO' ? 'Inativar' : 'Reativar'}
            </button>
          )}
        </div>
      </div>
      {inativar && plano && (
        <DialogoInativar
          rotulo="Inativar plano de manutenção"
          texto={`O plano ${plano.code} sai da geração de chamados preventivos. Os chamados já abertos continuam.`}
          idCampo={`${win.windowId}-motivo-inativacao`}
          onConfirmar={(m) => void mudarSituacao(false, m)}
          onCancelar={() => setInativar(false)}
        />
      )}
      {conflito !== null && plano && (
        <DialogoConflito
          rotulo="Plano de manutenção"
          objeto={`O plano ${plano.code}`}
          versao={conflito}
          onRecarregar={() => (setConflito(null), void carregar())}
          onContinuar={() => setConflito(null)}
        />
      )}
    </>
  );
}
