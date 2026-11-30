# Intégrer le correctif LOT 8C-R2C.5-LINT.1

1. À la racine du dépôt local GPS-Test, décompresser l'archive `GPS-Test-LOT-8C-R2C5-CORRECTIF-LINT1-FICHIERS-A-REMPLACER-2026-11-30.zip` et accepter les remplacements.
2. Vérifier le diff : dans `RecoveryManagementActivity.java`, `line.setBreakStrategy(...)` doit avoir disparu ; `line.setTextIsSelectable(true)` doit rester.
3. Vérifier que `tools/verify_gpx_recovery_management.py` contient la garde anti-régression.
4. Committer et pousser par le workflow habituel.
5. L'utilisateur exécute et vérifie lui-même GitHub Actions. Aucune compilation Android n'a été lancée lors de la préparation de ce correctif.

Le correctif ne change pas `minSdk`, `targetSdk`, la version Gradle/AGP, les ressources AAPT, la logique GNSS/GPX ou la politique non destructive de gestion des copies.
