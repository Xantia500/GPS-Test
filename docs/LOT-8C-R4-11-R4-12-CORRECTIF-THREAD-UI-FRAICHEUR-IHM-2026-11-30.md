# LOT 8C-R4.11 / R4.12 — thread UI, fraîcheur GNSS et lisibilité

Date : 30 novembre 2026  
Base immédiate : LOT 8C-R4.7 à R4.10, projet complet SHA-256 `d052dfb4834e632614d572a2354cf07f7d91d27c8895411b8412519cb42da691`  
Portée : correction P1 de notification depuis callback GNSS brut ; présentation explicite des données satellites anciennes ; conservation lisible de la dernière position ; couleurs textuelles sémantiques et contrôlées en thème clair/sombre.

## 1. Résumé

Le lot corrige un chemin de notification UI dangereux dans le callback de mesures GNSS brutes et applique à l'écran principal la fraîcheur déjà disponible dans le modèle `SatelliteSnapshot`. Il améliore aussi la présentation de la dernière position connue et sépare les couleurs de texte sémantiques des couleurs décoratives de signal.

Aucun changement n'est apporté aux seuils d'acceptation GNSS, à la sélection GPS_PROVIDER, aux sources GGA/GSA/GnssStatus, à la logique d'échantillonnage GPX, aux seuils de segmentation, à l'architecture SAF, ni aux règles de rejet des coordonnées. Les données périmées sont conservées comme historique et ne sont pas transformées en mesures actuelles.

## 2. R4.11 — correction de notification UI depuis le callback de mesures brutes

### Symptôme et risque

`GnssMeasurementsEvent.Callback` peut s'exécuter sur le worker GNSS dédié. Le bloc `catch (RuntimeException)` de `TrackingService.createRegisteredMeasurementsCallback()` enregistre l'erreur dans `TrackingState`. Une notification synchrone des listeners depuis ce bloc ferait exécuter les observateurs d'Activity sur le thread du callback. `MainActivity` contient des listeners qui mettent à jour des vues ; Android exige que ces accès aient lieu sur le thread principal.

### Correction

- Retrait de l'appel direct à `state.notifyChanged()` dans le `catch` du callback de mesures.
- Conservation de l'enregistrement du statut et du type d'erreur dans l'état partagé.
- Le bloc `finally` mesure toujours la durée de traitement, puis appelle `notifyTrackingStateChanged()`.
- Cette méthode coalesce les rafraîchissements rapprochés avec `AtomicBoolean`, poste sur le `Handler` principal, puis appelle `state.notifyChanged()` depuis ce Handler.
- Le Javadoc de `TrackingState.notifyChanged()` décrit désormais son vrai contrat : notification synchrone sur le thread appelant. Il impose explicitement aux producteurs asynchrones de dispatcher au préalable lorsqu'un listener peut toucher une vue Android.

Le contrôle `tools/verify_gnss_ui_dispatch.py` protège la voie de callback : absence de notification directe dans le catch, diagnostic conservé, chemin `finally`, Handler principal et coalescence.

## 3. R4.12 — fraîcheur des données satellites

### Modèle de présentation

Nouvelle classe pure Java `SatelliteStatusPresentation` avec les états :

- `NOT_RECEIVED` : aucun statut horodaté reçu ;
- `CURRENT` : snapshot dans la fenêtre de fraîcheur ;
- `STALE` : snapshot plus ancien que la fenêtre ;
- `FUTURE_TIMESTAMP` : timestamp monotone futur incohérent ;
- `INVALID_WINDOW` : fenêtre de fraîcheur absente ou invalide.

La fenêtre est calculée avec `GnssAcquisitionConfig.statusFreshnessMs(Prefs.readGnssIntervalMs(this))`, c'est-à-dire la même politique dynamique que le service pour juger la fraîcheur du statut satellite. Les soustractions utilisent exclusivement `elapsedRealtime()` ; aucun mélange avec l'heure civile n'est fait.

### Interface

- `MainActivity` capture une seule fois `SatelliteSnapshot` et l'heure monotone de rendu.
- Les compteurs, bandes, CN0 et constellation restent consultables comme dernière observation, mais une note visible les qualifie d'historiques dès qu'ils sont périmés.
- Le bandeau compact n'affiche plus un décompte de satellites comme actuel après péremption ; le `contentDescription` indique l'état correspondant.
- L'absence de première trame et les horodatages incohérents ont des messages distincts.
- Aucune valeur historique n'est remise artificiellement à zéro simplement parce que le callback s'est tu.

