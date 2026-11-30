# GPS-Test Android — Audit d'ingénierie complet

**Date de l'audit :** 30 novembre 2026 — Europe/Paris  
**Base analysée :** `GPS-Test-LOT-8C-R4-7-R4-10-PROJET-COMPLET-2026-11-30.zip`  
**SHA-256 de la base :** `d052dfb4834e632614d572a2354cf07f7d91d27c8895411b8412519cb42da691`  
**Dossier de reprise de référence :** MAJ20 — `GPS-Test_DOSSIER_REPRISE_ULTRA_EXHAUSTIF_2026-11-30_MAJ20.md`  
**Profil Android lu dans le projet :** `minSdk 24`, `targetSdk 36`, `compileSdk 37` + `compileSdkMinor 2` (37.2), Java 17, AGP 9.5.2, Gradle 9.9.2 dans le workflow.

> **Nature de ce livrable :** audit du code, des ressources, du manifeste, des scripts de vérification et de l'architecture. Aucun code applicatif n'a été modifié dans ce passage. Les constats sont séparés des corrections proposées. Aucun build Android, aucune tâche Gradle, aucun APK, aucun Lint Android, aucun ADB et aucun essai sur appareil n'ont été exécutés par l'assistant.

---

## 1. Résumé exécutif

La base R4.7–R4.10 est structurée et comporte déjà des protections importantes : séparation des domaines d'horloge, snapshots GNSS immuables, générations de callbacks, FIFO de traitement bornée, compteurs de saturation, buffers NMEA/CSV bornés, pipeline GPX transactionnel, récupération sur copie, publication SAF vérifiée et cartographie vectorielle strictement locale.

La compilation GitHub de R4.7–R4.10 a été confirmée par l'utilisateur. Les contrôles locaux exécutés pour cet audit sont également verts. Cela ne garantit toutefois ni l'absence de défauts de thread sur un chemin d'exception rare, ni la fraîcheur visuelle de toutes les informations, ni l'ergonomie sur des fenêtres de petite hauteur ou des polices système agrandies.

### 1.1 Constats prioritaires

| Priorité | Constat | Qualification | Action recommandée |
|---|---|---|---|
| **P1** | Une exception de traitement des mesures GNSS brutes déclenche `TrackingState.notifyChanged()` directement depuis le thread de callback dédié. Le listener de `MainActivity` modifie alors des boutons Android sans repasser par le thread UI. | Défaut de concurrence démontré par le code ; chemin conditionné par une exception OEM/traitement. | Corriger avant les essais terrain. Réutiliser la notification UI déjà postée dans le `finally`. |
| **P2** | Le rendu principal affiche le dernier snapshot satellites sans tester sa fraîcheur, alors que le modèle fournit `isFresh()`. | Défaut de présentation de données périmées démontré par le code. | Distinguer visuellement « actuel » et « dernière valeur reçue ». |
| **P2** | Le groupe de position est rendu à 35 % d'alpha lors d'une perte de signal. Le texte secondaire devient très peu contrasté sur le fond clair. | Problème de lisibilité démontré et quantifié par composition alpha. | Conserver les valeurs lisibles et afficher un état explicite « dernière position connue / non valide / non enregistrée ». |
| **P2** | Plusieurs couleurs de texte d'avertissement n'atteignent pas 4,5:1 sur leurs fonds habituels. | Écart mesuré selon la méthode WCAG ; à corriger pour la lisibilité. | Séparer couleurs décoratives de signal et couleurs de texte accessibles. |
| **P2** | 32 contrôles XML interactifs déclarent une hauteur fixe inférieure à 48 dp. | Écart structurel observé ; la zone tactile effective doit être mesurée avant de déclarer chaque contrôle non conforme. | Porter la cible effective à au moins 48 × 48 dp, ou étendre avec padding/TouchDelegate. |
| **P2** | `ExpertActivity` est une colonne verticale non scrollable, avec deux zones pondérées, un cadran fixe et des textes 8–10 sp. | Risque de débordement/écrasement sur fenêtres courtes, police agrandie et multi-fenêtre. | Repenser en panneaux repliables ou onglets/sections, avec défilement et tailles typographiques adaptées. |
| **P2** | Auto Backup est activé sans règles explicites alors que les données incluent GPX, CSV, registres internes et cartes hors ligne. | Politique de données non décidée ; effet sur sauvegarde/restauration réel selon le volume et l'appareil. | Décider les catégories à sauvegarder, puis ajouter des règles pour API 31+ et API 30 et moins. |
| **P2** | Le sélecteur régional reconstruit les `Path` et alloue des tableaux de projection à chaque `onDraw()`. | Point chaud d'allocation démontré ; impact performance à profiler sur appareil. | Mettre en cache les géométries et invalider le cache uniquement lorsque les paramètres de projection changent. |
| **P2** | Gestion du thème basée sur `Resources.updateConfiguration()` dépréciée et capture de la préférence système une seule fois par processus. | Dette API connue ; risque de mode « Suivre le système » périmé à reproduire. | Tester les bascules de thème système en processus vivant, puis isoler une migration dédiée. |
| **P2** | Les activités carte et cartes hors ligne ne gèrent qu'une partie des changements de configuration. | Risque d'incohérence de ressources/dimensions lors des redimensionnements et déploiements sur écran large. | Choisir entre recréation gérée par Android et gestion manuelle complète, puis tester API 24–37. |
| **P3** | `TOO_FEW_SATELLITES` est encore présenté comme motif de rejet, mais aucun producteur ne l'émet. | Branche morte / contrat trompeur, sans altération de la politique actuelle. | Supprimer la branche morte ou en faire un avertissement diagnostique non bloquant. |
| **P3** | `TrackingService.java` approche 4 500 lignes et regroupe plusieurs responsabilités. | Risque de maintenabilité et de régression lors des changements futurs. | Extraire progressivement des collaborateurs testables, sans réécriture globale. |

### 1.2 Ce qui n'a pas été démontré

- Aucun défaut de calcul global GNSS ou de sérialisation GPX n'a été établi par ce passage.
- Aucun appel API non protégé évident n'a été trouvé dans le balayage des accès conditionnés par version ; l'audit statique du projet passe. Cela ne remplace pas Android Lint ni les tests sur versions réelles.
- Aucun basculement cartographique raster/réseau n'a été détecté : l'audit de l'architecture hors ligne reste vert.
- Aucune perte de données GPX imputable aux constats de cet audit n'a été observée : aucune campagne terrain n'a été menée.

