# LOT 8C-R4.26 — performance, énergie, mémoire et cartographie

**Date : 2 décembre 2026 — MAJ37 — candidate locale, validation Android à effectuer**  
**Base exacte :** projet complet R4.25 / MAJ36, SHA-256 `3b0593e6c59512a4295e088e23071d3b5322d2caeb187c0b4e5d40a3e639306f`  
**Projet :** Android Java/XML, minSdk 24, targetSdk 36.  
**Règle de validation :** aucune compilation Android/Gradle n'est exécutée par l'assistant ; l'utilisateur la réalise via GitHub Actions.

## 1. Objectifs et périmètre

R4.26 approfondit quatre risques identifiés dans les longues sessions :

1. Complexité du simplificateur de traces cartographiques sur les géométries pathologiques.
2. Allocations temporaires et pression mémoire pendant la préparation des overlays.
3. Dépassement possible du budget global de rendu lorsque les overlays et intersections d'antiméridien sont comptés séparément.
4. Manque de visibilité sur la pression de la file CSV, l'attente du worker et le coût des flush/sync.

Les changements sont ciblés. Ils ne modifient pas les données sources GPX, les seuils de qualité GNSS, les permissions, le format CSV, les cadences de durabilité ni la politique d'écran éteint.

## 2. Simplification cartographique à travail borné

### 2.1 Douglas-Peucker à budget déterministe

`MapTraceSimplifier` remplace la pile `ArrayDeque<int[]>`, qui créait un tableau par sous-segment, par une pile primitive `int[]` extensible. Les évaluations de distance sont comptées avant chaque calcul géométrique.

Le budget d'évaluations Douglas-Peucker est déterministe et ne dépend pas de la charge ou de la vitesse de l'appareil :

- 16 évaluations maximales par point en proportion de la taille d'entrée ;
- minimum 32 768 évaluations ;
- maximum absolu 2 000 000 évaluations ;
- maximum 64 passes de tolérance.

Lorsque le budget ou le plafond de passes est atteint, le fallback linéaire par buckets conserve les extrémités et un représentant de déviation maximale par bucket. Le nombre d'évaluations du fallback est borné par la taille de l'entrée et le nombre de points rendus reste inférieur ou égal au budget demandé.

L'API `simplify()` reste disponible et délègue à `simplifyDetailed()`. Le résultat détaillé expose le nombre d'évaluations DP, les évaluations du fallback, le nombre de passes et l'usage du fallback.

### 2.2 Découpe antiméridienne anticipée

`MapTraceSegmenter.splitAtAntimeridianBounded()` accepte une limite de segments. Le parcours s'arrête dès que créer un segment supplémentaire dépasserait cette limite. Le résultat immutable indique le nombre de points traités et si la source a été tronquée pour le rendu. L'API historique reste disponible et délègue à la variante bornée avec une limite non restrictive.

Les lignes sont rendues immuables au moment de leur transfert dans le résultat local ; seule l'enveloppe extérieure est copiée. Un test prouve que modifier ensuite la structure de la liste d'entrée n'altère pas le résultat publié.

### 2.3 Budget global points + segments

Nouveau composant pur Java `MapTraceRenderBudget` :

- plafond de points de rendu : 20 000 ;
- plafond d'overlays : 2 000 ;
- réserve de deux extrémités par overlay ;
- calcul du stride à partir du budget restant ;
- deuxième compaction après découpe antiméridienne pour inclure les intersections synthétiques ;
- conservation des extrémités de chaque overlay affiché.

`CompactionResult` réalise une copie profonde défensive des listes une fois, puis les publie comme immuables. `PreparedTrace` reçoit directement ce résultat et ne recopie plus les listes de points. Cela évite une copie profonde supplémentaire au moment de la rétention dans le `ViewModel`.

La garde statique vérifie cette frontière d'immuabilité et le test vérifie l'absence d'alias mutable vers les listes sources.

### 2.4 Diagnostic d'import

Le résumé de préparation d'une trace peut désormais indiquer :

