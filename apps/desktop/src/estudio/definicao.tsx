import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { api } from '../api/client';
import { centavos, centavosParaApi, dataDaApi, dataParaApi, decimalDaApi, decimalParaApi } from '../format';

/**
 * Estúdio (Sprint 16): a definição publicada de uma tela e o contexto que as fichas usam para aplicá-la. Campo do
 * sistema renomeado ou escondido é resolvido pelo componente `Linha` (comum/Ficha), pela chave tirada do `id` do campo
 * (`janela-chave`); campos e botões personalizados são desenhados por `Personalizados`.
 */

export type TipoCampo = 'TEXTO' | 'INTEIRO' | 'DECIMAL' | 'DINHEIRO' | 'DATA' | 'SIM_NAO' | 'LISTA' | 'EMAIL';
export type AcaoBotao = 'ABRIR_TELA' | 'ABRIR_LISTA' | 'ENVIAR_EMAIL';

export type Elemento = {
  kind: 'CAMPO' | 'BOTAO';
  origin: 'SISTEMA' | 'PERSONALIZADO';
  key: string;
  label: string | null;
  hidden: boolean;
  position: number;
  section: string | null;
  fieldType: TipoCampo | null;
  required: boolean;
  maxLength: number | null;
  minValue: string | null;
  maxValue: string | null;
  decimals: number | null;
  options: string[];
  hint: string | null;
  action: AcaoBotao | null;
  target: string | null;
  sourceField: string | null;
};

export type Definicao = {
  id: string | null;
  formKey: string;
  revision: number | null;
  status: 'RASCUNHO' | 'PUBLICADA' | 'SUBSTITUIDA' | null;
  notes: string | null;
  basedOn: number | null;
  elements: Elemento[];
  publishedAt: string | null;
  publishedBy: string | null;
  version: string | null;
  createdAt: string | null;
  createdBy: string | null;
  updatedAt: string | null;
  updatedBy: string | null;
};

export const TIPO_CAMPO: Record<TipoCampo, string> = {
  TEXTO: 'Texto', INTEIRO: 'Número inteiro', DECIMAL: 'Número decimal', DINHEIRO: 'Dinheiro (R$)', DATA: 'Data', SIM_NAO: 'Sim / não',
  LISTA: 'Lista de opções', EMAIL: 'E-mail',
};

export const ACAO_BOTAO: Record<AcaoBotao, string> = {
  ABRIR_TELA: 'Abrir uma tela', ABRIR_LISTA: 'Abrir uma lista filtrada por este registro', ENVIAR_EMAIL: 'Escrever um e-mail',
};

/** Avisado pelo Estúdio ao publicar (detail: chave da tela), para as fichas abertas se redesenharem. */
export const DEFINICAO_PUBLICADA = 'renda:definicao-publicada';

/** O que o modo edição do Estúdio pede às fichas: marcar o elemento escolhido e avisar o clique. */
export type ModoEstudio = {
  selecionado: string | null;
  /** `ref` é `CAMPO:chave` ou `BOTAO:chave`; `req` diz que o campo do sistema é obrigatório (não se esconde). */
  selecionar: (ref: string, info?: { rotulo: string; req: boolean }) => void;
  /**
   * Arrastar e soltar na ficha: `dados` é `novo:TIPO` (campo da paleta), `novo-botao:ACAO` (botão da paleta) ou
   * `mover:REF` (elemento já na tela); `antesDe` é a referência do elemento sobre o qual foi solto (nulo: no fim).
   */
  soltar: (zona: 'CAMPO' | 'BOTAO', dados: string, antesDe: string | null) => void;
};

/** Tipo do conteúdo arrastado no Estúdio (dataTransfer). */
export const ARRASTO = 'application/x-renda-estudio';

type Contexto = { definicao: Definicao | null; windowId: string; estudio?: ModoEstudio };

export const DefinicaoContext = createContext<Contexto | null>(null);

