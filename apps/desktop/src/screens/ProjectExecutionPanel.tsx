import { useCallback, useEffect, useRef, useState } from 'react';
import { api, type ApiError } from '../api/client';
import type { Installation, ProductionOrder, Project } from '../api/types';
import { dataDaApi, decimalDaApi, numero, reais } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { Secao } from './comum/Ficha';
import { seloInstalacao, seloOrdem } from './comum/Selos';
import { DialogoGerarOrdens } from './ProductionOrdersGeneration';

/**
 * Aba Execução do projeto: as ordens de produção e as instalações dos equipamentos dele, com o que falta para o projeto
 * avançar. Gerar ordens abre uma ordem para cada equipamento que ainda não tem, com as mesmas datas.
 */
export function ProjectExecutionPanel({ projeto }: { projeto: Project }) {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const [ordens, setOrdens] = useState<ProductionOrder[] | null>(null);
  const [instalacoes, setInstalacoes] = useState<Installation[] | null>(null);
  const [gerando, setGerando] = useState(false);

  const falha = useCallback((e: ApiError) => {
    if (e.status !== 403) winRef.current.notify({ tone: 'erro', text: `${e.message} (${e.code})` });
  }, []);

  const carregar = useCallback(() => {
    const q = `projectId=${projeto.id}`;
    if (can('production_order.read')) {
      api.get<ProductionOrder[]>(`/api/v1/production-orders?status=TODAS&${q}`).then((r) => setOrdens(r.data)).catch(falha);
    }
    if (can('installation.read')) {
      api.get<Installation[]>(`/api/v1/installations?status=TODAS&${q}`).then((r) => setInstalacoes(r.data)).catch(falha);
    }
  }, [projeto.id, can, falha]);

  useEffect(carregar, [carregar]);

  const seta = (rotulo: string, fn: () => void) => (
    <span className="rp-link" role="link" tabIndex={0} aria-label={rotulo} title={rotulo} onClick={fn} onKeyDown={(e) => e.key === 'Enter' && fn()} />
  );
  const vivas = (ordens ?? []).filter((o) => o.status !== 'CANCELADA');
  const semOrdem = Math.max(0, projeto.equipmentCount - vivas.length);
  const podeGerar = can('production_order.create') && semOrdem > 0 && projeto.stage !== 'ENCERRADO';

  if (!can('production_order.read') && !can('installation.read')) {
    return <p className="rp-janela-mdi__aviso">Seu perfil não vê produção nem instalação.</p>;
  }

  return (
    <div className="rp-rolagem rp-execucao">
      {can('production_order.read') && (
        <>
          <Secao>Produção</Secao>
          <div className="rp-grid-rolagem">
            <table className="rp-grid rp-janela-mdi__grade" aria-label="Ordens de produção do projeto">
              <thead>
                <tr>
                  <th className="rownum">#</th>
                  <th aria-label="Abrir" />
                  <th>Ordem</th>
                  <th>Equipamento</th>
                  <th>Executor</th>
                  <th>Término previsto</th>
                  <th>Conclusão</th>
                  <th className="num">Horas</th>
                  <th>Situação</th>
                </tr>
              </thead>
              <tbody>
                {(ordens ?? []).map((o, i) => (
                  <tr key={o.id} onDoubleClick={() => win.open('production-order', o.id)}>
                    <td className="rownum">{i + 1}</td>
                    <td>{seta(`Abrir ordem ${o.code}`, () => win.open('production-order', o.id))}</td>
                    <td>{o.code}</td>
                    <td>{`${o.equipmentCode} — ${o.model}`}</td>
                    <td>{o.executor === 'PROPRIO' ? 'Própria' : `Terceiro — ${o.supplierName ?? ''}`}</td>
                    <td>{dataDaApi(o.plannedEnd)}</td>
                    <td>{dataDaApi(o.completedOn)}</td>
                    <td className="num">{decimalDaApi(o.hours)}</td>
                    <td>{seloOrdem(o)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {ordens?.length === 0 && <p className="rp-jlista__vazio">Nenhuma ordem de produção neste projeto.</p>}
          </div>
          <div className="rp-execucao__acoes">
            {semOrdem > 0 && (
              <span className="rp-janela-mdi__aviso">
                <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> {numero(semOrdem)}{' '}
                {semOrdem === 1 ? 'equipamento ainda sem ordem de produção' : 'equipamentos ainda sem ordem de produção'}.
              </span>
            )}
            {podeGerar && (
              <button type="button" className="rp-btn" onClick={() => setGerando(true)}>
                Gerar ordens
              </button>
            )}
          </div>
        </>
      )}

      {can('installation.read') && (
        <>
          <Secao>Instalação e aceite</Secao>
          <div className="rp-grid-rolagem">
            <table className="rp-grid rp-janela-mdi__grade" aria-label="Instalações do projeto">
              <thead>
                <tr>
                  <th className="rownum">#</th>
                  <th aria-label="Abrir" />
                  <th>Instalação</th>
                  <th>Equipamento</th>
                  <th>Equipe</th>
                  <th>Início previsto</th>
                  <th>Aceite</th>
                  <th className="num">Despesas</th>
                  <th>Situação</th>
                </tr>
              </thead>
              <tbody>
                {(instalacoes ?? []).map((inst, i) => (
                  <tr key={inst.id} onDoubleClick={() => win.open('installation', inst.id)}>
                    <td className="rownum">{i + 1}</td>
                    <td>{seta(`Abrir instalação ${inst.code}`, () => win.open('installation', inst.id))}</td>
                    <td>{inst.code}</td>
                    <td>{`${inst.equipmentCode} — ${inst.model}`}</td>
                    <td>{inst.team}</td>
                    <td>{dataDaApi(inst.plannedStart)}</td>
                    <td>{dataDaApi(inst.acceptedOn)}</td>
                    <td className="num">{reais(inst.expenseCents)}</td>
                    <td>{seloInstalacao(inst)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {instalacoes?.length === 0 && <p className="rp-jlista__vazio">Nenhuma instalação programada neste projeto.</p>}
          </div>
          {(instalacoes ?? []).length > 0 && (
            <div className="rp-execucao__acoes">
              <span className="rp-janela-mdi__aviso">
                <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> Despesas de campo do projeto:{' '}
                {reais((instalacoes ?? []).reduce((t, i) => t + BigInt(i.expenseCents), 0n).toString())}.
              </span>
            </div>
          )}
        </>
      )}

      {gerando && (
        <DialogoGerarOrdens
          projeto={projeto}
          quantidade={semOrdem}
          idBase={win.windowId}
          onCancelar={() => setGerando(false)}
          onPronto={(criadas, puladas) => {
            setGerando(false);
            win.notify({
              tone: criadas > 0 ? 'sucesso' : 'info',
              text:
                criadas === 0
                  ? 'Nenhuma ordem criada: todos os equipamentos já têm ordem ou produção concluída'
                  : `${criadas === 1 ? '1 ordem de produção aberta' : `${numero(criadas)} ordens de produção abertas`} no projeto ${projeto.code}${puladas > 0 ? `; ${numero(puladas)} ${puladas === 1 ? 'equipamento pulado' : 'equipamentos pulados'}` : ''}`,
            });
            carregar();
          }}
        />
      )}
    </div>
  );
}
