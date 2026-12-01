# GPS-Test — R4.18 + R4.19 / intégration R4.20 — MAJ31

Cette livraison dérive du projet complet R4.17 / MAJ30 (SHA-256 `b43a2aabb35dc1964ed2b1dfd130fa19668242eaa05b5c2f60eb735a6995d31b`). L'utilisateur a confirmé que la compilation Android R4.17 est OK. Cette candidate combine le durcissement GPX R4.18 et le durcissement partage/cartes/CI R4.19.

## Fichiers à remplacer

Utiliser `GPS-Test-LOT-8C-R4-18-R4-19-FICHIERS-A-REMPLACER-2026-12-01.zip` à la racine du dépôt. Le projet complet est fourni séparément pour archivage ou ouverture dans Android Studio. Aucun fichier existant n'est supprimé.

## Changements R4.18

- Nettoyage GPX dans un temporaire caché `.part` ; sync ; validation SAX sécurisée ; publication par `android.system.Os.rename()` dans le même dossier.
- Vérification SHA-256 de la source au démarrage et avant publication, en plus de la taille/date.
- Réservation par marqueur caché ; pas de GPX final vide ou partiel en cas d'interruption avant publication.
- Limites XML de récupération : profondeur maximale 64 et 128 attributs par élément.
- Nouveau worker `gpx-clean` ; les snapshots/checkpoints de `gpx-meta` ne sont plus derrière le nettoyage lourd.

## Changements R4.19

- Politique d'URI exportable GPX/CSV directe, lisible et confinée au dossier export canonique.
- Partage CSV Expert unifié avec `ExportHelper`.
- `ClipData` transmet toutes les URI en partage multiple.
- Suppression du `<files-path path="."/>` exposant la racine du stockage interne.
- Installation Mapsforge : chemin de catalogue, id de région, nom du fichier staging et chemin canonique revérifiés.
- GitHub Actions épinglées sur des SHA complets et vérifiés.

## Vérifications locales

- 64 suites JVM / 2 001 assertions / 0 échec.
- 26 scripts `tools/verify_*.py` réussis individuellement.
- `python3 -m py_compile tools/*.py` : réussi.
- Android statique : 23 XML / 103 sources Java.
- Architecture cartographique : 127 fichiers ; aucun provider/moteur raster.
- Contrôle UI : 112 points ; sauvegarde : 19 points.
- Reconstruction du ZIP minimal appliqué à une copie de R4.17 : comparaison exacte avec le projet complet livré.

## Validation GitHub à effectuer

L'assistant n'a exécuté aucun Gradle ni compilation Android.

1. `JVM regression tests`
2. `Assemble debug APK`
3. `Run Android Lint`
4. `GPX XSD validation`

La validation sur téléphone demeure séparée : interruption pendant publication `.part`/rename, parallélisme du nettoyage et du suivi, partage multiple sur Android et installation Mapsforge réelle.

## Limites documentées

- Un arrêt brutal peut laisser un temporaire `.part` ou un marqueur `.reserve` caché. Ils n'ont pas de nom GPX final et ne sont pas supprimés automatiquement pour éviter d'effacer une opération encore active.
- `file_paths.xml` conserve le périmètre `external-files-path` nécessaire aux GPX/CSV historiques. Le code émet les URI par une allow-list ; le provider n'implémente pas lui-même un filtre d'extension. Ne pas réintroduire d'appel direct à FileProvider.
- Le hash SHA-256 calculé à l'installation Mapsforge est une empreinte locale, pas une preuve d'authenticité fournisseur.
- Aucun essai Android réel, SAF réel, ADB ou test de panne n'a été exécuté par l'assistant.

Lire `docs/LOT-8C-R4-18-R4-19-DURABILITE-GPX-SECURITE-2026-12-01.md` pour les détails techniques et `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ31.md` pour la passation complète.