Le contrôle `tools/verify_satellite_freshness_presentation.py` vérifie les cinq états, l'emploi de la politique temporelle dynamique, les ressources, le rendu du panneau et du bandeau, et l'absence de réduction d'opacité du groupe de position.

## 4. R4.12 — dernière position connue et lisibilité

- Suppression de la réduction d'opacité `grpPosition.setAlpha(0.35f)`.
- Les coordonnées restent lisibles ; leur validité courante est portée par le statut et par une note dédiée, pas par une dégradation visuelle ambiguë.
- `FixQuality.TrackerSnapshot` capture `snapshotElapsedMs`, instant monotone du snapshot des âges.
- `ageSinceLastGoodAt(nowElapsedMs)` recalcule l'âge à l'instant de rendu depuis l'âge capturé et l'écart monotone. Il refuse les temps négatifs/antérieurs et protège le dépassement de `long`.
- Les messages distinguent dernière position pendant l'enregistrement, dernière position hors enregistrement, âge indisponible et absence de premier fix. Le texte d'absence de fix précise qu'aucun point GPX n'est ajouté avant un fix valide.
- Cette présentation ne change pas le filtre qui décide si un point est réellement écrit dans le GPX.

## 5. R4.12 — couleurs de texte sémantiques

Nouveaux tokens déclarés dans les deux palettes :

- `gps_text_warning` ;
- `gps_text_error` ;
- `gps_text_success`.

Ils remplacent les couleurs décoratives `gps_warn`, `gps_amber`, `gps_red`, `gps_danger` et `gps_green` lorsqu'elles étaient utilisées pour du texte XML ou du texte dynamique dans les vues concernées. Les accents graphiques, barres de signal, traits et dessins Canvas conservent leurs couleurs dédiées ; les couleurs de trace sur carte ne sont pas changées.

Le script `tools/verify_text_contrast.py` calcule le contraste WCAG à partir des couleurs opaques réellement déclarées pour les tokens warning/error/success sur les surfaces principales `gps_bg` et `gps_card`, en mode clair et sombre, et exige au moins 4,5:1. Résultats mesurés :

| Palette / token | `gps_bg` | `gps_card` |
|---|---:|---:|
| Clair — warning | 6,47:1 | 5,63:1 |
| Clair — error | 6,22:1 | 5,41:1 |
| Clair — success | 7,48:1 | 6,52:1 |
| Sombre — warning | 12,46:1 | 11,02:1 |
| Sombre — error | 6,47:1 | 5,72:1 |
| Sombre — success | 8,56:1 | 7,57:1 |

**Limite explicite :** ce calcul couvre les trois tokens sémantiques et les deux surfaces communes. Il ne prouve pas le contraste de chaque texte sur chaque drawable, image, état activé/désactivé, surimpression ou arrière-plan personnalisé. Une vérification visuelle et instrumentée sur appareils reste nécessaire. Le lot ne prétend pas résoudre toute l'accessibilité de l'application.

## 6. Tests ajoutés ou adaptés

- `SatelliteStatusPresentationTest` : absence de données, borne exacte de fraîcheur, péremption, arrondi d'âge, timestamp futur, fenêtre invalide et conservation des valeurs historiques.
- `FixQualityTest` : âge au moment du snapshot, progression de l'âge sans nouveau tick watchdog, rejet d'un instant antérieur.
- `GnssQualityStateTest` : attentes mises à jour vers les couleurs sémantiques.
- Garde statique de la notification UI GNSS.
- Garde statique de la fraîcheur satellites et du statut de position historique.
- Garde statique des ratios de contraste des palettes.

## 7. Résultats effectivement exécutés

