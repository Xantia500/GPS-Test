# Intégration du LOT 8C-R4.27 — MAJ38

**Base obligatoire :** projet complet R4.26 réaligné SHA-256 + audit GPX, SHA-256 `b82fe728bb5e51f107d9d4401f95ce2065896fb0275570456132cd4232975bc5`. La compilation Android de cette base a été confirmée par l'utilisateur.

## Application

1. Sauvegarder le dépôt utilisé.
2. Extraire `GPS-Test-LOT-8C-R4-27-FICHIERS-A-REMPLACER-2026-12-02.zip` à la racine du dépôt, en conservant les chemins relatifs.
3. Fusionner les dossiers/fichiers, sans créer de sous-dossier `GPS-Test/GPS-Test`.
4. Ne supprimer aucun fichier existant : le correctif est additif.
5. Committer tous les changements ensemble puis lancer GitHub Actions.

## Changements

- Audit SHA-256 global plafonné à 128 MiB par exécution.
- Pas de relecture de checkpoint historique sans ancre SHA ; constat explicite `CHECKPOINT_HASH_UNATTESTED`.
- Les préfixes différés par épuisement du budget restent avertis et non considérés comme vérifiés.
- Lecture annulable entre lectures de 32 Kio après interruption de l'Activity.
- Export hors thread UI, limité à 256 Kio, confinement du cache, nom UUID, sync avant renommage, rétention sélective à 30 jours/24 heures.
- Tests JVM d'export et de budget d'audit ; gardes statiques mises à jour.

## Contrôles

Résultats locaux : 73 suites JVM / 2 856 assertions / 0 échec ; 34/34 vérificateurs statiques ; `py_compile` et YAML réussis. Aucun Gradle/SDK Android/ADB/émulateur/appareil n'a été lancé.

À confirmer par l'utilisateur : `JVM regression tests`, `Assemble debug APK`, `Run Android Lint`, `GPX XSD validation`.
