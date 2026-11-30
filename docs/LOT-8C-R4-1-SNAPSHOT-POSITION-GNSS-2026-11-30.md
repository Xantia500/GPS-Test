# LOT 8C-R4.1 — Publication atomique d'un instantané de position GNSS

Date : 30 novembre 2026  
Base : LOT 8C-R2C.6, dont la compilation GitHub a été confirmée par l'utilisateur  
Portée : cohérence de la position partagée entre `TrackingService`, `MainActivity` et `MapActivity`.

## 1. Constat à l'origine du lot

`TrackingState` exposait plusieurs champs de position indépendants (`latitude`, `longitude`, `altitude`, `accuracy`, `speedMps`, `bearingDeg`, `hasFix`, `hasAltitudeFix`). Chaque valeur était `volatile`, mais le service écrivait les champs les uns après les autres et les écrans les lisaient séparément.

La visibilité individuelle des champs `volatile` ne garantit pas qu'un lecteur obtienne un ensemble issu du même callback `Location`. Entre deux lectures, le service pouvait publier le fix suivant : l'interface pouvait alors réunir, par exemple, une latitude d'un fix et une longitude ou une précision d'un autre.

Le lot traite exclusivement le partage de l'objet « position ». Il ne transforme pas l'ensemble de `TrackingState` en transaction globale : état du signal, âge du fix, satellites, compteurs, NMEA et états GPX restent des informations distinctes avec leurs propres contrats.

## 2. Modèle `PositionSnapshot`

Dans `app/src/main/java/com/example/gpstest/TrackingState.java`, le lot ajoute `public static final class PositionSnapshot`. Ses champs sont `public final` :

- `hasFix` ;
- `latitude` et `longitude` ;
- `altitude` ;
- `accuracy` ;
- `speedMps` et `bearingDeg` ;
- `hasAltitudeFix`.

L'état courant est détenu par une unique référence `private volatile PositionSnapshot position`. `snapshotPosition()` renvoie cette référence immuable. Le producteur construit un nouvel objet puis remplace la référence volatile en une seule publication ; un lecteur qui conserve la référence ne voit jamais cet objet muter.

Les méthodes qui remplacent ou modifient cette référence sont synchronisées pour éviter qu'une mise à jour copy-on-write concurrente perde la modification d'un autre écrivain. `resetSession()` utilise également une remise à zéro synchronisée du snapshot.

Les getters/setters historiques restent présents pour compatibilité avec le code existant. Les setters qui reconstruisent l'instantané sont synchronisés. Les écrans Android concernés ne doivent plus assembler une position à partir de ces getters individuels : ils doivent capturer une seule référence avec `snapshotPosition()` et en lire tous les champs nécessaires.

## 3. Publication par `TrackingService`

### 3.1 Fix accepté

Le service n'effectue plus une séquence de setters `setLatitude`, `setLongitude`, `setAltitude`, `setAccuracy`, `setSpeedMps` et `setBearingDeg` pour publier un fix.

Il appelle `publishAcceptedPosition(...)`, opération synchronisée qui :

1. capture l'instantané courant ;
2. conserve l'altitude précédente lorsque le nouveau `Location` ne fournit pas une altitude finie et utilisable ;
3. construit un nouvel instantané contenant latitude, longitude, altitude retenue ou renouvelée, précision, vitesse, cap et état vertical ;
4. publie le nouvel instantané en une seule affectation de référence.

`hasAltitudeFix` reste indépendant de la présence d'une ancienne altitude conservée. Un fix 2D demeure un fix horizontal accepté : aucune altitude artificielle n'est créée et la dernière altitude 3D connue n'est pas effacée simplement parce que le fix courant ne la mesure pas.

### 3.2 Fix perdu, suspension et fournisseur désactivé

`markFixUnavailable(clearMotion)` publie l'invalidation du fix sans supprimer les dernières coordonnées connues. Selon le contexte, il conserve ou invalide aussi vitesse et cap dans la même opération :

- révocation de permission et désactivation du fournisseur : les coordonnées et valeurs de mouvement historiques restent présentes, comme avant ;
- suspension du suivi : le fix devient indisponible et vitesse/cap sont mis à `NaN` dans le même instantané, comme avant.

L'état de réception `signalOk`, les durées de perte et les raisons de rejet restent des indicateurs distincts. Le lot ne les incorpore pas au `PositionSnapshot` et ne change pas la politique de fix.

## 4. Lecteurs migrés

### `MainActivity`

`renderState()` capture une seule fois `TrackingState.PositionSnapshot` au début du rendu. Le même objet est transmis à `renderHud(position)` et utilisé pour les coordonnées, altitude, précision, vitesse, cap, datum, UTM et calculs astronomiques de ce rendu. Le bandeau ne relit donc plus `hasAltitudeFix()` séparément.

`refreshDeclination()` capture également un snapshot avant d'utiliser latitude, longitude et altitude.

### `MapActivity`

Les méthodes suivantes capturent chacune un snapshot unique avant de lire les champs nécessaires :

- `updateMyPosition()` : latitude et longitude ;
- `updateOfflineMapNotice()` : coordonnées comparées à la couverture des cartes ;
- `updateMapOrientation()` : latitude, longitude et altitude pour la déclinaison.

`signalOk` reste lu séparément pour distinguer la dernière position connue d'un signal actuellement fiable ; la carte garde donc sa distinction entre position affichable et fraîcheur du signal.

## 5. Comportements et invariants préservés

Ce lot ne modifie pas :

- `LocationManager`, `GPS_PROVIDER`, la cadence nominale ou les abonnements GNSS ;
- les critères `FixQuality`, la politique du fix 2D ou le rejet applicatif de `(0,0)` ;
- les timestamps monotones/civils ;
- l'échantillonnage, la segmentation, l'écriture, le checkpoint ou la récupération GPX ;
- la cartographie Mapsforge et le fonctionnement hors ligne ;
- les permissions, le foreground service, WorkManager, les registres de récupération ou de rétention.