- durée locale de simplification ;
- évaluations de distance ;
- segments ayant utilisé le fallback borné ;
- stride du budget global ;
- compaction globale appliquée ;
- segments source tronqués au plafond d'overlays.

Ces valeurs décrivent le travail du code local, pas la latence du chipset, de SAF ou du renderer Mapsforge.

## 3. Observabilité du worker CSV

`RawMeasurementsCsvLogger.Snapshot` expose maintenant, pour chaque génération CSV :

- nombre courant et pic de lignes en attente ;
- délai d'attente du worker, dernier et maximum ;
- nombre de flushs et durées dernier/maximum ;
- tentatives et échecs de synchronisation ;
- durées de sync dernier/maximum.

La file reste plafonnée à 4 096 lignes. Le pic est mis à jour uniquement lorsqu'une mise en file réussit ; il est réinitialisé à chaque nouvelle génération.

`TrackingService` transfère l'instantané vers `TrackingState` sans recalculer les observations. `ExpertActivity` affiche ces métriques et rappelle qu'elles mesurent le worker, pas le débit physique garanti du stockage.

Le chemin de synchronisation évite un flush redondant : quand le sync est dû, il effectue un seul `flushMeasured()` puis `syncMeasured()`. Le helper final de fermeture conserve son flush et son sync de fermeture.

## 4. Énergie et cadence de durabilité

Aucun changement de politique énergétique n'est introduit dans R4.26 :

| Opération | Cadence conservée |
|---|---:|
| Flush buffer CSV | 2 s |
| Sync/checkpoint GPX | 30 s |
| Flush de secours sans nouveau fix | 15 s |

Aucun `WAKE_LOCK` n'est ajouté. Aucun réglage `Full Tracking`, politique d'écran éteint, fréquence GNSS, permission ou cycle de vie du foreground service n'est modifié.

La suppression du double flush au moment d'un sync dû réduit une opération redondante, mais aucun gain d'énergie n'est revendiqué sans mesure sur téléphone. Les métriques CSV exposent le coût local des appels flush/sync ; elles ne mesurent pas la consommation électrique.

## 5. Benchmark JVM cartographique

Script manuel : `tools/benchmark_map_trace_simplifier.sh`. Il compile uniquement les classes Java pures nécessaires et n'appelle pas Gradle. Le benchmark exécute deux échauffements et cinq mesures ; la médiane est rapportée. Il vérifie le plafond de points, le budget d'opérations et la conservation des extrémités. Il n'est pas branché comme seuil chronométrique dans CI afin d'éviter les tests fragiles selon la charge de l'hôte.

Mesures obtenues dans l'environnement de préparation OpenJDK 21 :

| Forme | Points | Points rendus | Évaluations DP | Fallback | Médiane |
|---|---:|---:|---:|---:|---:|
| Zigzag | 4 000 | 1 999 | 64 000 | 3 000 | 1,94 ms |
| Zigzag | 8 000 | 1 999 | 128 000 | 7 000 | 2,49 ms |
| Zigzag | 12 000 | 1 999 | 192 000 | 11 000 | 2,60 ms |
| Zigzag | 20 000 | 1 999 | 320 000 | 19 000 | 3,19 ms |
| Régulière | 4 000 | 789 | 44 292 | 0 | 0,96 ms |
| Régulière | 8 000 | 814 | 90 479 | 0 | 2,10 ms |
| Régulière | 12 000 | 813 | 136 464 | 0 | 1,73 ms |
| Régulière | 20 000 | 815 | 228 604 | 0 | 2,22 ms |

Ces valeurs sont des mesures indicatives d'un hôte JVM. Elles ne constituent pas une mesure Android, OEM, batterie ou appareil bas/milieu de gamme. Les variations entre tailles reflètent aussi le bruit d'un benchmark court et ne doivent pas être interprétées comme une loi de performance matérielle.

## 6. Tests et validations effectués