---

## 2. Périmètre et méthode

### 2.1 Sources examinées

- Projet complet R4.7–R4.10, extrait depuis l'archive identifiée ci-dessus.
- Dossier de reprise MAJ20, utilisé pour les invariants et l'historique des choix.
- Sources principales : `TrackingService.java`, `TrackingState.java`, `FixQuality.java`, `GnssEventPipeline.java`, `MainActivity.java`, `ExpertActivity.java`, `MapActivity.java`, `OfflineMapsActivity.java`, `ThemeManager.java`, `MapRegionSelectionView.java`, `SkyView.java`, `CompassView.java`, `SevenSegmentView.java`.
- Manifeste, Gradle, ressources `res/layout`, `res/values`, `res/values-night`, scripts `tools/`, tests JVM et workflow GitHub Actions.

### 2.2 Vérifications exécutées localement

| Vérification | Résultat observé |
|---|---:|
| `bash tools/run_jvm_tests.sh` | **59 suites / 1 924 assertions / 0 échec** |
| `python3 -m py_compile tools/*.py` | OK |
| `python3 tools/verify_android_project.py` | **18 XML / 99 sources Java**, AAPT2, ressources R, manifeste, permissions, FGS et SDK cohérents |
| `python3 tools/verify_offline_map_architecture.py` | **118 fichiers**, aucun moteur ou fournisseur de tuiles raster |
| Contrats GPX / checkpoint / récupération / publication / reprise / rétention / gestion / vérification | **8 scripts, tous OK** |
| Contrats GNSS snapshots / cycle de vie / diagnostics / R4.7–R4.10 | **6 scripts, tous OK** |

Le runner JVM régénère ses fichiers `R.java` factices à partir des ressources, conformément à son fonctionnement. Les tests s'exécutent avec des stubs Android et vérifient la logique isolable hors appareil.

### 2.3 Limites de validation

- La compilation Android R4.7–R4.10 est confirmée par le retour de l'utilisateur, pas par une exécution de l'assistant.
- Le numéro de run GitHub et le SHA du commit validé ne sont pas fournis dans le dossier reçu.
- Android Lint du run validé n'a pas été fourni comme rapport distinct dans cette demande ; son résultat précis ne doit donc pas être inventé.
- Aucun appareil, émulateur, `adb`, test instrumenté, Accessiblity Scanner, TalkBack, Profile GPU Rendering, Memory Profiler ou Systrace n'a été utilisé.
- Les mesures de contraste ont été recalculées depuis les codes couleurs XML avec composition alpha et luminance relative ; elles ne sont pas issues d'une capture d'écran.

---

## 3. Défauts et risques détaillés

## 3.1 P1 — notification synchrone depuis le callback de mesures GNSS brutes

**Fichiers et lignes :**

- `app/src/main/java/com/example/gpstest/TrackingService.java:3343–3368`
- `app/src/main/java/com/example/gpstest/TrackingService.java:3692–3704`
- `app/src/main/java/com/example/gpstest/TrackingState.java:619–627`
- `app/src/main/java/com/example/gpstest/MainActivity.java:285–300, 337–351, 783–785`

**Constat :** le callback de mesures GNSS est associé au thread dédié `gnss-measurements-callback`. Si `delegate.onGnssMeasurementsReceived(event)` lève une `RuntimeException`, le `catch` renseigne les erreurs CSV puis appelle directement `state.notifyChanged()` (ligne 3363). Cette méthode parcourt immédiatement les listeners sur le thread appelant.

Le listener de `MainActivity` est enregistré dans `onStart()`. Son `onTrackingStateChanged()` appelle `applyStateToButtons()`, qui modifie directement `btnToggle` et `btnGpx`. Si l'activité principale est visible pendant que le CSV Expert reste actif, l'événement d'erreur peut donc provoquer une modification de vues depuis le thread GNSS dédié. Android impose que les vues soient manipulées sur le thread UI : ce chemin peut produire une `CalledFromWrongThreadException` et interrompre le callback censé rester résilient aux exceptions OEM.

Le code possède déjà le mécanisme correct : le `finally` appelle `notifyTrackingStateChanged()`. Cette méthode coalesce les rafraîchissements et poste `state.notifyChanged()` sur le `Handler` principal.

**Correction recommandée :** supprimer l'appel direct à la ligne 3363 et s'appuyer sur le `finally` existant. Les champs d'erreur étant déjà inscrits dans `TrackingState`, le rafraîchissement posté les publiera. Il faut également corriger la documentation de `TrackingState.notifyChanged()` pour que son contrat de thread soit strict, et ajouter une garde statique qui empêche le retour d'une notification directe dans un callback secondaire.

**Test à ajouter :** simuler une exception du delegate brut, vérifier que l'état d'erreur CSV est publié, que la notification est postée sur l'UI et qu'aucun listener n'est appelé directement depuis le worker.

## 3.2 P2 — fraîcheur du statut satellites non appliquée au rendu principal

**Fichiers et lignes :**

- `TrackingState.java:185–225` — `SatelliteSnapshot.isFresh()` et `freshCalculatedDop()`.
- `MainActivity.java:825–835` — capture de l'instantané et de l'heure de rendu.
- `MainActivity.java:940–950` — rendu des satellites.
- `MainActivity.java:954–975` — la fraîcheur GSA/DOP est bien appliquée à d'autres valeurs.

**Constat :** l'instantané satellite porte son propre `elapsedMs` et sait répondre à `isFresh(now, maxAge)`. Cependant, les compteurs vus/utilisés, le meilleur C/N0, les bandes, le résumé des constellations et la liste sont rendus directement depuis le dernier snapshot sans évaluer sa fraîcheur.

Quand les callbacks `GnssStatus` s'arrêtent, sont suspendus ou ne sont plus livrés, les anciennes valeurs peuvent donc rester affichées dans la page principale comme si elles décrivaient encore la réception courante. L'âge visible dans Expert atténue ce risque sur cet écran, mais ne le corrige pas pour le tableau principal.

**Correction recommandée :** définir une politique centralisée et documentée de fraîcheur du statut satellite, fondée sur les intervalles réellement observés et les transitions du service. Conserver éventuellement les dernières valeurs pour diagnostic, mais les accompagner de « dernier statut reçu il y a … » et d'un état visuel neutre lorsque le snapshot est périmé. Ne pas remplacer silencieusement les valeurs par zéro, ce qui ferait croire à une mesure récente nulle.

