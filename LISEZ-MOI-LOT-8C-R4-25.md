# LISEZ-MOI — LOT 8C-R4.25 / MAJ36

## Base et intégration

R4.25 est dérivé de l’archive complète R4.24 / MAJ35 :
`GPS-Test-LOT-8C-R4-24-PROJET-COMPLET-2026-12-01.zip`  
SHA-256 : `d905737174407529c8acbc62ce82862404cd9dd393ba2a24b6f9b448c16bb128`

Deux livraisons sont fournies :

- **Projet complet** : archive autonome du projet R4.25.
- **Fichiers à remplacer** : correctif additif à extraire à la racine du dépôt existant, sans suppression de fichiers.

Le correctif minimal a été appliqué à une copie de la base R4.24 et le résultat a été comparé au projet complet, fichier par fichier et octet par octet.

## Contenu

R4.25 mémorise la capacité réelle de `MessageDigest.clone()` après le premier snapshot. Si le provider refuse le clonage, les snapshots suivants utilisent directement une relecture du préfixe GPX exact, limitée en mémoire à 32 Kio. Les octets réellement relus, les stratégies, échecs et durées sont publiés dans un snapshot immuable visible dans l’écran Expert.

La cadence reste strictement celle de R4.24 : flush 2 s, synchronisation/checkpoint 30 s, flush de secours 15 s. Aucun comportement de durabilité n’est relâché. Un flush redondant avant le chemin de synchronisation a été supprimé ; le helper de checkpoint effectue toujours son propre flush avant `FileDescriptor.sync()`.

## Contrôles effectués

- `bash tools/run_jvm_tests.sh` : **70 suites / 2 792 assertions / 0 échec**.
- **31/31** scripts `tools/verify_*.py` réussis, exécutés individuellement avec timeout.
- `verify_checkpoint_sha256.py` : 42 contrôles.
- `verify_gpx_digest_performance.py` : 24 contrôles.
- `python3 -m py_compile tools/*.py` : réussi.
- Parsing du workflow YAML : job `android`, 44 étapes.
- Android statique : 23 XML / 110 sources Java.
- Cartographie : 134 fichiers, aucune dépendance/moteur raster/osmdroid actif.
- UI/accessibilité : 113 contrôles.

Le benchmark facultatif `bash tools/benchmark_gpx_digest.sh 1048576 16777216 67108864` compare les stratégies sur la machine de préparation. Ses résultats OpenJDK 21 / provider SUN ne sont pas des mesures Android.

## Validation GitHub requise

L’assistant n’a exécuté aucune commande Gradle et aucune compilation Android. À la racine du dépôt, après intégration du correctif minimal, lancer le workflow habituel et vérifier :

1. `JVM regression tests` ;
2. `Assemble debug APK` ;
3. `Run Android Lint` ;
4. `GPX XSD validation`.

R4.24 était l’archive de base exacte ; sa compilation Android n’avait pas été explicitement confirmée dans la conversation avant la préparation de R4.25. Ne pas considérer les tests JVM/static comme une validation Android.

## Essais réels encore nécessaires

Sur plusieurs versions Android et OEM, relever la section « CHECKPOINT GPX / PERFORMANCE SHA-256 » de l’écran Expert pendant une trace courte puis longue. Comparer provider, clone supporté, fallback bytes, durées et taille du checkpoint. Tester une longue session, stockage lent/saturé, charge CPU, consommation batterie, écran Expert quitté puis rouvert, rotation et arrêt propre. Ne pas modifier les seuils 2 s / 30 s / 15 s sur la seule base du benchmark JVM.
