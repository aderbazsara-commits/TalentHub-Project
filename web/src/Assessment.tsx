import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner, Modal, StatusBadge } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

type Attempt = { id: number; kind?: string; score: number | null; submitted_at: string | null; answers: string | null };
type VoteData = { votes: { email: string; vote: string; comment: string; created_at: string }[]; consensus: string };

const values = (e: FormEvent<HTMLFormElement>) => {
  e.preventDefault();
  return Object.fromEntries(new FormData(e.currentTarget)) as Record<string, string>;
};

export function Assessment({ application, close, lang }: { application: number; close: () => void; lang: Lang }) {
  const t = texts[lang];
  const [attempts, setAttempts] = useState<Attempt[]>([]);
  const [votes, setVotes] = useState<VoteData>();
  const [message, setMessage] = useState('');
  const [isError, setIsError] = useState(false);
  const [gradingId, setGradingId] = useState<number | null>(null);
  const [gradeVal, setGradeVal] = useState('');
  const base = `/applications/${application}`;

  const fail = (e: Error) => { setIsError(true); setMessage(e.message); };
  const load = () => {
    api<Attempt[]>(base + '/tests').then(setAttempts).catch(fail);
    api<VoteData>(base + '/votes').then(setVotes).catch(() => {});
  };
  useEffect(() => { load(); }, [base]);

  const send = (path: string, page: string, body: object) => {
    setIsError(false);
    api<{ token: string }>(base + path, 'POST', body)
      .then(r => { setMessage(`${location.origin}/#${page}/${r.token}`); load(); })
      .catch(fail);
  };

  return (
    <Modal title={t.assessmentTitle} hint={t.assessmentHint} onClose={close} wide>
      {message && <InfoBanner tone={isError ? 'danger' : 'ok'}><span className="mono-link">{message}</span></InfoBanner>}

      <div className="two-col">
        <div className="panel-card" style={{ marginBottom: 0 }}>
          <h3>{t.newTestTitle}</h3>
          <form
            className="form-stack"
            style={{ marginTop: '0.65rem' }}
            onSubmit={e => {
              const d = values(e);
              send('/tests', 'test', {
                kind: d.kind,
                minutes: Number(d.minutes),
                questions: d.questions.split('\n').filter(l => l.trim()).map(l => {
                  const [question, choices = '', answer = ''] = l.split('|').map(x => x.trim());
                  return { question, choices: choices.split(';').map(x => x.trim()).filter(Boolean), answer };
                })
              });
            }}
          >
            <label className="field">
              {t.testKindLabel}
              <select name="kind" defaultValue="qcm">
                <option value="qcm">QCM</option>
                <option value="code">Code</option>
                <option value="ouverte">Ouverte</option>
              </select>
            </label>
            <label className="field">
              {t.testFormatLabel}
              <textarea name="questions" rows={4} required placeholder="React est ? | Librairie; Base de données | Librairie" />
            </label>
            <label className="field">
              {t.durationLabel}
              <input name="minutes" type="number" defaultValue={20} min={1} max={240} required />
            </label>
            <button className="btn">{t.createTestBtn}</button>
          </form>

          {attempts.length > 0 && (
            <div style={{ marginTop: '0.9rem' }}>
              {attempts.map(a => (
                <div key={a.id} className="offer-row-card" style={{ padding: '0.65rem', marginBottom: '0.45rem' }}>
                  <div style={{ fontSize: '0.83rem' }}>
                    <strong>Test #{a.id}</strong> ({a.kind ?? 'qcm'}) : {a.submitted_at ? `${a.score ?? '—'}/100` : 'pending'}
                  </div>
                  {a.submitted_at && (
                    <button type="button" className="btn-outline btn-sm" onClick={() => { setGradingId(a.id); setGradeVal(String(a.score ?? '')); }}>
                      {t.gradeBtn}
                    </button>
                  )}
                </div>
              ))}
            </div>
          )}

          {gradingId !== null && (
            <form
              className="form-actions"
              style={{ marginTop: '0.5rem' }}
              onSubmit={e => {
                e.preventDefault();
                api(`/attempts/${gradingId}`, 'PATCH', { score: Number(gradeVal) })
                  .then(() => { setGradingId(null); load(); })
                  .catch(fail);
              }}
            >
              <input type="number" min={0} max={100} value={gradeVal} onChange={e => setGradeVal(e.target.value)} style={{ width: 90 }} required />
              <button className="btn btn-sm">{t.save}</button>
              <button type="button" className="btn-outline btn-sm" onClick={() => setGradingId(null)}>{t.cancel}</button>
            </form>
          )}
        </div>

        <div className="form-stack">
          <div className="panel-card" style={{ marginBottom: 0 }}>
            <h3>{t.offerLetterTitle}</h3>
            <form className="form-stack" style={{ marginTop: '0.65rem' }} onSubmit={e => send('/job-offer', 'offre', values(e))}>
              <label className="field">{t.salary}<input name="salary" type="number" required /></label>
              <label className="field">{t.startDateLabel}<input name="start_date" type="date" required /></label>
              <button className="btn">{t.generateOfferBtn}</button>
            </form>
          </div>

          <div className="panel-card" style={{ marginBottom: 0 }}>
            <h3>{t.votesTitle}</h3>
            {votes && <p className="muted-sm">{t.consensusLabel} <strong>{votes.consensus}</strong></p>}
            <form
              className="form-stack"
              style={{ marginTop: '0.55rem' }}
              onSubmit={e => {
                const d = values(e);
                api<VoteData>(base + '/votes', 'POST', d).then(setVotes).catch(fail);
              }}
            >
              <select name="vote">
                <option value="Favorable">{t.fav}</option>
                <option value="Réservé">{t.res}</option>
                <option value="Défavorable">{t.defav}</option>
              </select>
              <input name="comment" placeholder={t.commentLabel} />
              <button className="btn btn-navy btn-sm">{t.save}</button>
            </form>
          </div>
        </div>
      </div>
    </Modal>
  );
}

