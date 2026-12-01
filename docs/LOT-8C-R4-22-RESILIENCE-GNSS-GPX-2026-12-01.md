# LOT 8C-R4.22 — résilience du cycle de vie GNSS/GPX (MAJ33)

**Date :** 1er décembre 2026  
**Base immédiate :** projet complet R4.21 / MAJ32, SHA-256 `ded456130dc409355bbef9d8e86f1ceb1fb1c31638fa49c90fb282a8d6c5b73c`  
**Statut de la base :** l'utilisateur a confirmé la compilation Android de R4.21.  
**Statut de la candidate :** tests JVM et gardes statiques réussis ; compilation Android et Android Lint R4.22 à confirmer par l'utilisateur via GitHub Actions.

## 1. Objectif

Renforcer la cohérence entre callbacks GNSS, FIFO d'écriture GPX, fermeture des segments et persistance du journal de session, sans introduire une nouvelle file de points ni modifier les formats GPX. Ajouter une matrice JVM de reprise couvrant plusieurs frontières d'interruption : checkpoint durable, rotation vers une nouvelle session, récupération locale, interruption avant acquittement, retry idempotent et acquittement conditionnel de l'ancien snapshot.

Le lot conserve les priorités du projet : aucune donnée GNSS inventée, séparation des horloges monotones et civiles, conservation du GPX source, identité stable de session/segment et traitement d'E/S hors thread UI.

## 2. État de cycle de vie synchronisé

`GpxSegmentIoState` devient l'unique propriétaire de l'état terminal et d'acceptation d'un segment. Les booléens `closed`, `openFailed`, `writeFailed` et `acceptingPoints` auparavant dispersés dans `RecordingSegment` sont remplacés par cet objet partagé.

La machine d'état expose les phases `OPENING`, `READY`, `FAILED` et `CLOSED`. Ses lectures et transitions sont synchronisées :

- `markReady()` n'accepte plus une ouverture si une erreur d'écriture/ouverture a déjà été publiée ; une ouverture retardée ne peut donc pas ressusciter un segment en erreur.
- `failOpen()` couvre l'échec de l'en-tête avant `READY`.
- `markOpenFailed()` couvre aussi l'échec du premier flush/checkpoint après le passage en `READY`, car l'ouverture complète n'est pas considérée transactionnellement réussie tant que ce jalon n'a pas terminé.
- `markWriteFailed()` interdit immédiatement les nouvelles soumissions GNSS et rend le segment non inscriptible.
- `stopAcceptingPoints()` est appelé avant que la fermeture soit ajoutée à la FIFO fichier.
- `finishClose()` rend l'état terminal et empêche un événement tardif de le réouvrir.

Les tâches d'écriture relisent l'état partagé au moment de leur exécution, sous le verrou du segment et avant tout accès au writer. Une erreur de `Handler.post()` est également publiée dans l'état partagé afin que les prochains callbacks n'ajoutent pas de travail à une file indisponible.

## 3. Publication du drapeau d'arrêt

`TrackingService.stopRequested` est maintenant `volatile`, car il est écrit lors des transitions de service et lu également par les tâches de fermeture/snapshot exécutées sur d'autres threads. Cela établit la visibilité inter-thread de cette intention d'arrêt ; les accès complexes à l'état de session restent soumis aux mécanismes existants (identité de session, snapshots et workers dédiés).

## 4. Persistance et ordre de fermeture

Le snapshot de session capture l'identifiant stable avant la mise en file. Le worker de métadonnées compare encore cet identifiant à la session courante immédiatement avant `SessionStore.write()`. Une ancienne opération retardée ne peut donc pas remplacer le journal d'un nouveau START.

À la destruction du service, la barrière est postée derrière les E/S fichier déjà acceptées. Après cette barrière, le snapshot final est posté sur le worker de métadonnées avant son `quitSafely()`. Les workers de nettoyage et de publication sont également arrêtés après la fermeture de leur file, dans l'ordre déjà prévu par R4.20.

Le code R4.22 n'augmente pas la fréquence de `FileDescriptor.sync()` et ne prétend pas rendre chaque point durable immédiatement. Le checkpoint continue de désigner seulement le préfixe confirmé par flush et sync.

## 5. Matrice de récupération après interruption

Nouveau test `SessionRecoveryCrashMatrixTest` :

