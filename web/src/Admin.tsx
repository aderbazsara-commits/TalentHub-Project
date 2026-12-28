import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner, RoleBadge } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

type Overview = {
  company_name?: string;
  approval_required: boolean;
  retention_days: number;
  career_slug?: string;
  career_domain?: string;
  seo_title?: string;
  seo_description?: string;
  email_domain?: string;
  dkim_verified?: boolean;
  users: { id: number; email: string; role: string }[];
  audit: { id: number; created_at: string; action: string; resource: string; email: string | null }[];
};

type Subscription = {
  current: {
    plan: string;
    subscription_status: string;
    monthly_price_cents: number;
    max_offers: number | null;
    max_users: number | null;
    max_applications: number | null;
  };
  usage: { offers: number; users: number; applications_month: number };
  alerts: string[];
};

type Invoice = { id: number; number: string; period_start: string; period_end: string; amount_cents: number; currency: string; status: string };

type Tab = 'users' | 'settings' | 'career' | 'sub' | 'audit';

export default function Admin({ lang, role }: { lang: Lang; role: string }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const isAdmin = role === 'admin';
  const [tab, setTab] = useState<Tab>('users');
  const [data, setData] = useState<Overview>();
  const [sub, setSub] = useState<Subscription>();
  const [invoices, setInvoices] = useState<Invoice[]>([]);
  const [auditFilter, setAuditFilter] = useState('');
  const [error, setError] = useState('');
  const [ok, setOk] = useState('');

  const load = () => {
    if (!isAdmin) return;
    api<Overview>('/admin').then(setData).catch(e => setError((e as Error).message));
    api<Subscription>('/admin/subscription').then(setSub).catch(() => {});
    api<Invoice[]>('/admin/invoices').then(setInvoices).catch(() => {});
  };

  useEffect(() => { load(); }, [isAdmin]);

  if (!isAdmin) {
    return (
      <div>
        <div className="workspace-header">
          <div>
            <h2>{t.adminTitle}</h2>
            <p className="muted-sm">{t.adminHint}</p>
          </div>
        </div>
        <InfoBanner tone="warn">{t.adminRestrictedHint}</InfoBanner>
      </div>
    );
  }

  function send(event: FormEvent<HTMLFormElement>, path: string, method: string, transform?: (v: Record<string, FormDataEntryValue>) => object) {
    event.preventDefault();
    const form = event.currentTarget;
    const values = Object.fromEntries(new FormData(form));
    setError('');
    setOk('');
    api(path, method, transform ? transform(values) : values)
      .then(() => { form.reset(); setOk(t.save + ' ✓'); load(); })
      .catch(e => setError((e as Error).message));
  }

  const filteredAudit = (data?.audit ?? []).filter(a =>
    !auditFilter.trim() || `${a.action} ${a.resource} ${a.email ?? ''}`.toLowerCase().includes(auditFilter.toLowerCase())
  );

  return (
    <div>
      <div className="workspace-header">
        <div>
          <h2>{t.adminTitle} {data?.company_name ? `— ${data.company_name}` : ''}</h2>
          <p className="muted-sm">{t.adminHint}</p>
        </div>
      </div>

      {error && <InfoBanner tone="danger">{error}</InfoBanner>}
      {ok && <InfoBanner tone="ok">{ok}</InfoBanner>}

      <div className="subtabs">
        {([
          ['users', t.adminTabUsers],
          ['settings', t.adminTabSettings],
          ['career', t.adminTabCareer],
          ['sub', t.adminTabSub],
          ['audit', t.adminTabAudit]
        ] as [Tab, string][]).map(([id, label]) => (
          <button key={id} type="button" className={`subtab ${tab === id ? 'active' : ''}`} onClick={() => { setTab(id); setError(''); setOk(''); }}>
            {label}
          </button>
        ))}
      </div>

      {tab === 'users' && data && (
        <div className="two-col">
          <div className="panel-card">
            <h3>{t.adminTabUsers} ({data.users.length})</h3>
            <div className="table-scroll" style={{ marginTop: '0.65rem' }}>
              <table>
                <thead><tr><th>{t.email}</th><th>Role</th></tr></thead>
                <tbody>
                  {data.users.map(u => (
                    <tr key={u.id}><td>{u.email}</td><td><RoleBadge role={u.role} lang={lang} /></td></tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
          <div className="panel-card">
            <h3>{t.add}</h3>
            <form className="form-stack" style={{ marginTop: '0.75rem' }} onSubmit={e => send(e, '/admin/users', 'POST')}>
              <label className="field">{t.email}<input name="email" type="email" required /></label>
              <label className="field">{t.password}<input name="password" type="password" minLength={8} required /></label>
              <label className="field">Role
                <select name="role">
                  <option value="recruteur">{t.roleRecruteur}</option>
                  <option value="manager">{t.roleManager}</option>
                  <option value="admin">{t.roleAdmin}</option>
                </select>
              </label>
              <button className="btn">{t.add}</button>
            </form>
          </div>
        </div>
      )}

      {tab === 'settings' && data && (
        <div className="two-col">
          <div className="panel-card">
            <h3>{t.retentionTitle}</h3>
            <p className="muted-sm">{t.retentionHint}</p>
            <form className="form-stack" style={{ marginTop: '0.85rem' }} onSubmit={e => send(e, '/admin/retention', 'PUT', v => ({ days: Number(v.days) }))}>
              <label className="field">
                {data.retention_days} j
                <input name="days" type="number" min={30} max={3650} defaultValue={data.retention_days} required />
              </label>
              <button className="btn">{t.save}</button>
            </form>
          </div>
          <div className="panel-card">
            <h3>{t.approvalToggle}</h3>
            <label className="check-row" style={{ marginTop: '1rem' }}>
              <input
                type="checkbox"
                checked={data.approval_required}
                onChange={e => api('/admin/approval', 'PUT', { required: e.target.checked }).then(() => { setOk(t.save + ' ✓'); load(); }).catch(err => setError((err as Error).message))}
              />
              <span>{t.approvalToggle}</span>
            </label>
          </div>
        </div>
      )}

      {tab === 'career' && data && (
        <div className="two-col">
          <div className="panel-card">
            <h3>{t.careerSiteTitle}</h3>
            <form className="form-stack" style={{ marginTop: '0.8rem' }} onSubmit={e => send(e, '/admin/career-site', 'PUT')}>
              <label className="field">{t.careerSlugLabel}<input name="career_slug" placeholder="atlas-digital" defaultValue={data.career_slug ?? ''} /></label>
              <label className="field">{t.careerDomainLabel}<input name="career_domain" placeholder="jobs.atlas.ma" defaultValue={data.career_domain ?? ''} /></label>
              <label className="field">{t.seoTitleLabel}<input name="seo_title" defaultValue={data.seo_title ?? ''} /></label>
              <label className="field">{t.seoDescLabel}<textarea name="seo_description" rows={2} defaultValue={data.seo_description ?? ''} /></label>
              <div className="form-actions">
                <button className="btn">{t.save}</button>
                {data.career_slug && (
                  <a className="btn-outline" href={`http://localhost:3001/careers/${data.career_slug}?lang=${lang}`} target="_blank" rel="noreferrer">
                    {t.openCareerPreview}
                  </a>
                )}
              </div>
            </form>
          </div>
          <div className="panel-card">
            <h3>{t.emailDomainTitle}</h3>
            <p className="muted-sm">{t.emailDomainHint}</p>
            <div style={{ margin: '0.75rem 0' }}>
              <span className={`badge ${data.dkim_verified ? 'badge-ok' : 'badge-warn'}`}>
                {data.dkim_verified ? t.tplDkimOk : t.tplDkimPending}
              </span>
            </div>
            <form className="form-stack" onSubmit={e => send(e, '/admin/email-domain', 'PUT')}>
              <label className="field">
                Domain
                <input name="domain" placeholder="atlas.ma" defaultValue={data.email_domain ?? ''} />
              </label>
              <button className="btn">{t.save}</button>
            </form>
          </div>
        </div>
      )}

      {tab === 'sub' && sub && (
        <>
          <div className="kpi-grid">
            <div className="kpi-card accent-red">
              <div className="kpi-label">{t.planLabel}</div>
              <div className="kpi-value" style={{ textTransform: 'capitalize' }}>{sub.current.plan}</div>
            </div>
            <div className="kpi-card">
              <div className="kpi-label">{t.quotaOffers}</div>
              <div className="kpi-value">{sub.usage.offers} / {sub.current.max_offers ?? '∞'}</div>
            </div>
            <div className="kpi-card">
              <div className="kpi-label">{t.quotaUsers}</div>
              <div className="kpi-value">{sub.usage.users} / {sub.current.max_users ?? '∞'}</div>
            </div>
            <div className="kpi-card">
              <div className="kpi-label">{t.quotaApps}</div>
              <div className="kpi-value">{sub.usage.applications_month} / {sub.current.max_applications ?? '∞'}</div>
            </div>
          </div>
          {sub.alerts.map((a, i) => <InfoBanner key={i} tone="warn">{a}</InfoBanner>)}
          <div className="panel-card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
              <h3>{t.invoicesListTitle}</h3>
              <button
                type="button"
                className="btn"
                onClick={() => api('/admin/invoices/generate', 'POST').then(() => { setOk(t.invoiceGenerated); load(); }).catch(e => setError((e as Error).message))}
              >
                {t.generateInvoiceBtn}
              </button>
            </div>
            <div className="table-scroll" style={{ marginTop: '0.75rem' }}>
              <table>
                <thead><tr><th>#</th><th>Period</th><th>Amount</th><th>Status</th></tr></thead>
                <tbody>
                  {invoices.map(inv => (
                    <tr key={inv.id}>
                      <td><strong>{inv.number}</strong></td>
                      <td>{inv.period_start} → {inv.period_end}</td>
                      <td>{(inv.amount_cents / 100).toLocaleString(locale)} {inv.currency}</td>
                      <td><span className="badge badge-neutral">{inv.status}</span></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}

      {tab === 'audit' && data && (
        <div className="table-card">
          <div className="table-toolbar">
            <strong style={{ marginInlineEnd: 'auto' }}>{t.auditTitle}</strong>
            <input placeholder={t.auditFilterPlaceholder} value={auditFilter} onChange={e => setAuditFilter(e.target.value)} />
          </div>
          <div className="table-scroll">
            <table>
              <thead><tr><th>Date</th><th>Actor</th><th>Action</th><th>Resource</th></tr></thead>
              <tbody>
                {filteredAudit.map(a => (
                  <tr key={a.id}>
                    <td>{new Date(a.created_at).toLocaleString(locale)}</td>
                    <td>{a.email ?? '—'}</td>
                    <td><strong>{a.action}</strong></td>
                    <td className="mono-link">{a.resource}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
