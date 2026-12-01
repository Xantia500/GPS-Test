# GPS-Test — intégration du LOT 8C-R4.22 / MAJ33

Base : projet complet R4.21 / MAJ32, compilation Android confirmée par l'utilisateur.

## Intégration recommandée

1. Sauvegarder le dépôt local.
2. Extraire `GPS-Test-LOT-8C-R4-22-FICHIERS-A-REMPLACER-2026-12-01.zip` à la racine du dépôt `GPS-Test`, en conservant l'arborescence.
3. Examiner le diff avant commit ; l'archive est additive et ne contient aucun fichier de suppression.
4. Lancer le workflow GitHub Actions complet.

## Contrôles attendus

- `JVM regression tests`
- `Assemble debug APK`
- `Run Android Lint`
- `GPX XSD validation`
- `Verify GPX segment lifecycle and crash recovery matrix`

La candidate fournie a passé localement 66 suites / 2 661 assertions, 28 contrôles `verify_*.py`, `py_compile` et l'analyse YAML. Aucune compilation Android, tâche Gradle, émulateur, ADB ou test sur appareil n'a été exécuté par l'assistant.

## Changement essentiel

Le cycle de vie du segment GPX est désormais centralisé dans `GpxSegmentIoState`. Le test `SessionRecoveryCrashMatrixTest` couvre une reprise idempotente et vérifie que l'acquittement d'une session ancienne ne supprime pas le journal d'une nouvelle session.

Détails : `docs/LOT-8C-R4-22-RESILIENCE-GNSS-GPX-2026-12-01.md` et `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ33.md`.
