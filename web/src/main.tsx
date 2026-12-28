import { StrictMode, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import Careers from './Careers';
import { Appointment } from './Interviews';
import { TestPage, OfferPage } from './Assessment';
import { Consent, Tracking } from './Talents';
import { texts, Lang } from './i18n';
import Recruiter from './Recruiter';
import './style.css';

function App() {
  const [hash, setHash] = useState(location.hash);
  const [lang, setLang] = useState<Lang>((localStorage.getItem('lang') as Lang) || 'fr');
  const t = texts[lang] ?? texts.fr;

  useEffect(() => {
    document.documentElement.lang = lang;
    document.documentElement.dir = lang === 'ar' ? 'rtl' : 'ltr';
    localStorage.setItem('lang', lang);
  }, [lang]);

  useEffect(() => {
    const update = () => setHash(location.hash);
    addEventListener('hashchange', update);
    return () => removeEventListener('hashchange', update);
  }, []);

  const isRecruiter = hash === '#espace';

  return (
    <>
      <header className="site-header">
        <div className="header-main">
          <a href="#" className="brand-link">
            
            <div className="brand-text">
              <span className="brand-name">Talent<span>Hub</span></span>
              <span className="brand-sub">{t.brandTag}</span>
            </div>
          </a>
          <nav className="header-nav" aria-label="Navigation">
            <a href="#" className={`nav-link ${!isRecruiter ? 'active' : ''}`}>{t.offers}</a>
            <a href="#espace" className={`nav-link ${isRecruiter ? 'active' : ''}`}>{t.recruiter}</a>
            <div className="lang-switch" role="group" aria-label={t.language}>
              {(['fr', 'ar', 'en'] as Lang[]).map(code => (
                <button
                  key={code}
                  type="button"
                  className={`lang-btn ${lang === code ? 'active' : ''}`}
                  onClick={() => setLang(code)}
                >
                  {code === 'fr' ? 'FR' : code === 'ar' ? 'عربي' : 'EN'}
                </button>
              ))}
            </div>
          </nav>
        </div>
        {!isRecruiter && (
          <div className="header-ribbon">
            <div className="header-ribbon-inner">
              <span className="ribbon-tag">{t.heroSubtitle}</span>
              <div className="ribbon-links">
                <a href="#espace">{t.signIn}</a>
                <a href="#espace">{t.publishOfferCta}</a>
              </div>
            </div>
          </div>
        )}
      </header>

      <main>
        {hash.startsWith('#partage/') ? (
          <Consent token={hash.slice(9)} lang={lang} />
        ) : hash.startsWith('#suivi/') ? (
          <Tracking token={hash.slice(7)} lang={lang} />
        ) : hash.startsWith('#test/') ? (
          <TestPage token={hash.slice(6)} lang={lang} />
        ) : hash.startsWith('#offre/') ? (
          <OfferPage token={hash.slice(7)} lang={lang} />
        ) : hash.startsWith('#rdv/') ? (
          <Appointment token={hash.slice(5)} lang={lang} />
        ) : isRecruiter ? (
          <Recruiter lang={lang} />
        ) : (
          <Careers lang={lang} />
        )}
      </main>
    </>
  );
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>
);