**Test à ajouter :** snapshot frais, juste au seuil, périmé, horloge monotone antérieure, suspension/réactivation et reprise du callback.

## 3.3 P2 — opacité de position à 35 % : lisibilité insuffisante

**Fichiers et lignes :**

- `MainActivity.java:895–910`.
- `activity_main.xml:248–286` — groupe `grpPosition`.
- `styles.xml:22–37` — couleurs des labels et valeurs.

**Constat :** quand `running && !signalOk`, le groupe entier reçoit `alpha = 0.35f`. Le commentaire XML indique que la position connue reste lisible, mais le rendu réel compose les couleurs avec le fond et réduit fortement leur contraste. Le label secondaire `gps_text_dim` (`#5A6B5F`) sur fond clair `#F7FAF7` devient environ `#C0C8C2`, soit **1,63:1**. Le texte principal `gps_text` (`#14261A`) devient environ `#A8B0AA`, soit **2,11:1**.

Cela touche les informations dont l'utilisateur a besoin pour comprendre la dernière position connue et évaluer le silence GNSS. La ligne `tvSignalNote` est une bonne idée — elle indique que l'enregistrement n'est pas valide — mais elle ne compense pas la perte de contraste du groupe.

**Correction recommandée :** ne pas réduire l'opacité des chiffres et libellés. Garder les dernières valeurs à contraste normal, et afficher une bannière persistante ou un badge textuel explicite, par exemple « Dernière position connue — signal non valide — aucun point GPX ajouté », avec l'âge si fiable. L'état doit être indiqué par texte et éventuellement icône, pas uniquement par couleur/opacité.

## 3.4 P2 — contraste des textes d'avertissement insuffisant

**Fichiers et lignes :**

- `values/colors.xml:33–44, 62`.
- `values-night/colors.xml:11–22, 26`.
- `activity_main.xml:122–132, 320–335`.
- `activity_expert.xml:9–16, 113–156`.
- `item_satellite.xml:19–27, 40–48`.

**Ratios calculés :**

| Texte | Fond | Ratio calculé | Usage repéré |
|---|---|---:|---|
| `gps_warn #E08A00` | `gps_bg #F7FAF7` | **2,56:1** | Note de perte de signal, avertissements |
| `gps_warn #E08A00` | `gps_card #E6EBE6` | **2,23:1** | Cartes/encarts en mode clair |
| `gps_amber #B26A00` | `gps_bg #F7FAF7` | **4,03:1** | Support bandes, état Expert |
| `gps_amber #B26A00` | `gps_card #E6EBE6` | **3,51:1** | Items et encarts |
| `gps_red #E53935` | `gps_bg #0B1A0F` | **4,25:1** | Texte d'erreur en mode sombre |
| `gps_red #E53935` | `gps_card #14261A` | **3,76:1** | Texte d'erreur en carte sombre |

Les valeurs sont inférieures à 4,5:1 pour du texte normal. Les usages repérés sont de 10 à 12 sp, donc ne relèvent pas de la catégorie « grand texte ».

**Correction recommandée :** créer des tokens spécifiques pour les textes d'état (`gps_text_warning`, `gps_text_error`, `gps_text_success`) dont le contraste est vérifié sur chaque surface claire et sombre. Garder les couleurs plus vives pour barres C/N0, symboles et traits de diagramme. Ne pas réutiliser une même couleur d'accent décoratif comme couleur de texte critique.

## 3.5 P2 — 32 contrôles avec hauteur XML fixe sous 48 dp

**Sources :** `activity_main.xml`, `activity_expert.xml`, `activity_map.xml`, `activity_offline_maps.xml`, `activity_recovery_management.xml`, `activity_settings.xml`.

Le relevé XML identifie 32 contrôles interactifs dont `android:layout_height` explicite est inférieur à 48 dp :

- Main : boutons de navigation/action de 40 dp, reprise 38 dp, deux spinners de 38–40 dp.
- Expert : trois boutons de 40 dp et un bouton de 34 dp.
- Carte : commandes de 36–40 dp.
- Cartes hors ligne : commandes de 38–40 dp.
- Gestion récupération : deux boutons de 40 dp.
- Réglages : six spinners de 44 dp.

**Caveat important :** la hauteur XML déclarée n'est pas, à elle seule, une mesure complète de la cible tactile effective : `minHeight`, padding, style et délégation tactile peuvent élargir la zone. Aucun `TouchDelegate` n'a été trouvé dans les sources examinées et les hauteurs sont explicitement fixes. Il faut donc considérer ces vues comme une alerte structurelle sérieuse, pas prétendre avoir mesuré leur cible réelle sans appareil.

**Correction recommandée :** garantir une zone focusable/tactile effective d'au moins 48 × 48 dp. Pour les barres d'outils denses, garder une apparence visuelle compacte mais étendre la cible par padding ou `TouchDelegate`, en évitant les chevauchements. Contrôler avec Accessibility Scanner et les bounds réels sur téléphone.

## 3.6 P2 — typographie dense et mauvaise adaptation à la hauteur disponible

**Fichiers et lignes :**

- `activity_expert.xml:2–7, 18–23, 42–71, 79–156`.
- `activity_main.xml:55–92, 149–192, 320–335`.
- `item_satellite.xml:11–48`.
- `activity_offline_maps.xml:98–127, 210–217`.

**Constat :** l'écran Expert est une `LinearLayout` verticale sans `ScrollView`. Il contient un cadran de 90 dp, plusieurs lignes de cases à cocher en 10 sp, des boutons de 40 dp, puis deux grands `TextView` de mesures et NMEA pondérés chacun à `0dp`/`weight=1`. En paysage, petite fenêtre ou avec une taille de police système élevée, la hauteur restante peut devenir trop faible pour ces deux panneaux.

Le NMEA est affiché en 8 sp et les mesures en 9 sp. Les choix CSV sont en 10 sp et les boutons en 10–11 sp. Cela permet d'afficher beaucoup de données, mais impose une lecture très fine, particulièrement peu agréable sur un écran extérieur ou en mouvement.

Le layout de sélection cartographique réserve également 244 dp fixes au cadre de sélection (`activity_offline_maps.xml:110–115`). Cette hauteur peut prendre une proportion excessive de la fenêtre en paysage ou multi-fenêtre.

