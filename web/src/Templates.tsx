import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { InfoBanner, StatusBadge } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

type Template = { name: string; subject: string; body: string };
type Meta = {
  company: { name: string; email_domain: string; dkim_verified: boolean };
  recent_messages: { id: number; recipient: string; delivery_status: string; created_at: string; rendered: string; candidate_name: string }[];
};

const VARIABLES = ['{{nom}}', '{{offre}}', '{{entreprise}}', '{{lien}}'];

const DEFAULTS: Template[] = [
  { name: 'reception', subject: 'Candidature reçue : {{offre}}', body: 'Bonjour {{nom}},\n\nNous avons bien reçu votre candidature chez {{entreprise}}.\nVous pouvez suivre son avancement ici : {{lien}}' },
  { name: 'refus', subject: 'Votre candidature : {{offre}}', body: 'Bonjour {{nom}},\n\nNous ne donnons pas suite à votre candidature pour le poste {{offre}} chez {{entreprise}}. Merci de votre intérêt et bonne continuation.' },
  { name: 'entretien', subject: 'Invitation à un entretien : {{offre}}', body: 'Bonjour {{nom}},\n\nNous souhaitons vous rencontrer pour le poste {{offre}}. Choisissez votre créneau ici : {{lien}}' },
  { name: 'test', subject: 'Invitation à un test technique : {{offre}}', body: 'Bonjour {{nom}},\n\nMerci de compléter votre évaluation en ligne pour le poste {{offre}} : {{lien}}' },
  { name: 'promesse', subject: 'Promesse d’embauche : {{offre}}', body: 'Bonjour {{nom}},\n\nNous sommes ravis de vous transmettre une proposition pour {{offre}}. Consultez et répondez ici : {{lien}}' },
  { name: 'partage', subject: 'Demande d’accord de partage de profil', body: 'Bonjour {{nom}},\n\nSouhaitez-vous autoriser le partage de votre profil avec notre entreprise cliente ? Gérez votre consentement ici : {{lien}}' }
];

