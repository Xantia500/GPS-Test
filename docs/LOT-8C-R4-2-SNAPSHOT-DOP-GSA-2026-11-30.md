# LOT 8C-R4.2 — publication atomique d'un instantané DOP récepteur GSA

Date : 30 novembre 2026  
Base : LOT 8C-R4.1, dont la validation GitHub a été confirmée par l'utilisateur  
Portée : cohérence multi-champs des données provenant d'une même trame NMEA GSA entre `TrackingState`, `TrackingService` et `MainActivity`.

## 1. Constat à l'origine du lot

`TrackingState.setReceiverDop()` mettait déjà à jour ensemble, sous synchronisation, HDOP, VDOP, PDOP, type de fix GSA (1/2D/3D) et horodatage monotone. Cependant, les consommateurs récupéraient ces valeurs au moyen de plusieurs getters de fraîcheur distincts (`getFreshRxHdop`, `getFreshRxVdop`, `getFreshRxPdop`, `getFreshNmeaFixType`). Chaque getter était individuellement synchronisé, mais la séquence de plusieurs appels ne constituait pas une lecture transactionnelle : une nouvelle trame GSA pouvait être publiée entre deux lectures.

Le bandeau, les valeurs détaillées et une décision d'altitude ou une écriture GPX pouvaient donc, en présence d'un callback concurrent, mélanger des champs issus de deux trames différentes.

## 2. Modèle `TrackingState.ReceiverDopSnapshot`

Le lot ajoute une classe imbriquée `public static final class ReceiverDopSnapshot` avec cinq champs `public final` :

- `hdop`, `vdop`, `pdop` : valeurs fournies par la trame GSA ;
- `fixType` : 1 = aucun fix, 2 = 2D, 3 = 3D, 0 = inconnu ou hors domaine ;
- `elapsedMs` : temps monotone de réception de cette trame, en millisecondes.

`TrackingState` possède une seule référence `private volatile ReceiverDopSnapshot receiverDop`. `snapshotReceiverDop()` effectue une lecture volatile unique. Le producteur `setReceiverDop()` construit un nouvel objet puis remplace cette référence en une seule publication. Une référence déjà capturée reste immuable même après l'arrivée d'une trame plus récente.

La méthode `isFresh(nowElapsedMs, maxAgeMs)` et les accès `freshHdop`, `freshVdop`, `freshPdop`, `freshFixType` évaluent toutes les valeurs par rapport au même `elapsedMs`. Une trame périmée renvoie `NaN` pour les DOP et `0` pour la dimension ; une horloge monotone antérieure à la réception ne peut pas rendre la trame fraîche.

Les anciens getters `getFreshRxHdop/Vdop/Pdop()` et `getFreshNmeaFixType()` sont conservés pour compatibilité et délèguent désormais au snapshot courant. Les setters historiques unitaires `setRxHdop/Vdop/Pdop()` restent présents et reconstruisent un instantané copy-on-write en conservant les autres champs et l'horodatage existant. Ils ne sont utilisés par aucun chemin de production actuel ; ils ne doivent pas être employés pour publier une trame GSA complète. `resetSession()` remet le groupe GSA à l'état vide en une seule publication.

## 3. `MainActivity` — un instantané partagé par rendu

Au début de `renderState()`, l'activité capture :

1. un `PositionSnapshot` (contrat livré par R4.1) ;
2. un `ReceiverDopSnapshot` ;
3. puis l'instant monotone de rendu.

L'horloge est lue après le snapshot GSA afin qu'une trame publiée juste avant la capture ne soit pas considérée périmée parce que son timestamp serait postérieur à une lecture d'horloge légèrement antérieure.

Le même `ReceiverDopSnapshot` et le même instant monotone sont passés à `renderHud()` et utilisés pour le texte d'altitude 2D, la dimension GSA, les HDOP/VDOP/PDOP du panneau DOP. Le rendu ne relit donc plus les getters GSA l'un après l'autre.

Le HDOP GGA reste une source distincte de secours si le HDOP GSA est absent, non fini, non positif ou périmé. Le libellé de qualité de correction GGA reste indépendant de la dimension GSA. Le lot ne fusionne pas artificiellement ces deux familles de phrases NMEA.

