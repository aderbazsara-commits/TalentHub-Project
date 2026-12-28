import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner, Modal } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

type Tenant = {
  id: number;
  name: string;
  kind: string;
  plan: string;
  subscription_status: string;
  users_count: number;
  active_offers_count: number;
  applications_count: number;
};
type Compliance = {
  total_companies: number;
  total_candidates: number;
  anonymized_candidates: number;
  expiring_consents_30d: number;
};
type SupportSession = {
  id: number;
  company_name: string;
  reason: string;
  started_at: string;
  expires_at: string;
  ended_at: string | null;
};

export default function PlatformAdmin({ lang, role }: { lang: Lang; role: string }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const isSuper = role === 'superadmin';
  const [tenants, setTenants] = useState<Tenant[]>([]);
  const [compliance, setCompliance] = useState<Compliance>();
  const [sessions, setSessions] = useState<SupportSession[]>([]);
  const [supportTarget, setSupportTarget] = useState<Tenant | null>(null);
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');
  const [ok, setOk] = useState('');

  const load = () => {
    if (!isSuper) return;
    api<Tenant[]>('/platform/tenants').then(setTenants).catch(e => setError((e as Error).message));
    api<Compliance>('/platform/compliance').then(setCompliance).catch(() => {});
    api<SupportSession[]>('/platform/support').then(setSessions).catch(() => {});
  };

  useEffect(() => { load(); }, [isSuper]);

  if (!isSuper) {
    return (
      <div>
        <div className="workspace-header">
          <div>
            <h2>{t.platformTitle}</h2>
            <p className="muted-sm">{t.platformHint}</p>
          </div>
        </div>
        <InfoBanner tone="warn">{t.platformRestrictedHint}</InfoBanner>
      </div>
    );
  }

  function submitSupport(e: FormEvent) {
    e.preventDefault();
    if (!supportTarget) return;
    setError('');
    setOk('');
    api(`/platform/tenants/${supportTarget.id}/support`, 'POST', { reason })
      .then(() => {
        setOk(`${t.supportOpened} ${supportTarget.name}.`);
        setSupportTarget(null);
        setReason('');
        load();
      })
      .catch(err => setError((err as Error).message));
  }

  return (
    <div>
      <div className="workspace-header">
        <div>
          <h2>{t.platformTitle}</h2>
          <p className="muted-sm">{t.platformHint}</p>
        </div>
      </div>

      {error && <InfoBanner tone="danger">{error}</InfoBanner>}
      {ok && <InfoBanner tone="ok">{ok}</InfoBanner>}

      {compliance && (
        <div className="kpi-grid">
          <div className="kpi-card accent-red">
            <div className="kpi-label">{t.platformCompanies}</div>
            <div className="kpi-value">{compliance.total_companies}</div>
          </div>
          <div className="kpi-card">
            <div className="kpi-label">{t.platformActiveCandidates}</div>
            <div className="kpi-value">{compliance.total_candidates}</div>
          </div>
          <div className="kpi-card accent-ok">
            <div className="kpi-label">{t.platformAnonymized}</div>
            <div className="kpi-value">{compliance.anonymized_candidates}</div>
          </div>
          <div className="kpi-card accent-warn">
            <div className="kpi-label">{t.platformExpiring}</div>
            <div className="kpi-value">{compliance.expiring_consents_30d}</div>
          </div>
        </div>
      )}

      <div className="panel-card">
        <h3>{t.platformCompanies}</h3>
        <div className="table-scroll" style={{ marginTop: '0.7rem' }}>
          <table>
            <thead>
              <tr>
                <th>Company</th>
                <th>Type</th>
                <th>{t.planLabel}</th>
                <th>{t.quotaUsers}</th>
                <th>{t.quotaOffers}</th>
                <th>{t.appsWord}</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {tenants.map(ten => (
                <tr key={ten.id}>
                  <td><strong>{ten.name}</strong></td>
                  <td><span className="badge badge-neutral">{ten.kind}</span></td>
                  <td><span className="badge badge-teal" style={{ textTransform: 'capitalize' }}>{ten.plan}</span></td>
                  <td>{ten.users_count}</td>
                  <td>{ten.active_offers_count}</td>
                  <td>{ten.applications_count}</td>
                  <td>
                    <button type="button" className="btn btn-navy btn-sm" onClick={() => { setSupportTarget(ten); setReason(''); }}>
                      {t.supportBtn}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {sessions.length > 0 && (
        <div className="panel-card">
          <h3>{t.supportHistoryTitle}</h3>
          <div className="table-scroll" style={{ marginTop: '0.7rem' }}>
            <table>
              <thead><tr><th>Company</th><th>{t.supportReasonLabel}</th><th>Date</th><th>Status</th><th /></tr></thead>
              <tbody>
                {sessions.map(s => (
                  <tr key={s.id}>
                    <td><strong>{s.company_name}</strong></td>
                    <td>{s.reason}</td>
                    <td>{new Date(s.started_at).toLocaleString(locale)}</td>
                    <td><span className={`badge ${s.ended_at ? 'badge-neutral' : 'badge-warn'}`}>{s.ended_at ? t.closedBadge : t.activeBadge}</span></td>
                    <td>
                      {!s.ended_at && (
                        <button type="button" className="btn-outline btn-sm" onClick={() => api(`/platform/support/${s.id}/end`, 'POST').then(load).catch(e => setError((e as Error).message))}>
                          {t.endSessionBtn}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {supportTarget && (
        <Modal title={`${t.supportModalTitle} — ${supportTarget.name}`} hint={t.supportModalHint} onClose={() => setSupportTarget(null)}>
          <form className="form-stack" onSubmit={submitSupport}>
            <label className="field">
              {t.supportReasonLabel}
              <textarea rows={3} minLength={10} required value={reason} onChange={e => setReason(e.target.value)} placeholder="Ticket #402 — assistance configuration SSO" />
            </label>
            <div className="form-actions">
              <button className="btn">{t.confirm}</button>
              <button type="button" className="btn-outline" onClick={() => setSupportTarget(null)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