**Correction recommandée :** préserver la richesse technique mais organiser l'Expert en sections repliables ou onglets « Mesures », « NMEA », « Journal CSV » et « Diagnostics ». Garder les actions principales visibles, permettre de faire défiler le contenu, et choisir la disposition selon la largeur/hauteur disponible. Ne pas simplement augmenter toutes les polices : cela écraserait les deux panneaux actuels si le layout n'est pas repensé.

## 3.7 P2 — vues Canvas sans équivalent sémantique complet

**Fichiers :**

- `SkyView.java:98–160`.
- `SevenSegmentView.java:22–121`.
- `MapRegionSelectionView.java:141–178, 213–251`.
- `activity_main.xml:424–464`.
- `activity_expert.xml:19–32`.

**Constat :** `CompassView` possède une description (`activity_main.xml:430`) et son texte est mis à jour dynamiquement par l'activité ; c'est un bon exemple à conserver. En revanche :

- `SkyView` dessine les directions et les numéros de satellites mais n'a pas de `contentDescription` dynamique ni de représentation sémantique de son contenu. La liste de satellites fournit une partie des mêmes données, mais pas la géométrie du ciel.
- `SevenSegmentView` affiche une chaîne horaire par Canvas ; le `TextView tvClock7Seg` voisin n'est qu'un libellé statique et ne donne pas la valeur horaire parlée.
- `MapRegionSelectionView` reçoit les gestes tactiles sur les polygones dessinés sans nœuds virtuels accessibles pour chaque région. L'écran propose aussi une liste de régions ; cette alternative doit rester clairement utilisable avec TalkBack.

**Correction recommandée :** donner à `SkyView` un résumé accessible actualisé et conserver la liste détaillée comme alternative ; rendre l'heure de `SevenSegmentView` disponible dans une `TextView` accessible ; veiller à ce que chaque région soit sélectionnable via la liste sans dépendre uniquement du polygone. Les vues dessinées doivent publier des descriptions adaptées à leurs données, et non une étiquette générique seulement.

**Point de densité :** `SkyView.java:108,146` règle la taille de son texte à 28f et 20f en pixels bruts. Ces tailles ne suivent pas la densité ni le facteur d'échelle de police comme le ferait un `sp` converti en pixels. `SevenSegmentView` utilise également des paddings/strokes bruts (6f, minimum 3f) ; ce choix est graphique mais doit être converti en unités cohérentes pour garder une apparence physique stable selon densité.

## 3.8 P2 — adaptation Android 16+ et gestion partielle des changements de configuration

**Fichiers et lignes :**

- `app/build.gradle:5–18`.
- `AndroidManifest.xml:72–88`.
- `activity_expert.xml:2–7, 73–156`.
- `activity_offline_maps.xml:110–115`.

**Constat :** l'application cible Android 16 (`targetSdk 36`). À partir d'Android 16, les restrictions d'orientation, de ratio et de redimensionnement sont ignorées sur les fenêtres dont la largeur minimale est d'au moins 600 dp. Cela inclut tablettes, grands écrans pliables et fenêtres de bureau. Android 17 (API 37) supprime en plus la possibilité de se désengager de ce comportement pour les applications qui cibleront 37.

`MapActivity` et `OfflineMapsActivity` déclarent `configChanges="orientation|screenSize|keyboardHidden"`, mais pas `smallestScreenSize` ni `screenLayout`. L'application ne contient pas de surcharge `Activity.onConfigurationChanged()` dans ces deux écrans. Les autres activités laissent davantage de changements être gérés par recréation. Cette gestion partielle n'est pas une preuve de crash, mais rend les transitions de rotation, changement de taille physique, écran externe et redimensionnement multi-fenêtre difficiles à raisonner uniformément.

Aucun layout `sw600dp` ou autre variante adaptative n'a été trouvé dans les ressources. L'Expert vertical fixe et le cadre cartographique de 244 dp illustrent les risques de fenêtre courte ou large.

**Correction recommandée :** ne pas ajouter aveuglément tous les drapeaux `configChanges`. Décider activité par activité : soit laisser Android recréer l'activité et préserver le bon état (session de carte, position caméra, filtre, import en cours), soit gérer explicitement les changements et recharger les ressources/vues. Pour MapActivity, tester en priorité la conservation/fermeture du renderer Mapsforge et des `MapFile` leases. Prévoir layouts responsive pour fenêtres compactes, moyennes et étendues.

## 3.9 P2 — allocations à chaque dessin du sélecteur régional

**Fichier et lignes :** `MapRegionSelectionView.java:141–178, 213–251`.

**Constat :** chaque `onDraw()` parcourt les régions, appelle `buildPath()` pour chaque polygone et crée un nouveau `Path`. Chaque sommet projeté passe par `project()`, qui renvoie un `double[]`; cela produit de nombreuses allocations temporaires lors des mouvements/zooms. Le sampler limite le nombre de points rendus par anneau, ce qui évite l'explosion sans borne, mais n'élimine pas le churn d'objets à chaque frame.

**Correction recommandée :** mettre en cache une géométrie normalisée (coordonnées géographiques/projection sans pan et zoom) et appliquer une matrice Canvas pour le mouvement/zoom. Reconstruire les chemins uniquement lorsque la liste de polygones, les bornes, la taille du viewport ou une configuration réellement liée à la géométrie change. Éviter les tableaux doubles par sommet en projetant vers des variables scalaires ou des points réutilisables. Conserver exactement les règles de longitude déroulée et d'antiméridien.

**Validation nécessaire :** mesurer allocations/frame, temps `onDraw`, GC et fluidité sur une grande collection de frontières et pendant un pinch/pan rapide. Le coût réel n'est pas mesuré par les tests JVM.

## 3.10 P2 — politique Auto Backup implicite pour des données GNSS et cartes hors ligne

**Fichiers et lignes :**

- `AndroidManifest.xml:32–37` (`android:allowBackup="true"`).
- aucun fichier de règles `fullBackupContent` ou `dataExtractionRules` dans le manifeste ou `res/xml`.
- `SessionStore.java:30–45` (`session.state`, `recovery.registry`, ancien journal).
- `TrackingService.java:1946–1954` (fichiers GPX dans `getExternalFilesDir(null)`).
- `TrackingService.java:2955–2958` (CSV GNSS dans `getExternalFilesDir("gnss")`, repli interne).
- `OfflineMapsActivity.java:152–160, 395–396, 695` et `MapActivity.java:265–266` (cartes hors ligne, catalogues, frontières et staging).