type Sheet = { deadline: string; submitted_at: string | null; questions: { question: string; choices: string[] }[] };

export function TestPage({ token, lang }: { token: string; lang: Lang }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const [sheet, setSheet] = useState<Sheet>();
  const [message, setMessage] = useState('');
  const [isError, setIsError] = useState(false);

  const fail = (e: Error) => { setIsError(true); setMessage(e.message); };
  const start = () => api<Sheet>('/tests/start', 'POST', { token }).then(setSheet).catch(fail);

  return (
    <div className="page-container">
      <div className="surface-card">
        <div className="surface-card-header">
          <h2>{t.testTitle}</h2>
          <p className="muted-sm">{t.testHint}</p>
        </div>
        {message && <InfoBanner tone={isError ? 'danger' : 'ok'}>{message}</InfoBanner>}
        {!sheet ? (
          <button type="button" className="btn" onClick={start}>{t.startTest}</button>
        ) : sheet.submitted_at ? (
          <InfoBanner tone="ok">{t.testSubmitted}</InfoBanner>
        ) : (
          <form
            className="form-stack"
            onSubmit={e => {
              const d = values(e);
              api('/tests/submit', 'POST', { token, answers: sheet.questions.map((_, i) => d['q' + i] ?? '') })
                .then(() => { setIsError(false); setMessage(t.testSaved); })
                .catch(fail);
            }}
          >
            <InfoBanner tone="warn">{t.testDeadline} <strong>{new Date(sheet.deadline).toLocaleTimeString(locale)}</strong></InfoBanner>
            {sheet.questions.map((q, i) => (
              <label key={i} className="field">
                {q.question}
                {q.choices.length ? (
                  <select name={'q' + i}>{q.choices.map(c => <option key={c}>{c}</option>)}</select>
                ) : (
                  <textarea name={'q' + i} rows={3} />
                )}
              </label>
            ))}
            <button className="btn">{t.submitTest}</button>
          </form>
        )}
      </div>
    </div>
  );
}

export function OfferPage({ token, lang }: { token: string; lang: Lang }) {
  const t = texts[lang];
  const [offer, setOffer] = useState<{ body: string; signature_status: string }>();
  const [message, setMessage] = useState('');

  const load = () => api<NonNullable<typeof offer>>('/job-offers/view', 'POST', { token }).then(setOffer).catch(e => setMessage((e as Error).message));
  useEffect(() => { load(); }, [token]);
  const decide = (accept: boolean) => api('/job-offers/decide', 'POST', { token, accept }).then(load).catch(e => setMessage((e as Error).message));

  return (
    <div className="page-container">
      <div className="surface-card">
        <div className="surface-card-header">
          <h2>{t.jobOfferTitle}</h2>
          <p className="muted-sm">{t.jobOfferHint}</p>
        </div>
        {message && <InfoBanner tone="danger">{message}</InfoBanner>}
        {offer && (
          <>
            <div className="email-preview" style={{ marginBottom: '1rem' }}>{offer.body}</div>
            {offer.signature_status === 'à envoyer' ? (
              <div className="form-actions">
                <button type="button" className="btn" onClick={() => decide(true)}>{t.acceptOffer}</button>
                <button type="button" className="btn-danger-outline" onClick={() => decide(false)}>{t.declineOffer}</button>
              </div>
            ) : (
              <p>{t.offerStatus} <StatusBadge status={offer.signature_status} lang={lang} /></p>
            )}
          </>
        )}
      </div>
    </div>
  );
}
