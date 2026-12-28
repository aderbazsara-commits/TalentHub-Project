# TalentHub : reprise du projet (arrêt après l’étape 29)

## Consigne pour l’agent
Lis le cahier des charges (PDF joint), ce fichier et `ANALYSE.md`. **Commence par compiler et tester** ; ne développe rien tant que ce n’est pas vert. Traite ensuite « Reste à faire », un point à la fois, avec des tests, et mets à jour `ANALYSE.md`. Consigne du professeur : backend **Spring Boot**.

## Pile et structure
Spring Boot 3.5.6 (Java 21+ ; l’étudiante a le JDK 27), React 18 + TypeScript + Vite, PostgreSQL 15, Mailpit, ClamAV facultatif. Windows, IntelliJ, Docker Desktop.
`backend/` (port 3001), `web/` (5173), `db/schema.sql` (sécurité par ligne), `docker-compose.yml` (PostgreSQL sur **5433**), `load/`, `docs/`.

## Lancer
`docker compose up -d`, puis `TalentHubApplication`, puis dans `web/` : `npm install`, `npm run dev`.
Vérifier : `mvn test` dans `backend/` (Docker lancé) et `npm run build` dans `web/`.
Comptes (Demo1234!) : rh@, manager@, tech@, admin@atlas.test ; rh@nord.test (cabinet). manager@nord.test n’est pas créé par `DataSeeder`.

## État de vérification
- Jusqu’à l’étape 12 : démarrage et `IsolationTest` réussis sur le PC de l’étudiante.
- Étapes 13 à 29 : **aucune sortie de compilation ou de test reçue**.
- `npm run build` : jamais confirmé.

## Fait (souvent partiellement, voir ANALYSE.md)
Offres (création, approbation, clôture, republication, duplication, questions, flux XML/JSON, quota) ; candidature avec CV chiffré, lien de suivi, droits du candidat ; doublons et fusion ; pipeline Kanban et liste, règle de passage, motifs de refus ; score explicable ; vivier, notes ; évaluations à l’aveugle ; entretiens (3 créneaux, rappels, .ics) ; tests en ligne ; promesse d’embauche ; e-mails et modèles ; anonymisation ; partage cabinet avec consentement ; administration ; tableaux de bord ; FR/AR/EN (pages publiques) ; Docker, CI, documentation.

## Reste à faire
Priorité haute
- A3 : site carrière par entreprise (domaine, thème, langues), rendu serveur, SEO, données structurées.
- B1/B7 : lettre de motivation, import de profil, pièces jointes, mentions.
- C1/C2 : OCR des images, extraction et stockage des expériences, formations, langues ; référentiel de compétences en base.
- C3 : rémunération dans le score Java. C5 : recherche plein texte à facettes, moteur dédié, index par entreprise.
- D2 : synchronisation automatique bidirectionnelle (CalDAV ou API), fuseaux, récurrences.
- D4 : grilles configurables par étape. E3 : audit complet (exports, décisions, consultations de profils).
- Étanchéité : tests automatisés sur **chaque** point d’entrée.

Priorité moyenne
- A4 : connecteurs. B6 : listes et relances. C6 : rapport d’équité. D3 : visio.
- D5 : exercices de code. D6 : décision collégiale, modèle d’offre, signature électronique.
- E5 : abonnements, facturation, quotas utilisateurs et candidatures, alertes.
- Console de l’administrateur du service (rôle absent de la contrainte SQL), support tracé.

Technique et livrables
- OpenAPI détaillée, pagination, filtres, tri ; erreurs homogènes ; jetons révocables.
- Redis, files de tâches, stockage S3, migrations Flyway, environnements dev/recette/production.
- WCAG 2.1 AA, traduction complète, Vitest, Playwright.
- 500 CV annotés réalistes, mesure de pertinence, tests de charge complets, jeu de démonstration.

## Faiblesses connues à corriger
- Un envoi anonyme réutilise le candidat existant de même e-mail, sans vérifier qu’il s’agit de la même personne.
- Le lien de suivi permet d’effacer les données ; il est valable 180 jours.
- Les liens dans les e-mails pointent en dur sur localhost:5173.
- Certaines requêtes s’exécutent en propriétaire de la base et contournent la sécurité par ligne.
- La logique métier et le SQL sont surtout dans les contrôleurs : extraire une couche service.
- Colonnes ajoutées par `ALTER TABLE` dans `DataSeeder`.
- Fusion irréversible ; limitation de débit et échecs de connexion en mémoire.
- `IsolationTest` échoue si la première offre publiée a des questions de présélection.
- Secrets par défaut (`JWT_SECRET`, `FILE_KEY`, mot de passe de base) à remplacer.