## 4. `TrackingService` — un snapshot par callback de position

Au début du traitement d'un callback `Location`, le service capture une référence `ReceiverDopSnapshot` et la réutilise pour :

- déterminer si la trame GSA récente déclare explicitement un fix 2D, afin de ne pas enregistrer une altitude OEM dans ce cas ;
- fournir le HDOP du récepteur au `TrackPoint` GPX si cette valeur GSA est encore fraîche.

Les deux usages sont donc cohérents avec la même trame GSA et le même timestamp monotone `nowElapsed` du callback de position. Aucun changement n'est apporté aux règles de `FixQuality`, à l'échantillonnage GPX, aux horloges, aux segments ou à la sérialisation.

Les callbacks GNSS/NMEA gardent leur sérialisation actuelle par `gnssProcessingLock` et le pipeline GNSS. Le snapshot documente et protège aussi le contrat à la frontière entre le thread service et les lecteurs UI.

## 5. Comportements et invariants préservés

R4.2 ne modifie pas :

- le parsing des phrases GSA/GGA/NMEA ni les règles de checksum ;
- la distinction entre la dimension GSA et la qualité GGA (GPS/DGPS/RTK) ;
- l'utilisation du HDOP GGA comme solution de secours lorsque le HDOP GSA n'est pas exploitable ;
- la fenêtre de fraîcheur actuelle de 5 000 ms des consommateurs concernés ;
- les critères de fix horizontal/2D/3D, la politique `(0,0)`, les seuils de qualité et le rejet des valeurs non fiables ;
- le calcul DOP géométrique `DopCalculator`, qui conserve son objet immuable et son horodatage propre ;
- l'acquisition `LocationManager` / `GPS_PROVIDER`, les générations de callbacks, le foreground service et les fréquences ;
- la publication atomique de position R4.1, GPX, récupération, SAF, rétention, cartes Mapsforge ou permissions.

Aucune valeur DOP, dimension de fix ou date n'est inventée. Une trame périmée ou issue d'une horloge incohérente reste indisponible.

## 6. Tests JVM ajoutés

Nouvelle suite : `tests/TrackingStateReceiverDopSnapshotTest.java`.

Elle vérifie :

- l'état vide au démarrage et le reset atomique de session ;
- la cohérence HDOP/VDOP/PDOP/type de fix/timestamp ;
- la fraîcheur exacte à la limite, l'expiration après la limite et le rejet d'un `now` antérieur à la réception ;
- la stabilité d'un ancien instantané après une publication plus récente ;
- la compatibilité des anciens getters de fraîcheur et setter unitaire HDOP ;
- le refus d'un type GSA hors domaine (dimension inconnue, sans normalisation permissive) ;
- une concurrence entre un écrivain publiant 25 000 trames corrélées et un lecteur qui vérifie que les cinq champs proviennent toujours de la même génération.

Le test est pur Java, sans Android, réseau, GPS ou appareil.

## 7. Garde statique GitHub Actions

Nouveau script : `tools/verify_tracking_receiver_dop_snapshot.py`.

Il vérifie le modèle immuable, la référence volatile unique, la publication entière, le calcul de fraîcheur à partir du même timestamp, la capture unique dans `TrackingService` et `MainActivity`, le partage avec `renderHud()`, ainsi que l'absence des anciens getters GSA distincts dans ces deux chemins de production.

Le contrat R4.1 `tools/verify_tracking_position_snapshot.py` est ajusté pour accepter la nouvelle signature de `renderHud(position, receiverDop, renderElapsedMs)` tout en continuant à imposer le partage du même `PositionSnapshot` dans le rendu.

Le workflow ajoute l'étape `Verify atomic GNSS receiver DOP snapshot contract`. Ces garde-fous statiques ne remplacent ni Android Lint ni la compilation Android.

## 8. Résultats effectivement exécutés sur la candidate R4.2

