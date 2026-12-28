import { useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner } from './components';
import { Lang, texts, trStage } from './i18n';

type Data = {
  response: { days: number | null; n: number }[];
  delays: { label: string; days: number }[];
  workload: { label: string; n: number }[];
  sources: { label: string; total: number; hired: number }[];
};
type Count = { label: string; n: number };
type Stats = { stages: Count[]; sources: Count[]; days: string | null };
type Fairness = {
  model_version: string;
  k_anonymity_min_group: number;
  sensitive_criteria_excluded: string[];
  distribution: { bucket: string; n: number }[];
};

export default function Indicators({ lang }: { lang: Lang }) {
  const t = texts[lang];
  const [data, setData] = useState<Data>();
  const [stats, setStats] = useState<Stats>();
  const [fairness, setFairness] = useState<Fairness>();
  const [budget, setBudget] = useState(15000);
  const [error, setError] = useState('');

  useEffect(() => {
    api<Data>('/indicators').then(setData).catch(x => setError((x as Error).message));
    api<Stats>('/stats').then(setStats).catch(() => {});
    api<Fairness>('/indicators/fairness').then(setFairness).catch(() => {});
  }, []);

  const hires = data?.sources.reduce((sum, s) => sum + s.hired, 0) ?? 0;
  const maxStage = Math.max(1, ...(stats?.stages.map(s => s.n) ?? [1]));
  const maxDelay = Math.max(1, ...(data?.delays.map(d => Number(d.days)) ?? [1]));
  const maxWorkload = Math.max(1, ...(data?.workload.map(w => w.n) ?? [1]));
  const maxDist = Math.max(1, ...(fairness?.distribution.map(b => b.n) ?? [1]));

  return (
    <div>
      <div className="workspace-header">
        <div>
          <h2>{t.analyticsTitle}</h2>
          <p className="muted-sm">{t.analyticsHint}</p>
        </div>
      </div>

      {error && <InfoBanner tone="danger">{error}</InfoBanner>}

      <div className="kpi-grid">
        <div className="kpi-card">
          <div className="kpi-label">{t.avgHireDelay}</div>
          <div className="kpi-value">{stats?.days ? `${stats.days} ${t.daysUnit}` : '—'}</div>
        </div>
        <div className="kpi-card accent-ok">
          <div className="kpi-label">{t.hiresWord}</div>
          <div className="kpi-value">{hires}</div>
        </div>
        <div className="kpi-card accent-warn">
          <div className="kpi-label">{t.responseDelayTitle}</div>
          <div className="kpi-value">{data?.response[0]?.n ? `${data.response[0].days ?? 0} ${t.daysUnit}` : '—'}</div>
        </div>
        <div className="kpi-card accent-red">
          <div className="kpi-label">{t.costPerHireTitle}</div>
          <div className="kpi-value">{hires ? `${Math.round(budget / hires).toLocaleString()} MAD` : '—'}</div>
        </div>
      </div>

      <div className="two-col">
        <div className="panel-card">
          <h3>{t.funnelTitle}</h3>
          <div style={{ marginTop: '0.85rem' }}>
            {(stats?.stages ?? []).map(s => (
              <div className="bar-row" key={s.label}>
                <div className="bar-row-top">
                  <span>{trStage(lang, s.label)}</span>
                  <strong>{s.n}</strong>
                </div>
                <div className="bar-track"><div className="bar-fill" style={{ width: `${Math.round((s.n / maxStage) * 100)}%` }} /></div>
              </div>
            ))}
          </div>
        </div>

        <div className="panel-card">
          <h3>{t.delaysTitle}</h3>
          <div style={{ marginTop: '0.85rem' }}>
            {(data?.delays ?? []).length === 0 ? <p className="muted-sm">—</p> : data?.delays.map(d => (
              <div className="bar-row" key={d.label}>
                <div className="bar-row-top">
                  <span>{trStage(lang, d.label)}</span>
                  <strong>{d.days} {t.daysUnit}</strong>
                </div>
                <div className="bar-track"><div className="bar-fill red" style={{ width: `${Math.round((Number(d.days) / maxDelay) * 100)}%` }} /></div>
              </div>
            ))}
          </div>
        </div>

        <div className="panel-card">
          <h3>{t.sourcesTitle}</h3>
          <div className="table-scroll" style={{ marginTop: '0.7rem' }}>
            <table>
              <thead><tr><th>{t.colSource}</th><th>{t.appsWord}</th><th>{t.hiresWord}</th></tr></thead>
              <tbody>
                {(data?.sources ?? []).map(s => (
                  <tr key={s.label}><td><strong>{s.label}</strong></td><td>{s.total}</td><td><span className="badge badge-ok">{s.hired}</span></td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>

        <div className="panel-card">
          <h3>{t.workloadTitle}</h3>
          <div style={{ marginTop: '0.85rem' }}>
            {(data?.workload ?? []).length === 0 ? <p className="muted-sm">—</p> : data?.workload.map(w => (
              <div className="bar-row" key={w.label}>
                <div className="bar-row-top">
                  <span>{w.label}</span>
                  <strong>{w.n}</strong>
                </div>
                <div className="bar-track"><div className="bar-fill" style={{ width: `${Math.round((w.n / maxWorkload) * 100)}%` }} /></div>
              </div>
            ))}
          </div>
        </div>
      </div>

      <div className="two-col">
        <div className="panel-card">
          <h3>{t.costPerHireTitle}</h3>
          <label className="field" style={{ marginTop: '0.75rem' }}>
            {t.budgetLabel}
            <input type="number" min={0} value={budget} onChange={e => setBudget(Number(e.target.value))} />
          </label>
          <p className="muted-sm" style={{ marginTop: '0.65rem' }}>
            {hires ? <strong>{Math.round(budget / hires).toLocaleString()} MAD / {t.hiresWord}</strong> : t.noHireYet}
          </p>
        </div>

        {fairness && (
          <div className="panel-card">
            <h3>{t.fairnessTitle} (v{fairness.model_version.replace(/^v/, '')})</h3>
            <p className="muted-sm">{t.fairnessExcluded} <strong>{fairness.sensitive_criteria_excluded.join(', ')}</strong></p>
            <p className="muted-sm">{t.fairnessKAnon} <strong>n ≥ {fairness.k_anonymity_min_group}</strong></p>
            <div style={{ marginTop: '0.85rem' }}>
              {fairness.distribution.map(b => (
                <div className="bar-row" key={b.bucket}>
                  <div className="bar-row-top">
                    <span>{t.scoreLabel} {b.bucket}</span>
                    <strong>{b.n}</strong>
                  </div>
                  <div className="bar-track"><div className="bar-fill" style={{ width: `${Math.round((b.n / maxDist) * 100)}%` }} /></div>
                </div>
              ))}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