Aucune donnée GNSS n'est calculée ou fabriquée. Les anciennes valeurs restent conservées après une perte de signal, mais sont toujours distinguées de la fraîcheur via `signalOk`.

## 6. Tests JVM ajoutés

Nouvelle suite : `tests/TrackingStatePositionSnapshotTest.java`.

Elle vérifie :

- l'état vide après démarrage d'une session ;
- la cohérence du premier instantané et des getters historiques ;
- la conservation atomique de l'altitude en l'absence de nouvelle altitude fiable ;
- la distinction entre altitude conservée et `hasAltitudeFix=false` ;
- l'immuabilité d'un instantané déjà lu ;
- l'invalidation du fix sans destruction des dernières coordonnées ;
- l'invalidation facultative de vitesse et cap pendant une suspension ;
- la remise à zéro complète au démarrage d'une nouvelle session ;
- une concurrence entre un écrivain publiant 25 000 positions corrélées et un lecteur qui vérifie que latitude, longitude, altitude, précision, vitesse et cap appartiennent à la même publication.

Le test de concurrence utilise des valeurs corrélées déterministes et n'attend aucun appareil Android.

## 7. Garde statique CI

Nouveau script : `tools/verify_tracking_position_snapshot.py`, ajouté au workflow `.github/workflows/android-build.yml` avant les tests JVM.

Il contrôle la présence du modèle immuable, de la référence volatile, de la publication et de l'invalidation synchronisées, l'utilisation du même snapshot par le bandeau et les données de `MainActivity`, ainsi que l'absence de getters de position individuels dans les écrans et de setters séparés du fix dans `TrackingService`.

Ce contrôle protège le contrat structurel ; il ne remplace ni Android Lint ni la compilation Android.

## 8. Résultats effectivement exécutés sur la candidate R4.1

| Contrôle | Résultat observé |
|---|---:|
| `python3 tools/run_jvm_tests.py` | **53 suites / 1 801 assertions / 0 échec** |
| `python3 -m py_compile tools/*.py` | OK |
| `python3 tools/verify_android_project.py` | **18 XML / 98 sources Java**, AAPT2 et structure Android OK |
| `python3 tools/verify_offline_map_architecture.py` | **117 fichiers**, aucun moteur/provider raster |
| Contrat ouverture GPX asynchrone | OK |
| Contrat checkpoint GPX durable | OK |
| Contrat récupération GPX | OK |
| Contrat publication SAF | OK |
| Contrat reprise persistante WorkManager | OK |
| Contrat rétention | OK |
| Contrat écran gestion des copies | OK |
| Contrat vérification locale/SAF R2C.6 | OK |
| Contrat snapshot position R4.1 | OK |

Ces chiffres sont ceux de la candidate R4.1 après ajout du test. Ils remplacent, pour cette candidate uniquement, les compteurs antérieurs de R2C.6 ; ils ne s'additionnent pas avec les anciennes campagnes.

## 9. Validation Android et limites

L'utilisateur a confirmé que la compilation GitHub de R2C.6 était réussie. Le numéro de run et le SHA du commit validé ne sont pas fournis dans cette conversation.

**La candidate R4.1 n'a pas été compilée par l'assistant.** Aucune commande Gradle/Android, `assembleDebug`, `lintDebug`, APK, test instrumenté, ADB ou essai téléphone n'a été exécuté. La validation Android et Lint de R4.1 doit être réalisée par l'utilisateur via GitHub Actions.

Les tests sur téléphone restent nécessaires pour vérifier le comportement GNSS réel, les différences OEM, les callbacks réellement concurrents, les cycles permission/fournisseur et les états de veille. Les tests JVM prouvent la cohérence du modèle Java et les contrats locaux, pas le comportement de chaque pile GNSS Android.

## 10. Fichiers du lot

- `app/src/main/java/com/example/gpstest/TrackingState.java` — nouveau modèle `PositionSnapshot`, publication, conservation altitude et invalidation synchronisées.
- `app/src/main/java/com/example/gpstest/TrackingService.java` — publication acceptée et invalidation groupées.
- `app/src/main/java/com/example/gpstest/MainActivity.java` — snapshot unique pour le rendu principal et le bandeau.
- `app/src/main/java/com/example/gpstest/MapActivity.java` — snapshot unique dans les lecteurs de position cartographique.
- `tests/TrackingStatePositionSnapshotTest.java` — tests JVM dont test concurrent de 25 000 publications.
- `tools/verify_tracking_position_snapshot.py` — audit structurel.
- `.github/workflows/android-build.yml` — exécution de l'audit R4.1.
- `README.md`, `GPS-Test-LOT-8C-R4-1-RESULTATS.txt`, `LISEZ-MOI-LOT-8C-R4-1.md` et le dossier MAJ17.

## 11. Suite proposée dans R4

Après validation GitHub, poursuivre la revue de `TrackingState` par domaines, sans convertir tout l'objet partagé en transaction globale : examiner les autres couples de champs multi-écrivains/lecteurs, les groupes de fraîcheur GNSS/NMEA, les transitions de cycle de vie, les compteurs et leur sérialisation. Ajouter les diagnostics cadence demandée/reçue, âge, latence, fournisseur et abonnements seulement après avoir défini leurs sources et leur coût. Aucun WakeLock ou stratégie d'économie d'énergie ne doit être ajouté sans mesures sur appareils réels.

**Fin du LOT 8C-R4.1 — candidate locale JVM/statique validée ; compilation Android/Lint GitHub par l'utilisateur en attente.**