| Contrôle | Résultat observé |
|---|---:|
| `bash tools/run_jvm_tests.sh` | **54 suites / 1 818 assertions / 0 échec** |
| `python3 -m py_compile tools/*.py` | OK |
| `python3 tools/verify_android_project.py` | **18 XML / 98 sources Java**, AAPT2 et structure Android OK |
| `python3 tools/verify_offline_map_architecture.py` | **117 fichiers**, aucun moteur ou fournisseur raster |
| Contrat ouverture GPX asynchrone | OK |
| Contrat checkpoint GPX durable | OK |
| Contrat récupération GPX | OK |
| Contrat publication SAF | OK |
| Contrat reprise persistante WorkManager | OK |
| Contrat rétention | OK |
| Contrat écran gestion des copies | OK |
| Contrat vérification locale/SAF R2C.6 | OK |
| Contrat snapshot position R4.1 | OK |
| Contrat snapshot DOP GSA R4.2 | OK |

Le total 54/1 818 est celui du snapshot R4.2 ; il remplace les compteurs des versions précédentes pour cette candidate et ne s'additionne pas avec eux. Le script JVM régénère `R.java` factice conformément à son fonctionnement prévu.

## 9. Compilation Android, Lint et essais réels

L'utilisateur a confirmé que la version R4.1 ne présentait aucun problème après sa validation GitHub. Le numéro de run et le SHA du commit validé ne sont pas communiqués.

**La candidate R4.2 n'a pas été compilée par l'assistant.** Aucune commande Gradle/Android, `assembleDebug`, `lintDebug`, APK, test instrumenté, ADB ou essai sur appareil n'a été exécuté. La compilation Android et Android Lint de R4.2 restent à effectuer par l'utilisateur via GitHub Actions.

Les essais GNSS sur téléphone restent nécessaires pour valider les fournisseurs OEM, les cadences, les interleavings réels de callbacks, les pertes de signal et les transitions de cycle de vie. Les tests JVM établissent le contrat du modèle Java, pas le comportement de chaque pile GNSS Android.

## 10. Fichiers du LOT R4.2

- `app/src/main/java/com/example/gpstest/TrackingState.java` — nouveau modèle `ReceiverDopSnapshot`, publication volatile unique, adaptateurs de compatibilité et reset.
- `app/src/main/java/com/example/gpstest/TrackingService.java` — capture unique par callback position, réutilisée pour dimension et HDOP GPX.
- `app/src/main/java/com/example/gpstest/MainActivity.java` — snapshot GSA capturé une fois par rendu et transmis au bandeau.
- `tests/TrackingStateReceiverDopSnapshotTest.java` — tests JVM, dont test concurrent sur 25 000 trames.
- `tools/verify_tracking_receiver_dop_snapshot.py` — audit structurel R4.2.
- `tools/verify_tracking_position_snapshot.py` — adaptation de la garde R4.1 à la signature de rendu étendue.
- `.github/workflows/android-build.yml` — étape du contrôle R4.2.
- `README.md`, `GPS-Test-LOT-8C-R4-2-RESULTATS.txt`, `LISEZ-MOI-LOT-8C-R4-2.md` et le dossier MAJ18.

## 11. Suite proposée dans R4

Après validation GitHub de R4.2, poursuivre l'audit des autres groupes de données GNSS partagées. Le prochain candidat précis est le groupe GGA (`fixQuality` + `ggaHdop` + horodatage) : vérifier s'il doit être publié et lu comme un même instantané de phrase, sans le fusionner avec GSA. Ensuite, examiner le snapshot cohérent des statistiques satellites (`satellitesSeen`, `satellitesUsed`, constellations et liste), puis les transitions d'abonnements et diagnostics de latence. Toute évolution doit garder la distinction source/horodatage et ne jamais fabriquer une donnée.

Les diagnostics de cadence, fournisseur et énergie restent différés jusqu'à définition de mesures fiables. Aucun `WAKE_LOCK` ne doit être ajouté sans campagne comparative sur appareil réel.

**Fin du LOT 8C-R4.2 — candidate JVM/statique validée localement : 54 suites / 1 818 assertions / 0 échec ; compilation Android/Lint GitHub par l'utilisateur en attente.**
