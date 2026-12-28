import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, Application, AuthUser, clearSession, getSessionUser, save, Stage, TokenResponse } from './api';
import Admin from './Admin';
import { Assessment } from './Assessment';
import { Icon, InfoBanner, Modal, RoleBadge, ScorePill } from './components';
import { Lang, REASONS_BY_LANG, texts, trStage } from './i18n';
import Indicators from './Indicators';
import { Evaluation } from './Insights';
import { Planner } from './Interviews';
import ListView from './ListView';
import Offers from './Offers';
import PlatformAdmin from './PlatformAdmin';
import { Notes, Talents } from './Talents';
import Templates from './Templates';

type Section = 'pipeline' | 'offers' | 'talents' | 'templates' | 'indicators' | 'admin' | 'platform';

const DEMO_ACCOUNTS = [
  { email: 'rh@atlas.test', role: 'recruteur', company: 'Atlas Digital' },
  { email: 'manager@atlas.test', role: 'manager', company: 'Atlas Digital' },
  { email: 'tech@atlas.test', role: 'manager', company: 'Atlas Digital' },
  { email: 'admin@atlas.test', role: 'admin', company: 'Atlas Digital' },
  { email: 'platform@talenthub.test', role: 'superadmin', company: 'TalentHub Plateforme' },
  { email: 'rh@nord.test', role: 'recruteur', company: 'Nord Conseil (cabinet)' }
];

async function downloadExport(id: number) {
  const data = await api(`/candidates/${id}/export`);
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' }));
  link.download = `candidat-${id}.json`;
  link.click();
  URL.revokeObjectURL(link.href);
}

