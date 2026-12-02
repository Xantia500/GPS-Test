# GPS-Test — dossier de reprise ultra exhaustif MAJ38

**État : 2 décembre 2026 — candidate R4.27 / MAJ38**  
**Projet : Android natif Java/XML**  
**Dépôt connu :** `https://github.com/Xantia500/GPS-Test` — branche `main` annoncée par l'utilisateur.  
**Base exacte de R4.27 :** projet complet R4.26 réaligné SHA-256 + audit GPX, archive SHA-256 `b82fe728bb5e51f107d9d4401f95ce2065896fb0275570456132cd4232975bc5`.

## 1. État opérationnel à reprendre — MAJ38

La base R4.26 réalignée SHA-256 + audit GPX a été compilée avec succès selon la confirmation de l'utilisateur. R4.27 / MAJ38 est la candidate actuelle : elle borne le coût I/O de l'audit d'intégrité et rend l'export du rapport expurgé asynchrone, limité et confiné au cache. Résultats locaux R4.27 : **73 suites JVM / 2 856 assertions / 0 échec ; 34/34 vérificateurs statiques réussis**. `py_compile`, YAML, audits XML/Java/cartographie et accessibilité passent. **R4.27 n'a pas encore été compilée/lintée via GitHub Actions.**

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

## 8. Repères historiques et livrables R4.26

- `GPS-Test-LOT-8C-R4-26-PROJET-COMPLET-AUDIT-GPX-ALIGNE-2026-12-02.zip`
- `GPS-Test-LOT-8C-R4-26-REALIGNEMENT-CUMULATIF-CHECKPOINT-SHA-ET-AUDIT-FINAL-2026-12-02.zip`
- `docs/LOT-8C-R4-26-PERFORMANCE-ENERGIE-MEMOIRE-CARTO-2026-12-02.md`
- `LISEZ-MOI-LOT-8C-R4-26.md`
- `GPS-Test-LOT-8C-R4-26-RESULTATS.txt`

# 10. MAJ38 — R4.27 : audit GPX borné et export résilient (2 décembre 2026)

## 10.1 Base et validation héritée

R4.27 est dérivé exclusivement du projet complet R4.26 réaligné SHA-256 + audit GPX, archive `GPS-Test-LOT-8C-R4-26-PROJET-COMPLET-AUDIT-GPX-ALIGNE-2026-12-02.zip`, SHA-256 `b82fe728bb5e51f107d9d4401f95ce2065896fb0275570456132cd4232975bc5`. L'utilisateur a confirmé que cette base R4.26 réalignée compile sur GitHub.

L'assistant ne lance aucune tâche Gradle, compilation Android, `assembleDebug`, `lintDebug`, émulateur, ADB ou appareil. R4.27 reste à valider via GitHub Actions.

## 10.2 Contrat d'audit

`RecoveryIntegrityAuditReader` impose un budget global de **128 MiB** de préfixes SHA relus par audit. Les checkpoints sans empreinte (formats 1–5, entrées migrées) restent `CHECKPOINT_HASH_UNATTESTED` et ne déclenchent pas de lecture inutile. Une empreinte valide qui ne peut être calculée dans le budget devient `CHECKPOINT_HASH_SKIPPED_BY_AUDIT_BUDGET`, jamais « vérifiée ».

Le rapport indique les octets réellement lus (`checkpointHashBytesRead`) et le nombre d'empreintes différées (`checkpointHashesDeferred`). Il rappelle les limites de l'instantané best-effort et l'absence d'authentification fournie par SHA-256 seul.

Le calcul utilise un tampon 32 Kio et vérifie l'interruption entre les lectures. `InterruptedIOException` remonte au worker ; un rapport partiel n'est pas affiché comme un succès. `RecoveryManagementActivity.onDestroy()` appelle `shutdownNow()`.

## 10.3 Export du rapport expurgé

`IntegrityAuditExporter` est appelé sur le worker I/O. Rapport limité à 256 Kio, sous-répertoire canonique `cache/integrity-audit/`, nom UUID, temporaire synchronisé avant renommage dans le même dossier, publication par FileProvider en lecture seule. Les rapports générés de plus de 30 jours et temporaires abandonnés de plus de 24 heures peuvent être nettoyés ; les rapports récents et fichiers étrangers sont conservés. Un échec de nettoyage opportuniste n'invalide pas un export déjà publié.

Le rapport utilise des étiquettes opaques éphémères `R1...` et ne publie pas les noms GPX, identifiants de session/segment, chemins, URI SAF ou coordonnées.

## 10.4 Tests et résultats

- `bash tools/run_jvm_tests.sh` : **73 suites / 2 856 assertions / 0 échec**.
- **34/34** scripts `tools/verify_*.py` réussis individuellement.
- Audit de récupération : 44/44 ; SHA-256 : 43/43 ; checkpoint source alignment : 34/34 ; CSV worker : 19/19 ; cycle de vie : 38/38 ; ViewModel : 26/26.
- `python3 -m py_compile tools/*.py` et YAML : réussis.
- Audit Android : 23 XML / 111 sources Java ; cartographie 135 fichiers sans raster/osmdroid ; UI/accessibilité 113 contrôles.

La suite `IntegrityAuditExporterTest` couvre URI, noms collision-resistant, confinement cache, symlink, temporaires et rétention. `RecoveryIntegrityAuditTest` couvre budget global, legacy sans hash et interruption.

## 10.5 Fichiers modifiés/ajoutés par le code

Modifiés : `IntegrityAuditExporter.java`, `RecoveryIntegrityAudit.java`, `RecoveryIntegrityAuditReader.java`, `RecoveryManagementActivity.java`, `strings.xml`, `RecoveryIntegrityAuditTest.java`, `verify_checkpoint_sha256.py`, `verify_recovery_integrity_audit.py`, stubs JVM `Context`, `Uri`, `FileProvider` et `R.java` générés depuis les ressources.

Ajouté : `tests/IntegrityAuditExporterTest.java`.

Les autres fichiers de livraison R4.27 sont README, rapport de lot, dossier MAJ38, instructions et résultats. Le projet est additif ; aucun fichier applicatif n'est supprimé.

## 10.6 Limites restantes

- Un appel système de lecture déjà bloqué ne peut pas être interrompu instantanément par le seul drapeau Java.
- Les tests FileProvider et permissions URI sont réalisés avec stubs, pas via Android réel.
- La campagne SAF, partage inter-app, stockage lent/saturé, destruction d'Activity en charge et tests OEM reste à effectuer.
- Pas de mesure batterie Android ni de benchmark stockage physique dans ce lot.

La validation Android R4.27 doit être confirmée par l'utilisateur : tests JVM CI, `assembleDebug`, `lintDebug` et GPX XSD sur le commit exact.
