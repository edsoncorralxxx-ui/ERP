import { useRef, useState } from 'react';
import { api, type ApiError } from '../api/client';
import type { Project } from '../api/types';
import { dataDaApi, dataParaApi, hojeIso, numero } from '../format';
import { Dialog } from '../shell/Dialog';
import { useWindow } from '../windows/WindowContext';
import { novaChave } from './comum/Cadastros';
import { CampoData } from './comum/CampoData';
import { Selecao } from './comum/Selecao';

/**
 * Caixa "Gerar ordens": abre uma ordem de produção para cada equipamento do projeto que ainda não tem ordem viva nem
 * produção concluída, com as mesmas datas previstas e o mesmo executor. Os equipamentos pulados vêm com o motivo.
 */
export function DialogoGerarOrdens({ projeto, quantidade, idBase, onCancelar, onPronto }: {
  projeto: Project;
  quantidade: number;
  idBase: string;
  onCancelar: () => void;
  onPronto: (criadas: number, puladas: number) => void;
}) {
  const win = useWindow();
  const [inicio, setInicio] = useState(dataDaApi(hojeIso()));
  const [termino, setTermino] = useState(dataDaApi(projeto.contractDelivery ?? hojeIso()));
  const [executor, setExecutor] = useState('PROPRIO');
  const [erros, setErros] = useState<Record<string, string>>({});
  const [enviando, setEnviando] = useState(false);
  const chave = useRef(novaChave());

  const enviar = async () => {
    if (enviando) return;
    setEnviando(true);
    try {
      const r = await api.post<{ created: unknown[]; skipped: string[] }>(
        '/api/v1/production-orders/generation',
        { projectId: projeto.id, executor, plannedStart: dataParaApi(inicio), plannedEnd: dataParaApi(termino) },
        { 'Idempotency-Key': chave.current },
      );
      onPronto(r.data.created.length, r.data.skipped.length);
    } catch (e) {
      const x = e as ApiError;
      chave.current = novaChave();
      setErros(Object.fromEntries((x.details ?? []).map((d) => [d.field, d.message])));
      win.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    } finally {
      setEnviando(false);
    }
  };

  const fid = (k: string) => `${idBase}-ger-${k}`;
  const erro = (k: string) =>
    erros[k] && (
      <span className="rp-campo-erro">
        <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erros[k]}
      </span>
    );

  return (
    <Dialog
      icon="info"
      label="Gerar ordens de produção"
      onEscape={onCancelar}
      buttons={[
        { label: 'Gerar', primary: true, onClick: () => void enviar() },
        { label: 'Cancelar', onClick: onCancelar },
      ]}
    >
      O projeto {projeto.code} tem {numero(quantidade)} {quantidade === 1 ? 'equipamento sem ordem' : 'equipamentos sem ordem'}. Cada um recebe
      uma ordem com as datas e o executor abaixo; quem já tem ordem ou produção concluída é pulado.
      <div className="rp-form rp-msgbox__form">
        <label className="rp-label" htmlFor={fid('inicio')}>Início previsto</label>
        <CampoData id={fid('inicio')} valor={inicio} onChange={setInicio} className="rp-field--curto" invalido={!!erros.plannedStart} rotulo="Início previsto" />
        {erro('plannedStart')}
        <label className="rp-label" htmlFor={fid('termino')}>Término previsto</label>
        <CampoData id={fid('termino')} valor={termino} onChange={setTermino} className="rp-field--curto" invalido={!!erros.plannedEnd} rotulo="Término previsto" />
        {erro('plannedEnd')}
        <label className="rp-label" htmlFor={fid('exec')}>Executor</label>
        <Selecao
          id={fid('exec')}
          valor={executor}
          onChange={setExecutor}
          opcoes={[{ valor: 'PROPRIO', rotulo: 'Fabricação própria' }]}
          title="Ordens de terceiro são abertas uma a uma, com o fornecedor"
        />
        {erro('executor')}
      </div>
    </Dialog>
  );
}