**Constat :** `allowBackup=true` active le comportement de sauvegarde Android par défaut. Celui-ci inclut normalement les SharedPreferences, les fichiers de `getFilesDir()` et ceux de `getExternalFilesDir()`. Il existe un quota cloud de 25 Mo par app/utilisateur ; au-dessus, la sauvegarde cloud est ignorée jusqu'à ce que le volume repasse sous le seuil. GPS-Test peut accumuler des traces et fichiers CSV importants et installer des cartes `.map` de grande taille. En parallèle, les registres de session/récupération internes et préférences peuvent être sauvegardés, alors que certaines références SAF/permissions et l'état d'un stockage externe peuvent être propres à l'appareil.

**Ce n'est pas une raison pour désactiver aveuglément les sauvegardes.** Les traces GNSS révèlent des lieux et déplacements ; leur sauvegarde cloud est un choix de confidentialité et de produit. L'utilisateur doit décider si GPX/CSV doivent être inclus, tandis que les cartes lourdes, caches, staging, fichiers temporaires et registres opérationnels non restaurables devraient probablement être exclus ou reconstruits.

**Décision à prendre avant correction :**

1. Faut-il sauvegarder les réglages utilisateur ? (généralement oui).
2. Faut-il sauvegarder les traces GPX/CSV dans le cloud Android ? (choix explicite de confidentialité/continuité).
3. Les cartes Mapsforge doivent-elles être retéléchargées plutôt que sauvegardées ? (recommandation : oui, pour éviter quota et redondance).
4. Les registres `session.state`, `recovery.registry`, publications et rétention doivent-ils être exclus et réinitialisés/reconciliés après restauration ? (à spécifier soigneusement).
5. Les permissions SAF/URI sont-elles revalidées à chaque restauration ? Elles ne doivent jamais être considérées comme valides uniquement parce qu'une URI a été restaurée.

**Correction recommandée après décision :** ajouter `dataExtractionRules` pour Android 12+ et `fullBackupContent` pour Android 11 et moins, avec règles cloud/device-transfer séparées si nécessaire. Définir les règles de manière explicite et tester une restauration sur un nouvel appareil. Ne jamais déduire d'une sauvegarde réussie que les grants SAF et toutes les destinations seront valides.

## 3.11 P2 — gestion du thème : API dépréciée et capture système figée

**Fichier et lignes :** `ThemeManager.java:25–55, 88–116, 119–160`.

**Constat :** la classe reconnaît déjà que `Resources.updateConfiguration()` est dépréciée depuis l'API 25. Elle modifie directement `uiMode` des ressources. Par ailleurs, `systemNightBits` capture le réglage de nuit au premier appel dans le processus et ne se rafraîchit pas ensuite, sauf reset de test. Le mode « Suivre le téléphone » restaure donc cette valeur capturée, pas nécessairement la valeur courante si l'utilisateur change le thème Android alors que le processus de GPS-Test vit encore sous un thème forcé.

**Qualification :** la dépréciation est certaine ; le scénario de préférence système périmée est un risque logique sérieux à confirmer sur appareil, car la façon dont la configuration d'application et la configuration système évoluent dépend de la gestion des ressources/activités.

**Correction recommandée :** tester les séquences suivantes sans tuer le processus : lancement en système clair, forcer sombre, basculer le système en sombre puis clair, choisir « Système » ; refaire avec lancement sombre ; ouvrir Settings et revenir à Main/Expert/Map pendant un enregistrement. Concevoir ensuite un adaptateur de thème unique, avec un mécanisme supporté par AppCompat ou une configuration de contexte explicite et une stratégie maîtrisée de recréation. Ne pas migrer sans préserver le suivi en cours et les états de l'UI.

## 3.12 P3 — branche morte `TOO_FEW_SATELLITES`

**Fichiers et lignes :**

- `FixQuality.java:211–225` — enum `RejectReason.TOO_FEW_SATELLITES`.
- `MainActivity.java:871–875` — présentation du motif.

La recherche dans les sources ne trouve aucune émission de ce motif en dehors de sa déclaration et de la branche UI qui l'affiche. Cette situation est cohérente avec l'invariant produit : le nombre minimal de satellites n'est pas une règle universelle qui doit invalider un fix Android déjà calculé. Il reste toutefois une branche morte qui suggère une règle de rejet qui n'existe pas.

**Correction recommandée :** supprimer la branche morte/valeur d'enum si elle n'a pas d'usage, ou en faire un avertissement diagnostique informatif distinct d'une cause de rejet. Ne pas introduire de seuil minimal de satellites par ce nettoyage.

## 3.13 P3 — service et activités volumineux

**Tailles observées :** `TrackingService.java` 4 487 lignes, `MainActivity.java` 1 351 lignes, `OfflineMapsActivity.java` 1 035 lignes, `MapActivity.java` 829 lignes.

Ce n'est pas en soi un bug. C'est cependant un risque de maintenabilité : le service concentre acquisition, événements GNSS, NMEA, mesures brutes, cycles de vie, sessions, GPX, récupération et notifications. Chaque nouvelle modification augmente le coût d'analyse des interactions et la probabilité de régression.

**Correction recommandée :** après les défauts urgents, extraire progressivement des unités qui ont déjà des frontières naturelles : `GnssSubscriptionController`, pont de notifications UI, coordinateur de diagnostics, gestionnaire d'état NMEA, puis un coordinateur GPX/service. Chaque extraction doit préserver les interfaces actuelles et ajouter des tests de contrat ; pas de réécriture générale Kotlin/Compose/Hilt.

## 3.14 P3 — reproductibilité de l'outillage local

Aucun `gradlew` ni `gradle/wrapper/gradle-wrapper.properties` n'est versionné dans le ZIP. Le workflow GitHub installe Gradle 9.9.2, génère temporairement le wrapper, le vérifie et publie ses fichiers comme artefact bootstrap. Cette approche est contrôlée dans CI, mais elle complique l'ouverture du dépôt dans Android Studio et la reproduction locale sans installation Gradle indépendante.

**Recommandation :** décider si le wrapper vérifié doit être versionné, avec son SHA `distributionSha256Sum` et les fichiers requis. Ce point n'est pas bloquant pour GitHub et n'a pas de conséquence directe sur l'exécution de l'app.

## 3.15 P3 — version applicative / historique README

