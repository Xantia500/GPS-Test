# Intégration du LOT 8C-R4.26 — MAJ37

Base requise : projet complet R4.25 / MAJ36, archive SHA-256 `3b0593e6c59512a4295e088e23071d3b5322d2caeb187c0b4e5d40a3e639306f`.

## Application du correctif

1. Faire une copie de sauvegarde du projet/dépôt utilisé.
2. Extraire `GPS-Test-LOT-8C-R4-26-FICHIERS-A-REMPLACER-2026-12-02.zip` **à la racine** du projet, en conservant les chemins.
3. Vérifier qu'aucun fichier ne doit être supprimé : le correctif est additif et ne contient aucune suppression.
4. Committer les fichiers sur la branche voulue puis lancer GitHub Actions.

## Changements

- Simplification Douglas-Peucker à budget déterministe, pile primitive et fallback linéaire.
- Découpe antiméridienne bornée, budget global 20 000 points / 2 000 overlays et résultat immuable partagé avec `PreparedTrace`.
- Diagnostic Expert du pic de file CSV, attente, flush et sync.
- Un seul flush avant le sync périodique ; cadences de durabilité inchangées.

## Validation

Le banc local fourni dans l'archive passe : 72 suites / 2 832 assertions / 0 échec ; 33 vérificateurs statiques réussis ; `py_compile` et YAML valides. Cela ne remplace pas la compilation Android.

L'utilisateur doit contrôler : `JVM regression tests`, `Assemble debug APK`, `Run Android Lint` et `GPX XSD validation`. Aucune compilation Android n'a été exécutée pendant la préparation de ce lot. La compilation de la base R4.25 n'avait pas été explicitement confirmée dans cette conversation.

## Limites

Le benchmark cartographique est un benchmark JVM OpenJDK 21 ; il ne mesure ni téléphone Android, ni batterie, ni I/O réel. Les essais longues sessions, écran éteint, OEM, stockage lent/saturé et appareils modestes restent à réaliser.

Documentation : `docs/LOT-8C-R4-26-PERFORMANCE-ENERGIE-MEMOIRE-CARTO-2026-12-02.md` et `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-02-MAJ37.md`.
