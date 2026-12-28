import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner, Modal } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

export function Planner({ application, close, lang }: { application: number; close: () => void; lang: Lang }) {
  const t = texts[lang];
  const [users, setUsers] = useState<{ id: number; email: string }[]>([]);
  const [message, setMessage] = useState('');
  const [isError, setIsError] = useState(false);
  const [autoVideo, setAutoVideo] = useState(true);

  useEffect(() => {
    api<typeof users>('/users').then(setUsers).catch(e => { setIsError(true); setMessage((e as Error).message); });
  }, []);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    setIsError(false);
    setMessage('');
    api<{ token: string }>(`/applications/${application}/interviews`, 'POST', {
      starts: data.getAll('start').filter(Boolean).map(d => new Date(String(d)).toISOString()),
      minutes: Number(data.get('minutes')),
      video_url: String(data.get('video') ?? ''),
      auto_video: autoVideo,
      participants: data.getAll('user').map(Number)
    })
      .then(r => setMessage(`${location.origin}/#rdv/${r.token}`))
      .catch(e => { setIsError(true); setMessage((e as Error).message); });
  }

  return (
    <Modal title={t.planTitle} hint={t.planHint} onClose={close} wide>
      {message && (
        <InfoBanner tone={isError ? 'danger' : 'ok'}>
          <span className="mono-link">{message}</span>
        </InfoBanner>
      )}

      <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.65rem', marginBottom: '1rem', alignItems: 'center' }}>
        <button
          type="button"
          className="btn-outline btn-sm"
          onClick={() => api<{ ics: string }>('/calendar').then(r => {
            const link = document.createElement('a');
            link.href = URL.createObjectURL(new Blob([r.ics], { type: 'text/calendar' }));
            link.download = 'mes-entretiens.ics';
            link.click();
          }).catch(e => { setIsError(true); setMessage((e as Error).message); })}
        >
          {t.exportIcsBtn}
        </button>
        <label className="btn-outline btn-sm" style={{ cursor: 'pointer' }}>
          {t.importIcsLabel}
          <input
            type="file"
            accept=".ics"
            style={{ display: 'none' }}
            onChange={async e => {
              const f = e.target.files?.[0];
              if (f) api<{ imported: number }>('/calendar', 'POST', { ics: await f.text() })
                .then(r => { setIsError(false); setMessage(`${r.imported} event(s) imported.`); })
                .catch(err => { setIsError(true); setMessage((err as Error).message); });
            }}
          />
        </label>
      </div>

      <form className="form-stack" onSubmit={submit}>
        <div>
          <strong style={{ fontSize: '0.84rem', color: 'var(--navy)' }}>{t.participantsLabel}</strong>
          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.75rem', marginTop: '0.4rem' }}>
            {users.map(u => (
              <label className="check-row" key={u.id}>
                <input type="checkbox" name="user" value={u.id} />
                <span>{u.email}</span>
              </label>
            ))}
          </div>
        </div>

        <div className="form-grid">
          {[1, 2, 3].map(n => (
            <label className="field" key={n}>
              {t.slotLabel} {n} {n > 1 ? t.optional : ''}
              <input name="start" type="datetime-local" required={n === 1} />
            </label>
          ))}
          <label className="field">
            {t.durationLabel}
            <input name="minutes" type="number" defaultValue={60} min={15} max={480} required />
          </label>
        </div>

        <label className="field">
          {t.videoLabel}
          <input name="video" type="url" placeholder="https://meet.jit.si/..." />
        </label>
        <label className="check-row">
          <input type="checkbox" checked={autoVideo} onChange={e => setAutoVideo(e.target.checked)} />
          <span>{t.autoJitsiLabel}</span>
        </label>

        <div className="form-actions">
          <button className="btn">{t.proposeSlotsBtn}</button>
          <button type="button" className="btn-outline" onClick={close}>{t.close}</button>
        </div>
      </form>
    </Modal>
  );
}

type Meeting = { slots: { id: number; starts_at: string; ends_at?: string; chosen: boolean }[]; video_url: string };

function calendarFile(start: string, end?: string) {
  const stamp = (d: Date) => d.toISOString().replace(/[-:]|\.\d{3}/g, '');
  const from = new Date(start);
  const to = end ? new Date(end) : new Date(from.getTime() + 3600000);
  const lines = [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//TalentHub//FR', 'BEGIN:VEVENT',
    `UID:${from.getTime()}@talenthub`, `DTSTAMP:${stamp(new Date())}`,
    `DTSTART:${stamp(from)}`, `DTEND:${stamp(to)}`, 'SUMMARY:Entretien TalentHub', 'END:VEVENT', 'END:VCALENDAR'
  ];
  const link = document.createElement('a');
  link.href = URL.createObjectURL(new Blob([lines.join('\r\n')], { type: 'text/calendar' }));
  link.download = 'entretien.ics';
  link.click();
}

export function Appointment({ token, lang }: { token: string; lang: Lang }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const [meeting, setMeeting] = useState<Meeting>();
  const [error, setError] = useState('');

  const load = (action: 'view' | 'confirm', slot_id?: number) => {
    setError('');
    api<Meeting>('/interviews/' + action, 'POST', { token, slot_id })
      .then(setMeeting)
      .catch(e => setError((e as Error).message));
  };

  useEffect(() => { load('view'); }, [token]);
  const chosen = meeting?.slots.find(s => s.chosen);
  const date = (value: string) => new Date(value).toLocaleString(locale);

  return (
    <div className="page-container">
      <div className="surface-card">
        <div className="surface-card-header">
          <h2>{t.appointmentTitle}</h2>
          <p className="muted-sm">{t.appointmentHint}</p>
        </div>
        {error && <InfoBanner tone="danger">{error}</InfoBanner>}
        {chosen ? (
          <InfoBanner tone="ok">
            <div>
              <strong>{t.appointmentConfirmed} {date(chosen.starts_at)}</strong>
              <div className="form-actions" style={{ marginTop: '0.75rem' }}>
                {meeting?.video_url && (
                  <a className="btn btn-navy btn-sm" href={meeting.video_url} target="_blank" rel="noreferrer">{t.joinVideo}</a>
                )}
                <button type="button" className="btn-outline btn-sm" onClick={() => calendarFile(chosen.starts_at, chosen.ends_at)}>
                  {t.addToCalendar}
                </button>
              </div>
            </div>
          </InfoBanner>
        ) : (
          <div className="form-stack">
            {meeting?.slots.map(s => (
              <div key={s.id} className="offer-row-card" style={{ marginBottom: 0 }}>
                <strong>{date(s.starts_at)}</strong>
                <button type="button" className="btn btn-sm" onClick={() => load('confirm', s.id)}>{t.chooseSlot}</button>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
