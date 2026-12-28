-- TalentHub V2 : couverture complète du cahier des charges (RLS activé sur chaque table locataire)

-- 1. Colonnes ajoutées précédemment dans DataSeeder (migrées ici)
ALTER TABLE companies ADD COLUMN IF NOT EXISTS approval_required boolean NOT NULL DEFAULT true;
ALTER TABLE offers ADD COLUMN IF NOT EXISTS auto_advance_score int;

-- 2. A3 : Site carrière personnalisable, SEO, langues & E5 : abonnement/facturation & E1 : domaine e-mail
ALTER TABLE companies
  ADD COLUMN IF NOT EXISTS career_slug text UNIQUE,
  ADD COLUMN IF NOT EXISTS career_languages text[] NOT NULL DEFAULT ARRAY['fr','ar','en'],
  ADD COLUMN IF NOT EXISTS seo_title text,
  ADD COLUMN IF NOT EXISTS seo_description text,
  ADD COLUMN IF NOT EXISTS billing_email text,
  ADD COLUMN IF NOT EXISTS subscription_status text NOT NULL DEFAULT 'active' CHECK (subscription_status IN ('active','essai','suspendue','resiliee')),
  ADD COLUMN IF NOT EXISTS billing_cycle text NOT NULL DEFAULT 'mensuel' CHECK (billing_cycle IN ('mensuel','annuel')),
  ADD COLUMN IF NOT EXISTS monthly_price_cents int NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS trial_ends_at timestamptz,
  ADD COLUMN IF NOT EXISTS quota_alert_sent_at timestamptz,
  ADD COLUMN IF NOT EXISTS email_domain text,
  ADD COLUMN IF NOT EXISTS dkim_verified boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS active boolean NOT NULL DEFAULT true;

UPDATE companies SET career_slug = lower(regexp_replace(name, '[^a-zA-Z0-9]+', '-', 'g')) WHERE career_slug IS NULL;

-- 3. Rôle Administrateur du service (superadmin) + fuseau horaire utilisateur
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('recruteur','manager','admin','superadmin'));
ALTER TABLE users
  ADD COLUMN IF NOT EXISTS full_name text,
  ADD COLUMN IF NOT EXISTS timezone text NOT NULL DEFAULT 'Africa/Casablanca';

-- 4. A1/A2/A5 : Validation budgétaire distincte, archivage, coût par embauche
ALTER TABLE offers
  ADD COLUMN IF NOT EXISTS currency text NOT NULL DEFAULT 'MAD',
  ADD COLUMN IF NOT EXISTS remote_policy text DEFAULT 'sur site',
  ADD COLUMN IF NOT EXISTS department text,
  ADD COLUMN IF NOT EXISTS cost_cents int NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS budget_approved_by int,
  ADD COLUMN IF NOT EXISTS budget_approved_at timestamptz,
  ADD COLUMN IF NOT EXISTS archived_at timestamptz;

-- 5. B1/B4/C1/C5 : Profil candidat enrichi, recherche plein texte (tsvector + GIN), fusion réversible
ALTER TABLE candidates
  ADD COLUMN IF NOT EXISTS city text,
  ADD COLUMN IF NOT EXISTS availability text DEFAULT 'immediate',
  ADD COLUMN IF NOT EXISTS level text DEFAULT 'confirme',
  ADD COLUMN IF NOT EXISTS expected_salary int,
  ADD COLUMN IF NOT EXISTS experiences jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS educations jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS languages jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS merged_into int,
  ADD COLUMN IF NOT EXISTS merged_snapshot jsonb,
  ADD COLUMN IF NOT EXISTS search_vector tsvector;

CREATE INDEX IF NOT EXISTS idx_candidates_search_vector ON candidates USING GIN (search_vector);
CREATE INDEX IF NOT EXISTS idx_candidates_facets ON candidates (company_id, city, availability, level) WHERE anonymized_at IS NULL;

CREATE OR REPLACE FUNCTION candidates_search_vector_update() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  NEW.search_vector := to_tsvector('simple', concat_ws(' ',
    coalesce(NEW.name, ''),
    coalesce(NEW.city, ''),
    coalesce(NEW.level, ''),
    coalesce(NEW.availability, ''),
    array_to_string(coalesce(NEW.skills, ARRAY[]::text[]), ' '),
    array_to_string(coalesce(NEW.talent_tags, ARRAY[]::text[]), ' '),
    coalesce(NEW.experiences::text, ''),
    coalesce(NEW.educations::text, ''),
    coalesce(NEW.languages::text, '')
  ));
  RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_candidates_search_vector ON candidates;
CREATE TRIGGER trg_candidates_search_vector
  BEFORE INSERT OR UPDATE OF name, city, level, availability, skills, talent_tags, experiences, educations, languages
  ON candidates FOR EACH ROW EXECUTE FUNCTION candidates_search_vector_update();

