import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner, Modal, StatusBadge } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

export function Tracking({ token, lang }: { token: string; lang: Lang }) {
  const t = texts[lang];
  const [state, setState] = useState<{ title: string; stage: string }>();
  const [error, setError] = useState('');
  const [ok, setOk] = useState('');
  const [confirmErase, setConfirmErase] = useState(false);

  useEffect(() => {
    api<NonNullable<typeof state>>('/tracking', 'POST', { token })
      .then(setState)
      .catch(e => setError((e as Error).message));
  }, [token]);

  return (
    <div className="page-container">
      <div className="surface-card">
        <div className="surface-card-header">
          <h2>{t.tracking}</h2>
          <p className="muted-sm">{t.trackingHint}</p>
        </div>
        {error && <InfoBanner tone="danger">{error}</InfoBanner>}
        {ok && <InfoBanner tone="ok">{ok}</InfoBanner>}
        {state && (
          <>
            <div className="panel-card" style={{ background: '#f7fafc' }}>
              <h3 style={{ marginBottom: '0.4rem' }}>{state.title}</h3>
              <p style={{ margin: 0 }}>{t.stage} : <span className="badge badge-teal">{state.stage}</span></p>
            </div>
            <div className="form-actions">
              <button
                type="button"
                className="btn-outline"
                onClick={() => api('/tracking/export', 'POST', { token }).then(data => {
                  const link = document.createElement('a');
                  link.href = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' }));
                  link.download = 'mes-donnees.json';
                  link.click();
                }).catch(e => setError((e as Error).message))}
              >
                {t.downloadMyData}
              </button>
              <button type="button" className="btn-danger-outline" onClick={() => setConfirmErase(true)}>
                {t.eraseMyData}
              </button>
            </div>
          </>
        )}
        {confirmErase && (
          <Modal title={t.eraseMyData} onClose={() => setConfirmErase(false)}>
            <p>{t.eraseConfirm}</p>
            <div className="form-actions">
              <button
                type="button"
                className="btn"
                onClick={() => api('/tracking/erase', 'POST', { token, confirm: true }).then(() => {
                  setState(undefined);
                  setConfirmErase(false);
                  setOk(t.dataErased);
                }).catch(e => setError((e as Error).message))}
              >
                {t.confirm}
              </button>
              <button type="button" className="btn-outline" onClick={() => setConfirmErase(false)}>{t.cancel}</button>
            </div>
          </Modal>
        )}
      </div>
    </div>
  );
}

type Note = { id: number; body: string; email: string; created_at?: string };
type ActivityItem = { type: string; created_at: string; actor: string | null; detail: string };

export function Notes({ application, close, lang }: { application: number; close: () => void; lang: Lang }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const [notes, setNotes] = useState<Note[]>([]);
  const [activity, setActivity] = useState<ActivityItem[]>([]);
  const [error, setError] = useState('');
  const path = `/applications/${application}/notes`;

  const load = () => {
    api<Note[]>(path).then(setNotes).catch(e => setError((e as Error).message));
    api<ActivityItem[]>(`/applications/${application}/activity`).then(setActivity).catch(() => {});
  };
  useEffect(() => { load(); }, [path]);

  function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    api(path, 'POST', Object.fromEntries(new FormData(form)))
      .then(() => { form.reset(); load(); })
      .catch(e => setError((e as Error).message));
  }

  return (
    <Modal title={t.notesTitle} hint={t.notesHint} onClose={close} wide>
      {error && <InfoBanner tone="danger">{error}</InfoBanner>}
      <form className="form-stack" onSubmit={add}>
        <label className="field">
          <textarea name="body" rows={3} placeholder={t.newNotePlaceholder} required />
        </label>
        <div className="form-actions">
          <button className="btn btn-sm">{t.add}</button>
          <button type="button" className="btn-outline btn-sm" onClick={close}>{t.close}</button>
        </div>
      </form>

      {notes.length > 0 && (
        <div className="timeline">
          {notes.map(n => (
            <div className="timeline-item" key={n.id}>
              <div className="timeline-meta">{n.email}</div>
              <div>{n.body}</div>
            </div>
          ))}
        </div>
      )}

      {activity.length > 0 && (
        <div style={{ marginTop: '1.25rem' }}>
          <h4 style={{ fontSize: '0.92rem' }}>{t.activityTitle} ({activity.length})</h4>
          <div className="timeline">
            {activity.map((a, i) => (
              <div className="timeline-item" key={i} style={{ borderInlineStartColor: 'var(--red)' }}>
                <div className="timeline-meta">{new Date(a.created_at).toLocaleString(locale)} · {a.type}{a.actor ? ` · ${a.actor}` : ''}</div>
                <div>{a.detail}</div>
              </div>
            ))}
          </div>
        </div>
      )}
    </Modal>
  );
}