1. créer un fichier GPX source contenant un préfixe couvert par un checkpoint et une queue de test non couverte ;
2. enregistrer le journal de l'ancienne session ;
3. écrire un journal courant pour une nouvelle session et vérifier que l'ancien segment demeure dans le registre multi-sessions ;
4. récupérer uniquement le préfixe connu comme sûr et vérifier que la source originale demeure identique ;
5. simuler un arrêt après création de la copie récupérée mais avant l'acquittement du registre ;
6. relancer la récupération et vérifier qu'elle réutilise la même copie sans doublon ;
7. acquitter conditionnellement l'ancien snapshot et vérifier que le journal de la nouvelle session demeure inchangé.

Ce test reproduit les frontières transactionnelles au niveau JVM. Il **ne tue pas réellement un processus Android** et ne remplace pas un essai `force-stop`, `kill -9`, redémarrage système, panne électrique ou manque d'espace sur appareil.

## 6. Prévention statique et CI

Nouveau `tools/verify_tracking_service_lifecycle.py`, exécuté par `.github/workflows/android-build.yml`. Il couvre notamment :

- publication volatile de `stopRequested` ;
- absence des anciens drapeaux concurrents dans `RecordingSegment` ;
- phases attendues et synchronisation des accesseurs/transitions ;
- impossibilité de repasser à `READY` après une erreur déjà publiée ;
- refus des nouveaux points après échec ;
- ordre arrêt d'acceptation → fermeture FIFO → état fermé ;
- contrôle de l'identité de session avant écriture du journal ;
- ordre de vidage du worker fichier, snapshot final et arrêt du worker méta ;
- présence des tests de course et de la matrice crash.

La garde historique `tools/verify_gpx_async_open.py` est mise à jour pour vérifier `segment.ioState.isClosed()` au lieu de l'ancien champ `segment.closed`. L'invariant comportemental n'est pas supprimé : le post-traitement doit toujours attendre la fermeture effective avant de lire le GPX.

## 7. Résultats réellement exécutés

- `bash tools/run_jvm_tests.sh` : **66 suites / 2 661 assertions / 0 échec**.
- **28 scripts** `tools/verify_*.py` exécutés individuellement : 28 réussis.
- `tools/verify_tracking_service_lifecycle.py` : **38 contrôles réussis**.
- `python3 -m py_compile tools/*.py` : réussi.
- Analyse YAML de `.github/workflows/android-build.yml` : réussie.
- `tools/verify_android_project.py` : **23 XML / 104 sources Java**, OK.
- `tools/verify_offline_map_architecture.py` : **128 fichiers Android**, moteur vectoriel Mapsforge local ; aucun moteur raster/osmdroid actif détecté.
- Gardes accessibilité UI : 112 contrôles ; sauvegarde : 19 contrôles.

Ces chiffres sont ceux de la candidate R4.22 après l'ajout du test d'ouverture tardive et de la garde CI. Aucun test Android instrumenté n'est compté dans ces résultats.

## 8. Périmètre non modifié et limites

Aucun changement intentionnel n'est apporté aux seuils GNSS, à la cadence d'acquisition, au schéma GPX, aux règles d'acceptation (0,0), aux permissions, à la politique SAF, au moteur cartographique, à la fréquence de synchronisation ou aux dépendances Android.

Restent à effectuer :

- compilation Android `:app:assembleDebug` et Android Lint R4.22 via GitHub Actions ;
- force-stop/process death sur appareil avec points en attente dans la FIFO ;
- kill pendant ouverture, écriture, fermeture, publication et checkpoint ;
- test de stockage saturé, lecture seule et E/S lentes ;
- essais multi-OEM/API et longues sessions GNSS ;
- test réel des fournisseurs SAF et du système de fichiers.

Ne pas considérer la réussite JVM/statique comme preuve de comportement sous panne matérielle.

## 9. Fichiers du lot

- `app/src/main/java/com/example/gpstest/GpxSegmentIoState.java` — machine d'état synchronisée et garde contre la réouverture tardive.
- `app/src/main/java/com/example/gpstest/TrackingService.java` — intégration de l'état partagé et `stopRequested` volatile.
- `tests/GpxSegmentIoStateTest.java` — cas supplémentaires et 200 courses ouverture/fermeture.
- `tests/SessionRecoveryCrashMatrixTest.java` — scénario de reprise idempotente et protection de la session courante.
- `tools/verify_tracking_service_lifecycle.py` — nouveau contrôle statique.
- `tools/verify_gpx_async_open.py` — mise à jour de la vérification du contrat de fermeture.
- `.github/workflows/android-build.yml` — exécution du nouveau contrôle.
- `README.md`, `LISEZ-MOI-LOT-8C-R4-22.md`, résultats et dossier de reprise MAJ33.

**Fin du LOT 8C-R4.22 / MAJ33 — candidate JVM/statique validée ; compilation Android et Android Lint en attente de GitHub Actions utilisateur.**
