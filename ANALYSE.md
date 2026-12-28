# Analyse et couverture du cahier des charges

Légende :
- **Fait (testé unitairement)** = implémenté et vérifié par tests unitaires automatisés (`mvn test` / `npm run build`).
- **Fait (vérifié en base PostgreSQL 15)** = migration Flyway `V2`, démarrage Spring Boot, validation Hibernate et `IsolationTest` passés (`17/17` tests verts).
- **Partiel** = présent mais incomplet par rapport à la cible production du cahier des charges.

## Acteurs
| Acteur | État | Détail |
|---|---|---|
| Candidat | Implémenté (à vérifier en base) | candidature enrichie (lettre, salaire, import JSON, CV PDF/DOCX/image), suivi, droits (export, effacement avec confirmation explicite), acceptation/refus/révocation de partage, tests, choix de créneau, promesse d’embauche |
| Recruteur | Implémenté (à vérifier en base) | offres, pipeline Kanban/liste, scores v2 corrigibles, vivier, recherche à facettes, listes/relances, notes (@mentions, pièces jointes, fil d’activité), entretiens CalDAV/Jitsi, tests, décisions |
| Manager | Implémenté (à vérifier en base) | validation budgétaire, publication, évaluation à l’aveugle, décision collégiale |
| Cabinet | Implémenté (à vérifier en base) | partage avec consentement explicite du candidat, refus et révocation |
| Administrateur d’entreprise | Implémenté (à vérifier en base) | utilisateurs (avec quota), conservation, circuit d’approbation, site carrière/SEO, domaine e-mail, abonnement/quotas/factures, audit paginé et filtrable |
| Administrateur du service (`superadmin`) | Implémenté (à vérifier en base) | contrainte SQL élargie (`superadmin`), console `/api/v1/platform/**`, supervision des locataires, plans/quotas, conformité, sessions d’accès support tracées (motif obligatoire, durée max 1 h) |

## Exigences fonctionnelles
| Réf. | État | Détail / limite restante |
|---|---|---|
| A1 | Implémenté (à vérifier en base) | création avec compétences, expérience, rémunération min/max, devise, remote, département, questions, clôture |
| A2 | Implémenté (à vérifier en base) | approbation activable + étape de validation budgétaire distincte (`/budget-approve`) |
| A3 | Implémenté (à vérifier en base) | site carrière par entreprise (slug, domaine propre, thème, langues FR/AR/EN + RTL), **rendu serveur HTML** (`/careers/{slug}` et `/careers/{slug}/offers/{id}`), SEO meta, `hreflang`, JSON-LD `JobPosting` |
| A4 | Implémenté (à vérifier en base) | flux XML/JSON + connecteurs multi-canaux / webhooks (`/api/v1/connectors`) avec secret haché SHA-256 ; pas d’adaptateur spécifique LinkedIn/Indeed |
| A5 | Implémenté (à vérifier en base) | clôture automatique, republication, duplication, archivage horodaté (`archived_at`) |
| B1 | Implémenté (à vérifier en base) | CV (PDF/DOCX/PNG/JPEG), lettre de motivation, salaire souhaité, disponibilité, niveau, import profil JSON, questions, lien de suivi (30 j configurable) ; ne réécrit plus un profil existant en cas d’e-mail déjà présent (`potential_duplicate`) |
| B2 | Implémenté (à vérifier en base) | pipeline paramétrable par offre, seuil de passage automatique sans élimination automatique |
| B3 | Implémenté (à vérifier en base) | Kanban et liste, recherche, raccourcis clavier (`/`, `v`) |
| B4 | Implémenté (à vérifier en base) | détection sur téléphone, empreinte SHA-256 ou nom ; **fusion réversible** via snapshot JSONB et `/candidates/{id}/unmerge` |
| B5 | Implémenté (à vérifier en base) | motifs normalisés, réponse automatique, suivi du délai des refus |
| B6 | Implémenté (à vérifier en base) | étiquettes, **listes nommées**, **relances planifiées** (`/api/v1/talent-lists`, `/api/v1/talent-reminders`) |
| B7 | Implémenté (à vérifier en base) | notes avec `@mentions` (résolution d’IDs utilisateurs), **pièces jointes chiffrées**, **fil d’activité unifié** (`/applications/{id}/activity`) |
| C1 | Fait (testé unitairement) | extraction PDF/DOCX + détection PNG/JPEG avec OCR Tesseract optionnel (repli gracieux manuel) ; extraction d’identité, ville, expériences, formations, langues, niveau, salaire |
| C2 | Fait (testé unitairement) | référentiel global `skills_dictionary` et `job_titles_dictionary` en base (API `/api/v1/skills`) + synonymes étendus |
| C3 | Fait (testé unitairement) | modèle v2 : compétences 60, expérience 20, localisation/remote 10, **rémunération 10** (v1 conservée par compatibilité) |
| C4 | Implémenté (à vérifier en base) | détail par critère, critères manquants/éliminatoires signalés, `model_version`, correction manuelle |
| C5 | Implémenté (à vérifier en base) | recherche plein texte `tsvector` + index GIN + facettes (`cities`, `availability`, `level`, `skills`) + pagination/tri isolée par RLS (`/api/v1/candidates/search`) ; pas encore de moteur externe (OpenSearch/Meilisearch) |
| C6 | Implémenté (à vérifier en base) | critères sensibles exclus, rapport agrégé `/api/v1/indicators/fairness` avec k-anonymat (`n >= 5`) et distribution des scores |
| D1 | Implémenté (à vérifier en base) | 1 à 3 créneaux, vérification de disponibilité verrouillée, confirmation, rappels, export `.ics` à la durée réelle |
| D2 | Fait (testé unitairement) | analyse `TZID` et récurrences `RRULE` (DAILY/WEEKLY/MONTHLY), `UID`/`SEQUENCE`, service `CalDavService` (REPORT/PUT, détection de conflits), endpoints `/calendar/connections` et `/calendar/sync` |
| D3 | Implémenté (à vérifier en base) | lien externe ou génération automatique de salle Jitsi Meet (`auto_video: true`), fuseau horaire géré |
| D4 | Implémenté (à vérifier en base) | grilles configurables pondérées par étape (`/stages/{stageId}/scorecard`), moyenne pondérée calculée, évaluation à l’aveugle préservée |
| D5 | Implémenté (à vérifier en base) | `qcm`, `code` (langage, code initial, vérification auto simple ou manuelle), `ouverte`, minuteur |
| D6 | Implémenté (à vérifier en base) | décision collégiale (`/applications/{id}/votes`), modèles de lettre d’offre, enveloppe signature électronique avec empreinte SHA-256 (`ElectronicSignatureService`) ; pas encore de branchement API Yousign/DocuSign en direct |
| E1 | Implémenté (à vérifier en base) | modèles variables, domaine d’envoi configurable par entreprise, lien frontend configurable (`FRONTEND_URL`, plus de `localhost:5173` en dur) |
| E2 | Implémenté (à vérifier en base) | consentements, durée de conservation, anonymisation automatique, export et effacement avec confirmation explicite (`confirm: true`) + révocation du jeton |
| E3 | Implémenté (à vérifier en base) | `AuditService` central : connexions, consultations de profils/évaluations, exports, décisions, fusions/annulations, accès support, consultation paginée/filtrée (`/api/v1/admin/audit`) |
| E4 | Implémenté (à vérifier en base) | entonnoir, délais par étape, sources, charge par recruteur, coût par embauche calculé depuis `offers.cost_cents` (`/api/v1/indicators/cost-per-hire`) |
| E5 | Implémenté (à vérifier en base) | plans (`essai`, `starter`, `pro`, `enterprise`), quotas offres + utilisateurs + candidatures mensuelles, alertes 80 % / 100 %, génération et liste de factures |

