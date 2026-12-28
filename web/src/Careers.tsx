import { FormEvent, useEffect, useMemo, useState } from 'react';
import { api, Offer } from './api';
import { Icon, InfoBanner } from './components';
import { LANG_LOCALE, Lang, texts } from './i18n';

const fields = [
  ['name', 'text'],
  ['email', 'email'],
  ['phone', 'tel'],
  ['city', 'text'],
  ['years', 'number'],
  ['skills', 'text']
] as const;

export default function Careers({ lang }: { lang: Lang }) {
  const t = texts[lang];
  const locale = LANG_LOCALE[lang];
  const [offers, setOffers] = useState<Offer[]>([]);
  const [selected, setSelected] = useState<Offer | null>(null);
  const [searchInput, setSearchInput] = useState('');
  const [query, setQuery] = useState('');
  const [cityFilter, setCityFilter] = useState('');
  const [contractFilter, setContractFilter] = useState('');
  const [message, setMessage] = useState('');
  const [isSuccess, setIsSuccess] = useState(false);
  const [sentLink, setSentLink] = useState('');
  const [potentialDup, setPotentialDup] = useState(false);
  const [copied, setCopied] = useState(false);
  const [cv, setCv] = useState('');
  const [importSource, setImportSource] = useState('');
  const [questions, setQuestions] = useState<string[]>([]);

  useEffect(() => {
    api<Offer[]>('/offers')
      .then(setOffers)
      .catch(e => { setIsSuccess(false); setMessage((e as Error).message); });
  }, []);

  useEffect(() => {
    setCv('');
    setImportSource('');
    setQuestions([]);
    setCopied(false);
    if (selected) {
      api<string[]>(`/offers/${selected.id}/questions`)
        .then(setQuestions)
        .catch(e => { setIsSuccess(false); setMessage((e as Error).message); });
    }
  }, [selected]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return offers.filter(o => {
      if (cityFilter && o.location !== cityFilter) return false;
      if (contractFilter && o.contract !== contractFilter) return false;
      if (!q) return true;
      const hay = `${o.title} ${o.description ?? ''} ${o.location} ${o.contract} ${o.company_name ?? ''} ${o.department ?? ''}`.toLowerCase();
      return hay.includes(q);
    });
  }, [offers, query, cityFilter, contractFilter]);

  const facets = useMemo(() => {
    const count = (vals: (string | null | undefined)[]) => {
      const m = new Map<string, number>();
      for (const v of vals) {
        const clean = (v ?? '').trim();
        if (clean) m.set(clean, (m.get(clean) ?? 0) + 1);
      }
      return [...m.entries()].sort((a, b) => b[1] - a[1]).slice(0, 6);
    };
    return {
      cities: count(offers.map(o => o.location)),
      contracts: count(offers.map(o => o.contract)),
      departments: count(offers.map(o => o.department || o.remote_policy))
    };
  }, [offers]);

  const clearFilters = () => {
    setSearchInput('');
    setQuery('');
    setCityFilter('');
    setContractFilter('');
  };

  async function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = Object.fromEntries(new FormData(event.currentTarget));
    try {
      const sent = await api<{ token: string; potential_duplicate?: boolean }>(`/offers/${selected!.id}/applications`, 'POST', {
        ...data,
        consent: data.consent === 'on',
        cv_file: cv,
        profile_import_source: importSource,
        answers: questions.map((_, i) => data['q' + i]),
        source: new URLSearchParams(location.search).get('source') ?? ''
      });
      const link = `${location.origin}/#suivi/${sent.token}`;
      setSelected(null);
      setIsSuccess(true);
      setSentLink(link);
      setPotentialDup(Boolean(sent.potential_duplicate));
      setMessage(t.sent);
      window.scrollTo({ top: 0, behavior: 'smooth' });
    } catch (e) {
      setIsSuccess(false);
      setSentLink('');
      setMessage((e as Error).message);
    }
  }

  function readFile(input: HTMLInputElement) {
    const file = input.files?.[0];
    const form = input.form!;
    if (!file) return;
    const reader = new FileReader();
    reader.onload = async () => {
      const base64 = String(reader.result).split(',')[1];
      setCv(base64);
      setIsSuccess(false);
      setMessage(t.reading);
      try {
        const found = await api<Record<string, unknown>>('/cv/parse', 'POST', { file: base64 });
        for (const [name] of fields) {
          const target = form.elements.namedItem(name) as HTMLInputElement | null;
          if (target && found[name]) target.value = String(found[name]);
        }
        const salaryInput = form.elements.namedItem('salary') as HTMLInputElement | null;
        if (salaryInput && found.salary) salaryInput.value = String(found.salary);
        const levelInput = form.elements.namedItem('level') as HTMLSelectElement | null;
        if (levelInput && found.level) levelInput.value = String(found.level);
        setIsSuccess(true);
        setMessage(t.check);
      } catch (e) {
        setIsSuccess(false);
        setMessage((e as Error).message);
      }
    };
    reader.readAsDataURL(file);
  }

  function importJsonProfile(input: HTMLInputElement) {
    const file = input.files?.[0];
    const form = input.form!;
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      try {
        const parsed = JSON.parse(String(reader.result)) as Record<string, unknown>;
        for (const [name] of fields) {
          const target = form.elements.namedItem(name) as HTMLInputElement | null;
          if (target && parsed[name]) target.value = String(parsed[name]);
        }
        setImportSource('json');
        setIsSuccess(true);
        setMessage(t.check);
      } catch {
        setIsSuccess(false);
        setMessage(t.invalidJson);
      }
    };
    reader.readAsText(file);
  }

  if (selected) {
    return (
      <div className="page-container">
        <div className="surface-card">
          <div className="surface-card-header">
            <button type="button" className="btn-outline btn-sm" onClick={() => { setSelected(null); setMessage(''); }}>
              {t.backToOffers}
            </button>
            <h2 style={{ marginTop: '0.85rem' }}>{t.applyFor} {selected.title}</h2>
            <p className="muted-sm">
              {selected.company_name ? <strong>{selected.company_name} · </strong> : null}
              {selected.location} · {selected.contract}
              {selected.salary_max ? ` · ${t.salaryUpTo} ${selected.salary_max.toLocaleString(locale)} ${selected.currency ?? 'MAD'}` : ''}
            </p>
          </div>

          <InfoBanner tone="info">{t.applyHint}</InfoBanner>
          {message && <InfoBanner tone={isSuccess ? 'ok' : 'danger'}>{message}</InfoBanner>}

          <form className="form-stack" onSubmit={apply} aria-label={selected.title}>
            <div className="form-grid">
              <label className="field">
                {t.cv}
                <input type="file" accept=".pdf,.docx,.png,.jpg,.jpeg" onChange={e => readFile(e.target)} />
              </label>
              <label className="field">
                {t.importProfile}
                <input type="file" accept=".json,application/json" onChange={e => importJsonProfile(e.target)} />
              </label>
            </div>

            <div className="form-grid">
              {fields.map(([name, type]) => (
                <label key={name} className="field">
                  {t[name]}
                  <input name={name} type={type} required />
                </label>
              ))}
              <label className="field">
                {t.salary}
                <input name="salary" type="number" min={0} />
              </label>
              <label className="field">
                {t.availability}
                <select name="availability" defaultValue="immediate">
                  <option value="immediate">{t.availImmediate}</option>
                  <option value="1_mois">{t.avail1Month}</option>
                  <option value="3_mois">{t.avail3Months}</option>
                </select>
              </label>
              <label className="field">
                {t.level}
                <select name="level" defaultValue="confirme">
                  <option value="junior">{t.levelJunior}</option>
                  <option value="confirme">{t.levelMid}</option>
                  <option value="senior">{t.levelSenior}</option>
                </select>
              </label>
            </div>

            <label className="field">
              {t.coverLetter}
              <textarea name="cover_letter" maxLength={10000} rows={4} />
            </label>

            {questions.length > 0 && (
              <div className="panel-card" style={{ marginBottom: 0 }}>
                <h3>{t.screeningQuestions}</h3>
                <div className="form-stack" style={{ marginTop: '0.65rem' }}>
                  {questions.map((q, i) => (
                    <label key={q} className="field">
                      {q}
                      <input name={'q' + i} maxLength={500} required />
                    </label>
                  ))}
                </div>
              </div>
            )}

            <label className="check-row">
              <input name="consent" type="checkbox" required />
              <span>{t.consent}</span>
            </label>

            <div className="form-actions">
              <button className="btn">{t.send}</button>
              <button type="button" className="btn-outline" onClick={() => setSelected(null)}>{t.cancel}</button>
            </div>
          </form>
        </div>
      </div>
    );
  }

  return (
    <>
      <section className="hero-section">
        <div className="hero-inner">
          <div className="hero-cta-row">
            <button
              type="button"
              className="hero-pill-btn"
              onClick={() => {
                if (offers.length > 0) { setMessage(''); setSelected(offers[0]); }
              }}
            >
              <Icon name="note" /> {t.uploadCvCta}
            </button>
            <a href="#espace" className="hero-pill-btn">
              <Icon name="briefcase" /> {t.publishOfferCta}
            </a>
          </div>

          <div className="hero-search-box">
            <h1>
              {t.heroHeadline} {offers.length} {offers.length > 1 ? t.heroOpenPositionsPlural : t.heroOpenPositions}
            </h1>
            <p className="hero-search-sub">{t.heroSubtitle}</p>
            <form
              className="hero-search-form"
              onSubmit={e => { e.preventDefault(); setQuery(searchInput); document.getElementById('latest-jobs')?.scrollIntoView({ behavior: 'smooth' }); }}
            >
              <input
                className="hero-search-input"
                type="search"
                aria-label={t.searchPlaceholder}
                placeholder={t.searchPlaceholder}
                value={searchInput}
                onChange={e => setSearchInput(e.target.value)}
              />
              <button className="hero-search-submit" type="submit">
                <Icon name="search" /> {t.searchBtn}
              </button>
            </form>
          </div>
        </div>
      </section>

      <section className="section-band section-band-cool" id="latest-jobs">
        <div className="section-inner">
          {message && (
            <InfoBanner tone={isSuccess ? 'ok' : 'danger'}>
              <div style={{ width: '100%' }}>
                <div><strong>{message}</strong></div>
                {sentLink && (
                  <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.6rem', alignItems: 'center', marginTop: '0.45rem' }}>
                    <a href={sentLink} className="mono-link">{sentLink}</a>
                    <button
                      type="button"
                      className="btn-outline btn-sm"
                      onClick={() => { navigator.clipboard?.writeText(sentLink); setCopied(true); }}
                    >
                      {copied ? t.linkCopied : t.copyLink}
                    </button>
                  </div>
                )}
                {potentialDup && <p style={{ margin: '0.4rem 0 0', fontSize: '0.82rem' }}>{t.potentialDupNotice}</p>}
              </div>
            </InfoBanner>
          )}

          <h2 className="section-heading">{t.latestOffers}</h2>

          {(query || cityFilter || contractFilter) && (
            <div className="filter-active-bar">
              {query && <span className="badge badge-teal">{query}</span>}
              {cityFilter && <span className="badge badge-teal">{cityFilter}</span>}
              {contractFilter && <span className="badge badge-red">{contractFilter}</span>}
              <button type="button" className="btn-outline btn-sm" onClick={clearFilters}>{t.resetSearch}</button>
            </div>
          )}

          {filtered.length === 0 ? (
            <div className="panel-card" style={{ textAlign: 'center', padding: '2.5rem 1.5rem' }}>
              <h3>{t.noOffersFound}</h3>
              <p className="muted-sm">{t.noOffersHint}</p>
              <button type="button" className="btn" style={{ marginTop: '1rem' }} onClick={clearFilters}>{t.allOffersBtn}</button>
            </div>
          ) : (
            <div className="job-grid">
              {filtered.map(o => {
                const initials = (o.company_name || o.title).slice(0, 2).toUpperCase();
                const dateLabel = o.created_at ? new Date(o.created_at).toLocaleDateString(locale) : '';
                return (
                  <article className="job-card" key={o.id}>
                    <div className="job-card-top">
                      <div className="company-avatar" aria-hidden="true">
                        {o.company_name ? initials : <Icon name="building" />}
                      </div>
                      <div style={{ minWidth: 0 }}>
                        <h3 className="job-card-title">{o.title}</h3>
                        <div className="job-meta-line">
                          {dateLabel && <span>{dateLabel} | </span>}
                          <strong>{o.company_name || 'TalentHub'}</strong>
                        </div>
                      </div>
                    </div>

                    <p className="job-desc">{o.description}</p>

                    <div className="job-chips">
                      <span className="badge badge-teal">{o.contract}</span>
                      {o.remote_policy && <span className="badge badge-neutral">{o.remote_policy}</span>}
                      {o.min_years ? <span className="badge badge-neutral">{t.experienceMin} {o.min_years} {t.yearsShort}</span> : null}
                      {o.salary_max ? <span className="badge badge-ok">{t.salaryUpTo} {o.salary_max.toLocaleString(locale)} {o.currency ?? 'MAD'}</span> : null}
                    </div>

                    <div className="job-card-foot">
                      <span className="job-region">{t.locationPrefix} {o.location}</span>
                      <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() => { setMessage(''); setSentLink(''); setSelected(o); window.scrollTo({ top: 0, behavior: 'smooth' }); }}
                      >
                        {t.apply}
                      </button>
                    </div>
                  </article>
                );
              })}
            </div>
          )}
        </div>
      </section>

      <section className="section-band section-band-blush">
        <div className="section-inner">
          <h2 className="section-heading">{t.exploreTitle}</h2>
          <div className="explore-grid">
            <div className="explore-card">
              <h3>{t.exploreByCity}</h3>
              <ul className="explore-list">
                {facets.cities.map(([city, n]) => (
                  <li key={city}>
                    <button type="button" onClick={() => { setCityFilter(city); document.getElementById('latest-jobs')?.scrollIntoView({ behavior: 'smooth' }); }}>
                      <span>{city}</span><span className="explore-count">{n}</span>
                    </button>
                  </li>
                ))}
              </ul>
              <button type="button" className="btn-outline btn-sm" onClick={clearFilters}>{t.allOffersBtn}</button>
            </div>
            <div className="explore-card">
              <h3>{t.exploreByContract}</h3>
              <ul className="explore-list">
                {facets.contracts.map(([c, n]) => (
                  <li key={c}>
                    <button type="button" onClick={() => { setContractFilter(c); document.getElementById('latest-jobs')?.scrollIntoView({ behavior: 'smooth' }); }}>
                      <span>{c}</span><span className="explore-count">{n}</span>
                    </button>
                  </li>
                ))}
              </ul>
              <button type="button" className="btn-outline btn-sm" onClick={clearFilters}>{t.allOffersBtn}</button>
            </div>
            <div className="explore-card">
              <h3>{t.exploreByDepartment}</h3>
              <ul className="explore-list">
                {facets.departments.map(([d, n]) => (
                  <li key={d}>
                    <button type="button" onClick={() => { setQuery(d); setSearchInput(d); document.getElementById('latest-jobs')?.scrollIntoView({ behavior: 'smooth' }); }}>
                      <span>{d}</span><span className="explore-count">{n}</span>
                    </button>
                  </li>
                ))}
              </ul>
              <button type="button" className="btn-outline btn-sm" onClick={clearFilters}>{t.allOffersBtn}</button>
            </div>
          </div>
        </div>
      </section>

      <div className="cta-strip">
        <div className="cta-strip-inner">
          <p>{t.alertBarText}</p>
          <a href="#espace" className="btn-white">{t.alertBarBtn}</a>
        </div>
      </div>
      <footer className="site-footer">{t.footerCopy}</footer>
    </>
  );
}