- `bash tools/run_jvm_tests.sh` : **60 suites / 1 936 assertions / 0 échec**.
- `python3 -m py_compile tools/*.py` : réussi.
- `python3 tools/verify_android_project.py` : **18 XML / 100 sources Java**, AAPT2 et ressources cohérents.
- `python3 tools/verify_offline_map_architecture.py` : **119 fichiers**, aucun moteur ou fournisseur de tuiles raster.
- `verify_gnss_ui_dispatch.py` : réussi.
- `verify_satellite_freshness_presentation.py` : réussi.
- `verify_text_contrast.py` : réussi, tous les ratios couverts supérieurs à 4,5:1.
- Contrats `verify_tracking_satellite_snapshot.py`, `verify_gnss_lifecycle_diagnostics.py`, `verify_gnss_r47_r410.py` : réussis.
- Tous les scripts `tools/verify_gpx_*.py` : réussis.

Les tests JVM couvrent le code Java autonome et les contrats simulés ; les scripts statiques inspectent les structures et invariants du projet. Ils ne remplacent pas AAPT2/AGP/Lint, les callbacks Android réels ou un appareil.

## 8. Validation Android et limites

**La compilation Android, `assembleDebug` et Android Lint de R4.11/R4.12 ne sont pas exécutés ici.** L'utilisateur effectue exclusivement ces validations via GitHub Actions. Aucun Gradle, ADB, émulateur, test instrumenté ou appareil réel n'a été lancé par l'assistant.

À confirmer dans GitHub après intégration :

1. JVM regression tests ;
2. contrôles statiques ;
3. `Assemble debug APK` ;
4. `Run Android Lint`.

Les essais appareils restent ensuite nécessaires, en particulier : exception fournisseur de mesures brutes lorsque MainActivity est visible, silence GNSS prolongé, reprise après callback retardé, thème clair/sombre, police système agrandie, TalkBack et contraste sur les surfaces réelles.

## 9. Fichiers principaux touchés

- `app/src/main/java/com/example/gpstest/TrackingService.java`
- `app/src/main/java/com/example/gpstest/TrackingState.java`
- `app/src/main/java/com/example/gpstest/SatelliteStatusPresentation.java` (nouveau)
- `app/src/main/java/com/example/gpstest/FixQuality.java`
- `app/src/main/java/com/example/gpstest/FixStatePresentation.java`
- `app/src/main/java/com/example/gpstest/MainActivity.java`
- `app/src/main/java/com/example/gpstest/MapActivity.java`
- `app/src/main/java/com/example/gpstest/RecoveryManagementActivity.java`
- `app/src/main/java/com/example/gpstest/SatelliteAdapter.java`
- `app/src/main/res/layout/activity_main.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/values/colors.xml`
- `app/src/main/res/values-night/colors.xml`
- plusieurs layouts de texte utilisant les couleurs sémantiques ;
- `tests/FixQualityTest.java`, `tests/GnssQualityStateTest.java`, nouveau `tests/SatelliteStatusPresentationTest.java` ;
- `.github/workflows/android-build.yml` et trois contrôles statiques dédiés.

## 10. Préservation des décisions projet

- Fix 2D horizontal toujours accepté selon les règles existantes, affiché avec son état approprié ; aucune altitude inventée.
- `(0,0)` reste rejeté selon la décision explicite de l'utilisateur.
- Les sources GGA/GSA/GnssStatus/mesures brutes restent distinctes.
- Les coordonnées anciennes sont conservées à titre historique, jamais promues en fix valide.
- Aucun point GPX n'est ajouté sans fix accepté par le moteur existant.
- Aucune donnée satellite périmée n'est présentée comme actuelle.
- Horloges monotones exclusivement pour âges et délais ; heure civile conservée pour dates et fichiers.
- Aucun changement des formats GPX, des transactions SAF ou des registres R2C.
- Aucun changement de minSdk 24, targetSdk 36 ou compileSdk 37.2.

## 11. Suite proposée

Après validation GitHub R4.11/R4.12 :

- continuer la revue IHM/accessibilité avec cibles tactiles réelles, typographie et descriptions des vues Canvas ;
- traiter l'adaptation des fenêtres Android 16/17 et la restauration d'état ;
- prendre une décision explicite sur Auto Backup et les traces GPX/CSV avant de modifier le manifeste ;
- profiler les allocations du sélecteur régional et la mémoire des cartes sur appareils ;
- ne planifier les essais multi-OEM, longues sessions, interruptions et consommation qu'avec un protocole instrumenté.

**État de livraison : candidate locale R4.11/R4.12, tests JVM et audits statiques réussis ; compilation Android/Lint à confirmer par l'utilisateur dans GitHub.**
