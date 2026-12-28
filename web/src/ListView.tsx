import { useState } from 'react';
import { api, Application, Stage } from './api';
import { InfoBanner, Modal, ScorePill } from './components';
import { Lang, REASONS_BY_LANG, texts, trStage } from './i18n';

export default function ListView({
  items,
  stages,
  reload,
  lang,
  canManage,
  onPlan,
  onNote,
  onEval,
  onAssess,
  onCv,
  onMessage,
  onExport
}: {
  items: Application[];
  stages: Stage[];
  reload: () => void;
  lang: Lang;
  canManage: boolean;
  onPlan: (id: number) => void;
  onNote: (id: number) => void;
  onEval: (id: number) => void;
  onAssess: (id: number) => void;
  onCv: (id: number) => void;
  onMessage: (id: number, name: string) => void;
  onExport: (candidateId: number) => void;
}) {
  const t = texts[lang];
  const reasons = REASONS_BY_LANG[lang];
  const [selected, setSelected] = useState<number[]>([]);
  const [offer, setOffer] = useState(0);
  const [minimum, setMinimum] = useState(0);
  const [sort, setSort] = useState<'total' | 'name'>('total');
  const [message, setMessage] = useState('');
  const [isError, setIsError] = useState(false);
  const [pendingRejectReason, setPendingRejectReason] = useState('');

  const offers = [...new Map(stages.map(s => [s.offer_id, s.title] as const))];
  const stageOf = (a: Application) => trStage(lang, stages.find(s => s.id === a.stage_id)?.label ?? '');
  const rows = items
    .filter(a => (!offer || a.offer_id === offer) && (a.total ?? 0) >= minimum)
    .sort((a, b) => sort === 'name' ? a.name.localeCompare(b.name) : (b.total ?? 0) - (a.total ?? 0));
  const targets = rows.filter(a => selected.includes(a.id));

  async function bulk(body: (a: Application) => object | null) {
    let done = 0;
    setIsError(false);
    setMessage('');
    for (const a of targets) {
      const change = body(a);
      if (!change) continue;
      try { await api(`/applications/${a.id}`, 'PATCH', change); done++; }
      catch (e) { setIsError(true); setMessage((e as Error).message); break; }
    }
    if (done > 0) setMessage(`${done} ${t.bulkUpdated}`);
    setSelected([]);
    reload();
  }

  return (
    <div className="table-card">
      <div className="table-toolbar">
        <select aria-label={t.colOffer} value={offer} onChange={e => setOffer(Number(e.target.value))}>
          <option value={0}>{t.allOffersFilter}</option>
          {offers.map(([id, title]) => <option key={id} value={id}>{title}</option>)}
        </select>
        <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', fontSize: '0.84rem', fontWeight: 600 }}>
          {t.minScoreFilter}
          <input type="number" min={0} max={100} value={minimum} onChange={e => setMinimum(Number(e.target.value))} style={{ width: 78 }} />
        </label>
        <select aria-label="Tri" value={sort} onChange={e => setSort(e.target.value as 'total' | 'name')}>
          <option value="total">{t.sortByScore}</option>
          <option value="name">{t.sortByName}</option>
        </select>

        {canManage && targets.length > 0 && (
          <>
            <span className="badge badge-teal">{targets.length} {t.selectedCount}</span>
            <select
              aria-label={t.moveSelection}
              value=""
              onChange={e => {
                const label = e.target.value;
                if (!label) return;
                bulk(a => {
                  const stage = stages.find(s => s.offer_id === a.offer_id && s.label === label);
                  return stage ? { stage_id: stage.id } : null;
                });
              }}
            >
              <option value="">{t.moveSelection}</option>
              {[...new Set(stages.map(s => s.label))].map(l => <option key={l} value={l}>{trStage(lang, l)}</option>)}
            </select>
            <select
              aria-label={t.rejectSelection}
              value=""
              onChange={e => { if (e.target.value) setPendingRejectReason(e.target.value); }}
            >
              <option value="">{t.rejectSelection}</option>
              {reasons.map(r => <option key={r.value} value={r.value}>{r.label}</option>)}
            </select>
          </>
        )}
      </div>

      {message && <div style={{ padding: '0.75rem 1rem 0' }}><InfoBanner tone={isError ? 'danger' : 'ok'}>{message}</InfoBanner></div>}

      <div className="table-scroll">
        <table>
          <thead>
            <tr>
              {canManage && (
                <th>
                  <input
                    type="checkbox"
                    aria-label="Tout sélectionner"
                    checked={rows.length > 0 && targets.length === rows.length}
                    onChange={e => setSelected(e.target.checked ? rows.map(a => a.id) : [])}
                  />
                </th>
              )}
              <th>{t.colCandidate}</th>
              <th>{t.colOffer}</th>
              <th>{t.colStage}</th>
              <th>{t.colScore}</th>
              <th>{t.colSource}</th>
              <th>{t.colAlerts}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {rows.map(a => (
              <tr key={a.id}>
                {canManage && (
                  <td>
                    <input
                      type="checkbox"
                      aria-label={a.name}
                      checked={selected.includes(a.id)}
                      onChange={e => setSelected(e.target.checked ? [...selected, a.id] : selected.filter(id => id !== a.id))}
                    />
                  </td>
                )}
                <td>
                  <strong>{a.name}</strong>
                  {a.city && <div className="muted-sm" style={{ margin: 0 }}>{a.city}</div>}
                </td>
                <td>{a.offer_title || stages.find(s => s.offer_id === a.offer_id)?.title}</td>
                <td><span className="badge badge-teal">{stageOf(a)}</span></td>
                <td><ScorePill score={a.total} label={t.notScored} /></td>
                <td>{a.source || '—'}</td>
                <td>
                  <div className="cand-flags">
                    {!!a.detail?.knockout.length && <span className="badge badge-danger">{t.knockoutWarn}</span>}
                    {a.potential_duplicate && <span className="badge badge-warn">{t.duplicateBadge}</span>}
                    {a.auto_advanced && <span className="badge badge-ok">{t.autoAdvancedBadge}</span>}
                  </div>
                </td>
                <td>
                  <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.3rem' }}>
                    <button type="button" className="btn-outline btn-sm" onClick={() => onCv(a.id)}>{t.openCv}</button>
                    <button type="button" className="btn-outline btn-sm" onClick={() => onEval(a.id)}>{t.evaluateBtn}</button>
                    <button type="button" className="btn-outline btn-sm" onClick={() => onNote(a.id)}>{t.notesBtn}</button>
                    {canManage && (
                      <>
                        <button type="button" className="btn-outline btn-sm" onClick={() => onPlan(a.id)}>{t.planInterview}</button>
                        <button type="button" className="btn-outline btn-sm" onClick={() => onMessage(a.id, a.name)}>{t.writeBtn}</button>
                        <button type="button" className="btn-outline btn-sm" onClick={() => onAssess(a.id)}>{t.testOfferBtn}</button>
                        <button type="button" className="btn-outline btn-sm" onClick={() => onExport(a.candidate_id)}>{t.exportData}</button>
                      </>
                    )}
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {pendingRejectReason && (
        <Modal title={t.rejectModalTitle} hint={t.rejectModalHint} onClose={() => setPendingRejectReason('')}>
          <p><strong>{targets.length} {t.selectedCount}</strong> — {reasons.find(r => r.value === pendingRejectReason)?.label ?? pendingRejectReason}</p>
          <div className="form-actions">
            <button
              type="button"
              className="btn"
              onClick={() => {
                const reason = pendingRejectReason;
                setPendingRejectReason('');
                bulk(() => ({ reject: true, reason }));
              }}
            >
              {t.confirmRejectBtn}
            </button>
            <button type="button" className="btn-outline" onClick={() => setPendingRejectReason('')}>{t.cancel}</button>
          </div>
        </Modal>
      )}
    </div>
  );
}
