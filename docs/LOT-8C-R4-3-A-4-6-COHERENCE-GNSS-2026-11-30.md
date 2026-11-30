# LOT 8C-R4.3 à R4.6 — cohérence GNSS, cycle de vie et diagnostics

**Date :** 30 novembre 2026  
**Base immédiate :** LOT 8C-R4.2, projet complet SHA-256 `14e98581111c3cfebda7a15eb6269d12a61e4aaf564fb315c6ce405bfe4a0c29`  
**Périmètre :** intégration en un seul lot des étapes R4.3, R4.4, R4.5 et R4.6.  
**État :** candidate JVM/statique préparée ; compilation Android et Lint à confirmer par l'utilisateur dans GitHub Actions.

## 1. Objectif et principes

Les quatre étapes sont liées : elles visent à empêcher l'assemblage de champs provenant de trames ou d'états d'abonnement différents, à fermer les courses entre callbacks et transitions de cycle de vie, puis à rendre les observations de fonctionnement visibles sans prétendre mesurer ce qu'Android ou le chipset ne rendent pas observable.

Le lot conserve les contrats des snapshots de position R4.1 et GSA R4.2. Il ne fusionne pas les sources NMEA et Android, ne fabrique aucune donnée GNSS et ne change ni les seuils de qualité, ni la politique de fix 2D/3D, ni le rejet `(0,0)`, ni les règles GPX.

## 2. R4.3 — instantané atomique GGA

`TrackingState.GgaSnapshot` réunit les éléments provenant d'une même phrase NMEA GGA :

- `fixQuality` et `qualityLabel` ;
- `satellitesReported` (le nombre annoncé dans GGA) ;
- `hdop` ;
- `elapsedMs`, date monotone de réception.

L'objet est immuable et publié via une seule référence `volatile`. La publication normalise les valeurs hors domaine : qualité inconnue si elle est hors plage, compteur borné, HDOP absent si négatif ou non fini et timestamp non négatif. `isFresh()` utilise exclusivement l'horloge monotone. Les getters de compatibilité restent disponibles, mais les setters historiques unitaires n'horodatent pas artificiellement un groupe incomplet : un état construit par setters séparés n'est pas présenté comme une phrase GGA fraîche.

Le chemin de production NMEA publie une GGA valide en une fois. `MainActivity` capture un snapshot par rendu et s'en sert pour la qualité de correction et comme source de secours HDOP. La qualité GGA et le type de fix GSA restent des informations différentes.

## 3. R4.4 — instantané atomique du statut satellites

`TrackingState.SatelliteSnapshot` réunit les champs issus d'un même `GnssStatus.Callback` Android :

- copie non modifiable de la liste `SatInfo` ;
- satellites vus (`seen`) et satellites utilisés dans le fix Android (`used`) ;
- nombre de constellations actives ;
- meilleur C/N0 observé ;
- compteurs de bandes observées ;
- DOP géométrique calculé à partir du statut courant ;
- `elapsedMs`, date monotone du callback.

La liste est copiée à la construction et exposée comme non modifiable. Les compteurs, la liste et le DOP sont remplacés par une seule référence `volatile`. Un statut vide remplace explicitement le précédent : les anciennes valeurs ne restent pas visibles comme si elles appartenaient au nouveau callback.

`TrackingService` calcule le modèle depuis un seul `GnssStatus` reçu. `MainActivity` capture un seul snapshot pour l'affichage du HUD, des compteurs, de la liste et du DOP. La décision de qualité utilisant les satellites travaille aussi depuis un statut daté unique.

**Distinctions préservées :**

- `satellitesReported` issu de GGA n'est pas assimilé à `usedInFix` Android ;
- satellites visibles ne signifie pas satellites utilisés dans la solution ;
- les capacités officielles de bandes du chipset restent séparées des fréquences/bandes effectivement observées dans le callback ;
- le DOP calculé géométrique reste distinct des DOP récepteur GSA et du HDOP GGA.

## 4. R4.5 — cycle de vie des abonnements GNSS

### 4.1 Snapshot d'abonnement

`TrackingState.GnssSubscriptionSnapshot` publie atomiquement :

