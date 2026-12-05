import { useState, type DragEvent } from 'react';
import { CampoData } from '../screens/comum/CampoData';
import { CampoDinheiro } from '../screens/comum/CampoDinheiro';
import { Campo, Linha } from '../screens/comum/Ficha';
import { Selecao } from '../screens/comum/Selecao';
import { windowFor } from '../shell/SideNav';
import { pedirBusca } from '../windows/buscaPendente';
import { useWindow } from '../windows/WindowContext';
import { useSession } from '../shell/SessionContext';
import { permissaoDe } from '../shell/SideNav';
import { ARRASTO, botoes, personalizados, useDefinicao, type Elemento } from './definicao';

/** Soltar no Estúdio: o alvo aceita o arrasto e entrega os dados. */
function alvo(zona: 'CAMPO' | 'BOTAO', antesDe: string | null, soltar: ((z: 'CAMPO' | 'BOTAO', d: string, a: string | null) => void) | undefined,
  setSobre: (v: string | null) => void) {
  if (!soltar) return {};
  return {
    onDragOver: (e: DragEvent) => {
      if (!e.dataTransfer.types.includes(ARRASTO)) return;
      e.preventDefault();
      // A origem declara copyMove (paleta copia, a própria ficha move): o efeito daqui precisa caber nele, senão o
      // navegador cancela a soltura.
      e.dataTransfer.dropEffect = 'move';
      setSobre(antesDe ?? `fim:${zona}`);
    },
    onDragLeave: () => setSobre(null),
    onDrop: (e: DragEvent) => {
      const d = e.dataTransfer.getData(ARRASTO);
      setSobre(null);
      if (!d) return;
      e.preventDefault();
      e.stopPropagation();
      soltar(zona, d, antesDe);
    },
  };
}

/**
 * Campos personalizados da tela, agrupados pela seção que a empresa deu a eles. Na ficha, desenha os visíveis com o
 * tipo certo; no Estúdio, desenha também os escondidos (esmaecidos), deixa arrastar para reordenar e recebe os campos
 * soltos da paleta.
 */
export function CamposPersonalizados({ valores, onChange, ro, erros, fid }: {
  valores: Record<string, string>;
  onChange: (chave: string, valor: string) => void;
  ro: boolean;
  erros: Record<string, string>;
  fid: (chave: string) => string;
}) {
  const ctx = useDefinicao();
  const estudio = ctx?.estudio;
  const [sobre, setSobre] = useState<string | null>(null);
  const campos = personalizados(ctx?.definicao ?? null).filter((c) => estudio || !c.hidden);
  if (!estudio && campos.length === 0) return null;

  const secoes: [string, Elemento[]][] = [];
  campos.forEach((c) => {
    const s = c.section?.trim() || 'Complementos';
    const g = secoes.find(([n]) => n === s);
    if (g) g[1].push(c);
    else secoes.push([s, [c]]);
  });

  const campo = (c: Elemento) => {
    const id = fid(c.key);
    const v = valores[c.key] ?? '';
    const erro = erros[`profile.${c.key}`];
    const travado = ro || !!estudio;
    switch (c.fieldType) {
      case 'DATA':
        return <CampoData id={id} valor={v} onChange={(t) => onChange(c.key, t)} somenteLeitura={travado} className="rp-field--curto" invalido={!!erro} rotulo={c.label ?? ''} />;
      case 'SIM_NAO':
        return (
          <input id={id} type="checkbox" checked={v === 'true'} disabled={travado} aria-label={c.label ?? ''}
            onChange={(e) => onChange(c.key, e.target.checked ? 'true' : '')} />
        );
      case 'LISTA':
        return (
          <Selecao id={id} valor={v} onChange={(t) => onChange(c.key, t)} disabled={travado} aria-invalid={!!erro} largura="100%"
            opcoes={[{ valor: '', rotulo: '—' }, ...c.options.map((o) => ({ valor: o, rotulo: o })), ...(v && !c.options.includes(v) ? [{ valor: v, rotulo: v }] : [])]} />
        );
      case 'DINHEIRO':
        return (
          <CampoDinheiro id={id} className={`rp-field rp-field--num rp-field--curto${travado ? ' rp-field--readonly' : ''}`} value={v} readOnly={travado}
            maxLength={20} aria-invalid={!!erro} onChange={(e) => onChange(c.key, e.target.value)} />
        );
      case 'INTEIRO':
      case 'DECIMAL':
        return <Campo id={id} valor={v} onChange={travado ? undefined : (t) => onChange(c.key, t)} largura={140} num max={20} erro={erro} />;
      default:
        return (
          <Campo id={id} valor={v} onChange={travado ? undefined : (t) => onChange(c.key, t)} max={c.maxLength ?? (c.fieldType === 'EMAIL' ? 200 : 100)}
            erro={erro} placeholder={c.hint ?? undefined} tipo={c.fieldType === 'EMAIL' ? 'email' : 'text'} />
        );
    }
  };

  return (
    <div className="rp-estudio__personalizados" {...alvo('CAMPO', null, estudio?.soltar, setSobre)}>
      {secoes.map(([nome, lista]) => (
        <section key={nome} className="rp-estudio__secao" aria-label={nome}>
          <h3 className="rp-estudio__secao-titulo">{nome}</h3>
          {lista.map((c) => {
            const ref = `CAMPO:${c.key}`;
            return (
              <div key={c.key} className={sobre === ref ? 'rp-estudio__sobre' : undefined} draggable={!!estudio}
                onDragStart={estudio ? (e) => { e.dataTransfer.setData(ARRASTO, `mover:${ref}`); e.dataTransfer.effectAllowed = 'copyMove'; } : undefined}
                {...alvo('CAMPO', ref, estudio?.soltar, setSobre)}>
                <Linha id={fid(c.key)} rotulo={estudio && c.hidden ? `${c.label} (escondido)` : (c.label ?? c.key)} req={c.required}
                  erro={estudio ? undefined : erros[`profile.${c.key}`]} largura={170}>
                  {campo(c)}
                </Linha>
                {c.hint && !estudio && c.fieldType !== 'TEXTO' && <p className="rp-estudio__dica">{c.hint}</p>}
              </div>
            );
          })}
        </section>
      ))}
      {estudio && (
        <div className={`rp-estudio__soltar${sobre === 'fim:CAMPO' ? ' rp-estudio__sobre' : ''}`}>
          {campos.length === 0 ? 'Arraste para cá um campo da paleta.' : 'Solte aqui para pôr no fim.'}
        </div>
      )}
    </div>
  );
}

