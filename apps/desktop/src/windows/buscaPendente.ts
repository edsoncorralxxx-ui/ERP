import type { WindowKind } from './windowManager';

/**
 * Busca pedida para uma lista que vai abrir (botão "Abrir uma lista filtrada por este registro" do Estúdio): quem abre
 * guarda o termo pela janela de destino; a lista o consome ao montar, ou, se já estava aberta, ao receber o aviso.
 */
const pendentes = new Map<string, string>();

export const BUSCA_PEDIDA = 'renda:busca-pedida';

const chave = (kind: WindowKind | string, recordKey?: string) => `${kind}/${recordKey ?? 'singleton'}`;

export function pedirBusca(kind: WindowKind | string, recordKey: string | undefined, termo: string): void {
  const k = chave(kind, recordKey);
  pendentes.set(k, termo);
  window.dispatchEvent(new CustomEvent(BUSCA_PEDIDA, { detail: k }));
}

/** O termo pedido para esta janela (e o esquece), ou nulo. */
export function consumirBusca(kind: WindowKind | string | undefined, recordKey: string | undefined): string | null {
  if (!kind) return null;
  const k = chave(kind, recordKey);
  const t = pendentes.get(k);
  pendentes.delete(k);
  return t ?? null;
}

/** Se o aviso é para esta janela. */
export const ehParaMim = (e: Event, kind: string | undefined, recordKey: string | undefined) =>
  !!kind && (e as CustomEvent<string>).detail === chave(kind, recordKey);
