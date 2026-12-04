import { useCallback, useEffect, useRef, useState } from 'react';
import { api, type ApiError } from '../api/client';
import type { Equipment, Installation, PreventivePlan, ProductionOrder, ServiceTicket } from '../api/types';
import { dataDaApi, decimalDaApi, numero } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { Secao } from './comum/Ficha';
import { seloChamado, seloInstalacao, seloOrdem, seloPrioridade } from './comum/Selos';

/**
 * Aba Execução da ficha do equipamento: a ordem de produção, a instalação, os chamados de assistência e os planos de
 * preventiva dele, com a seta que abre cada registro. Mostra só o que o perfil pode ler.
 */
export function EquipmentExecutionPanel({ equipamento }: { equipamento: Equipment }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const [ordens, setOrdens] = useState<ProductionOrder[] | null>(null);
  const [instalacoes, setInstalacoes] = useState<Installation[] | null>(null);
  const [chamados, setChamados] = useState<ServiceTicket[] | null>(null);
  const [planos, setPlanos] = useState<PreventivePlan[] | null>(null);

  const falha = useCallback((e: ApiError) => {
    if (e.status !== 403) winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` });
  }, []);

  useEffect(() => {
    const q = `equipmentId=${equipamento.id}`;
    if (can('production_order.read')) {
      api.get<ProductionOrder[]>(`/api/v1/production-orders?status=TODAS&${q}`).then((r) => setOrdens(r.data)).catch(falha);
    }
    if (can('installation.read')) {
      api.get<Installation[]>(`/api/v1/installations?status=TODAS&${q}`).then((r) => setInstalacoes(r.data)).catch(falha);
    }
    if (can('service_ticket.read')) {
      api.get<ServiceTicket[]>(`/api/v1/service-tickets?status=TODOS&${q}`).then((r) => setChamados(r.data)).catch(falha);
      api.get<PreventivePlan[]>(`/api/v1/preventive-plans?includeInactive=true&${q}`).then((r) => setPlanos(r.data)).catch(falha);
    }
  }, [equipamento.id, can, falha]);

  const seta = (rotulo: string, fn: () => void) => (
    <span className="rp-link" role="link" tabIndex={0} aria-label={rotulo} title={rotulo} onClick={fn} onKeyDown={(e) => e.key === 'Enter' && fn()} />
  );

  if (!can('production_order.read') && !can('installation.read') && !can('service_ticket.read')) {
    return <p className="rp-janela-mdi__aviso">Seu perfil não vê produção, instalação nem pós-venda.</p>;
  }

  return (
    <div className="rp-rolagem rp-execucao">
      {can('production_order.read') && (
        <>
          <Secao>Produção</Secao>
          <div className="rp-grid-rolagem">
            <table className="rp-grid rp-janela-mdi__grade" aria-label="Ordens de produção do equipamento">
              <thead>
                <tr>
                  <th className="rownum">#</th>
                  <th aria-label="Abrir" />
                  <th>Ordem</th>
                  <th>Executor</th>
                  <th>Início previsto</th>
                  <th>Término previsto</th>
                  <th>Conclusão</th>
                  <th className="num">Horas</th>
                  <th className="num">Etapas</th>
                  <th>Situação</th>
                </tr>
              </thead>
              <tbody>
                {(ordens ?? []).map((o, i) => (
                  <tr key={o.id} onDoubleClick={() => win.open('production-order', o.id)}>
                    <td className="rownum">{i + 1}</td>
                    <td>{seta(`Abrir ordem ${o.code}`, () => win.open('production-order', o.id))}</td>
                    <td>{o.code}</td>
                    <td>{o.executor === 'PROPRIO' ? 'Própria' : `Terceiro — ${o.supplierName ?? ''}`}</td>
                    <td>{dataDaApi(o.plannedStart)}</td>
                    <td>{dataDaApi(o.plannedEnd)}</td>
                    <td>{dataDaApi(o.completedOn)}</td>
                    <td className="num">{decimalDaApi(o.hours)}</td>
                    <td className="num">{`${o.stepsDone} de ${o.stepsTotal}`}</td>
                    <td>{seloOrdem(o)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {ordens?.length === 0 && <p className="rp-jlista__vazio">Nenhuma ordem de produção para este equipamento.</p>}
          </div>
        </>
      )}

      {can('installation.read') && (
        <>
          <Secao>Instalação e aceite</Secao>
          <div className="rp-grid-rolagem">
            <table className="rp-grid rp-janela-mdi__grade" aria-label="Instalações do equipamento">
              <thead>
                <tr>
                  <th className="rownum">#</th>
                  <th aria-label="Abrir" />
                  <th>Instalação</th>
                  <th>Equipe</th>
                  <th>Início previsto</th>
                  <th>Aceite</th>
                  <th className="num">Horas</th>
                  <th className="num">Pendências</th>
                  <th>Situação</th>
                </tr>
              </thead>
              <tbody>
                {(instalacoes ?? []).map((inst, i) => (
                  <tr key={inst.id} onDoubleClick={() => win.open('installation', inst.id)}>
                    <td className="rownum">{i + 1}</td>
                    <td>{seta(`Abrir instalação ${inst.code}`, () => win.open('installation', inst.id))}</td>
                    <td>{inst.code}</td>
                    <td>{inst.team}</td>
                    <td>{dataDaApi(inst.plannedStart)}</td>
                    <td>{dataDaApi(inst.acceptedOn)}</td>
                    <td className="num">{decimalDaApi(inst.hours)}</td>
                    <td className="num">{inst.pendingTotal === 0 ? '' : `${inst.openPending} de ${inst.pendingTotal}`}</td>
                    <td>{seloInstalacao(inst)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {instalacoes?.length === 0 && <p className="rp-jlista__vazio">Nenhuma instalação programada para este equipamento.</p>}
          </div>
        </>
      )}

      {can('service_ticket.read') && (
        <>
          <Secao>Pós-venda</Secao>
          <div className="rp-grid-rolagem">
            <table className="rp-grid rp-janela-mdi__grade" aria-label="Chamados do equipamento">
              <thead>
                <tr>
                  <th className="rownum">#</th>
                  <th aria-label="Abrir" />
                  <th>Chamado</th>
                  <th>Abertura</th>
                  <th>Tipo</th>
                  <th>Sintoma</th>
                  <th>Prioridade</th>
                  <th>Garantia</th>
                  <th>Situação</th>
                </tr>
              </thead>
              <tbody>
                {(chamados ?? []).map((t, i) => (
                  <tr key={t.id} onDoubleClick={() => win.open('service-ticket', t.id)}>
                    <td className="rownum">{i + 1}</td>
                    <td>{seta(`Abrir chamado ${t.code}`, () => win.open('service-ticket', t.id))}</td>
                    <td>{t.code}</td>
                    <td>{dataDaApi(t.openedOn)}</td>
                    <td>{t.kind === 'CORRETIVO' ? 'Corretivo' : 'Preventivo'}</td>
                    <td>{t.symptom}</td>
                    <td>{seloPrioridade(t.priority)}</td>
                    <td>{t.warranty === 'EM_GARANTIA' ? 'Em garantia' : t.warranty === 'FORA_GARANTIA' ? 'Fora' : 'A avaliar'}</td>
                    <td>{seloChamado(t)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {chamados?.length === 0 && <p className="rp-jlista__vazio">Nenhum chamado para este equipamento.</p>}
          </div>

          {(planos ?? []).length > 0 && (
            <div className="rp-grid-rolagem">
              <table className="rp-grid rp-janela-mdi__grade" aria-label="Planos de manutenção preventiva do equipamento">
                <thead>
                  <tr>
                    <th className="rownum">#</th>
                    <th aria-label="Abrir" />
                    <th>Plano</th>
                    <th>Manutenção preventiva</th>
                    <th className="num">Periodicidade</th>
                    <th>Última</th>
                    <th>Próxima</th>
                    <th>Situação</th>
                  </tr>
                </thead>
                <tbody>
                  {(planos ?? []).map((p, i) => (
                    <tr key={p.id} onDoubleClick={() => win.open('preventive-plan', p.id)}>
                      <td className="rownum">{i + 1}</td>
                      <td>{seta(`Abrir plano ${p.code}`, () => win.open('preventive-plan', p.id))}</td>
                      <td>{p.code}</td>
                      <td>{p.description}</td>
                      <td className="num">{`${numero(p.intervalDays)} dias`}</td>
                      <td>{dataDaApi(p.lastDone)}</td>
                      <td>{dataDaApi(p.nextDue)}</td>
                      <td>
                        {p.status === 'INATIVO' ? (
                          <span className="rp-badge rp-badge--cancelado">Inativo</span>
                        ) : p.overdue ? (
                          <span className="rp-badge rp-badge--cancelado">Vencida</span>
                        ) : (
                          <span className="rp-badge rp-badge--aprovado">Em dia</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </div>
  );
}
