# Intégration du correctif R4.16 — MAJ29

Base obligatoire : projet complet R4.16 / MAJ28 (`GPS-Test-LOT-8C-R4-16-PROJET-COMPLET-2026-12-01.zip`).

Décompresser les fichiers du correctif à la racine du dépôt GPS-Test et accepter les remplacements. Le correctif ne change pas les règles GNSS/GPX ni le comportement cartographique ; il corrige uniquement la signature de `OfflinePlaceholderMapRenderer.unproject()` et renforce sa garde statique.

Après intégration, lancer GitHub Actions et vérifier séparément JVM regression tests, Assemble debug APK et Run Android Lint. L'assistant n'a exécuté aucun Gradle ni compilation Android.

Voir `docs/LOT-8C-R4-16-CORRECTIF-TYPAGE-UNPROJECT-2026-12-01.md` et `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ29.md`.