- génération d'abonnement ;
- état des inscriptions Position, statut satellites, NMEA et mesures brutes ;
- activation logique des callbacks et état suspendu ;
- nombre de tentatives et dernier instant de tentative ;
- prochaine échéance de retry des abonnements principaux ;
- intervalle de position demandé ;
- instant de début de l'abonnement position courant ;
- prochaine échéance de retry des mesures brutes.

`coreComplete()` décrit uniquement la présence des trois inscriptions principales (position, satellites, NMEA). Les mesures brutes restent un canal distinct et optionnel ; leur absence ne transforme pas artificiellement l'état principal en échec.

### 4.2 Sérialisation des transitions

Les opérations d'inscription et de désinscription passent par `gnssProcessingLock`, également utilisé par les wrappers de callbacks. Le corps commun `subscribeSensorsLocked()` vérifie avant toute opération que le service est démarré, non détruit et non suspendu.

La suspension ferme d'abord la porte logique (`state.setSuspended(true)`) sous le verrou, ferme le segment si nécessaire, puis désinscrit les callbacks. Cela empêche un retry ou un changement de cadence de recréer un abonnement dans l'intervalle de transition.

Le changement de cadence invalide l'ancienne génération, retire l'ancien `LocationListener`, remet à zéro l'heure de début de l'abonnement, puis appelle le chemin commun d'inscription sous le même verrou. Une suspension ne peut donc pas s'intercaler entre l'invalidation et le remplacement.

Les générations Position, satellites et NMEA sont invalidées avant le retrait des callbacks. L'activation logique différée est vérifiée contre la génération courante ainsi que contre l'état running/destroying/suspended.

### 4.3 Canal des mesures brutes

Le canal `GnssMeasurementsEvent.Callback` dispose de sa propre `measurementCallbackGeneration` et conserve la référence exacte du callback enregistré. Le désabonnement invalide la génération avant de désenregistrer cette même référence. Un événement déjà placé dans l'Executor dédié est donc filtré s'il appartient à une génération obsolète.

Le traitement capture également l'identité du `RawMeasurementsCsvLogger` et sa génération. Avant d'ajouter un événement au CSV, le chemin vérifie que le logger est toujours le même et que sa génération n'a pas changé. Un événement retardé d'un ancien aperçu ou d'un ancien fichier ne peut pas contaminer un nouveau CSV.

Les exceptions d'exécution issues d'un événement OEM défectueux sont contenues dans le callback de mesures brutes, journalisées et signalées ; elles ne doivent pas interrompre le suivi de position ni tuer silencieusement le thread de traitement des mesures.

## 5. R4.6 — diagnostics GNSS fondés sur des observations

### 5.1 Compteurs et intervalles

`TrackingState.GnssCallbackDiagnosticsSnapshot` publie atomiquement, pour les canaux position, satellites, NMEA et mesures brutes :

- nombre de callbacks reçus ;
- heure monotone du dernier callback ;
- dernier intervalle observé et maximum d'intervalle observé.

Pour le callback Location, il enregistre aussi l'âge du fix au moment de sa livraison, calculé en comparant `Location.getElapsedRealtimeNanos()` à `SystemClock.elapsedRealtimeNanos()`. Une donnée sans timestamp monotone valide reste inconnue (`-1`) ; aucune comparaison avec `currentTimeMillis()` n'est faite.

### 5.2 Durées de traitement locales

Pour chacun des quatre canaux, le snapshot conserve la dernière et la plus grande durée du travail exécuté dans le callback de l'application, mesurée avec `elapsedRealtimeNanos()`.

Ces durées sont des métriques locales. Elles ne mesurent pas la latence interne du chipset, le temps de calcul de la solution GNSS, le délai de transport du fournisseur Android, ni un délai IPC exact. Le panneau Expert l'explique explicitement afin d'éviter une interprétation abusive.

### 5.3 Écran Expert

L'écran Expert expose :

- état de chaque abonnement et activation des callbacks ;
- état suspendu, génération, tentatives depuis le démarrage du service ;
- intervalle de position demandé et ancienneté de l'abonnement courant ;
- échéances des retries principaux et du canal brut, avec distinction d'un canal bloqué faute de support/permission/API ;
- compteurs, âge, dernier intervalle et intervalle maximal observé par canal ;
- durée de traitement locale dernière/maximale par canal ;
- âge du fix Location à réception ;
- âge et contenu du dernier snapshot GGA, GSA et statut satellites, en conservant les distinctions de source.

