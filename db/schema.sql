-- TalentHub : modèle cible. company_id partout ; les clés composées interdisent les références entre entreprises.
CREATE TABLE companies (id int GENERATED ALWAYS AS IDENTITY PRIMARY KEY, name text NOT NULL, kind text NOT NULL DEFAULT 'entreprise' CHECK (kind IN ('entreprise','cabinet')),
  plan text NOT NULL DEFAULT 'essai', max_offers int, max_users int, max_applications int, career_domain text UNIQUE, theme jsonb, retention_days int NOT NULL DEFAULT 730);

-- Fabrique les colonnes communes à toutes les tables d'une entreprise
CREATE FUNCTION tenant_table(name text, cols text) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  EXECUTE format('CREATE TABLE %I (id int GENERATED ALWAYS AS IDENTITY PRIMARY KEY, company_id int NOT NULL REFERENCES companies, created_at timestamptz NOT NULL DEFAULT now(), %s, UNIQUE (company_id, id))', name, cols);
  EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', name);
  EXECUTE format('CREATE POLICY isolation ON %I USING (company_id = nullif(current_setting(''app.company_id'', true), '''')::int)', name);
END $$;
-- Référence limitée à la même entreprise
CREATE FUNCTION ref(col text, target text) RETURNS text LANGUAGE sql AS $$ SELECT format('%1$I int NOT NULL, FOREIGN KEY (company_id, %1$I) REFERENCES %2$I (company_id, id) ON DELETE CASCADE', col, target) $$;

SELECT tenant_table('users', $$email text NOT NULL UNIQUE, password_hash text NOT NULL, role text NOT NULL CHECK (role IN ('recruteur','manager','admin'))$$);
SELECT tenant_table('offers', $$title text NOT NULL, description text, location text, min_years int NOT NULL DEFAULT 0, contract text, salary_min int, salary_max int, questions jsonb, channels text[], closes_on date,
  status text NOT NULL DEFAULT 'brouillon' CHECK (status IN ('brouillon','à valider','publiée','close','archivée'))$$);
SELECT tenant_table('criteria', ref('offer_id','offers') || $$, label text NOT NULL, weight int NOT NULL CHECK (weight >= 0), eliminatory boolean NOT NULL DEFAULT false$$);
SELECT tenant_table('stages', ref('offer_id','offers') || $$, label text NOT NULL, position int NOT NULL, UNIQUE (offer_id, position)$$);
SELECT tenant_table('candidates', $$name text, email text, phone text, fingerprint text, cv_key text, skills text[], talent_tags text[], anonymized_at timestamptz, UNIQUE (company_id, email)$$);
SELECT tenant_table('consents', ref('candidate_id','candidates') || $$, purpose text NOT NULL, shared_with int REFERENCES companies, expires_at timestamptz NOT NULL$$);
SELECT tenant_table('applications', ref('offer_id','offers') || ', ' || ref('candidate_id','candidates') || ', ' || ref('stage_id','stages') || $$, source text, rejected_at timestamptz, rejection_reason text,
  CHECK (rejected_at IS NULL OR rejection_reason IS NOT NULL)$$);
CREATE UNIQUE INDEX one_active_application ON applications (offer_id, candidate_id) WHERE rejected_at IS NULL;
SELECT tenant_table('transitions', ref('application_id','applications') || $$, from_stage int, to_stage int, actor_id int$$);
SELECT tenant_table('match_scores', ref('application_id','applications') || $$, total int CHECK (total BETWEEN 0 AND 100), detail jsonb, model_version text NOT NULL, correction int$$);
SELECT tenant_table('interviews', ref('application_id','applications') || $$, status text NOT NULL DEFAULT 'proposé', video_url text$$);
SELECT tenant_table('participants', ref('interview_id','interviews') || ', ' || ref('user_id','users') || $$, mandatory boolean NOT NULL DEFAULT true, calendar_ref text$$);
SELECT tenant_table('slots', ref('interview_id','interviews') || $$, starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL, chosen boolean NOT NULL DEFAULT false, CHECK (ends_at > starts_at)$$);
SELECT tenant_table('evaluations', ref('application_id','applications') || ', ' || ref('user_id','users') || ', ' || ref('stage_id','stages') || $$, scores jsonb NOT NULL, recommendation text, comment text, UNIQUE (application_id, user_id, stage_id)$$);
SELECT tenant_table('tests', ref('offer_id','offers') || $$, kind text CHECK (kind IN ('qcm','code','ouverte')), content jsonb, minutes int$$);
SELECT tenant_table('test_attempts', ref('test_id','tests') || ', ' || ref('application_id','applications') || $$, answers jsonb, score int, started_at timestamptz, submitted_at timestamptz$$);
SELECT tenant_table('job_offers', ref('application_id','applications') || $$, body text, signature_status text NOT NULL DEFAULT 'à envoyer'$$);
SELECT tenant_table('templates', $$name text NOT NULL, subject text, body text NOT NULL$$);
SELECT tenant_table('messages', ref('application_id','applications') || $$, channel text, rendered text, recipient text, delivery_status text$$);
SELECT tenant_table('notes', ref('application_id','applications') || $$, author_id int, body text, mentions int[], attachment_key text$$);
SELECT tenant_table('audit_log', $$actor_id int, action text NOT NULL, resource text NOT NULL$$);

-- Rôle de l'API : soumis à l'isolation, journal d'audit non modifiable
CREATE ROLE talenthub_app NOLOGIN;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO talenthub_app;
REVOKE UPDATE, DELETE ON audit_log FROM talenthub_app;
REVOKE INSERT, UPDATE, DELETE ON companies FROM talenthub_app;
ALTER TABLE companies ENABLE ROW LEVEL SECURITY;
CREATE POLICY isolation ON companies USING (id = nullif(current_setting('app.company_id', true), '')::int);

SELECT tenant_table('busy', ref('user_id','users') || $$, starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL$$);
GRANT SELECT, INSERT, UPDATE, DELETE ON busy TO talenthub_app;

ALTER TABLE offers ADD COLUMN auto_advance_score int;
ALTER TABLE companies ADD COLUMN approval_required boolean NOT NULL DEFAULT true;
