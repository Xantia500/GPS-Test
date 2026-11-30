# LOT 8C-R4.7 à R4.10 — robustesse GNSS intégrée

Date : 30 novembre 2026  
Base : projet complet LOT 8C-R4.3 à R4.6, SHA-256 `65e94cb8329a1ddffa2439088be399cce50cfac410aa94816e47d5be1e00201f`  
Nature : candidate de code, tests JVM et audits statiques ; compilation Android/Lint à effectuer par l'utilisateur via GitHub.

## 1. Résumé

Le lot regroupe quatre axes : transitions de qualité du fix (R4.7), traitement/cycle de vie du pipeline de callbacks GNSS (R4.8), bornes de mémoire et de débit des entrées NMEA/CSV (R4.9), diagnostics d'observations temporelles (R4.10).

Le durcissement transversal de MAJ20 capture les horloges de réception à l'entrée des callbacks, avant la file de traitement. Les positions et trames NMEA ne sont donc pas artificiellement rajeunies lorsque le worker prend du retard.

## 2. R4.7 — qualité du fix

`FixQuality.Tracker` expose un snapshot immuable des états, transitions, cause, compteur de pertes, âges et dernier rejet. Le compteur de perte ne progresse qu'à l'ouverture d'un nouvel épisode `NO_SIGNAL`. Les timestamps `Location` strictement antérieurs au dernier point sont rejetés `OUT_OF_ORDER` ; l'ancre cinématique ne recule pas.

Le tracker distingue `nowElapsedMs` (validation de fraîcheur au traitement) et `callbackReceivedElapsedMs` (âge réel de l'événement et watchdog). Les callbacks déjà acceptés en FIFO sont visibles par le watchdog même si leur exécution est différée. Un callback saturé/refusé ne renouvelle pas cette référence.

## 3. R4.8 — pipeline et cycle de vie

`GnssEventPipeline` possède un Handler d'entrée distinct et un worker de traitement. Sa file applicative est limitée à 512 tâches en attente. Les métriques distinguent les entrées invalides/volumineuses de la saturation de capacité et détaillent les canaux.

`stop()` ferme les nouvelles soumissions et draine les tâches acceptées par `quitSafely()`. La même instance est terminale et ne redémarre pas. L'activation logique des callbacks intervient synchroniquement sous `gnssProcessingLock` après vérification du pipeline actif, afin que les premiers callbacks ne soient pas écartés derrière une tâche d'activation postée plus tard.

`LocationBatchOrdering` détache les objets `Location`, borne les batches à 256 positions, rejette les éléments nuls et trie de façon stable sur `elapsedRealtimeNanos` seulement si tous les timestamps sont exploitables. Sinon, l'ordre du fournisseur est conservé. Un batch invalide est rejeté en entier.

## 4. Horodatage callback avant FIFO

Pour les callbacks Location, `elapsedRealtime()` est capturé avant copie et enqueue. Un batch compte comme un callback unique. L'âge du point le plus récent est calculé à la réception si tous les `elapsedRealtimeNanos` sont connus, non futurs et valides ; sinon il reste inconnu (`-1`).

Si un `Location` n'a pas de timestamp monotone, son repli `fixElapsed` est l'heure de réception du callback, et non l'heure tardive de traitement. La décision de fraîcheur continue d'utiliser l'instant du traitement, ce qui permet de rejeter un événement qui a vieilli dans la file.

Pour NMEA, le service capture à l'entrée `elapsedRealtime()` en ms, `elapsedRealtimeNanos()` en ns et `currentTimeMillis()` en heure civile. Les snapshots GGA/GSA, compteurs callback et CSV réutilisent ces horodatages. Aucune soustraction entre ces domaines n'est effectuée.

## 5. R4.9 — bornes d'entrée

- Phrase NMEA : 4 096 caractères maximum, rejet avant parsing/formatage.
- Ligne CSV brute : 65 536 caractères maximum, comptage et abandon avant mise en file.
- Tampon NMEA Expert : 200 lignes, 1 024 caractères par ligne, 32 Kio cumulés.
- Compteurs de longue durée : `long` pour les événements/lignes.

Les mesures brutes GNSS continuent sur leur worker et leur génération propres. Leur disponibilité peut dépendre des restrictions Android en arrière-plan.

## 6. R4.10 — diagnostics

L'écran Expert présente les soumissions/terminaisons, entrées invalides, saturations, attente FIFO, intervalles callback, âge du fix à réception et durées de traitement locales. La durée locale n'est pas une latence chipset/provider ; le diagnostic le précise.

La limite de 512 porte sur les tâches en attente dans le worker applicatif GNSS. Elle ne prétend pas limiter le Looper Android d'entrée, ni les files GPX/CSV/UI.

## 7. Fichiers principaux

Modifiés : workflow CI ; `ExpertActivity`, `FixQuality`, `GnssEventPipeline`, `MainActivity`, `MapActivity`, `NmeaParser`, `RawMeasurementsCsvLogger`, `TrackingService`, `TrackingState` ; tests `FixQualityTest`, `GnssEventPipelineTest`, `NmeaRobustnessTest`, `RawMeasurementsCsvLoggerTest` ; stub Android `Location` ; contrats statiques GNSS et snapshots.

Ajoutés : `LocationBatchOrdering.java`, `LocationBatchOrderingTest.java`, `TrackingStateNmeaBufferTest.java`, `verify_gnss_r47_r410.py`.

## 8. Résultats locaux

- JVM : **59 suites / 1 924 assertions / 0 échec**.
- Audit Android statique : **18 XML / 99 Java**, AAPT2/resources/manifest/SDK OK.
- Audit architecture carte hors ligne : **118 fichiers**, aucun moteur/provider raster.
- Snapshots position, GSA, GGA et satellites : OK.
- Cycle de vie/diagnostics et contrat R4.7–R4.10 : OK.
- Huit contrôles GPX/récupération/publication/rétention/gestion/vérification : OK.

Aucune commande Gradle/Android, compilation, Lint, ADB, instrumentation ou test sur appareil n'a été exécuté par l'assistant. La candidate doit être validée par l'utilisateur dans GitHub Actions.

## 9. Invariants et limites

GGA, GSA, GnssStatus et mesures brutes restent séparés. Aucune coordonnée, altitude, date GPS ou mesure manquante n'est inventée. Les horloges monotones et civiles restent distinctes. Aucun seuil de fix, schéma GPX, logique de récupération SAF, permission, dépendance, cartographie, WakeLock ou suppression automatique n'est modifié intentionnellement.

Les essais instrumentés, GNSS terrain, multi-OEM, longues sessions, consommation énergétique, force-stop et stockage/SAF réels restent reportés.