/**
 * Botões personalizados no rodapé da ficha. As funções só abrem e propõem (decisão do PO): abrir uma tela, abrir uma
 * lista já filtrada pelo código deste registro, escrever um e-mail para o endereço de um campo. O botão de uma tela que
 * o perfil não abre aparece desabilitado, com o motivo.
 */
export function BotoesPersonalizados({ codigo, valores, adicao }: { codigo: string; valores: Record<string, string>; adicao: boolean }) {
  const ctx = useDefinicao();
  const win = useWindow();
  const { can } = useSession();
  const estudio = ctx?.estudio;
  const [sobre, setSobre] = useState<string | null>(null);
  const lista = botoes(ctx?.definicao ?? null).filter((b) => estudio || !b.hidden);
  if (!estudio && lista.length === 0) return null;

  const executar = (b: Elemento) => {
    if (b.action === 'ENVIAR_EMAIL') {
      const email = (b.sourceField && valores[b.sourceField]) || '';
      if (!email.includes('@')) {
        win.notify({ tone: 'aviso', text: `Preencha ${b.sourceField === 'nfeEmail' ? 'o e-mail da NF-e' : 'o e-mail'} antes de escrever.` });
        return;
      }
      window.open(`mailto:${encodeURIComponent(email.trim()).replace('%40', '@')}`, '_blank');
      return;
    }
    const destino = b.target ? windowFor({ rotulo: '', fase: '', janela: b.target }) : undefined;
    if (!destino) {
      win.notify({ tone: 'aviso', text: `A tela de "${b.label}" ainda não existe neste aplicativo.` });
      return;
    }
    if (b.action === 'ABRIR_LISTA') pedirBusca(destino.kind, destino.recordKey, codigo);
    win.open(destino.kind, destino.recordKey);
  };

  return (
    <div className="rp-estudio__botoes" role="group" aria-label="Botões da tela" {...alvo('BOTAO', null, estudio?.soltar, setSobre)}>
      {lista.map((b) => {
        const ref = `BOTAO:${b.key}`;
        const destino = b.target ? windowFor({ rotulo: '', fase: '', janela: b.target }) : undefined;
        const precisa = destino ? permissaoDe(destino) : undefined;
        const bloqueado = !!precisa && !can(precisa);
        const semRegistro = adicao && b.action !== 'ABRIR_TELA';
        if (estudio) {
          return (
            <button key={b.key} type="button" draggable aria-pressed={estudio.selecionado === ref}
              className={`rp-btn rp-estudio__alvo${b.hidden ? ' rp-estudio__escondido' : ''}${sobre === ref ? ' rp-estudio__sobre' : ''}`}
              onClick={() => estudio.selecionar(ref)}
              onDragStart={(e) => { e.dataTransfer.setData(ARRASTO, `mover:${ref}`); e.dataTransfer.effectAllowed = 'copyMove'; }}
              {...alvo('BOTAO', ref, estudio.soltar, setSobre)}>
              {b.label}
            </button>
          );
        }
        return (
          <button key={b.key} type="button" className="rp-btn" disabled={bloqueado || semRegistro}
            title={bloqueado ? 'Seu perfil não abre esta tela' : semRegistro ? 'Grave o registro antes' : undefined}
            onClick={() => executar(b)}>
            {b.label}
          </button>
        );
      })}
      {estudio && (
        <span className={`rp-estudio__soltar rp-estudio__soltar--botao${sobre === 'fim:BOTAO' ? ' rp-estudio__sobre' : ''}`}>
          {lista.length === 0 ? 'Arraste um botão da paleta' : 'Soltar no fim'}
        </span>
      )}
    </div>
  );
}
