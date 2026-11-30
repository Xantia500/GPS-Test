# LOT 8C-R4.1 — instantané atomique de position GNSS

Cette archive est une candidate dérivée du projet complet R2C.6, dont la compilation GitHub a été confirmée par l'utilisateur.

## Intégration

- Pour utiliser le projet complet : remplacer le dossier du dépôt local par le contenu de l'archive projet complet R4.1.
- Pour appliquer le correctif : décompresser l'archive « fichiers à remplacer » à la racine du dépôt GPS-Test et accepter les remplacements.
- Ne pas mélanger des fichiers de lots antérieurs ou des correctifs anciens avec cette archive complète.

## Portée

R4.1 corrige le partage multi-champs de la position GNSS. `TrackingState` publie maintenant un `PositionSnapshot` immuable par une référence volatile unique. `TrackingService` publie les fixes acceptés en une opération synchronisée et conserve l'altitude précédente si le fix courant n'en apporte pas de fiable. `MainActivity` et `MapActivity` lisent une seule référence cohérente au lieu de relire latitude, longitude, altitude et précision séparément.

Les critères d'acquisition GNSS, le fix 2D, le comportement de perte du signal, le GPX et Mapsforge ne sont pas réécrits.

## Contrôles locaux

53 suites JVM / 1 801 assertions / 0 échec. Audits Android statique, cartographie et contrats GPX/récupération réussis. Voir `GPS-Test-LOT-8C-R4-1-RESULTATS.txt` et `docs/LOT-8C-R4-1-SNAPSHOT-POSITION-GNSS-2026-11-30.md`.

## Important : compilation

Aucune compilation Android ou tâche Gradle n'a été lancée par l'assistant. L'utilisateur doit valider cette candidate avec GitHub Actions (JVM, assembleDebug et lintDebug). Les tests sur appareil/ADB restent à faire ultérieurement.