export default function Recruiter({ lang }: { lang: Lang }) {
  const t = texts[lang];
  const reasons = REASONS_BY_LANG[lang];

  const [user, setUser] = useState<AuthUser | null>(() => getSessionUser());
  const [section, setSection] = useState<Section>('pipeline');
  const [items, setItems] = useState<Application[]>([]);
  const [stages, setStages] = useState<Stage[]>([]);
  const [search, setSearch] = useState('');
  const [error, setError] = useState('');
  const [infoMsg, setInfoMsg] = useState('');
  const [list, setList] = useState(false);

  // Login form controlled inputs so demo account pills can prefill effortlessly
  const [loginEmail, setLoginEmail] = useState('');
  const [loginPass, setLoginPass] = useState('');

  // Action modals (replacing raw prompt() / confirm())
  const [planning, setPlanning] = useState(0);
  const [noting, setNoting] = useState(0);
  const [assessing, setAssessing] = useState(0);
  const [evaluating, setEvaluating] = useState(0);
  const [rejectTarget, setRejectTarget] = useState<{ app: Application; reason: string } | null>(null);
  const [scoreTarget, setScoreTarget] = useState<Application | null>(null);
  const [scoreVal, setScoreVal] = useState('');
  const [msgTarget, setMsgTarget] = useState<{ id: number; name: string } | null>(null);
  const [msgBody, setMsgBody] = useState('');

  const logged = !!user;
  const role = user?.role ?? '';
  const canManage = role === 'recruteur' || role === 'admin';
  const isAdmin = role === 'admin';
  const isSuperadmin = role === 'superadmin';

  // Keyboard shortcuts: « / » to search, « v » to toggle view
  useEffect(() => {
    const keys = (e: KeyboardEvent) => {
      if ((e.target as HTMLElement).matches('input, textarea, select')) return;
      if (e.key === '/') { e.preventDefault(); document.querySelector<HTMLInputElement>('[aria-label="SearchPipeline"]')?.focus(); }
      if (e.key === 'v' && section === 'pipeline') setList(value => !value);
    };
    addEventListener('keydown', keys);
    return () => removeEventListener('keydown', keys);
  }, [section]);

  const run = useCallback(async (work: () => Promise<void>) => {
    try {
      setError('');
      await work();
    } catch (e) {
      setError((e as Error).message);
      if (!sessionStorage.getItem('access')) setUser(null);
    }
  }, []);

  const load = useCallback(() => run(async () => {
    setStages(await api<Stage[]>('/stages'));
    setItems(await api<Application[]>('/applications'));
  }), [run]);

  useEffect(() => {
    if (!logged) return;
    api<AuthUser>('/auth/me')
      .then(me => {
        setUser(me);
        sessionStorage.setItem('user', JSON.stringify(me));
      })
      .catch(() => {});
    if (isSuperadmin) {
      setSection('platform');
    }
    load();
  }, [logged]);

  function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    run(async () => {
      const res = await api<TokenResponse>('/auth/login', 'POST', { email: loginEmail, password: loginPass });
      save(res);
      const authUser = getSessionUser();
      setUser(authUser);
      setSection(authUser?.role === 'superadmin' ? 'platform' : 'pipeline');
    });
  }

  function logout() {
    api('/auth/logout', 'POST', { refresh_token: sessionStorage.getItem('refresh') }).catch(() => {});
    clearSession();
    setUser(null);
    setItems([]);
    setStages([]);
    setSection('pipeline');
    setError('');
    setInfoMsg('');
  }

  const patch = (id: number, body: object) =>
    run(async () => { await api(`/applications/${id}`, 'PATCH', body); await load(); });

  const openCv = (id: number) =>
    run(async () => {
      const res = await api<{ url: string }>(`/applications/${id}/cv-link`);
      window.open(res.url, '_blank', 'noopener,noreferrer');
    });

  const roleDesc = (r: string) =>
    r === 'superadmin' ? t.roleDescSuperadmin :
    r === 'admin' ? t.roleDescAdmin :
    r === 'manager' ? t.roleDescManager : t.roleDescRecruteur;

  if (!logged) {
    return (
      <div className="login-shell">
        <div className="surface-card">
          <div className="surface-card-header">
            <h2>{t.loginTitle}</h2>
            <p className="muted-sm">{t.loginSubtitle}</p>
          </div>
          {error && <InfoBanner tone="danger">{error}</InfoBanner>}
          <form className="form-stack" onSubmit={login}>
            <label className="field">
              {t.email}
              <input name="email" type="email" value={loginEmail} onChange={e => setLoginEmail(e.target.value)} required />
            </label>
            <label className="field">
              {t.password}
              <input name="password" type="password" value={loginPass} onChange={e => setLoginPass(e.target.value)} required />
            </label>
            <button className="btn">{t.loginBtn}</button>
          </form>
        </div>

      </div>
    );
  }

  const activeItems = items.filter(a => !a.rejected_at);
  const shown = activeItems.filter(a => {
    const q = search.trim().toLowerCase();
    if (!q) return true;
    return `${a.name} ${a.offer_title ?? ''} ${a.city ?? ''}`.toLowerCase().includes(q);
  });
  const labels = [...new Set(stages.map(s => s.label))];
  const scored = activeItems.filter(a => a.total !== null);
  const avgScore = scored.length ? Math.round(scored.reduce((s, a) => s + (a.total ?? 0), 0) / scored.length) : null;
  const knockoutCount = activeItems.filter(a => !!a.detail?.knockout?.length).length;
  const dupCount = activeItems.filter(a => a.potential_duplicate).length;
  const initials = (user?.email ?? 'TH').slice(0, 2).toUpperCase();

  return (
    <div className="ats-shell">
      <aside className="ats-sidebar" aria-label="Workspace navigation">
        <div className="sidebar-user">
          <div className="sidebar-user-top">
            <div className="user-initials">{initials}</div>
            <div className="user-meta">
              <div className="user-email">{user?.email || 'TalentHub'}</div>
              <div className="user-company">{user?.company_name || ''}</div>
            </div>
          </div>
          <div><RoleBadge role={role} lang={lang} /></div>
          <div className="user-role-note">{roleDesc(role)}</div>
        </div>

        {!isSuperadmin && (
          <>
            <div className="nav-group">
              <div className="nav-group-label">{t.navGroupWork}</div>
              <button type="button" className={`sidebar-item ${section === 'pipeline' ? 'active' : ''}`} onClick={() => setSection('pipeline')}>
                <span className="sidebar-item-left"><Icon name="kanban" />{t.navPipeline}</span>
                <span className="sidebar-count">{activeItems.length}</span>
              </button>
              <button type="button" className={`sidebar-item ${section === 'offers' ? 'active' : ''}`} onClick={() => setSection('offers')}>
                <span className="sidebar-item-left"><Icon name="briefcase" />{t.navOffers}</span>
              </button>
              <button type="button" className={`sidebar-item ${section === 'talents' ? 'active' : ''}`} onClick={() => setSection('talents')}>
                <span className="sidebar-item-left"><Icon name="users" />{t.navTalents}</span>
              </button>
            </div>

            <div className="nav-group">
              <div className="nav-group-label">{t.navGroupAnalytics}</div>
              <button type="button" className={`sidebar-item ${section === 'templates' ? 'active' : ''}`} onClick={() => setSection('templates')}>
                <span className="sidebar-item-left"><Icon name="mail" />{t.navTemplates}</span>
              </button>
              <button type="button" className={`sidebar-item ${section === 'indicators' ? 'active' : ''}`} onClick={() => setSection('indicators')}>
                <span className="sidebar-item-left"><Icon name="chart" />{t.navIndicators}</span>
              </button>
            </div>
          </>
        )}

        <div className="nav-group">
          <div className="nav-group-label">{t.navGroupAdmin}</div>
          {isAdmin && (
            <button type="button" className={`sidebar-item ${section === 'admin' ? 'active' : ''}`} onClick={() => setSection('admin')}>
              <span className="sidebar-item-left"><Icon name="settings" />{t.navAdmin}</span>
            </button>
          )}
          {isSuperadmin && (
            <button type="button" className={`sidebar-item ${section === 'platform' ? 'active' : ''}`} onClick={() => setSection('platform')}>
              <span className="sidebar-item-left"><Icon name="shield" />{t.navPlatform}</span>
            </button>
          )}
          {!isAdmin && !isSuperadmin && (
            <button type="button" className={`sidebar-item restricted ${section === 'admin' ? 'active' : ''}`} onClick={() => setSection('admin')}>
              <span className="sidebar-item-left"><Icon name="lock" />{t.navAdmin}</span>
              <span className="badge badge-neutral">{t.lockedBadge}</span>
            </button>
          )}
        </div>

        <button type="button" className="btn-outline" style={{ marginTop: 'auto' }} onClick={logout}>
          <Icon name="logout" /> {t.signOut}
        </button>
      </aside>

      <section className="ats-main">
        {error && <InfoBanner tone="danger">{error}</InfoBanner>}
        {infoMsg && <InfoBanner tone="ok">{infoMsg}</InfoBanner>}

        {section === 'pipeline' && (
          <>
            <div className="workspace-header">
              <div>
                <h2>{t.pipelineTitle}</h2>
                <p className="muted-sm">{t.pipelineHint}</p>
              </div>
              <div className="workspace-tools">
                <input
                  aria-label="SearchPipeline"
                  placeholder={t.searchCandidate}
                  value={search}
                  onChange={e => setSearch(e.target.value)}
                />
                <button type="button" className="btn btn-navy btn-sm" onClick={() => setList(!list)}>
                  {list ? t.kanbanView : t.listView} (v)
                </button>
              </div>
            </div>

            <div className="kpi-grid">
              <div className="kpi-card">
                <div className="kpi-label">{t.kpiActive}</div>
                <div className="kpi-value">{activeItems.length}</div>
              </div>
              <div className="kpi-card accent-ok">
                <div className="kpi-label">{t.kpiAvgScore}</div>
                <div className="kpi-value">{avgScore !== null ? `${avgScore}/100` : '—'}</div>
              </div>
              <div className="kpi-card accent-red">
                <div className="kpi-label">{t.kpiAlerts}</div>
                <div className="kpi-value">{knockoutCount}</div>
              </div>
              <div className="kpi-card accent-warn">
                <div className="kpi-label">{t.kpiDuplicates}</div>
                <div className="kpi-value">{dupCount}</div>
              </div>
            </div>

            {list ? (
              <ListView
                items={shown}
                stages={stages}
                reload={load}
                lang={lang}
                canManage={canManage}
                onPlan={setPlanning}
                onNote={setNoting}
                onEval={setEvaluating}
                onAssess={setAssessing}
                onCv={openCv}
                onMessage={(id, name) => { setMsgTarget({ id, name }); setMsgBody(''); }}
                onExport={cid => run(() => downloadExport(cid))}
              />
            ) : (
              <div className="board">
                {labels.map(label => {
                  const colItems = shown.filter(a => stages.find(s => s.id === a.stage_id)?.label === label);
                  return (
                    <section className="board-col" key={label}>
                      <div className="board-col-head">
                        <h3>{trStage(lang, label)}</h3>
                        <span className="badge badge-neutral">{colItems.length}</span>
                      </div>
                      {colItems.length === 0 ? (
                        <div className="cand-empty">{t.emptyStage}</div>
                      ) : (
                        colItems.map(a => {
                          const stageInfo = stages.find(s => s.id === a.stage_id);
                          return (
                            <article className="cand-card" key={a.id}>
                              <div className="cand-head">
                                <div style={{ minWidth: 0 }}>
                                  <div className="cand-name">{a.name}</div>
                                  <div className="cand-offer">{a.offer_title || stageInfo?.title}</div>
                                </div>
                                <ScorePill score={a.total} label={t.notScored} />
                              </div>

                              <div className="cand-flags">
                                {a.city && <span className="badge badge-neutral">{a.city}</span>}
                                {a.source && <span className="badge badge-teal">{a.source}</span>}
                                {a.auto_advanced && <span className="badge badge-ok">{t.autoAdvancedBadge}</span>}
                                {a.potential_duplicate && <span className="badge badge-warn">{t.duplicateBadge}</span>}
                              </div>

                              {!!a.detail?.missing?.length && (
                                <div className="muted-sm" style={{ margin: 0, fontSize: '0.77rem' }}>
                                  {t.missingLabel} {a.detail.missing.join(', ')}
                                </div>
                              )}
                              {!!a.detail?.knockout?.length && (
                                <span className="badge badge-danger">{t.knockoutWarn}</span>
                              )}

                              {canManage && (
                                <div className="cand-controls">
                                  <select
                                    aria-label={t.moveToStage}
                                    value={a.stage_id}
                                    onChange={e => patch(a.id, { stage_id: Number(e.target.value) })}
                                  >
                                    {stages.filter(s => s.offer_id === a.offer_id).map(s => (
                                      <option key={s.id} value={s.id}>{trStage(lang, s.label)}</option>
                                    ))}
                                  </select>
                                  <select
                                    aria-label={t.rejectWithReason}
                                    value=""
                                    onChange={e => {
                                      if (e.target.value) setRejectTarget({ app: a, reason: e.target.value });
                                    }}
                                  >
                                    <option value="">{t.rejectWithReason}</option>
                                    {reasons.map(r => <option key={r.value} value={r.value}>{r.label}</option>)}
                                  </select>
                                </div>
                              )}

                              <div className="cand-actions">
                                <button type="button" className="btn-outline btn-sm" onClick={() => openCv(a.id)}>{t.openCv}</button>
                                <button type="button" className="btn-outline btn-sm" onClick={() => setEvaluating(a.id)}>{t.evaluateBtn}</button>
                                <button type="button" className="btn-outline btn-sm" onClick={() => setNoting(a.id)}>{t.notesBtn}</button>
                                {canManage && (
                                  <>
                                    <button type="button" className="btn-outline btn-sm" onClick={() => { setScoreTarget(a); setScoreVal(String(a.total ?? '')); }}>{t.correctScore}</button>
                                    <button type="button" className="btn-outline btn-sm" onClick={() => setPlanning(a.id)}>{t.planInterview}</button>
                                    <button type="button" className="btn-outline btn-sm" onClick={() => setAssessing(a.id)}>{t.testOfferBtn}</button>
                                    <button type="button" className="btn-outline btn-sm" onClick={() => { setMsgTarget({ id: a.id, name: a.name }); setMsgBody(''); }}>{t.writeBtn}</button>
                                    <button type="button" className="btn-outline btn-sm" onClick={() => run(() => downloadExport(a.candidate_id))}>{t.exportData}</button>
                                  </>
                                )}
                              </div>
                            </article>
                          );
                        })
                      )}
                    </section>
                  );
                })}
              </div>
            )}
          </>
        )}

        {section === 'offers' && <Offers changed={load} lang={lang} role={role} />}
        {section === 'talents' && <Talents lang={lang} role={role} />}
        {section === 'templates' && <Templates lang={lang} role={role} />}
        {section === 'indicators' && <Indicators lang={lang} />}
        {section === 'admin' && <Admin lang={lang} role={role} />}
        {section === 'platform' && <PlatformAdmin lang={lang} role={role} />}
      </section>

      {!!noting && <Notes key={noting} application={noting} close={() => setNoting(0)} lang={lang} />}
      {!!evaluating && <Evaluation key={evaluating} application={evaluating} close={() => setEvaluating(0)} lang={lang} />}
      {!!assessing && <Assessment key={assessing} application={assessing} close={() => setAssessing(0)} lang={lang} />}
      {!!planning && <Planner key={planning} application={planning} close={() => setPlanning(0)} lang={lang} />}

      {rejectTarget && (
        <Modal title={t.rejectModalTitle} hint={t.rejectModalHint} onClose={() => setRejectTarget(null)}>
          <p>
            <strong>{rejectTarget.app.name}</strong> —{' '}
            {reasons.find(r => r.value === rejectTarget.reason)?.label ?? rejectTarget.reason}
          </p>
          <div className="form-actions">
            <button
              type="button"
              className="btn"
              onClick={() => {
                const { app, reason } = rejectTarget;
                setRejectTarget(null);
                patch(app.id, { reject: true, reason });
              }}
            >
              {t.confirmRejectBtn}
            </button>
            <button type="button" className="btn-outline" onClick={() => setRejectTarget(null)}>{t.cancel}</button>
          </div>
        </Modal>
      )}

      {scoreTarget && (
        <Modal title={`${t.scoreModalTitle} — ${scoreTarget.name}`} hint={t.scoreModalHint} onClose={() => setScoreTarget(null)}>
          <form
            className="form-stack"
            onSubmit={e => {
              e.preventDefault();
              const target = scoreTarget;
              setScoreTarget(null);
              patch(target.id, { score: Number(scoreVal) });
            }}
          >
            <label className="field">
              {t.scoreLabel} (0–100)
              <input type="number" min={0} max={100} value={scoreVal} onChange={e => setScoreVal(e.target.value)} required />
            </label>
            <div className="form-actions">
              <button className="btn">{t.save}</button>
              <button type="button" className="btn-outline" onClick={() => setScoreTarget(null)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}

      {msgTarget && (
        <Modal title={`${t.messageModalTitle} — ${msgTarget.name}`} hint={t.messageModalHint} onClose={() => setMsgTarget(null)}>
          <form
            className="form-stack"
            onSubmit={e => {
              e.preventDefault();
              const target = msgTarget;
              const text = msgBody;
              setMsgTarget(null);
              run(async () => {
                await api(`/applications/${target.id}/messages`, 'POST', { body: text });
                setInfoMsg(`${t.send} ✓ (${target.name})`);
              });
            }}
          >
            <label className="field">
              <textarea rows={4} value={msgBody} onChange={e => setMsgBody(e.target.value)} required />
            </label>
            <div className="form-actions">
              <button className="btn">{t.send}</button>
              <button type="button" className="btn-outline" onClick={() => setMsgTarget(null)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
