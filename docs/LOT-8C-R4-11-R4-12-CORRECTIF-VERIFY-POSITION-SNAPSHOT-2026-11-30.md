# Correctif du contrôle statique PositionSnapshot — LOT 8C-R4.11/R4.12

Date : 30 novembre 2026  
Base : candidate R4.11/R4.12  
Portée : correction de `tools/verify_tracking_position_snapshot.py` uniquement côté code ; aucun changement Java Android ni comportement GNSS.

## 1. Symptôme GitHub

Le workflow échouait sur :

```text
Run python3 tools/verify_tracking_position_snapshot.py
ERREUR — le bandeau et les données détaillées utilisent le même snapshot de rendu
Error: Process completed with exit code 1.
```

Tous les contrôles précédents du script étaient réussis : structure du modèle immuable, publication atomique, lecteurs MainActivity/MapActivity et absence de getters séparés.

## 2. Cause exacte

Le contrôle statique avait conservé deux attentes textuelles rigides datant de R4.1 :

- signature de `renderHud()` terminée exactement par `boolean signalOk, long renderElapsedMs)` ;
- appel exact `renderHud(position, receiverDop, satellites, signalOk, renderElapsedMs);`.

R4.12 a légitimement étendu `renderHud()` avec `SatelliteStatusPresentation.State satelliteFreshness`, utilisé pour que le bandeau compact affiche l'état de fraîcheur satellite. La signature réelle est donc :

```java
private void renderHud(TrackingState.PositionSnapshot position,
                       TrackingState.ReceiverDopSnapshot receiverDop,
                       TrackingState.SatelliteSnapshot satellites,
                       boolean signalOk, long renderElapsedMs,
                       SatelliteStatusPresentation.State satelliteFreshness)
```

Et `renderState()` appelle :

```java
renderHud(position, receiverDop, satellites, signalOk, renderElapsedMs,
        satelliteFreshness);
```

Le vérificateur rejetait cette évolution de signature alors que le même objet `position` continuait à alimenter les deux rendus. Il s'agissait d'un faux négatif du contrôle statique, pas d'une incohérence démontrée du code Java.

## 3. Vérification du comportement conservé

Dans le code livré :

1. `renderState()` capture une seule fois `TrackingState.PositionSnapshot position = state.snapshotPosition();`.
2. Les données détaillées (latitude, longitude, altitude, précision, vitesse, cap) lisent cette variable `position`.
3. `renderDatumAndAstro(position)` reçoit cette même variable.
4. `renderHud(position, ...)` reçoit également cette même variable.
5. `renderHud()` utilise `position.hasAltitudeFix` pour l'état d'altitude.

Aucune modification de `TrackingState`, `TrackingService`, des règles d'acceptation GNSS, des écritures GPX ou de la présentation de fraîcheur n'était nécessaire.

## 4. Correctif du vérificateur

Le contrôle a été rendu structurel et extensible :

- extraction du corps de `renderState()` et `renderHud()` avec prise en compte des commentaires et littéraux Java lors du comptage des accolades ;
- vérification qu'un seul `state.snapshotPosition()` est effectué dans `renderState()` ;
- vérification que `renderHud()` reçoit bien un paramètre `TrackingState.PositionSnapshot position` ;
- analyse équilibrée des arguments, y compris les parenthèses imbriquées, tableaux, blocs, chaînes et commentaires ; vérification de l'ordre des cinq arguments communs sans exiger que la liste s'arrête là ;
- vérification que le rendu détaillé et le HUD utilisent les champs du même objet `position` ;
- vérification que le HUD utilise `position.hasAltitudeFix`.

Le workflow `.github/workflows/android-build.yml` appelle déjà ce script. Aucune modification du workflow n'est nécessaire.

## 5. Vérifications exécutées après correction

- `python3 -m py_compile tools/*.py` : réussi.
- `python3 tools/verify_tracking_position_snapshot.py` : réussi ; le contrôle qui échouait sur GitHub est maintenant vert.
- `bash tools/run_jvm_tests.sh` : **60 suites / 1 936 assertions / 0 échec**.
- `python3 tools/verify_android_project.py` : **18 XML / 100 sources Java**, OK.
- `python3 tools/verify_offline_map_architecture.py` : **119 fichiers**, architecture locale hors ligne OK.
- `verify_gnss_ui_dispatch.py`, `verify_satellite_freshness_presentation.py`, `verify_text_contrast.py`, `verify_tracking_satellite_snapshot.py`, `verify_gnss_lifecycle_diagnostics.py`, `verify_gnss_r47_r410.py` : tous réussis.
- Les huit scripts `verify_gpx_*.py` : tous réussis (ouverture asynchrone, checkpoint, récupération, gestion, publication, rétention, retry et vérification).

## 6. Limites et prochaine action

Aucune compilation Android, tâche Gradle, Android Lint, ADB, émulateur ou test sur appareil n'a été exécuté par l'assistant. Le correctif modifie uniquement le vérificateur Python et sa documentation. L'utilisateur doit relancer GitHub Actions pour confirmer que le workflow complet passe avec ce script corrigé.

**État : faux négatif du vérificateur corrigé localement ; nouveau run GitHub attendu.**
