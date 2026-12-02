# GPS-Test — dossier de reprise ultra exhaustif MAJ37

**État : 2 décembre 2026 — candidate R4.26**  
**Projet : Android natif Java/XML**  
**Dépôt connu :** `https://github.com/Xantia500/GPS-Test` — branche `main` annoncée par l'utilisateur.  
**Base exacte de R4.26 :** projet complet R4.25/MAJ36, archive SHA-256 `3b0593e6c59512a4295e088e23071d3b5322d2caeb187c0b4e5d40a3e639306f`.

## 1. État opérationnel à reprendre

R4.26 approfondit la performance des longues traces, la mémoire des overlays cartographiques et l'observabilité CSV. Le code est préparé, les tests JVM passent et les 33 vérificateurs statiques passent. **La compilation Android R4.26 n'est pas encore confirmée.** L'utilisateur n'a pas explicitement indiqué que R4.25 avait compilé avant de demander d'approfondir ses axes ; la base utilisée est néanmoins l'archive complète R4.25 effectivement disponible.

Règle permanente : l'assistant ne lance aucune tâche Gradle, compilation Android, assembleDebug, lintDebug, émulateur, ADB ou appareil. L'utilisateur valide ces tâches via GitHub Actions.

## 2. Résultats R4.26

- JVM : **72 suites / 2 832 assertions / 0 échec**.
- Vérificateurs : **33/33** exécutés individuellement en trois groupes.
- `verify_map_trace_simplifier_budget.py` : 33/33.
- `verify_map_activity_viewmodel.py` : 26/26.
- `verify_csv_worker_performance.py` : 19/19.
- `py_compile` : OK.
- YAML workflow : OK, jobs `android` et `gpx-xsd`.
- Android statique : 23 XML / 111 sources Java.
- Cartographie : 135 fichiers, pas de raster/osmdroid actif.
- UI/accessibilité : 113 contrôles.

Aucun build Android ou essai appareil n'est revendiqué.

## 3. Principales modifications

### 3.1 Simplificateur cartographique

`MapTraceSimplifier` a été remplacé par une simplification Douglas-Peucker à budget déterministe. Une pile primitive évite une allocation `int[]` par sous-segment. Budget : 16 évaluations/point, min 32 768, max 2 000 000, 64 passes maximum. Quand le budget est épuisé, un fallback linéaire par buckets garantit au plus `maxPoints`, garde les deux extrémités et limite ses évaluations à la taille de l'entrée.

L'API historique `simplify()` délègue à `simplifyDetailed()`. Ce dernier expose les évaluations DP et fallback, les passes et le signalement de repli borné.

### 3.2 Découpe et budget des overlays

`MapTraceSegmenter.splitAtAntimeridianBounded()` arrête le parcours dès que le nombre d'overlays disponibles est épuisé. Il conserve une API historique compatible. `Result` conserve des lignes immuables et ne copie que l'enveloppe externe, les lignes étant figées au moment de leur transfert.

`MapTraceRenderBudget` réserve deux extrémités par segment, borne à 20 000 points et 2 000 overlays, puis recompresse après les intersections d'antiméridien. `CompactionResult` réalise une copie profonde défensive à la frontière de publication ; `PreparedTrace` retient directement ses listes immuables, sans seconde copie.

`MapActivity` rend visibles les diagnostics de simplification et les limites de budget atteintes.

### 3.3 CSV et observations énergétiques

`RawMeasurementsCsvLogger` publie un pic historique de file (plafond 4 096), le délai d'attente du worker, les durées et compteurs flush/sync. `TrackingService` transfère ces valeurs dans `TrackingState`, et `ExpertActivity` les présente comme diagnostics locaux, sans les confondre avec le débit physique garanti du stockage.

Quand un sync est dû, le worker effectue un seul flush avant `FileDescriptor.sync()`. Les cadences ne changent pas : flush 2 s, sync 30 s, flush de secours 15 s. Aucun WakeLock ni changement de politique écran éteint ou d'acquisition GNSS.

## 4. Benchmark cartographique

Script manuel : `tools/benchmark_map_trace_simplifier.sh`, uniquement `javac/java` sur les classes Java pures, aucun Gradle. Deux échauffements, cinq mesures, médiane. Le benchmark n'est pas un seuil chronométrique CI.

Résultats de l'hôte OpenJDK 21 :

