import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner, Modal } from './components';
import { Lang, texts } from './i18n';

export { default as Dashboard } from './Indicators';

type Review = { email: string; recommendation: string; comment: string | null; scores: Record<string, number> };

export function Evaluation({ application, close, lang }: { application: number; close: () => void; lang: Lang }) {
  const t = texts[lang];
  const [reviews, setReviews] = useState<Review[]>([]);
  const [error, setError] = useState('');
  const [ok, setOk] = useState('');
  const path = `/applications/${application}/evaluations`;

  useEffect(() => {
    api<Review[]>(path).then(setReviews).catch(e => setError((e as Error).message));
  }, [path]);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError('');
    setOk('');
    api<Review[]>(path, 'POST', Object.fromEntries(new FormData(event.currentTarget)))
      .then(data => { setReviews(data); setOk(t.save + ' ✓'); })
      .catch(e => setError((e as Error).message));
  }

  return (
    <Modal title={t.evalTitle} hint={t.evalHint} onClose={close}>
      {error && <InfoBanner tone="danger">{error}</InfoBanner>}
      {ok && <InfoBanner tone="ok">{ok}</InfoBanner>}

      {reviews.length > 0 && (
        <div className="panel-card" style={{ background: '#f7fafc', marginBottom: '1rem' }}>
          {reviews.map(r => (
            <div key={r.email + r.recommendation} style={{ paddingBottom: '0.6rem', marginBottom: '0.6rem', borderBottom: '1px solid #e2e8f0' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <strong>{r.email}</strong>
                <span className={`badge ${r.recommendation === 'Favorable' ? 'badge-ok' : r.recommendation === 'Défavorable' ? 'badge-danger' : 'badge-warn'}`}>
                  {r.recommendation}
                </span>
              </div>
              <div className="muted-sm">
                {Object.entries(r.scores).filter(([k]) => k !== '_weighted_avg').map(([k, v]) => `${k}: ${v}/5`).join(' · ')}
              </div>
              {r.comment && <p style={{ margin: '0.3rem 0 0', fontSize: '0.85rem' }}>{r.comment}</p>}
            </div>
          ))}
        </div>
      )}

      <form className="form-stack" onSubmit={submit}>
        <div className="form-grid">
          {['technique', 'communication', 'motivation'].map(k => (
            <label className="field" key={k} style={{ textTransform: 'capitalize' }}>
              {k} (1–5)
              <input name={k} type="number" min="1" max="5" defaultValue={3} required />
            </label>
          ))}
        </div>
        <label className="field">
          {t.adviceLabel}
          <select name="recommendation">
            <option value="Favorable">{t.fav}</option>
            <option value="Réservé">{t.res}</option>
            <option value="Défavorable">{t.defav}</option>
          </select>
        </label>
        <label className="field">
          {t.commentLabel}
          <textarea name="comment" rows={3} />
        </label>
        <div className="form-actions">
          <button className="btn">{t.submitEvalBtn}</button>
          <button type="button" className="btn-outline" onClick={close}>{t.close}</button>
        </div>
      </form>
    </Modal>
  );
}
