# Test de charge
Dans `application.properties`, ajouter temporairement `app.rate-limit=100000`, relancer le backend, puis depuis la racine :
```
docker run --rm -v "${PWD}/load:/scripts" grafana/k6:0.54.0 run /scripts/offers.js
```
Retirer ensuite la ligne. Ce test ne mesure que la lecture des offres, pas les 5 millions de candidatures ni les pointes de 3 000 envois par minute.
