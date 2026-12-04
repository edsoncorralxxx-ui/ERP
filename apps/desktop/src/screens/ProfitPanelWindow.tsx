import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api, type ApiError } from '../api/client';
import type { ChartSpec } from '../charts/Chart';
import type { DistributionPanel, DistributionPolicy } from '../api/types';
import { hojeIso, numero, reais } from '../format';
import { useSession } from '../shell/SessionContext';
import { useWindow } from '../windows/WindowContext';
import { CartaoGrafico } from './comum/Fiscal';
import { Selecao } from './comum/Selecao';
import { DISTRIBUICOES_ALTERADAS } from './DistributionsWindow';

const MES_CURTO = ['Jan', 'Fev', 'Mar', 'Abr', 'Mai', 'Jun', 'Jul', 'Ago', 'Set', 'Out', 'Nov', 'Dez'];
/** Mesmos níveis e cores do cockpit (Crítico, Atenção, Informativo). */
const SELO_NIVEL: Record<string, string> = {
  'Crítico': 'rp-badge rp-badge--cancelado',
  'Atenção': 'rp-badge rp-badge--pendente',
  Informativo: 'rp-badge rp-badge--aberto',
};

/** Mil reais, como nos outros painéis: os gráficos ficam legíveis sem perder a ordem de grandeza. */
const mil = (cents: string) => Math.round(Number(cents) / 100000);

/**
 * Painel de lucros (menu Contabilidade / Controladoria): o ano inteiro em um lugar — resultado gerencial, quanto já foi
 * distribuído, quanto sobra, o limite isento de IRPF e o IRRF retido, com o mês a mês, a parte de cada sócio e os
 * avisos. Os números vêm de GET /api/v1/distributions/panel; nada aqui é calculado na tela.
 */