-- 6. B1/B7/D6 : Lettre de motivation, import profil, salaire souhaité, doublon potentiel, décision collégiale
ALTER TABLE applications
  ADD COLUMN IF NOT EXISTS cover_letter text,
  ADD COLUMN IF NOT EXISTS expected_salary int,
  ADD COLUMN IF NOT EXISTS city text,
  ADD COLUMN IF NOT EXISTS availability text,
  ADD COLUMN IF NOT EXISTS level text,
  ADD COLUMN IF NOT EXISTS profile_import_source text,
  ADD COLUMN IF NOT EXISTS potential_duplicate boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS auto_advanced boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS offer_decision text NOT NULL DEFAULT 'en_attente' CHECK (offer_decision IN ('en_attente','approuvee','refusee'));

-- 7. E3 : Audit enrichi (immuable pour talenthub_app)
ALTER TABLE audit_log
  ADD COLUMN IF NOT EXISTS details jsonb,
  ADD COLUMN IF NOT EXISTS ip_address text;
CREATE INDEX IF NOT EXISTS idx_audit_log_company_created ON audit_log (company_id, created_at DESC);

-- 8. D1/D2/D3 : Fuseaux horaires, UID externe et gestion de conflits d'agendas
ALTER TABLE busy
  ADD COLUMN IF NOT EXISTS external_uid text,
  ADD COLUMN IF NOT EXISTS sequence_num int NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS source text NOT NULL DEFAULT 'ics';
ALTER TABLE interviews
  ADD COLUMN IF NOT EXISTS timezone text NOT NULL DEFAULT 'Africa/Casablanca',
  ADD COLUMN IF NOT EXISTS provider text NOT NULL DEFAULT 'externe',
  ADD COLUMN IF NOT EXISTS external_event_uid text;

-- 9. C2 : Référentiel global de compétences et synonymes + intitulés de poste
CREATE TABLE IF NOT EXISTS skills_dictionary (
  id int GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  canonical text NOT NULL UNIQUE,
  category text NOT NULL DEFAULT 'technique',
  synonyms text[] NOT NULL DEFAULT ARRAY[]::text[]
);

CREATE TABLE IF NOT EXISTS job_titles_dictionary (
  id int GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  canonical text NOT NULL UNIQUE,
  synonyms text[] NOT NULL DEFAULT ARRAY[]::text[]
);

INSERT INTO skills_dictionary (canonical, category, synonyms) VALUES
  ('javascript', 'langage', ARRAY['js','ecmascript','es6']),
  ('typescript', 'langage', ARRAY['ts']),
  ('react', 'frontend', ARRAY['reactjs','react.js']),
  ('vue', 'frontend', ARRAY['vuejs','vue.js']),
  ('angular', 'frontend', ARRAY['angularjs']),
  ('node', 'backend', ARRAY['nodejs','node.js']),
  ('java', 'backend', ARRAY['jdk','j2ee']),
  ('spring', 'backend', ARRAY['springboot','spring boot','spring-boot']),
  ('python', 'langage', ARRAY['py','django','fastapi','flask']),
  ('php', 'backend', ARRAY['laravel','symfony']),
  ('sql', 'data', ARRAY['plsql','tsql']),
  ('mysql', 'data', ARRAY['mariadb']),
  ('postgresql', 'data', ARRAY['postgres','psql']),
  ('mongodb', 'data', ARRAY['mongo']),
  ('redis', 'infra', ARRAY['valkey']),
  ('docker', 'devops', ARRAY['conteneur','containers']),
  ('kubernetes', 'devops', ARRAY['k8s']),
  ('aws', 'cloud', ARRAY['amazon web services','s3','ec2']),
  ('git', 'outils', ARRAY['github','gitlab']),
  ('ci/cd', 'devops', ARRAY['cicd','jenkins','github actions']),
  ('figma', 'design', ARRAY['ui/ux','ux']),
  ('agile', 'methode', ARRAY['scrum','kanban']),
  ('rest', 'architecture', ARRAY['api rest','restful'])
ON CONFLICT (canonical) DO NOTHING;

INSERT INTO job_titles_dictionary (canonical, synonyms) VALUES
  ('développeur full-stack', ARRAY['full stack','fullstack','développeur fullstack','ingénieur full-stack']),
  ('développeur backend', ARRAY['back-end','développeur java','développeur spring','backend engineer']),
  ('développeur frontend', ARRAY['front-end','développeur react','frontend engineer','intégrateur']),
  ('data engineer', ARRAY['ingénieur données','data scientist','bi']),
  ('devops engineer', ARRAY['sre','ingénieur devops','cloud engineer']),
  ('chef de projet', ARRAY['product owner','scrum master','project manager']),
  ('designer ui/ux', ARRAY['ux designer','product designer','ui designer'])