export function ProvedorDefinicao({ definicao, windowId, estudio, children }: Contexto & { children: ReactNode }) {
  return <DefinicaoContext.Provider value={{ definicao, windowId, estudio }}>{children}</DefinicaoContext.Provider>;
}

export const useDefinicao = () => useContext(DefinicaoContext);

/** A definição publicada da tela; `pronta` quando já se sabe (com ou sem personalização). Recarrega ao publicar. */
export function useDefinicaoPublicada(formKey: string | null) {
  const [definicao, setDefinicao] = useState<Definicao | null>(null);
  const [pronta, setPronta] = useState(!formKey);
  const carregar = useCallback(async () => {
    if (!formKey) return;
    try {
      const r = (await api.get<Definicao>(`/api/v1/forms/${formKey}`)).data;
      // Resposta fora do formato (servidor antigo, sem o Estúdio) vale como "sem personalização".
      setDefinicao(r && Array.isArray(r.elements) ? r : null);
    } catch {
      // Sem a definição a ficha continua como o sistema a desenhou: personalização nunca impede o trabalho.
      setDefinicao(null);
    } finally {
      setPronta(true);
    }
  }, [formKey]);
  useEffect(() => void carregar(), [carregar]);
  useEffect(() => {
    const ouvir = (e: Event) => (e as CustomEvent<string>).detail === formKey && void carregar();
    window.addEventListener(DEFINICAO_PUBLICADA, ouvir);
    return () => window.removeEventListener(DEFINICAO_PUBLICADA, ouvir);
  }, [carregar, formKey]);
  return { definicao, pronta };
}

const elementos = (d: Definicao | null): Elemento[] => (Array.isArray(d?.elements) ? d.elements : []);

export const personalizados = (d: Definicao | null) =>
  elementos(d).filter((e) => e.kind === 'CAMPO' && e.origin === 'PERSONALIZADO').sort((a, b) => a.position - b.position);

export const botoes = (d: Definicao | null) => elementos(d).filter((e) => e.kind === 'BOTAO').sort((a, b) => a.position - b.position);

/** Tipo de cada campo personalizado da definição, para converter os valores do profile. */
export const tiposPersonalizados = (d: Definicao | null): Record<string, TipoCampo> =>
  Object.fromEntries(personalizados(d).map((e) => [e.key, e.fieldType ?? 'TEXTO']));

/** Valor do profile (como a API devolve) para o texto do campo na tela. */
export function valorParaTela(tipo: TipoCampo | undefined, v: unknown): string {
  if (v === undefined || v === null) return '';
  switch (tipo) {
    case 'SIM_NAO': return v === true || v === 'true' ? 'true' : '';
    case 'DINHEIRO': return centavos(v as number);
    case 'DECIMAL': return decimalDaApi(String(v), 0);
    case 'DATA': return dataDaApi(String(v));
    default: return String(v);
  }
}

/** Texto do campo na tela para o valor que a API recebe; vazio vira nulo (o campo some do profile). */
export function valorParaApi(tipo: TipoCampo | undefined, s: string): string | boolean | null {
  if (!s.trim()) return null;
  switch (tipo) {
    case 'SIM_NAO': return s === 'true';
    case 'DINHEIRO': return centavosParaApi(s);
    case 'DECIMAL': return decimalParaApi(s);
    case 'DATA': return dataParaApi(s);
    case 'INTEIRO': return s.replace(/\D/g, '') === '' ? s.trim() : (s.trim().startsWith('-') ? '-' : '') + s.replace(/\D/g, '');
    default: return s.trim();
  }
}

/** Campo do sistema como a definição o deixou (rótulo e visibilidade), pela chave. */
export function campoDoSistema(d: Definicao | null, chave: string) {
  return Array.isArray(d?.elements) ? d.elements.find((e) => e.kind === 'CAMPO' && e.origin === 'SISTEMA' && e.key === chave) : undefined;
}