## Technique, sécurité et livrables
- **Migrations Flyway** : `V2__cahier_des_charges.sql` (les `ALTER TABLE` ont été retirés de `DataSeeder`).
- **Profils d’environnement** : `application-dev.properties`, `application-recette.properties`, `application-prod.properties` (aucun secret par défaut en prod).
- **Jetons révocables** : `jti` + table `revoked_tokens`, rotation des refresh tokens et `POST /api/v1/auth/logout`.
- **OpenAPI 3** : `OpenApiConfig` avec schéma JWT `bearerAuth`.
- **Erreurs homogènes** : `timestamp`, `status`, `error`, `path`.
- **Stockage & infra** : abstraction `StorageService` (implémentation AES-256-GCM locale ; profil `infra` Docker ajouté avec Redis et MinIO S3-compatible).
- **Limitation de débit** : toujours en mémoire (non migrée sur Redis distribué).
- **Jeu de 500 CV annotés & pertinence** : `RelevanceTest` évalue 500 CV synthétiques variés (synonymes, villes, salaires, bruit) avec le modèle v2 (`>= 80 %` dans le premier tiers et `< 10 min`). Reste à constituer un corpus de vrais CV réels anonymisés si souhaité pour la soutenance.
- **Charge** : `load/full-load.js` ajouté (p95 < 800 ms + scénario pointe 3 000 req/min).
- **Vérification en base PostgreSQL 15.20 (Docker)** : migration Flyway `V2__cahier_des_charges.sql` appliquée et validée, `Hibernate ddl-auto=validate` OK, **`mvn test` : 17/17 tests verts** (dont `IsolationTest` sur plusieurs endpoints et le rôle `superadmin`). Deux bugs réels détectés et corrigés grâce à cette exécution : annotation `@Autowired` manquante sur `CalDavService(TenantDb)` et sélection dynamique de l’autre entreprise dans `IsolationTest`.
- **Frontend** : `npm run build` (`tsc --noEmit && vite build`) vert. Tests Vitest et Playwright non exécutés dans cette session (dépendances absentes du `package.json` minimal).