Le panneau est rafraîchi à 1 Hz même en l'absence de nouveaux callbacks afin que les âges continuent d'évoluer pendant un silence GNSS. La position de défilement du texte Expert est restaurée après ce rafraîchissement.

## 6. Tests JVM ajoutés et modifiés

Trois suites ciblées sont ajoutées :

- `TrackingStateGgaSnapshotTest` : valeur vide, bornes, fraîcheur, compatibilité sans faux horodatage, reset, immutabilité et 25 000 publications GGA corrélées concurrentes ;
- `TrackingStateSatelliteSnapshotTest` : copie défensive, liste non modifiable, séparation des compteurs, fraîcheur commune, remplacement par un statut vide, reset et 25 000 publications de statut satellites corrélées concurrentes ;
- `TrackingStateGnssRuntimeSnapshotTest` : état d'abonnement complet/partiel, génération et retries, compteurs/intervalles monotones par canal, âge du fix, durées locales, comportement face à un timestamp qui recule et reset.

`GnssQualityStateTest` est adapté à la nouvelle publication GGA. Les tests existants R4.1 (position) et R4.2 (GSA) restent exécutés.

La sérialisation des appels Android de cycle de vie ne peut pas être entièrement démontrée par les tests JVM purs sans exécuter un véritable `LocationManager`. Le contrôle structurel dédié vérifie donc les ordres critiques de verrouillage, d'invalidation de génération et de désinscription dans le code source. Les essais instrumentés et multi-OEM restent reportés.

## 7. Audits statiques et intégration GitHub

Nouveaux contrôles :

- `tools/verify_tracking_gga_snapshot.py` ;
- `tools/verify_tracking_satellite_snapshot.py` ;
- `tools/verify_gnss_lifecycle_diagnostics.py`.

Les contrôles R4.1 et R4.2 restent présents :

- `tools/verify_tracking_position_snapshot.py` ;
- `tools/verify_tracking_receiver_dop_snapshot.py`.

Les cinq gardes de contrat sont appelées par `.github/workflows/android-build.yml`. La garde cycle de vie vérifie notamment : suspension avant désinscription, retry bloqué pendant suspension/destruction, remplacement de cadence dans une seule section critique, invalidation des générations, callback brut exact enregistré/désenregistré, protection du logger CSV, présence des observations et limites diagnostiques.

## 8. Résultats effectivement exécutés

| Contrôle | Résultat R4.3–R4.6 |
|---|---:|
| `bash tools/run_jvm_tests.sh` | **57 suites / 1 862 assertions / 0 échec** |
| `python3 -m py_compile tools/*.py` | OK |
| `python3 tools/verify_android_project.py` | **18 XML / 98 sources Java**, AAPT2 et structure Android OK |
| `python3 tools/verify_offline_map_architecture.py` | **117 fichiers**, architecture locale/vectorielle OK |
| Ouverture GPX asynchrone | OK |
| Checkpoint GPX durable | OK |
| Récupération GPX | OK |
| Publication SAF | OK |
| Retry WorkManager | OK |
| Rétention | OK |
| Gestion des copies | OK |
| Vérification locale/SAF R2C.6 | OK |
| Snapshot position R4.1 | OK |
| Snapshot DOP GSA R4.2 | OK |
| Snapshot GGA R4.3 | OK |
| Snapshot satellites R4.4 | OK |
| Cycle de vie et diagnostics R4.5/R4.6 | OK |

Le runner régénère les fichiers `R.java` de test à partir des ressources, comportement prévu par `tools/run_jvm_tests.sh`. Les compteurs 57/1 862 remplacent ceux des livraisons précédentes pour cette candidate ; ils ne s'additionnent pas avec les lots historiques.

## 9. Compilation Android, Lint et essais réels

L'utilisateur a confirmé que R4.2 passe bien la compilation/les contrôles GitHub (« Prfait pour la compilation! »). Le SHA du commit validé et le numéro de run ne sont pas fournis.

**La candidate intégrée R4.3–R4.6 n'a pas encore été soumise à GitHub selon les informations disponibles.** Aucun `gradle`, `assembleDebug`, `lintDebug`, APK, test instrumenté, ADB ou test sur appareil n'a été exécuté par l'assistant. La compilation Android et Android Lint de cette candidate doivent être lancés par l'utilisateur via GitHub Actions.