`app/build.gradle:12–17` fixe `versionCode 1` et `versionName "1.0"`, alors que `README.md` conserve la mention historique v5.14. Le README contient déjà un avertissement de divergence. Ce n'est pas une erreur de fonctionnement, mais il faudra définir une politique de versionnement avant une distribution publique, sans faire croire que v5.14 est le numéro de l'APK actuel.

---

## 4. Compatibilité Android — matrice API 24 à 37

La distinction essentielle est : **`compileSdk 37.2` n'implique pas que l'application cible Android 17**. La cible actuelle reste 36. Les nouveaux comportements conditionnés au `targetSdk` et les comportements qui s'appliquent à toutes les applications sur une version Android doivent être différenciés.

| API / Android | Vérification de code | Risque ou test requis |
|---|---|---|
| **24 — Android 7.0** | `minSdk 24`. Le mode multi-fenêtre/split-screen existe depuis API 24. Les helpers de service utilisent `startService()` avant API 26. | Vérifier les layouts de fenêtre étroite, l'arrêt/reprise, les permissions localisation runtime et les composants Material/Mapsforge sur un appareil API 24/25. |
| **25 — Android 7.1** | `ThemeManager` utilise `Resources.updateConfiguration()`, dont la dépréciation est reconnue dans ses commentaires à partir d'API 25. | Tester bascule de thème, densité, police et recréation de l'activité. Prévoir migration dédiée. |
| **26–27 — Android 8.x** | Canal de notification gardé API 26 ; `startForegroundService()` utilisé seulement API 26+, avec `startService()` en dessous. | Vérifier notification persistante, canal désactivé par l'utilisateur, retour d'activité et service de localisation. |
| **28 — Android 9** | Permission générale `FOREGROUND_SERVICE` déclarée. | Vérifier qu'aucun chemin de service non prévu n'est créé et que l'état de notification reste compréhensible. |
| **29–30 — Android 10/11** | Service déclaré type `location`; surcharge `startForeground(..., FOREGROUND_SERVICE_TYPE_LOCATION)` protégée par API 29. Les champs d'horloge GNSS modernes sont gardés. | Vérifier accès location en arrière-plan uniquement après démarrage explicite visible ; comportement du service écran éteint ; multi-fenêtre. |
| **31–32 — Android 12/12L** | `GnssCapabilities.hasMeasurements()` protégé API 31 ; Full Tracking dépend de la capacité ; génération des callbacks brute. | Démarrage FGS depuis UI visible obligatoire dans le parcours actuel. Vérifier transitions de fenêtre, ordre des callbacks et différences 12/12L. |
| **33 — Android 13** | Permission `POST_NOTIFICATIONS` demandée à partir d'API 33 ; getters AGC protégés API 33. | Tester acceptation/refus notifications, notification FGS, mesure brute et affichage lorsque l'utilisateur refuse la notification. |
| **34 — Android 14** | Permission `FOREGROUND_SERVICE_LOCATION` et `foregroundServiceType="location"` présents ; appel `startForeground` avec type location ; `getGnssSignalTypes()` protégé API 34. | Tester service commencé Activity visible avec localisation précise/approximative, location désactivée, permission révoquée pendant suivi, `SecurityException` et notification. |
| **35 — Android 15** | Le service applicatif est de type `location`, pas `dataSync` ni `mediaProcessing`. | Les timeouts FGS spécifiques `dataSync`/`mediaProcessing` ne doivent pas être appliqués à tort au suivi `location`. Vérifier les changements système de notification et de gestion batterie indépendamment. |
| **36 — Android 16, target actuel** | `targetSdk 36`, Edge-to-Edge explicite et contrôlé statiquement. | Sur les écrans `smallestWidth >=600dp`, les restrictions d'orientation/ratio/redimensionnement ne s'appliquent plus normalement. Tester tablettes, pliables dépliés, fenêtres de bureau, split-screen, clavier et changements de taille en plein suivi. |
| **37 — Android 17, compile actuel** | Plateforme 37.2 disponible à la compilation, target restant 36. | Les limites mémoire Android 17 s'appliquent à toutes les apps exécutées sur API 37, indépendamment du target. Profiler cartes, longs buffers, liste satellites et sélecteur polygonal ; examiner `ApplicationExitInfo` si arrêt mémoire. |

### 4.1 Points structurels qui semblent correctement gardés

- `ACCESS_FINE_LOCATION` et `ACCESS_COARSE_LOCATION` sont déclarées ; le code demande la permission de notification seulement à partir d'API 33.
- Le service est non exporté, de type `location`, et l'autorisation `FOREGROUND_SERVICE_LOCATION` est déclarée.
- `startForegroundService()` n'est pas appelé sur API 24–25.
- La détection `hasMeasurements()` est gardée à API 31+ ; le code reste prudent plus tôt en s'appuyant sur la réussite réelle de l'inscription.
- Les objets AGC et getters associés sont utilisés sur API 33+.
- Les capacités officielles de types de signaux sont consultées sur API 34+.
- Les données brutes GNSS sont indépendantes de la seule activité Expert ; le service propriétaire ne doit pas dépendre du cycle de vie de l'écran.
- Le choix de ne pas ajouter `ACCESS_BACKGROUND_LOCATION` par défaut reste cohérent avec le parcours de démarrage explicite visible ; il ne faut pas l'ajouter sans cas d'usage distinct et parcours de permission dédié.
- La cartographie locale ne bascule pas silencieusement vers des tuiles réseau.

Ces points sont des constats statiques, pas la preuve que chaque combinaison OEM/permissions/version marche sur un téléphone.

---

## 5. Revue IHM par écran

### 5.1 Écran principal — `activity_main.xml` / `MainActivity`

**Points forts :** les valeurs GPS essentielles sont regroupées ; le bandeau HUD donne l'heure, le fix, les satellites et la batterie ; la note de perte de réception existe ; l'interface distingue les données de position et les données de qualité ; les unités se rafraîchissent après retour des réglages.

**À améliorer :**

- ne pas atténuer tout le groupe de position par alpha 0,35 ; garder le texte lisible et ajouter un badge d'état ;
- appliquer la fraîcheur au snapshot satellites et ne pas présenter d'anciennes valeurs sans âge ;
- augmenter les tailles des libellés compacts (actuellement beaucoup de 10–11 sp) et corriger le contraste ambre ;
- agrandir les zones tactiles des boutons 38–40 dp ;
- conserver les statuts sous forme texte + icône, sans se reposer uniquement sur le rouge/ambre/vert ;
- examiner la densité de la barre d'actions sur largeur compacte et à 200 % de police système.