ON CONFLICT (canonical) DO NOTHING;

-- 10. D4 : Grilles d'évaluation (scorecards) configurables par étape
SELECT tenant_table('stage_scorecards', ref('stage_id','stages') || $$, title text NOT NULL, criteria jsonb NOT NULL$$);

-- 11. B6 : Listes de vivier et relances planifiées
SELECT tenant_table('talent_lists', $$name text NOT NULL, description text$$);
SELECT tenant_table('talent_list_members', ref('list_id','talent_lists') || ', ' || ref('candidate_id','candidates') || $$, UNIQUE (list_id, candidate_id)$$);
SELECT tenant_table('talent_reminders', ref('candidate_id','candidates') || $$, owner_id int, remind_at timestamptz NOT NULL, note text NOT NULL, status text NOT NULL DEFAULT 'a_faire' CHECK (status IN ('a_faire','envoye','annule'))$$);

-- 12. B7 : Pièces jointes de notes
SELECT tenant_table('note_attachments', ref('note_id','notes') || $$, file_name text NOT NULL, content_type text, storage_key text NOT NULL, size_bytes bigint NOT NULL DEFAULT 0$$);

-- 13. D2 : Connexions CalDAV / agendas externes
SELECT tenant_table('calendar_connections', ref('user_id','users') || $$, provider text NOT NULL DEFAULT 'caldav' CHECK (provider IN ('caldav','google','outlook')), server_url text NOT NULL, calendar_path text, username text, secret_encrypted text, sync_token text, timezone text NOT NULL DEFAULT 'Africa/Casablanca', last_synced_at timestamptz, active boolean NOT NULL DEFAULT true$$);

-- 14. A4 : Connecteurs multi-canaux / webhooks
SELECT tenant_table('external_connectors', $$name text NOT NULL, channel text NOT NULL, target_url text, secret_hash text, active boolean NOT NULL DEFAULT true, last_status text, last_run_at timestamptz$$);

-- 15. D6 : Décision collégiale, modèles d'offre et suivi signature électronique
SELECT tenant_table('decision_votes', ref('application_id','applications') || ', ' || ref('user_id','users') || $$, vote text NOT NULL CHECK (vote IN ('Favorable','Réservé','Défavorable')), comment text, UNIQUE (application_id, user_id)$$);
SELECT tenant_table('job_offer_templates', $$name text NOT NULL, body text NOT NULL$$);
ALTER TABLE job_offers
  ADD COLUMN IF NOT EXISTS envelope_id text,
  ADD COLUMN IF NOT EXISTS provider text NOT NULL DEFAULT 'interne',
  ADD COLUMN IF NOT EXISTS document_sha256 text,
  ADD COLUMN IF NOT EXISTS signed_at timestamptz;

-- 16. E5 : Facturation récurrente et factures
SELECT tenant_table('invoices', $$number text NOT NULL, period_start date NOT NULL, period_end date NOT NULL, amount_cents int NOT NULL, currency text NOT NULL DEFAULT 'MAD', status text NOT NULL DEFAULT 'emise' CHECK (status IN ('emise','payee','en_retard','annulee')), paid_at timestamptz$$);

-- 17. Sécurité : jetons révocables (access / refresh / tracking / share)
CREATE TABLE IF NOT EXISTS revoked_tokens (
  jti text PRIMARY KEY,
  user_id int,
  revoked_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_revoked_tokens_expires ON revoked_tokens (expires_at);

-- 18. Console Administrateur du service : accès support tracé
CREATE TABLE IF NOT EXISTS support_sessions (
  id int GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  superadmin_id int NOT NULL,
  company_id int NOT NULL REFERENCES companies,
  reason text NOT NULL,
  started_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  ended_at timestamptz
);

-- 19. File de tâches persistante asynchrone (complémentaire ou substitut à Redis)
CREATE TABLE IF NOT EXISTS job_queue (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  company_id int,
  kind text NOT NULL,
  payload jsonb NOT NULL,
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','running','done','failed')),
  attempts int NOT NULL DEFAULT 0,
  last_error text,
  run_after timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_job_queue_pending ON job_queue (status, run_after);

-- Droits pour talenthub_app
GRANT SELECT, INSERT, UPDATE, DELETE ON
  stage_scorecards, talent_lists, talent_list_members, talent_reminders,
  note_attachments, calendar_connections, external_connectors,
  decision_votes, job_offer_templates, invoices
TO talenthub_app;
GRANT SELECT ON skills_dictionary, job_titles_dictionary TO talenthub_app;
REVOKE UPDATE, DELETE ON audit_log FROM talenthub_app;
REVOKE UPDATE, DELETE ON invoices FROM talenthub_app;
