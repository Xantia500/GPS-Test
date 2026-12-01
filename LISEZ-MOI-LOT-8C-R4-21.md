# GPS-Test — R4.21 / MAJ32

Cette livraison dérive de R4.20 / MAJ31, dont l'utilisateur a confirmé la compilation Android.

## Installation

Extraire `GPS-Test-LOT-8C-R4-21-FICHIERS-A-REMPLACER-2026-12-01.zip` à la racine du dépôt existant, ou ouvrir le projet complet fourni séparément. Aucun fichier existant n'est supprimé.

## Changements

- Ajout de `StorageFailureClassifier` pour les errno ENOSPC/EDQUOT, EROFS, EACCES/EPERM et EIO, avec cause imbriquée bornée et repli textuel.
- Distinction entre lignes CSV sérialisées (`rowsWritten`) et lignes couvertes par un `FileDescriptor.sync()` réussi (`rowsSyncConfirmed`).
- Échec de sync final visible dans le callback de fermeture et dans le statut de l'écran Expert.
- Classification/contextualisation des erreurs de stockage dans les chemins GPX, CSV, nettoyage et récupération.
- Nouvelle garde `tools/verify_storage_diagnostics.py` intégrée à GitHub Actions.

## Résultats locaux

- 65 suites JVM / 2 027 assertions / 0 échec.
- 27 scripts `tools/verify_*.py` exécutés individuellement : tous réussis.
- Vérificateur R4.21 : 14 contrôles réussis.
- `python3 -m py_compile tools/*.py` : réussi.
- Audit Android : 23 XML / 104 sources Java.
- Audit cartographique : 128 fichiers, aucun moteur/provider raster.
- UI : 112 contrôles ; sauvegarde : 19 contrôles.

## Validation restant à faire

L'assistant n'a exécuté aucun Gradle ni compilation Android. L'utilisateur doit lancer via GitHub Actions : JVM, assemble debug, Android Lint et validation XSD GPX.

Les tests sur téléphone, les pannes réelles d'espace/permissions, les arrêts brutaux et les longues sessions GNSS restent distincts de la CI.

Lire `docs/LOT-8C-R4-21-OBSERVABILITE-STOCKAGE-2026-12-01.md` pour les contrats et limites, et `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ32.md` pour la passation complète.