### 5.2 Écran Expert — `activity_expert.xml` / `ExpertActivity`

C'est l'écran qui mérite le plus gros travail ergonomique. Il mélange configuration des champs CSV, actions de journalisation, mesures, NMEA, horloge sept segments et diagnostics dans une seule colonne. À 8–10 sp, il donne la priorité à la quantité visible plutôt qu'au confort de lecture. Les deux panneaux bas se partagent la hauteur restante sans mécanisme de repli.

**Piste :** garder un écran Expert dense pour l'utilisateur avancé, mais structurer avec onglets ou sections repliables, panneau de diagnostic séparé, contrôles CSV regroupés, tailles de police configurables et retour à un mode très lisible. Le buffer NMEA ne doit pas être coupé au niveau du contenu juste parce que la vue est trop basse : une vraie zone scrollable est nécessaire.

### 5.3 Écran carte — `activity_map.xml` / `MapActivity`

Les boutons de commandes ont 36–40 dp de haut. C'est petit pour un usage extérieur, parfois avec téléphone tenu dans une main. La carte prend correctement le rôle principal, mais les commandes de style/orientation devraient avoir une zone cible de 48 dp, idéalement avec libellés courts et icônes non ambiguës. Vérifier le retour de multi-fenêtre et la conservation des overlays GPX/leases MapFile pendant recréation ou resize.

### 5.4 Gestion des cartes hors ligne — `activity_offline_maps.xml` / `OfflineMapsActivity`

Le sélecteur régional fixe un cadre à 244 dp. En paysage, il réduit fortement l'espace de la liste de régions/téléchargements. La liste est un bon complément accessible au sélecteur tactile, et doit rester la source de sélection pleinement utilisable au clavier/TalkBack. Les boutons 38–40 dp et textes 10–11 sp doivent être agrandis ou avoir des cibles étendues.

### 5.5 Réglages — `activity_settings.xml` / `SettingsActivity`

Le fait que l'écran soit un `ScrollView` est positif et ses champs principaux sont généralement à 13–14 sp. Les six spinners à 44 dp sont toutefois sous la hauteur cible de référence. Les descriptions 11–12 sp méritent une vérification d'accessibilité et le réglage du thème doit suivre réellement le mode système après un changement OS en cours de processus.

### 5.6 Gestion des copies récupérées — `activity_recovery_management.xml`

La structure est plus lisible et le défilement est prévu. Les boutons de rafraîchissement/fermeture à 40 dp et quelques détails à 10–11 sp restent petits. Il faut conserver une hiérarchie claire entre la copie privée locale, la copie publiée SAF, la vérification actuelle et la date/état historique de publication.

### 5.7 Vues graphiques personnalisées

- `CompassView` : description disponible ; conserver sa mise à jour dynamique et vérifier la formulation parlée TalkBack.
- `SkyView` : résumé vocal/donnée textuelle manquante ; les labels Canvas sont en pixels bruts.
- `SevenSegmentView` : valeur horaire parlée manquante ; prévoir un texte compagnon accessible.
- `MapRegionSelectionView` : zones tactiles de polygones sans noeuds virtuels ; la liste doit rester équivalente et sélectionnable par clavier/TalkBack.

---

## 6. Architecture et qualité de code — éléments à préserver

Les forces de la base méritent d'être conservées pendant les corrections :

1. `PositionSnapshot`, `ReceiverDopSnapshot`, `GgaSnapshot` et `SatelliteSnapshot` empêchent le mélange des générations de données.
2. Les horloges monotones et civiles restent séparées ; les timestamps de réception sont capturés avant FIFO.
3. Les batches `Location` sont bornés et ordonnés sur temps monotone connu, sans fabriquer l'ordre lorsque le timestamp manque.
4. Le pipeline d'événements distingue entrée invalide, saturation et arrêt ; les anciennes générations sont invalidées.
5. Les CSV/NMEA sont bornés en longueur, volume et file ; les compteurs sont larges.
6. Les pertes de fix ouvrent des épisodes explicites et ne créent pas de segments fictifs.
7. GPX utilise checkpoints synchronisés, snapshots, registres séparés, copies de récupération, publication SAF relue et SHA-256 ; la source n'est pas altérée.
8. Les cartes principales utilisent des fichiers Mapsforge locaux ; pas de fallback raster réseau silencieux.
9. L'Edge-to-Edge est activé sur les activités principales et contrôlé statiquement.
10. Les services de premier plan et WorkManager ont des responsabilités distinctes ; ne pas déplacer l'acquisition continue dans WorkManager.

---

## 7. Plan de correction recommandé

Il est préférable de corriger les défauts par lots courts, sans mélanger code fonctionnel GNSS, politique de sauvegarde et refonte d'interface dans un seul énorme patch.

### R4.11 — correction des défauts de concurrence et fraîcheur

- supprimer la notification synchrone du callback mesures brutes ;
- verrouiller/documenter le contrat principal de `TrackingState.Listener` ;
- ajouter test de callback qui lève une exception ;
- appliquer un état « snapshot satellites périmé » dans Main et HUD sans effacer l'historique ;
- tests de seuil et d'âge monotone.

### R4.12 — vérité visuelle et contraste

- supprimer l'alpha 0,35 du groupe de position ;
- introduire un badge de dernière position non valide et non enregistrée ;
- choisir des tokens texte warning/error conformes aux ratios attendus sur surfaces claires et sombres ;
- ajouter un test ou outil de vérification des ratios de la palette ;
- tester les messages sur taille de police système élevée.

### R4.13 — ergonomie, accessibilité et écrans adaptatifs

- toucher cible de 48 × 48 dp effective ;
- réorganiser `ExpertActivity` en panneaux défilants/repliables ;
- adapter la hauteur du sélecteur de régions ;
- accompagner les vues Canvas d'équivalents textuels/semantiques ;
- layouts responsives pour fenêtres compactes, moyennes et larges ;
- stratégie de configuration des activités carte explicite.

### R4.14 — politique de sauvegarde/restauration

À commencer uniquement après décision explicite sur la sauvegarde cloud des GPX et CSV. Définir les règles `dataExtractionRules` et `fullBackupContent`, séparer cloud/device transfer si pertinent, exclure cartes et staging, réconcilier registres et URI SAF après restore, tester une restauration réelle.

