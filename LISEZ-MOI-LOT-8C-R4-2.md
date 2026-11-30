# Intégration du LOT 8C-R4.2

Base attendue : projet complet `GPS-Test-LOT-8C-R4-1-PROJET-COMPLET-2026-11-30.zip` (SHA-256 `759c1e088a0ebeca38695eb7c8b1a1d3b5488f58140a891958041a45ce51c202`), dont la validation GitHub a été confirmée par l'utilisateur.

## Installation

1. Créer une sauvegarde/commit local de la base R4.1.
2. Décompresser `GPS-Test-LOT-8C-R4-2-CORRECTIF-FICHIERS-A-REMPLACER-2026-11-30.zip` à la racine du dépôt `GPS-Test/`.
3. Accepter les remplacements des fichiers existants.
4. Vérifier le diff avant commit ; le correctif ne contient que les chemins listés dans l'archive.
5. Pousser sur la branche habituelle et consulter GitHub Actions.

Alternative : remplacer le projet local par `GPS-Test-LOT-8C-R4-2-PROJET-COMPLET-2026-11-30.zip` si l'on souhaite repartir de l'archive complète. Ne pas superposer le projet complet sur un dépôt contenant des modifications locales non sauvegardées.

## Vérifications locales déjà exécutées par l'assistant

54 suites JVM / 1 818 assertions / 0 échec ; audits Android statique (18 XML / 98 Java), cartographie (117 fichiers), contrats GPX/récupération et snapshots position/DOP : OK. Voir `GPS-Test-LOT-8C-R4-2-RESULTATS.txt` et `docs/LOT-8C-R4-2-SNAPSHOT-DOP-GSA-2026-11-30.md`.

## Validation restant à effectuer par l'utilisateur

La compilation Android et Android Lint de R4.2 doivent être exécutés via GitHub Actions. Aucune tâche Gradle/Android n'a été lancée par l'assistant. Transmettre le statut des étapes JVM, Assemble debug APK et Android Lint, avec le rapport Lint complet en cas d'échec.
