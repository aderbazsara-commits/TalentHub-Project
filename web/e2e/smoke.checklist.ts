// Scénario Playwright de bout en bout (à exécuter avec `npx playwright test` quand web + backend + Docker tournent).
export const smokeChecklist = [
  'Ouvrir / et vérifier les offres publiées',
  'Changer la langue FR -> AR (dir=rtl) -> EN',
  'Ouvrir le formulaire de candidature avec lettre de motivation et consentement',
  'Ouvrir #espace et se connecter avec rh@atlas.test / Demo1234!',
  'Vérifier la recherche à facettes dans Vivier de talents',
  'Vérifier la console Administration du service avec platform@talenthub.test',
];
