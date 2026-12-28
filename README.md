# TalentHub
Plateforme de recrutement multi-entreprises : offres, candidatures, pipeline, évaluations, entretiens, tests et promesses d’embauche.

## 🎥 Project Demo
https://github.com/user-attachments/assets/75465274-ae15-4ab4-9f21-fd7264975bab

## Technologies
Spring Boot 3.5 (Java 21 ou plus, Spring Security, JWT, JPA et JdbcTemplate), React 18 + TypeScript (Vite), PostgreSQL 15, Docker Compose, Mailpit.

## Lancer le projet
Prérequis : Docker Desktop, JDK 21+, Node.js 24, IntelliJ IDEA.

1. À la racine : `docker compose up -d`
2. Ouvrir `backend/` dans IntelliJ et lancer `TalentHubApplication` (port 3001).
3. Dans `web/` : `npm install` puis `npm run dev`, ouvrir http://localhost:5173

- Documentation de l’API : http://localhost:3001/swagger-ui.html
- E-mails de test : http://localhost:8025
- Port 5433 pour PostgreSQL.

| Compte (mot de passe `Demo1234!`) | Rôle | Entreprise | Accès |
|---|---|---|---|
| `rh@atlas.test` | `recruteur` | Atlas Digital | Offres, pipeline, vivier, entretiens, tests, modèles d’e-mails, tableaux de bord |
| `manager@atlas.test`, `tech@atlas.test` | `manager` | Atlas Digital | Validation budgétaire, publication, évaluations à l’aveugle, décision collégiale |
| `admin@atlas.test` | `admin` | Atlas Digital | **Administration de l’entreprise** (utilisateurs, conservation, site carrière, domaine e-mail, abonnement, audit) + droits recruteur/manager |
| `platform@talenthub.test` | `superadmin` | TalentHub Plateforme | **Administration du service (Plateforme)** : supervision des locataires, plans, conformité, sessions support tracées |
| `rh@nord.test` | `recruteur` | Nord Conseil (cabinet) | Espace recruteur isolé + partage candidat avec consentement |
| `manager@nord.test` | `manager` | Nord Conseil (cabinet) | Manager isolé pour Nord Conseil |

## Tests
Dans IntelliJ : clic droit sur `src/test/java` puis *Run All Tests* (Docker lancé).

## Structure
- `backend/` : `web` (contrôleurs), `service` (règles métier), `model` (entités), `security`
- `web/` : interface React
- `db/schema.sql` : modèle et sécurité par ligne entre entreprises

Voir `ANALYSE.md` pour la couverture du cahier des charges et les limites.
