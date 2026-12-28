# Modèle de correspondance (v2)
Score sur 100 (`Matching.matchV2`) :
- **Compétences** : 60 points (répartis selon le poids des critères ; normalisation via `skills_dictionary` et synonymes embarqués : `js`, `ts`, `reactjs`, `vuejs`, `nodejs`, `springboot`, `postgres`, `k8s`, `cicd`, `scrum`, etc.).
- **Expérience** : 20 points (proportionnelle au minimum demandé).
- **Localisation** : 10 points (même ville normalisée ou offre en télétravail / remote).
- **Rémunération** : 10 points (dans/sous le budget max : 10 ; jusqu’à +10 % : 6 ; jusqu’à +25 % : 3 ; au-delà : 0 ; non renseigné : 7 neutre).

La version `v1` (70 / 20 / 10 sans rémunération) reste disponible pour compatibilité ascendante.
Aucun critère sensible (âge, genre, origine, photo, situation familiale, religion, handicap) n’entre dans le calcul.
Un critère éliminatoire manquant est signalé : **aucune élimination automatique**. Le recruteur peut corriger le score.

## Pertinence et performance
`RelevanceTest` évalue 500 CV annotés variés (synonymes, villes, fourchettes salariales) avec le modèle v2 et vérifie :
- Au moins 80 % des profils retenus dans le premier tiers du classement.
- Classement complet en moins de 10 minutes.
*(Il s’agit d’un jeu synthétique réaliste, pas de vrais CV anonymisés.)*
