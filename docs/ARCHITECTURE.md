# Architecture
React 18 / TypeScript (SPA) + SSR HTML (`/careers/{slug}`) → API REST `/api/v1` (Spring Boot 3.5.6) → PostgreSQL 15 (RLS + Flyway + `tsvector` GIN) ; e-mails par SMTP (Mailpit en dev).

- `config` : OpenAPI 3 (`bearerAuth`).
- `security` : JWT HS256 avec `jti`, révocation (`revoked_tokens`), rotation de refresh token, limitation de débit.
- `service` : `Matching` v2, `CvReader` (PDF/DOCX/OCR), `SkillDictionaryService`, `SearchService`, `Calendar` (TZID/RRULE) & `CalDavService`, `ElectronicSignatureService`, `StorageService`, `AuditService`, `TokenRevocationService`, `MailService`, `RetentionJob`.
- `web` : contrôleurs REST + rendu serveur SEO `CareerSiteController`.
- `db/migration` : migrations Flyway (`V2__cahier_des_charges.sql`).
- `docker-compose.yml` : PostgreSQL + Mailpit par défaut ; profils optionnels `antivirus` (ClamAV) et `infra` (Redis, MinIO compatible S3).
- Profils Spring : `dev`, `recette`, `prod` (aucun secret par défaut en production).
