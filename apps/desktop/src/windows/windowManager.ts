/**
 * Estado das janelas internas (MDI), separado dos dados de negócio (documento de interface §3).
 * Funções puras para facilitar teste; o React só despacha ações.
 */

/** Tipos de janela que o app sabe abrir; o menu lateral só liga os itens cuja janela está aqui. */
export const WINDOW_KINDS = [
  'company-profile',
  'server-status',
  'cockpit',
  'customers',
  'customer',
  'suppliers',
  'supplier',
  'items',
  'item',
  'catalog',
  'leads',
  'lead',
  'lead-import',
  'opportunities',
  'opportunity',
  'funnel',
  'crm-agenda',
  'opportunity-stages',
  'proposals',
  'proposal',
  'orders',
  'order',
  'projects',
  'project',
  'equipments',
  'equipment',
  'receivables',
  'receivable',
  'payables',
  'payable',
  'financial-categories',
  'cash-flow',
  'bank-accounts',
  'documents',
  'document',
  'to-issue',
  'fiscal-dashboard',
  'tax-period',
  'tax-obligations',
  'fiscal-classification',
  'tax-tables',
  'boms',
  'bom',
  'bom-import',
  'equipment-models',
  'users',
  'password',
  'cadastro-lista',
  'cadastro-tabela',
  'partner',
  'employee',
  'locations',
  'calendars',
  'crm-dashboard',
  'kanban',
  'cockpit-dados',
  'production-orders',
  'production-order',
  'installations',
  'installation',
  'service-tickets',
  'service-ticket',
  'preventive-plans',
  'preventive-plan',
  'distributions',
  'distribution',
  'distribution-rules',
  'distribution-rule',
  'profit-panel',
  'studio-form',
] as const;
export type WindowKind = (typeof WINDOW_KINDS)[number];
export type WindowMode = 'normal' | 'minimized' | 'maximized';

export type Rect = { x: number; y: number; w: number; h: number };

export type AppWindow = Rect & {
  id: string;
  kind: WindowKind;
  recordKey: string;
  title: string;
  z: number;
  mode: WindowMode;
  restore?: Rect;
  /** Modo anterior à minimização, para restaurar corretamente uma janela maximizada. */
  prevMode?: Exclude<WindowMode, 'minimized'>;
  dirty: boolean;
  /** Registros da lista de onde a ficha veio, na ordem da tela: o caminho do Anterior e do Próximo. */
  sequence?: string[];
};

export type WindowState = { windows: AppWindow[]; activeId: string | null; nextZ: number; seq: number };

export type Bounds = { width: number; height: number };

export const MIN_W = 420;
export const MIN_H = 260;
const CASCADE_STEP = 28;

export const initialWindowState: WindowState = { windows: [], activeId: null, nextZ: 1, seq: 1 };

export type WindowAction =
  | {
      type: 'open';
      kind: WindowKind;
      recordKey: string;
      title: string;
      size: { w: number; h: number };
      bounds: Bounds;
      maximized?: boolean;
      sequence?: string[];
    }
  | { type: 'navigate'; id: string; recordKey: string; sequence?: string[] }
  | { type: 'focus'; id: string }
  | { type: 'move'; id: string; x: number; y: number; bounds: Bounds }
  | { type: 'resize'; id: string; w: number; h: number; bounds: Bounds }
  | { type: 'minimize'; id: string }
  | { type: 'toggleMaximize'; id: string }
  | { type: 'close'; id: string }
  | { type: 'setDirty'; id: string; dirty: boolean }
  | { type: 'setTitle'; id: string; title: string }
  | { type: 'cascade'; bounds: Bounds }
  | { type: 'tile'; bounds: Bounds }
  | { type: 'fit'; bounds: Bounds };

const clamp = (v: number, min: number, max: number) => Math.max(min, Math.min(v, Math.max(min, max)));

function clampRect(r: Rect, b: Bounds): Rect {
  const w = clamp(r.w, MIN_W, b.width);
  const h = clamp(r.h, MIN_H, b.height);
  // Mantém a barra de título sempre alcançável.
  return { w, h, x: clamp(r.x, 0, b.width - Math.min(w, 120)), y: clamp(r.y, 0, b.height - 32) };
}

function activate(state: WindowState, id: string): WindowState {
  const windows = state.windows.map((w) =>
    w.id === id ? { ...w, z: state.nextZ, mode: w.mode === 'minimized' ? (w.prevMode ?? 'normal') : w.mode, prevMode: undefined } : w,
  );
  return { ...state, windows, activeId: id, nextZ: state.nextZ + 1 };
}

function topVisible(windows: AppWindow[]): string | null {
  const visible = windows.filter((w) => w.mode !== 'minimized').sort((a, b) => b.z - a.z);
  return visible[0]?.id ?? null;
}