- `bash tools/run_jvm_tests.sh` : **72 suites / 2 832 assertions / 0 échec**.
- 33 scripts `tools/verify_*.py` exécutés individuellement en trois groupes : **33/33 réussis**.
- `verify_map_trace_simplifier_budget.py` : **33/33 contrôles**.
- `verify_map_activity_viewmodel.py` : **26/26 contrôles**.
- `verify_csv_worker_performance.py` : **19/19 contrôles**.
- `python3 -m py_compile tools/*.py` : réussi.
- Workflow `.github/workflows/android-build.yml` parsé en YAML ; jobs `android` et `gpx-xsd` reconnus.
- Audit Android : 23 XML et 111 sources Java.
- Audit cartographique : 135 fichiers, aucun moteur raster/osmdroid actif.
- UI/accessibilité : 113 contrôles réussis.

Les tests JVM valident les modèles et algorithmes Java purs. Ils ne compilent pas `MapActivity` contre AndroidX/Mapsforge et ne simulent pas le vrai appareil.

## 7. Fichiers de code modifiés ou ajoutés

### Ajoutés

- `app/src/main/java/com/example/gpstest/MapTraceRenderBudget.java`
- `tests/MapTraceRenderBudgetTest.java`
- `tests/MapTraceSimplifierBenchmark.java`
- `tests/TrackingStateRawCsvPerformanceTest.java`
- `tools/benchmark_map_trace_simplifier.sh`
- `tools/verify_csv_worker_performance.py`
- `tools/verify_map_trace_simplifier_budget.py`

### Modifiés

- `.github/workflows/android-build.yml`
- `app/src/main/java/com/example/gpstest/ExpertActivity.java`
- `app/src/main/java/com/example/gpstest/MapActivity.java`
- `app/src/main/java/com/example/gpstest/MapTraceSegmenter.java`
- `app/src/main/java/com/example/gpstest/MapTraceSimplifier.java`
- `app/src/main/java/com/example/gpstest/RawMeasurementsCsvLogger.java`
- `app/src/main/java/com/example/gpstest/TrackingService.java`
- `app/src/main/java/com/example/gpstest/TrackingState.java`
- `tests/MapTraceSegmenterTest.java`
- `tests/MapTraceSimplifierTest.java`
- `tests/RawMeasurementsCsvLoggerTest.java`
- `tools/verify_map_activity_viewmodel.py`
- `tools/verify_storage_diagnostics.py`

Aucun fichier applicatif n'est supprimé.

## 8. Limites et campagne appareil

À réaliser sur Android réel après validation GitHub :

1. Importer des traces GPX de 4 000, 20 000 et 250 000 points, avec trace régulière, zigzag, nombreux segments et franchissements d'antiméridien.
2. Observer la mémoire maximale et le temps d'import sur appareils modestes ; vérifier rotation, retour du gestionnaire de cartes et pression mémoire.
3. Effectuer un CSV de plusieurs heures avec écran allumé puis éteint, mesurer queue max, délai d'attente, flush/sync, batterie avant/après et température si disponible.
4. Tester stockage lent, espace presque saturé, retrait de stockage, force-stop et reprise GPX.
5. Comparer les providers SHA-256 des appareils OEM via l'écran Expert R4.25 et les métriques R4.24+.

Ne pas changer la fréquence des checkpoints ni ajouter un WakeLock sur la seule base du benchmark JVM.

## 9. État de validation et base suivante

Base R4.25 reçue : `GPS-Test-LOT-8C-R4-25-PROJET-COMPLET-2026-12-02.zip`, SHA-256 `3b0593e6c59512a4295e088e23071d3b5322d2caeb187c0b4e5d40a3e639306f`.

L'utilisateur n'a pas explicitement confirmé la compilation Android R4.25 dans cette séquence. L'assistant n'a exécuté aucun Gradle, `:app:assembleDebug`, `:app:lintDebug`, émulateur, ADB ou appareil. **R4.26 doit être appliqué puis compilé/linté via GitHub Actions.** Ne pas présenter les résultats JVM/statique comme une compilation Android.
