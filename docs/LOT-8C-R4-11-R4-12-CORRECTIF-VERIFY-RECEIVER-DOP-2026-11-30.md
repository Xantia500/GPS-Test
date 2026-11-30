# LOT 8C-R4.11/R4.12 — correctif du vérificateur ReceiverDopSnapshot

Date : 30 novembre 2026  
Base : `GPS-Test-LOT-8C-R4-11-R4-12-FIX-VERIFY-PROJET-COMPLET-2026-11-30.zip` (MAJ23)

## Symptôme GitHub

Le job échouait dans `Verify atomic GNSS receiver DOP snapshot contract`, pendant `python3 tools/verify_tracking_receiver_dop_snapshot.py`, avec :

```text
ERREUR — bandeau et écran utilisent le même snapshot GSA du rendu
```

Les assertions précédentes du contrat DOP étaient vertes : modèle GSA final, champs immuables, publication volatile atomique, capture par le service, fraîcheur fondée sur un horodatage unique et absence de getters séparés dans `TrackingService`.

## Cause

Le vérificateur exigeait littéralement l'ancien appel à cinq arguments :

```java
renderHud(position, receiverDop, satellites, signalOk, renderElapsedMs);
```

R4.12 ajoute un sixième argument `satelliteFreshness` pour que le bandeau compact puisse représenter l'état de fraîcheur des satellites. Le code Java utilise toujours la même variable locale `receiverDop` pour les informations détaillées et pour le deuxième argument de `renderHud()`.

Il s'agissait d'un faux négatif du contrôle statique, pas d'une régression Java.

## Correctif

Seul `tools/verify_tracking_receiver_dop_snapshot.py` change côté outillage. La vérification est maintenant structurelle :

- extraction des corps de `renderState()` et `renderHud()` en ignorant commentaires et littéraux lors du comptage des accolades ;
- extraction des arguments en respectant les appels imbriqués, tableaux, blocs, chaînes et commentaires ;
- exactement une capture `snapshotReceiverDop()` dans le rendu ;
- même variable `receiverDop` utilisée dans les données détaillées et transmise au HUD ;
- signature du HUD vérifiée par le type et le nom du paramètre ;
- le HUD et les champs détaillés doivent utiliser les méthodes de fraîcheur du même snapshot ;
- les paramètres supplémentaires du HUD après les arguments communs sont permis.

Le vérificateur intègre un auto-test du découpeur avec un appel imbriqué, un tableau et une chaîne contenant une virgule. Le workflow existant exécute déjà ce script : aucun changement du workflow n'est nécessaire.

Aucun fichier Java Android, ressource XML, manifeste, dépendance, logique GNSS ou comportement GPX n'a été modifié.

## Vérifications exécutées

- `python3 -m py_compile tools/*.py` : réussi.
- `python3 tools/verify_tracking_receiver_dop_snapshot.py` : réussi.
- `python3 tools/verify_tracking_position_snapshot.py` : réussi.
- `bash tools/run_jvm_tests.sh` : **60 suites / 1 936 assertions / 0 échec**.
- `python3 tools/verify_android_project.py` : **18 XML / 100 sources Java**, OK.
- `python3 tools/verify_offline_map_architecture.py` : **119 fichiers**, OK.
- Neuf scripts GNSS/UI : tous réussis (dispatch UI, fraîcheur, contraste, snapshots position/GSA/GGA/satellites, cycle de vie/diagnostics et R4.7–R4.10).
- Huit scripts `tools/verify_gpx_*.py` : tous réussis.

## Limites

L'assistant n'a exécuté aucun Gradle, aucune compilation Android, `assembleDebug`, `lintDebug`, ADB, émulateur ou test sur appareil. L'extrait GitHub fourni par l'utilisateur ne renseigne que l'échec du contrôle GSA ; il ne permet pas de déduire les résultats de la compilation ni de Lint. Relancer le workflow complet après intégration.