| Forme | Points | Médiane |
|---|---:|---:|
| Zigzag | 4 000 | 1,94 ms |
| Zigzag | 8 000 | 2,49 ms |
| Zigzag | 12 000 | 2,60 ms |
| Zigzag | 20 000 | 3,19 ms |
| Régulière | 4 000 | 0,96 ms |
| Régulière | 8 000 | 2,10 ms |
| Régulière | 12 000 | 1,73 ms |
| Régulière | 20 000 | 2,22 ms |

À 20 000 points zigzag : 320 000 évaluations DP, 19 000 fallback, 1 999 points rendus. Mesures hôte JVM seulement ; pas une mesure Android, OEM, batterie ou stockage.

## 5. Fichiers du code modifiés/ajoutés

Ajoutés :
- `app/src/main/java/com/example/gpstest/MapTraceRenderBudget.java`
- `tests/MapTraceRenderBudgetTest.java`
- `tests/MapTraceSimplifierBenchmark.java`
- `tests/TrackingStateRawCsvPerformanceTest.java`
- `tools/benchmark_map_trace_simplifier.sh`
- `tools/verify_csv_worker_performance.py`
- `tools/verify_map_trace_simplifier_budget.py`

Modifiés :
- `.github/workflows/android-build.yml`
- `ExpertActivity.java`, `MapActivity.java`, `MapTraceSegmenter.java`, `MapTraceSimplifier.java`, `RawMeasurementsCsvLogger.java`, `TrackingService.java`, `TrackingState.java`
- `tests/MapTraceSegmenterTest.java`, `MapTraceSimplifierTest.java`, `RawMeasurementsCsvLoggerTest.java`
- `tools/verify_map_activity_viewmodel.py`, `tools/verify_storage_diagnostics.py`

Aucun fichier applicatif supprimé. La livraison inclut également le rapport, ce dossier, le README mis à jour, les instructions et les résultats.

## 6. Invariants à préserver

1. Fidélité des données GNSS et GPX prioritaire.
2. Aucun horodatage, altitude, coordonnée, vitesse, cap ou mesure manquante ne doit être fabriqué.
3. Les horloges monotones servent aux durées, âges et ordonnancement ; l'heure civile sert aux dates UTC si elle existe.
4. Un segment GPX ne doit pas relier artificiellement une perte de signal.
5. Les points sources et les fichiers GPX ne sont jamais modifiés par la simplification cartographique.
6. Les checkpoints restent `flush()` puis `FileDescriptor.sync()` puis empreinte SHA-256 et persistance ; ne jamais avancer un checkpoint non synchronisé.
7. Les cadences de durabilité actuelles ne changent pas sur la seule base d'un benchmark JVM.
8. Aucun WakeLock permanent ni permission `ACCESS_BACKGROUND_LOCATION` ajoutés sans décision et mesure.
9. Mapsforge `.map` local reste le seul moteur cartographique ; pas de repli raster/réseau.
10. Les anciens formats de journaux et l'absence d'empreinte historique restent explicitement distingués.

## 7. Prochaines validations appareil

- Importer traces régulières, zigzag, segmentées et traversant l'antiméridien à 4k, 20k et 250k points.
- Observer mémoire, GC et durée d'import sur téléphone modeste et téléphone récent.
- Tester rotation, multi-fenêtre, changement de renderer et pression mémoire pendant l'import.
- CSV plusieurs heures écran allumé et éteint : file, délai, flush, sync, batterie, température.
- Stockage lent, presque plein, indisponible, force-stop et reprise.
- Comparer fournisseur SHA-256 réel, clonage et coût de relecture sur plusieurs OEM.

Ne pas revendiquer ces essais avant qu'ils aient été exécutés et rapportés.

## 8. Étape immédiate

Appliquer le ZIP minimal R4.26 sur le dépôt correspondant à R4.25, puis contrôler le SHA du commit et exécuter dans GitHub Actions : JVM, assemble debug APK, Android Lint et GPX XSD. L'utilisateur n'a pas encore confirmé la compilation R4.26. En cas d'erreur, reprendre uniquement à partir du log exact, sans lancer Gradle côté assistant.

## 9. Livrables

- `GPS-Test-LOT-8C-R4-26-PROJET-COMPLET-2026-12-02.zip`
- `GPS-Test-LOT-8C-R4-26-FICHIERS-A-REMPLACER-2026-12-02.zip`
- `docs/LOT-8C-R4-26-PERFORMANCE-ENERGIE-MEMOIRE-CARTO-2026-12-02.md`
- `LISEZ-MOI-LOT-8C-R4-26.md`
- `GPS-Test-LOT-8C-R4-26-RESULTATS.txt`