type Candidate = { id: number; name: string; city?: string | null; level?: string | null; skills: string | null; tags: string | null };
type Pair = { keep: number; keep_name: string; source: number; source_name: string; reason?: string };
type SearchResult = { items: Candidate[]; total: number };
type TalentList = { id: number; name: string; description: string; members_count: number };
type Reminder = { id: number; candidate_name: string; remind_at: string; note: string; status: string };

export function Talents({ lang, role }: { lang: Lang; role: string }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const canEdit = role === 'recruteur' || role === 'admin';
  const [pairs, setPairs] = useState<Pair[]>([]);
  const [list, setList] = useState<Candidate[]>([]);
  const [talentLists, setTalentLists] = useState<TalentList[]>([]);
  const [reminders, setReminders] = useState<Reminder[]>([]);
  const [query, setQuery] = useState('');
  const [city, setCity] = useState('');
  const [level, setLevel] = useState('');
  const [message, setMessage] = useState('');
  const [isError, setIsError] = useState(false);

  const [tagTarget, setTagTarget] = useState<Candidate | null>(null);
  const [tagValue, setTagValue] = useState('');
  const [shareTarget, setShareTarget] = useState<Candidate | null>(null);
  const [clientEmail, setClientEmail] = useState('');
  const [mergeTarget, setMergeTarget] = useState<Pair | null>(null);
  const [newListName, setNewListName] = useState('');

  const search = () => {
    const params = new URLSearchParams({ q: query, city, level });
    api<SearchResult>('/candidates/search?' + params.toString())
      .then(res => setList(res.items))
      .catch(() => api<Candidate[]>('/candidates?q=' + encodeURIComponent(query)).then(setList).catch(e => { setIsError(true); setMessage((e as Error).message); }));
  };

  const loadPools = () => {
    api<TalentList[]>('/talent-lists').then(setTalentLists).catch(() => {});
    api<Reminder[]>('/talent-reminders').then(setReminders).catch(() => {});
  };

  useEffect(() => { search(); loadPools(); }, []);

  const duplicates = () => {
    setIsError(false);
    api<Pair[]>('/duplicates')
      .then(p => { setPairs(p); setMessage(p.length ? '' : t.noDuplicates); })
      .catch(e => { setIsError(true); setMessage((e as Error).message); });
  };

  return (
    <div>
      <div className="workspace-header">
        <div>
          <h2>{t.talentsTitle}</h2>
          <p className="muted-sm">{t.talentsHint}</p>
        </div>
        <button type="button" className="btn btn-navy btn-sm" onClick={duplicates}>{t.detectDuplicatesBtn}</button>
      </div>

      {message && <InfoBanner tone={isError ? 'danger' : 'info'}>{message}</InfoBanner>}

      {pairs.length > 0 && (
        <div className="panel-card" style={{ borderColor: 'var(--red-border)', background: 'var(--red-soft)' }}>
          <h3>{t.duplicateBadge} ({pairs.length})</h3>
          {pairs.map(p => (
            <div key={`${p.keep}-${p.source}`} className="offer-row-card" style={{ marginTop: '0.6rem', marginBottom: 0 }}>
              <div>
                <strong>{p.keep_name}</strong> ↔ <strong>{p.source_name}</strong>
                {p.reason && <span className="badge badge-warn" style={{ marginInlineStart: '0.5rem' }}>{p.reason}</span>}
              </div>
              {canEdit && (
                <button type="button" className="btn btn-sm" onClick={() => setMergeTarget(p)}>{t.mergeBtn}</button>
              )}
            </div>
          ))}
        </div>
      )}

      <div className="table-card" style={{ marginBottom: '1.15rem' }}>
        <div className="table-toolbar">
          <input placeholder={t.searchTalentPlaceholder} value={query} onChange={e => setQuery(e.target.value)} />
          <input placeholder={t.city} value={city} onChange={e => setCity(e.target.value)} style={{ width: 150 }} />
          <select value={level} onChange={e => setLevel(e.target.value)}>
            <option value="">{t.allLevels}</option>
            <option value="junior">{t.levelJunior}</option>
            <option value="confirme">{t.levelMid}</option>
            <option value="senior">{t.levelSenior}</option>
          </select>
          <button type="button" className="btn btn-sm" onClick={search}>{t.searchBtn}</button>
          <span className="muted-sm" style={{ marginInlineStart: 'auto' }}>{list.length} {t.candidateCount}</span>
        </div>

        <div className="table-scroll">
          <table>
            <thead><tr><th>{t.colCandidate}</th><th>{t.city}</th><th>{t.skills}</th><th>{t.tagsBtn}</th><th /></tr></thead>
            <tbody>
              {list.map(c => (
                <tr key={c.id}>
                  <td><strong>{c.name}</strong>{c.level && <div className="muted-sm" style={{ margin: 0 }}>{c.level}</div>}</td>
                  <td>{c.city || '—'}</td>
                  <td>{c.skills || '—'}</td>
                  <td>{c.tags ? <span className="badge badge-teal">{c.tags}</span> : '—'}</td>
                  <td>
                    {canEdit && (
                      <div style={{ display: 'flex', gap: '0.35rem' }}>
                        <button type="button" className="btn-outline btn-sm" onClick={() => { setTagTarget(c); setTagValue(c.tags ?? ''); }}>{t.tagsBtn}</button>
                        <button type="button" className="btn btn-navy btn-sm" onClick={() => { setShareTarget(c); setClientEmail(''); }}>{t.shareBtn}</button>
                      </div>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      <div className="two-col">
        <div className="panel-card">
          <h3>{t.listsTitle}</h3>
          {canEdit && (
            <form
              className="form-actions"
              style={{ marginTop: '0.6rem', marginBottom: '0.75rem' }}
              onSubmit={e => {
                e.preventDefault();
                if (!newListName.trim()) return;
                api('/talent-lists', 'POST', { name: newListName.trim() }).then(() => { setNewListName(''); loadPools(); }).catch(err => { setIsError(true); setMessage((err as Error).message); });
              }}
            >
              <input placeholder={t.listNamePlaceholder} value={newListName} onChange={e => setNewListName(e.target.value)} style={{ flex: 1 }} />
              <button className="btn btn-sm">{t.createListBtn}</button>
            </form>
          )}
          {talentLists.length === 0 ? <p className="muted-sm">—</p> : talentLists.map(l => (
            <div key={l.id} style={{ display: 'flex', justifyContent: 'space-between', padding: '0.45rem 0', borderBottom: '1px solid #edf2f6' }}>
              <strong>{l.name}</strong>
              <span className="badge badge-neutral">{l.members_count} {t.membersCount}</span>
            </div>
          ))}
        </div>

        <div className="panel-card">
          <h3>{t.remindersTitle}</h3>
          {reminders.length === 0 ? <p className="muted-sm">—</p> : reminders.map(r => (
            <div key={r.id} style={{ display: 'flex', justifyContent: 'space-between', gap: '0.5rem', padding: '0.45rem 0', borderBottom: '1px solid #edf2f6', fontSize: '0.84rem' }}>
              <div><strong>{r.candidate_name}</strong> — {r.note}<div className="muted-sm" style={{ margin: 0 }}>{new Date(r.remind_at).toLocaleDateString(locale)}</div></div>
              <StatusBadge status={r.status} lang={lang} />
            </div>
          ))}
        </div>
      </div>

      {tagTarget && (
        <Modal title={`${t.tagsModalTitle} — ${tagTarget.name}`} hint={t.tagsModalHint} onClose={() => setTagTarget(null)}>
          <form
            className="form-stack"
            onSubmit={e => {
              e.preventDefault();
              api(`/candidates/${tagTarget.id}/tags`, 'PUT', { tags: tagValue })
                .then(() => { setTagTarget(null); search(); })
                .catch(err => { setIsError(true); setMessage((err as Error).message); });
            }}
          >
            <input value={tagValue} onChange={e => setTagValue(e.target.value)} />
            <div className="form-actions">
              <button className="btn">{t.save}</button>
              <button type="button" className="btn-outline" onClick={() => setTagTarget(null)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}

      {shareTarget && (
        <Modal title={`${t.shareModalTitle} — ${shareTarget.name}`} hint={t.shareModalHint} onClose={() => setShareTarget(null)}>
          <form
            className="form-stack"
            onSubmit={e => {
              e.preventDefault();
              api(`/candidates/${shareTarget.id}/share`, 'POST', { client_email: clientEmail })
                .then(() => { setShareTarget(null); setIsError(false); setMessage(t.shareHint); })
                .catch(err => { setIsError(true); setMessage((err as Error).message); });
            }}
          >
            <label className="field">{t.clientEmailLabel}<input type="email" required value={clientEmail} onChange={e => setClientEmail(e.target.value)} /></label>
            <div className="form-actions">
              <button className="btn">{t.send}</button>
              <button type="button" className="btn-outline" onClick={() => setShareTarget(null)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}

      {mergeTarget && (
        <Modal title={t.mergeModalTitle} hint={t.mergeModalHint} onClose={() => setMergeTarget(null)}>
          <p><strong>{mergeTarget.source_name}</strong> → <strong>{mergeTarget.keep_name}</strong></p>
          <div className="form-actions">
            <button
              type="button"
              className="btn"
              onClick={() => api(`/candidates/${mergeTarget.keep}/merge`, 'POST', { source_id: mergeTarget.source })
                .then(() => { setMergeTarget(null); duplicates(); search(); })
                .catch(err => { setIsError(true); setMessage((err as Error).message); })}
            >
              {t.confirm}
            </button>
            <button type="button" className="btn-outline" onClick={() => setMergeTarget(null)}>{t.cancel}</button>
          </div>
        </Modal>
      )}
    </div>
  );
}

export function Consent({ token, lang }: { token: string; lang: Lang }) {
  const t = texts[lang];
  const [info, setInfo] = useState<{ name: string; client: string }>();
  const [message, setMessage] = useState('');
  const [isError, setIsError] = useState(false);

  useEffect(() => {
    api<NonNullable<typeof info>>('/share/view', 'POST', { token })
      .then(setInfo)
      .catch(e => { setIsError(true); setMessage((e as Error).message); });
  }, [token]);

  const act = (action: 'accept' | 'reject' | 'revoke', okMsg: string) => {
    setIsError(false);
    api(`/share/${action}`, 'POST', { token })
      .then(() => setMessage(okMsg))
      .catch(e => { setIsError(true); setMessage((e as Error).message); });
  };

  return (
    <div className="page-container">
      <div className="surface-card">
        <div className="surface-card-header">
          <h2>{t.shareTitle}</h2>
          <p className="muted-sm">{t.shareHint}</p>
        </div>
        {message && <InfoBanner tone={isError ? 'danger' : 'ok'}>{message}</InfoBanner>}
        {info && (
          <>
            <p><strong>{info.name}</strong>, {t.shareQuestion} <strong>{info.client}</strong> ?</p>
            <div className="form-actions">
              <button type="button" className="btn" onClick={() => act('accept', t.shareAccepted)}>{t.shareAccept}</button>
              <button type="button" className="btn-outline" onClick={() => act('reject', t.shareRejected)}>{t.shareReject}</button>
              <button type="button" className="btn-danger-outline" onClick={() => act('revoke', t.shareRevoked)}>{t.shareRevoke}</button>
            </div>
          </>
        )}
        <p className="muted-sm" style={{ marginTop: '1rem' }}>{t.shareSafety}</p>
      </div>
    </div>
  );
}
