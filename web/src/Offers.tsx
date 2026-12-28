import { FormEvent, useEffect, useState } from 'react';
import { api } from './api';
import { Icon, InfoBanner, Modal, StatusBadge } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

type Managed = {
  id: number;
  title: string;
  status: string;
  closes_on?: string | null;
  salary_min?: number | null;
  salary_max?: number | null;
  currency?: string | null;
  budget_approved_at?: string | null;
  auto_advance_score?: number | null;
};

export default function Offers({
  changed,
  lang,
  role
}: {
  changed: () => void;
  lang: Lang;
  role: string;
}) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const canCreate = role === 'recruteur' || role === 'admin';
  const canApprove = role === 'manager' || role === 'admin';

  const [offers, setOffers] = useState<Managed[]>([]);
  const [error, setError] = useState('');
  const [ok, setOk] = useState('');
  const [showCreate, setShowCreate] = useState(false);
  const [ruleOffer, setRuleOffer] = useState<Managed | null>(null);
  const [ruleScore, setRuleScore] = useState('');
  const [questionsOffer, setQuestionsOffer] = useState<Managed | null>(null);
  const [questionsText, setQuestionsText] = useState('');

  const load = async () => {
    try {
      setError('');
      setOffers(await api<Managed[]>('/offers/manage'));
    } catch (e) {
      setError((e as Error).message);
    }
  };

  useEffect(() => { load(); }, []);

  const run = async (work: Promise<unknown>, successMsg?: string) => {
    try {
      setError('');
      setOk('');
      await work;
      await load();
      changed();
      if (successMsg) setOk(successMsg);
    } catch (e) {
      setError((e as Error).message);
    }
  };

  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const raw = Object.fromEntries(new FormData(form)) as Record<string, string>;
    const payload = { ...raw };
    if (payload.cost_mad) {
      payload.cost_cents = String(Math.round(Number(payload.cost_mad) * 100));
      delete payload.cost_mad;
    }
    run(api('/offers', 'POST', payload).then(() => { form.reset(); setShowCreate(false); }));
  }

  return (
    <div>
      <div className="workspace-header">
        <div>
          <h2>{t.offersTitle}</h2>
          <p className="muted-sm">{t.offersHint}</p>
        </div>
        {canCreate && (
          <button type="button" className="btn" onClick={() => setShowCreate(true)}>
            <Icon name="plus" /> {t.newOfferTitle}
          </button>
        )}
      </div>

      {!canApprove && <InfoBanner tone="info">{t.offerManagerOnly}</InfoBanner>}
      {error && <InfoBanner tone="danger">{error}</InfoBanner>}
      {ok && <InfoBanner tone="ok">{ok}</InfoBanner>}

      {offers.length === 0 ? (
        <div className="panel-card" style={{ textAlign: 'center', padding: '2rem' }}>
          <p className="muted-sm">{t.noOffersYet}</p>
        </div>
      ) : (
        offers.map(o => (
          <div className="offer-row-card" key={o.id}>
            <div className="offer-row-info">
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem', flexWrap: 'wrap' }}>
                <span className="offer-row-title">{o.title}</span>
                <StatusBadge status={o.status} lang={lang} />
                {o.budget_approved_at && <span className="badge badge-ok">{t.budgetApprovedBadge}</span>}
                {o.auto_advance_score !== null && o.auto_advance_score !== undefined && (
                  <span className="badge badge-teal">{t.autoRuleBadge} {o.auto_advance_score}</span>
                )}
              </div>
              <div className="muted-sm" style={{ margin: 0 }}>
                {o.salary_max ? `${o.salary_min ? `${o.salary_min.toLocaleString(locale)} – ` : ''}${o.salary_max.toLocaleString(locale)} ${o.currency ?? 'MAD'}` : ''}
                {o.closes_on ? ` · ${t.deadline} ${new Date(o.closes_on).toLocaleDateString(locale)}` : ''}
              </div>
            </div>

            <div className="offer-row-actions">
              {o.status !== 'archivée' && (
                <button type="button" className="btn btn-navy btn-sm" onClick={() => run(api(`/offers/${o.id}`, 'PATCH', {}))}>
                  {t.nextStepBtn}
                </button>
              )}
              {canApprove && ['brouillon', 'à valider'].includes(o.status) && !o.budget_approved_at && (
                <button type="button" className="btn-outline btn-sm" onClick={() => run(api(`/offers/${o.id}/budget-approve`, 'PUT', {}))}>
                  {t.approveBudgetBtn}
                </button>
              )}
              {canCreate && (
                <>
                  <button type="button" className="btn-outline btn-sm" onClick={() => run(api(`/offers/${o.id}/duplicate`, 'POST'))}>
                    {t.duplicateBtn}
                  </button>
                  <button
                    type="button"
                    className="btn-outline btn-sm"
                    onClick={() => { setRuleOffer(o); setRuleScore(o.auto_advance_score != null ? String(o.auto_advance_score) : ''); }}
                  >
                    {t.ruleBtn}
                  </button>
                  <button
                    type="button"
                    className="btn-outline btn-sm"
                    onClick={() => {
                      setQuestionsOffer(o);
                      api<string[]>(`/offers/${o.id}/questions`)
                        .then(list => setQuestionsText(list.join('\n')))
                        .catch(() => setQuestionsText(''));
                    }}
                  >
                    {t.questionsBtn}
                  </button>
                </>
              )}
              {canApprove && o.status === 'close' && (
                <button type="button" className="btn btn-sm" onClick={() => run(api(`/offers/${o.id}/republish`, 'POST'))}>
                  {t.republishBtn}
                </button>
              )}
            </div>
          </div>
        ))
      )}

      {showCreate && (
        <Modal title={t.newOfferTitle} hint={t.offersHint} onClose={() => setShowCreate(false)} wide>
          <form className="form-stack" onSubmit={create}>
            <div className="form-grid">
              <label className="field">{t.offerFieldTitle}<input name="title" required /></label>
              <label className="field">{t.offerFieldLocation}<input name="location" required /></label>
              <label className="field">{t.offerFieldContract}<input name="contract" defaultValue="CDI" required /></label>
              <label className="field">{t.offerFieldDept}<input name="department" /></label>
              <label className="field">{t.offerFieldRemote}
                <select name="remote_policy" defaultValue="sur site">
                  <option value="sur site">Sur site</option>
                  <option value="hybride">Hybride</option>
                  <option value="full remote">Full remote</option>
                </select>
              </label>
              <label className="field">{t.offerFieldCloses}<input name="closes_on" type="date" /></label>
              <label className="field">{t.offerFieldYears}<input name="min_years" type="number" min={0} max={40} /></label>
              <label className="field">{t.offerFieldSalaryMin}<input name="salary_min" type="number" min={0} /></label>
              <label className="field">{t.offerFieldSalaryMax}<input name="salary_max" type="number" min={0} /></label>
              <label className="field">{t.offerFieldCost}<input name="cost_mad" type="number" min={0} /></label>
            </div>
            <label className="field">{t.offerFieldDesc}<textarea name="description" rows={3} required /></label>
            <div className="form-grid">
              <label className="field">{t.offerFieldSkills}<input name="skills" placeholder="javascript, react, sql" /></label>
              <label className="field">{t.offerFieldRequired}<input name="required" placeholder="javascript" /></label>
            </div>
            <label className="field">{t.offerFieldStages}<input name="stages" placeholder="Tri, Entretien RH, Test, Offre, Embauche" /></label>
            <div className="form-actions">
              <button className="btn">{t.createDraftBtn}</button>
              <button type="button" className="btn-outline" onClick={() => setShowCreate(false)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}

      {ruleOffer && (
        <Modal title={`${t.ruleModalTitle} — ${ruleOffer.title}`} hint={t.ruleModalHint} onClose={() => setRuleOffer(null)}>
          <form
            className="form-stack"
            onSubmit={e => {
              e.preventDefault();
              const val = ruleScore.trim() ? Number(ruleScore) : null;
              run(api(`/offers/${ruleOffer.id}/rule`, 'PUT', { score: val }).then(() => setRuleOffer(null)));
            }}
          >
            <label className="field">
              {t.autoRuleBadge} (0–100)
              <input type="number" min={0} max={100} value={ruleScore} onChange={e => setRuleScore(e.target.value)} />
            </label>
            <div className="form-actions">
              <button className="btn">{t.save}</button>
              <button type="button" className="btn-outline" onClick={() => run(api(`/offers/${ruleOffer.id}/rule`, 'PUT', { score: null }).then(() => setRuleOffer(null)))}>
                {t.disableRuleBtn}
              </button>
              <button type="button" className="btn-outline" onClick={() => setRuleOffer(null)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}

      {questionsOffer && (
        <Modal title={`${t.questionsModalTitle} — ${questionsOffer.title}`} hint={t.questionsModalHint} onClose={() => setQuestionsOffer(null)}>
          <form
            className="form-stack"
            onSubmit={e => {
              e.preventDefault();
              const questions = questionsText.split('\n').map(q => q.trim()).filter(Boolean);
              run(api(`/offers/${questionsOffer.id}/questions`, 'POST', { questions }).then(() => setQuestionsOffer(null)));
            }}
          >
            <label className="field">
              {t.screeningQuestions}
              <textarea rows={5} value={questionsText} onChange={e => setQuestionsText(e.target.value)} />
            </label>
            <div className="form-actions">
              <button className="btn">{t.save}</button>
              <button type="button" className="btn-outline" onClick={() => setQuestionsOffer(null)}>{t.cancel}</button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}