### R4.15 — performance et thème

- mettre en cache les chemins/projections du sélecteur régional et mesurer les allocations/frame ;
- profiler les tailles de mémoire des longues traces, listes de satellites et chargements Mapsforge sur API37 ;
- reproduire les bascules de thème système dans un processus vivant ;
- migrer le thème uniquement après test de continuité du suivi et des ressources.

### R4.16 — extraction architecturale ciblée

Extraire progressivement les responsabilités les plus indépendantes du service monolithique. Pas de grand refactoring avant les corrections P1/P2 et les scénarios réels.

---

## 8. Matrice de tests réels avant diffusion

### 8.1 Appareils et versions

- API 24–25 : baselines anciennes, FGS, permissions localisation, ressources.
- API 26–28 : canaux de notification et lancement service.
- API 29–30 : type location, suivi écran éteint, rotation.
- API 31–32 : restrictions FGS, multi-fenêtre, mesures brutes.
- API 33 : refus notifications, AGC.
- API 34–35 : permission FGS location, changement de permission pendant suivi, restrictions système.
- API 36 : fenêtre `sw600dp`, split-screen, tablette/foldable, rotation et resize.
- API 37 : profils mémoire, `ApplicationExitInfo`, GC et chargements de grandes régions.
- Au moins deux familles de fabricants en complément d'un Pixel/AOSP, si des appareils sont disponibles.

### 8.2 Scénarios GNSS

- ciel dégagé immobile pendant 30–60 minutes ;
- marche/vélo en environnement ouvert ;
- milieu urbain avec multitrajets ;
- tunnel/perte de signal et réacquisition ;
- passage 2D → 3D, altitude absente et réapparition ;
- GNSS désactivé/réactivé, permission révoquée puis accordée ;
- écran éteint, retour au premier plan, rotation et changement de rythme ;
- mesures brutes disponibles, indisponibles, coupées en arrière-plan ou interrompues par l'OEM ;
- NMEA lent, absent, corrompu, phrases démesurées et horloges sans timestamp.

### 8.3 Stockage et récupération

- longues sessions GPX et CSV ;
- espace disque faible, volume externe indisponible ;
- arrêt forcé/crash pendant écriture, checkpoint, publication et post-traitement ;
- permission SAF révoquée, fournisseur lent/hors ligne, document déplacé/renommé ;
- noms en collision, grande trace et import XML malformé ;
- restauration Android sur nouvel appareil avec permissions SAF absentes ;
- restauration avec cartes installées très volumineuses.

### 8.4 IHM et accessibilité

- police système 100 %, 130 %, 150 %, 200 % ;
- taille d'affichage compacte et agrandie ;
- lumière directe et faible luminosité ;
- thème clair/sombre et changement du thème système sans tuer l'application ;
- TalkBack et navigation clavier/switch ;
- Accessibility Scanner et mesure des targets réelles ;
- portrait, paysage, split-screen, fenêtre redimensionnable, pliage/dépliage et écran externe ;
- vérifier qu'aucun message important ne dépend uniquement de la couleur.

---

## 9. Décisions produit à ne pas prendre à la place de l'utilisateur

1. **Sauvegarde cloud des GPX/CSV :** les traces GNSS peuvent révéler les déplacements. Laisser `allowBackup=true` sans règles constitue un choix implicite ; choisir explicitement ce qui doit être sauvegardé.
2. **Compacité Expert :** déterminer si l'utilisateur préfère un écran Expert très dense mais en onglets ou un écran plus lisible avec sections repliables. L'objectif recommandé est de préserver toutes les données, pas de les supprimer.
3. **Fenêtres larges :** la cible est-elle uniquement téléphone, ou faut-il une vraie adaptation tablette/foldable/desktop ? `targetSdk 36` impose de considérer ces formats sur `sw600dp`.
4. **Mode système :** déterminer si le réglage « Système » doit suivre immédiatement tout changement Android, même quand GPS-Test tourne et enregistre.

---

## 10. Conclusion de l'audit

La base R4.7–R4.10 offre de bonnes fondations et les tests JVM/contrats sont solides. Le prochain gain de qualité ne viendra pas d'une réécriture : il viendra de quatre corrections visibles et vérifiables — notification UI sur le bon thread, fraîcheur satellites, lisibilité sans alpha destructeur et contraste des textes — puis d'une adaptation ergonomique systématique.

L'architecture Android semble avoir les gardes majeures attendues pour le service location, les mesures GNSS API 31+, l'AGC API 33+ et les signaux API 34+. Les risques restants sont surtout la validation de vrais appareils/OEM, le nouveau comportement grand écran API36 et la pression mémoire API37.

**Aucun correctif applicatif n'a été appliqué dans ce passage.** La prochaine livraison de code devrait commencer par R4.11, ciblée sur le défaut P1 de thread et la fraîcheur satellites, puis poursuivre dans l'ordre des priorités.

---

## 11. Références officielles externes

- Android 16 et compatibilité grands écrans / `smallestWidth >= 600dp` : [Device compatibility mode](https://developer.android.com/guide/practices/device-compatibility-mode), [Adaptive apps — orientation, aspect ratio and resizability](https://developer.android.com/develop/adaptive-apps/guides/app-orientation-aspect-ratio-resizability).
- Multi-fenêtre et configuration : [Support multi-window mode](https://developer.android.com/develop/ui/views/layout/support-multi-window-mode), [Handle configuration changes](https://developer.android.com/guide/topics/resources/runtime-changes.html).
- Android 17 / limites mémoire : [Behavior changes: all apps](https://developer.android.com/about/versions/17/behavior-changes-all).
- Auto Backup / emplacements sauvegardés / quota 25 Mo / règles anciennes et nouvelles : [Back up user data with Auto Backup](https://developer.android.com/identity/data/autobackup).
- Foreground service types et permission location API 34 : [Foreground service types are required](https://developer.android.com/about/versions/14/changes/fgs-types-required), [Restrictions on starting a foreground service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).
- Accessibilité des vues personnalisées : [Make custom views more accessible](https://developer.android.com/guide/topics/ui/accessibility/views/custom-views).
- Cibles tactiles : [Make apps more accessible (Views)](https://developer.android.com/guide/topics/ui/accessibility/views/apps-views).
- Contraste : [WCAG 2.2 — Contrast (Minimum)](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum).

**Fin du rapport — audit statique et revue de code R4.7–R4.10 du 30 novembre 2026.**