export function ProfitPanelWindow() {
  const win = useWindow();
  const winRef = useRef(win);
  winRef.current = win;
  const { can } = useSession();
  const anoAtual = Number(hojeIso().slice(0, 4));
  const [ano, setAno] = useState(String(anoAtual));
  const [painel, setPainel] = useState<DistributionPanel | null>(null);
  const [politica, setPolitica] = useState<DistributionPolicy | null>(null);
  const [erro, setErro] = useState<string | null>(null);

  const carregar = useCallback(async () => {
    setErro(null);
    try {
      const r = await api.get<DistributionPanel>(`/api/v1/distributions/panel?year=${ano}`);
      setPainel(r.data);
    } catch (e) {
      const x = e as ApiError;
      setErro(x.isNetwork ? 'Sem conexão com o servidor. Tente de novo quando a conexão voltar.' : `${x.message} (${x.code})`);
      winRef.current.notify({ tone: 'erro', text: `${x.message} (${x.code}) [${x.correlationId ?? '—'}]` });
    }
  }, [ano]);

  useEffect(() => void carregar(), [carregar]);

  useEffect(() => {
    const recarregar = () => void carregar();
    window.addEventListener(DISTRIBUICOES_ALTERADAS, recarregar);
    return () => window.removeEventListener(DISTRIBUICOES_ALTERADAS, recarregar);
  }, [carregar]);

  useEffect(() => {
    api
      .get<DistributionPolicy>('/api/v1/distribution-policy')
      .then((r) => setPolitica(r.data))
      .catch(() => setPolitica(null));
  }, []);

  const specs = useMemo((): { mes: ChartSpec; socios: ChartSpec } | null => {
    if (!painel) return null;
    return {
      mes: {
        tipo: 'Barras3D',
        categorias: MES_CURTO,
        series: [
          { nome: 'Resultado', valores: painel.months.map((m) => mil(m.resultCents)) },
          { nome: 'Distribuído', valores: painel.months.map((m) => mil(m.distributedCents)) },
        ],
        unidade: 'mil R$',
      },
      socios: {
        tipo: 'Pizza3D',
        fatias: painel.partners.map((p) => ({ nome: `${p.code ?? ''} ${p.name ?? ''}`.trim(), valor: Number(p.netCents) / 100 })),
      },
    };
  }, [painel]);

  const anos = useMemo(
    () => Array.from({ length: 5 }, (_, i) => ({ valor: String(anoAtual - i), rotulo: String(anoAtual - i) })),
    [anoAtual],
  );

  const kpi = (titulo: string, icone: string, valor: string, nota: string, abrir?: () => void) => (
    <div
      className="rp-kpi"
      {...(abrir ? { role: 'button', tabIndex: 0, title: titulo, onClick: abrir, onKeyDown: (e: React.KeyboardEvent) => e.key === 'Enter' && abrir() } : {})}
    >
      <div className="rp-kpi-head">
        <i className={`rp-ico rp-ico-${icone}`} aria-hidden="true" />
        {titulo}
      </div>
      <div className="rp-kpi-valor">{valor}</div>
      <div className="rp-kpi-delta">{nota}</div>
    </div>
  );

  return (
    <div className="rp-window-body rp-janela-mdi__corpo rp-cockpit rp-rolagem">
      <div className="rp-filtros">
        <label>
          Ano <Selecao aria-label="Ano" valor={ano} onChange={setAno} opcoes={anos} largura="120px" />
        </label>
        {can('distribution.read') && (
          <button type="button" className="rp-btn" onClick={() => win.open('distributions')}>
            Distribuições
          </button>
        )}
        {can('distribution.read') && (
          <button type="button" className="rp-btn" onClick={() => win.open('distribution-rules')}>
            Regras
          </button>
        )}
        {can('distribution.simulate') && (
          <button type="button" className="rp-btn rp-btn--default" onClick={() => win.open('distribution', 'nova')}>
            Simular distribuição
          </button>
        )}
      </div>
      {erro ? (
        <p className="rp-janela-mdi__aviso">
          <i className="rp-ico rp-ico-status-erro" aria-hidden="true" /> {erro}
        </p>
      ) : !painel || !specs ? (
        <p className="rp-janela-mdi__aviso">Carregando</p>
      ) : (
        <div className="rp-dash rp-cockpit__dash">
          <div className="rp-dash-kpis rp-cockpit__kpis">
            {kpi('Resultado gerencial do ano', 'relatorios', reais(painel.resultYearCents), `Receitas menos despesas de ${painel.year}`)}
            {kpi('Distribuído aos sócios', 'contabilidade', reais(painel.distributedYearCents),
              `${numero(painel.partners.length)} ${painel.partners.length === 1 ? 'sócio' : 'sócios'} no ano`, () => win.open('distributions'))}
            {kpi('Disponível a distribuir', 'financas', reais(painel.availableCents),
              Number(painel.availableCents) < 0 ? 'Distribuído acima do resultado do ano' : 'Resultado do ano menos o distribuído')}
            {kpi('Limite isento de IRPF', 'impostos', reais(painel.exemptLimitYearCents),
              `Usado: ${reais(painel.exemptUsedCents)}`)}
            {kpi('IRRF retido dos sócios', 'impostos', reais(painel.withholdingYearCents),
              painel.withholdingEnabled
                ? `DARF ${politica?.darfCode ?? '1841'}, acima de ${reais(politica?.withholdingThresholdCents ?? '5000000')} no mês`
                : 'Retenção desligada na política')}
          </div>
          <div className="rp-dash-row rp-cockpit__linha">
            <CartaoGrafico
              icone="relatorios"
              titulo={`Resultado e distribuição mês a mês — ${painel.year} (mil R$)`}
              spec={specs.mes}
              altura={240}
              vazio="Nenhuma competência com resultado ou distribuição neste ano."
              arquivo={`lucros-por-mes-${painel.year}.csv`}
            />
            <CartaoGrafico
              icone="contabilidade"
              titulo="Líquido por sócio no ano"
              spec={specs.socios}
              altura={240}
              vazio="Nenhuma distribuição confirmada neste ano."
              arquivo={`lucros-por-socio-${painel.year}.csv`}
            />
          </div>
          <div className="rp-dash-row rp-cockpit__linha">
            <div className="rp-chart">
              <div className="rp-chart-head">
                <i className="rp-ico rp-ico-contabilidade" aria-hidden="true" />
                Sócios no ano
              </div>
              <div className="rp-grid-rolagem rp-rolagem rp-cockpit__lista">
                <table className="rp-grid rp-cockpit__tabela-fixa" aria-label="Sócios no ano">
                  <thead>
                    <tr>
                      <th style={{ width: '22px' }} aria-label="Abrir" />
                      <th style={{ width: '80px' }}>Código</th>
                      <th>Sócio</th>
                      <th className="num" style={{ width: '120px' }}>Bruto</th>
                      <th className="num" style={{ width: '110px' }}>IRRF</th>
                      <th className="num" style={{ width: '120px' }}>Líquido</th>
                    </tr>
                  </thead>
                  <tbody>
                    {painel.partners.map((p) => (
                      <tr key={p.partnerId}>
                        <td>
                          <span
                            className="rp-link"
                            role="link"
                            tabIndex={0}
                            title={`Abrir sócio ${p.code ?? ''}`}
                            aria-label={`Abrir sócio ${p.code ?? ''}`}
                            onClick={() => win.open('partner', `SOCIO:${p.partnerId}`)}
                            onKeyDown={(e) => e.key === 'Enter' && win.open('partner', `SOCIO:${p.partnerId}`)}
                          />
                        </td>
                        <td>{p.code ?? ''}</td>
                        <td>{p.name ?? ''}</td>
                        <td className="num">{reais(p.grossCents)}</td>
                        <td className="num">{reais(p.withholdingCents)}</td>
                        <td className="num">{reais(p.netCents)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                {painel.partners.length === 0 && <p className="rp-jlista__vazio">Nenhuma distribuição conferida ou confirmada neste ano.</p>}
              </div>
            </div>
            <div className="rp-chart">
              <div className="rp-chart-head">
                <i className="rp-ico rp-ico-alerta" aria-hidden="true" />
                O que precisa de atenção
              </div>
              <div className="rp-grid-rolagem rp-rolagem rp-cockpit__lista">
                <table className="rp-grid rp-cockpit__tabela-fixa" aria-label="O que precisa de atenção na distribuição de lucros">
                  <thead>
                    <tr>
                      <th>Situação</th>
                      <th style={{ width: '90px' }}>Nível</th>
                    </tr>
                  </thead>
                  <tbody>
                    {painel.alerts.map((a) => (
                      <tr key={a.text}>
                        <td title={a.text}>{a.text}</td>
                        <td>
                          <span className={SELO_NIVEL[a.level] ?? 'rp-badge'}>{a.level}</span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                {painel.alerts.length === 0 && <p className="rp-jlista__vazio">Nada pendente na distribuição de lucros.</p>}
              </div>
            </div>
          </div>
          <p className="rp-janela-mdi__aviso">
            <i className="rp-ico rp-ico-status-info" aria-hidden="true" /> O ERP calcula o resultado gerencial (receita das notas de saída menos as
            despesas lançadas) e o limite de isenção pela presunção do art. 14 da LC 123/2006, deduzido o DAS do período. Isso não substitui a
            apuração contábil: com escrituração contábil completa (§ 2º) o lucro isento pode ser maior, e quem define esse valor é a contabilidade.
            {painel.bookkeeping
              ? ' A política está marcada como "com escrituração contábil completa".'
              : ' A política está marcada como "sem escrituração contábil completa".'}
          </p>
        </div>
      )}
    </div>
  );
}