export function windowReducer(state: WindowState, action: WindowAction): WindowState {
  switch (action.type) {
    case 'open': {
      const existing = state.windows.find((w) => w.kind === action.kind && w.recordKey === action.recordKey);
      if (existing) {
        // Reaberta de uma lista: passa a andar pela sequência dessa lista.
        const withSequence = action.sequence
          ? { ...state, windows: state.windows.map((w) => (w.id === existing.id ? { ...w, sequence: action.sequence } : w)) }
          : state;
        return activate(withSequence, existing.id);
      }
      const offset = (state.windows.length % 8) * CASCADE_STEP;
      const size = clampRect({ x: 0, y: 0, ...action.size }, action.bounds);
      // Abre inteira dentro da área: a cascata recua quando a janela não cabe à direita ou embaixo.
      const rect = {
        ...size,
        x: Math.max(0, Math.min(24 + offset, action.bounds.width - size.w)),
        y: Math.max(0, Math.min(16 + offset, action.bounds.height - size.h)),
      };
      const win: AppWindow = {
        ...rect,
        id: `w${state.seq}`,
        kind: action.kind,
        recordKey: action.recordKey,
        title: action.title,
        z: state.nextZ,
        mode: action.maximized ? 'maximized' : 'normal',
        restore: action.maximized ? rect : undefined,
        dirty: false,
        sequence: action.sequence,
      };
      return { windows: [...state.windows, win], activeId: win.id, nextZ: state.nextZ + 1, seq: state.seq + 1 };
    }
    case 'focus':
      return state.windows.some((w) => w.id === action.id) ? activate(state, action.id) : state;
    case 'navigate': {
      // Registro anterior/próximo: a mesma janela passa a mostrar o outro registro. Se ele já está aberto em outra
      // janela, essa vem à frente (um registro, uma janela).
      const current = state.windows.find((w) => w.id === action.id);
      if (!current) return state;
      const other = state.windows.find((w) => w.id !== action.id && w.kind === current.kind && w.recordKey === action.recordKey);
      if (other) return activate(state, other.id);
      const windows = state.windows.map((w) =>
        w.id === action.id ? { ...w, recordKey: action.recordKey, sequence: action.sequence ?? w.sequence, dirty: false } : w,
      );
      return activate({ ...state, windows }, action.id);
    }
    case 'move':
      return {
        ...state,
        windows: state.windows.map((w) =>
          w.id === action.id && w.mode === 'normal' ? { ...w, ...clampRect({ ...w, x: action.x, y: action.y }, action.bounds) } : w,
        ),
      };
    case 'resize':
      return {
        ...state,
        windows: state.windows.map((w) =>
          w.id === action.id && w.mode === 'normal' ? { ...w, ...clampRect({ ...w, w: action.w, h: action.h }, action.bounds) } : w,
        ),
      };
    case 'minimize': {
      const windows = state.windows.map((w) => (w.id === action.id && w.mode !== 'minimized' ? { ...w, prevMode: w.mode, mode: 'minimized' as const } : w));
      return { ...state, windows, activeId: state.activeId === action.id ? topVisible(windows) : state.activeId };
    }
    case 'toggleMaximize': {
      const windows = state.windows.map((w) => {
        if (w.id !== action.id) return w;
        if (w.mode === 'maximized') {
          const r = w.restore ?? w;
          return { ...w, ...r, mode: 'normal' as const, restore: undefined };
        }
        return { ...w, mode: 'maximized' as const, restore: { x: w.x, y: w.y, w: w.w, h: w.h } };
      });
      return activate({ ...state, windows }, action.id);
    }
    case 'close': {
      const windows = state.windows.filter((w) => w.id !== action.id);
      return { ...state, windows, activeId: state.activeId === action.id ? topVisible(windows) : state.activeId };
    }
    case 'setDirty':
      // Sem mudança, devolve o mesmo estado para não provocar nova renderização em cadeia.
      if (!state.windows.some((w) => w.id === action.id && w.dirty !== action.dirty)) return state;
      return { ...state, windows: state.windows.map((w) => (w.id === action.id ? { ...w, dirty: action.dirty } : w)) };
    case 'setTitle':
      if (!state.windows.some((w) => w.id === action.id && w.title !== action.title)) return state;
      return { ...state, windows: state.windows.map((w) => (w.id === action.id ? { ...w, title: action.title } : w)) };
    case 'cascade': {
      let z = state.nextZ;
      const windows = [...state.windows]
        .sort((a, b) => a.z - b.z)
        .map((w, i) => ({
          ...w,
          ...clampRect({ x: 24 + i * CASCADE_STEP, y: 16 + i * CASCADE_STEP, w: w.restore?.w ?? w.w, h: w.restore?.h ?? w.h }, action.bounds),
          mode: 'normal' as const,
          restore: undefined,
          z: z++,
        }));
      return { ...state, windows, nextZ: z, activeId: topVisible(windows) };
    }
    case 'tile': {
      const visible = state.windows.filter((w) => w.mode !== 'minimized');
      if (visible.length === 0) return state;
      const cols = Math.ceil(Math.sqrt(visible.length));
      const rows = Math.ceil(visible.length / cols);
      const cw = Math.floor(action.bounds.width / cols);
      const ch = Math.floor(action.bounds.height / rows);
      const placed = new Map<string, Rect>();
      visible.forEach((w, i) => placed.set(w.id, { x: (i % cols) * cw, y: Math.floor(i / cols) * ch, w: cw, h: ch }));
      const windows = state.windows.map((w) => {
        const r = placed.get(w.id);
        return r ? { ...w, ...clampRect(r, action.bounds), mode: 'normal' as const, restore: undefined } : w;
      });
      return { ...state, windows };
    }
    case 'fit':
      return { ...state, windows: state.windows.map((w) => ({ ...w, ...clampRect(w, action.bounds) })) };
  }
}