Restent à effectuer lors d'une campagne séparée : tests Android réels sur versions/API prises en charge ; vérification GNSS terrain ; comportement des callbacks sur plusieurs fabricants ; cas de suspension/reprise/changement de cadence ; livraison réelle de mesures brutes en arrière-plan ; essais de permissions révoquées et de redémarrage du service.

## 10. Fichiers du code modifiés ou ajoutés par le lot

### Sources et UI modifiées

- `app/src/main/java/com/example/gpstest/TrackingState.java` — snapshots GGA/satellites/abonnements/diagnostics ; compteurs et durées monotones.
- `app/src/main/java/com/example/gpstest/TrackingService.java` — publications atomiques, transitions verrouillées, générations des callbacks bruts, garde de génération CSV et mesures temporelles locales.
- `app/src/main/java/com/example/gpstest/MainActivity.java` — capture/consommation cohérente des snapshots GGA et satellites.
- `app/src/main/java/com/example/gpstest/ExpertActivity.java` — panneau de diagnostic et rafraîchissement des âges.

### Tests modifiés ou ajoutés

- modifié : `tests/GnssQualityStateTest.java` ;
- ajouté : `tests/TrackingStateGgaSnapshotTest.java` ;
- ajouté : `tests/TrackingStateSatelliteSnapshotTest.java` ;
- ajouté : `tests/TrackingStateGnssRuntimeSnapshotTest.java`.

### Gardes statiques

- modifié : `tools/verify_tracking_position_snapshot.py` ;
- modifié : `tools/verify_tracking_receiver_dop_snapshot.py` ;
- ajouté : `tools/verify_tracking_gga_snapshot.py` ;
- ajouté : `tools/verify_tracking_satellite_snapshot.py` ;
- ajouté : `tools/verify_gnss_lifecycle_diagnostics.py`.

### Workflow et documents

- `.github/workflows/android-build.yml` — exécution des trois nouveaux contrôles R4.3 à R4.6, en plus des gardes position/GSA.
- `README.md` — état opérationnel et compteurs de la candidate intégrée.
- `docs/LOT-8C-R4-3-A-4-6-COHERENCE-GNSS-2026-11-30.md` — présente note.
- `GPS-Test-LOT-8C-R4-3-R4-6-RESULTATS.txt` et `LISEZ-MOI-LOT-8C-R4-3-R4-6.md` — résultats et consignes.
- `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-11-30-MAJ19.md` — dossier de reprise consolidé.

## 11. Invariants explicitement préservés

1. GGA, GSA, `GnssStatus` Android et capacité officielle du chipset restent des sources distinctes.
2. Le nombre de satellites annoncé en GGA n'est pas `usedInFix`.
3. Les DOP récepteur ne sont pas le DOP géométrique calculé.
4. Aucun timestamp monotone n'est soustrait d'une heure civile.
5. Un callback d'une ancienne génération ne peut pas réactiver une souscription obsolète.
6. Un événement de mesures brutes ancien ne peut pas être versé dans un nouveau CSV.
7. L'absence de mesure brute ne bloque pas la position GNSS si les abonnements principaux restent opérationnels.
8. Les métriques d'application ne prétendent pas révéler la latence du chipset ou du fournisseur Android.
9. Aucun `WAKE_LOCK`, permission, dépendance, moteur cartographique raster ou accès réseau supplémentaire n'est ajouté.
10. Aucune modification du schéma GPX, du nettoyage, de la récupération SAF, de la politique `(0,0)` ou des seuils de qualité n'est intentionnelle dans ce lot.

## 12. Prochaine étape

Intégrer le correctif à la racine du dépôt local, puis laisser GitHub Actions valider exactement le commit. Vérifier séparément les jobs JVM, `:app:assembleDebug` et Android Lint et conserver le rapport complet, y compris les avertissements. Après confirmation utilisateur, poursuivre l'audit R4 avec les autres sources/cycles encore non couverts, puis planifier une campagne instrumentée/terrain distincte. Ne pas considérer les diagnostics statiques comme validation du comportement GNSS réel.

**Fin du LOT 8C-R4.3 à R4.6 — candidate JVM/statique : 57 suites / 1 862 assertions / 0 échec ; validation Android/Lint GitHub à effectuer par l'utilisateur.**