export default function Templates({ lang, role }: { lang: Lang; role: string }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const canEdit = role === 'recruteur' || role === 'admin';
  const [items, setItems] = useState<Template[]>(DEFAULTS);
  const [active, setActive] = useState<string>('reception');
  const [subject, setSubject] = useState('');
  const [body, setBody] = useState('');
  const [meta, setMeta] = useState<Meta>();
  const [message, setMessage] = useState('');
  const [isError, setIsError] = useState(false);

  const labelFor = (name: string) => {
    switch (name) {
      case 'reception': return t.tplReception;
      case 'refus': return t.tplRefus;
      case 'entretien': return t.tplEntretien;
      case 'test': return t.tplTest;
      case 'promesse': return t.tplPromesse;
      case 'partage': return t.tplPartage;
      default: return name;
    }
  };

  useEffect(() => {
    api<Template[]>('/templates')
      .then(saved => {
        const merged = DEFAULTS.map(d => saved.find(s => s.name === d.name) ?? d);
        setItems(merged);
        const current = merged.find(m => m.name === active) ?? merged[0];
        setSubject(current.subject);
        setBody(current.body);
      })
      .catch(e => { setIsError(true); setMessage((e as Error).message); });
    api<Meta>('/templates/meta').then(setMeta).catch(() => {});
  }, []);

  function selectTemplate(name: string) {
    setActive(name);
    setMessage('');
    const found = items.find(i => i.name === name);
    if (found) {
      setSubject(found.subject);
      setBody(found.body);
    }
  }

  function insertVar(v: string) {
    setBody(prev => `${prev}${prev.endsWith(' ') || prev.length === 0 ? '' : ' '}${v}`);
  }

  function save(e: FormEvent) {
    e.preventDefault();
    setMessage('');
    setIsError(false);
    api('/templates/' + active, 'PUT', { subject, body })
      .then(() => {
        setItems(prev => prev.map(i => i.name === active ? { ...i, subject, body } : i));
        setMessage(t.tplSaved);
      })
      .catch(err => { setIsError(true); setMessage((err as Error).message); });
  }

  const renderSample = (txt: string) =>
    txt
      .replace(/\{\{nom\}\}/g, 'Salma Benali')
      .replace(/\{\{offre\}\}/g, 'Développeur full-stack')
      .replace(/\{\{entreprise\}\}/g, meta?.company.name || 'Atlas Digital')
      .replace(/\{\{lien\}\}/g, 'https://talenthub.test/#suivi/demo');

  return (
    <div>
      <div className="workspace-header">
        <div>
          <h2>{t.templatesTitle}</h2>
          <p className="muted-sm">{t.templatesHint}</p>
        </div>
      </div>

      <InfoBanner tone="info">
        <div>
          <strong>{t.templatesSpecTitle}</strong>
          <div style={{ marginTop: '0.2rem' }}>{t.templatesSpecBody}</div>
        </div>
      </InfoBanner>

      {meta && (
        <div className="panel-card" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
          <div>
            <strong>{t.tplDomainLabel}</strong>{' '}
            <span>{meta.company.email_domain ? `recrutement@${meta.company.email_domain}` : t.tplDomainDefault}</span>
          </div>
          <span className={`badge ${meta.company.dkim_verified ? 'badge-ok' : 'badge-warn'}`}>
            {meta.company.dkim_verified ? t.tplDkimOk : t.tplDkimPending}
          </span>
        </div>
      )}

      {!canEdit && <InfoBanner tone="warn">{t.tplReadOnlyManager}</InfoBanner>}
      {message && <InfoBanner tone={isError ? 'danger' : 'ok'}>{message}</InfoBanner>}

      <div className="tpl-layout">
        <div>
          {items.map(item => (
            <button
              key={item.name}
              type="button"
              className={`tpl-list-item ${active === item.name ? 'active' : ''}`}
              onClick={() => selectTemplate(item.name)}
            >
              <strong style={{ fontSize: '0.88rem', color: 'var(--navy-deep)' }}>{labelFor(item.name)}</strong>
              <span className="muted-sm" style={{ margin: 0, fontSize: '0.74rem' }}>{item.name}</span>
            </button>
          ))}
        </div>

        <div className="panel-card">
          <h3>{labelFor(active)}</h3>
          <form className="form-stack" style={{ marginTop: '0.85rem' }} onSubmit={save}>
            <label className="field">
              {t.tplSubject}
              <input value={subject} onChange={e => setSubject(e.target.value)} disabled={!canEdit} required />
            </label>

            <div>
              <div className="muted-sm" style={{ margin: 0 }}>{t.tplVarsHint}</div>
              <div className="chip-row">
                {VARIABLES.map(v => (
                  <button key={v} type="button" className="var-chip" disabled={!canEdit} onClick={() => insertVar(v)}>
                    {v}
                  </button>
                ))}
              </div>
            </div>

            <label className="field">
              {t.tplBody}
              <textarea rows={6} value={body} onChange={e => setBody(e.target.value)} disabled={!canEdit} required />
            </label>

            {canEdit && (
              <div className="form-actions">
                <button className="btn">{t.save}</button>
              </div>
            )}
          </form>

          <div style={{ marginTop: '1.25rem' }}>
            <h4 style={{ fontSize: '0.88rem', marginBottom: '0.45rem' }}>{t.tplPreviewTitle}</h4>
            <div className="email-preview">
              <strong>{renderSample(subject)}</strong>
              {'\n\n'}
              {renderSample(body)}
            </div>
          </div>
        </div>
      </div>

      {meta && meta.recent_messages.length > 0 && (
        <div className="panel-card" style={{ marginTop: '1.15rem' }}>
          <h3>{t.tplRecentHistory}</h3>
          <div className="table-scroll" style={{ marginTop: '0.6rem' }}>
            <table>
              <thead>
                <tr>
                  <th>{t.colCandidate}</th>
                  <th>{t.email}</th>
                  <th>{t.offerStatus}</th>
                  <th>Date</th>
                </tr>
              </thead>
              <tbody>
                {meta.recent_messages.map(m => (
                  <tr key={m.id}>
                    <td>{m.candidate_name}</td>
                    <td>{m.recipient}</td>
                    <td><StatusBadge status={m.delivery_status} lang={lang} /></td>
                    <td>{new Date(m.created_at).toLocaleString(locale)}</td>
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
