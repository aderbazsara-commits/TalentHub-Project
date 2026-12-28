# Guide de soutenance TalentHub

## Présenter en une phrase
TalentHub est une plateforme de recrutement multi-entreprises : une interface React appelle une API REST Spring Boot, qui enregistre les données dans PostgreSQL.

## Trajet d’une candidature
1. `Careers.tsx` envoie le formulaire à `POST /api/v1/offers/{id}/applications`.
2. `ApplyController` valide les champs et cherche un doublon (e-mail ou téléphone).
3. `TenantDb` ouvre une transaction limitée à l’entreprise de l’offre.
4. Le candidat, la candidature, le score et le consentement sont enregistrés ensemble : tout ou rien.
5. `MailService` envoie la confirmation en arrière-plan (`@Async`).

## Questions probables
**Comment les entreprises sont-elles isolées ?** Chaque table porte `company_id`. `TenantDb` prend le rôle `talenthub_app` et indique l’entreprise ; PostgreSQL filtre les lignes (sécurité par ligne). Les requêtes de connexion, de recherche d’offre publique et de purge s’exécutent en dehors de ce filtre.

**Comment fonctionne la connexion ?** Le mot de passe est comparé à une empreinte BCrypt. L’API renvoie un jeton d’accès (15 min) et un jeton de renouvellement (7 jours). `SecurityConfig` n’accorde un rôle qu’au jeton d’accès.

**Comment le score est-il calculé ?** `Matching` : compétences 70, expérience 20, localisation 10. Le détail est affiché, le recruteur peut corriger, et rien n’écarte un candidat automatiquement.

**Qu’est-ce que l’évaluation à l’aveugle ?** On ne voit les avis d’une étape qu’après avoir soumis le sien.

**Pourquoi JPA et JdbcTemplate ?** JPA pour les lectures simples (utilisateurs, offres publiées), JdbcTemplate pour les requêtes qui ont besoin de la transaction par entreprise et de SQL précis.

**Quelles sont les limites ?** Voir `ANALYSE.md`. Les annoncer soi-même.

## Démonstration (5 minutes)
Postuler, montrer l’e-mail, se connecter, déplacer la candidature, évaluer avec deux comptes, puis se connecter avec `rh@nord.test` pour montrer un pipeline vide.

## Honnêteté
Vérifiez les règles de votre établissement sur l’usage d’une IA et mentionnez-le si elles le demandent.
