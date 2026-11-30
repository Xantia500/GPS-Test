# LOT 8C-R4.13 à R4.15 — Accessibilité, adaptation, confidentialité et performances cartographiques

**Date :** 30 novembre 2026  
**Base :** `GPS-Test-LOT-8C-R4-11-R4-12-CORRECTIF-JAVAC-SETTEXT-PROJET-COMPLET-2026-11-30.zip`  
**SHA-256 de la base :** `53eec8f3c743f64057c47a4f6b5354d1b7f8b4211b25fb3229c38d084f203c33`  
**Portée :** accessibilité des contrôles et vues personnalisées, ergonomie adaptative, thème, politique de sauvegarde Android, préparation hors thread UI de la géométrie des contours Mapsforge.

## 1. Objectifs et limites

Le lot met en œuvre ensemble les trois thèmes issus de l'audit d'ingénierie MAJ21 :

- **R4.13 :** rendre les interactions et vues personnalisées plus accessibles, préserver une hiérarchie visuelle lisible et améliorer l'usage des écrans Expert et principal ;
- **R4.14 :** expliciter la politique de sauvegarde/restauration afin de ne pas transférer implicitement des historiques GNSS et traces de déplacement ;
- **R4.15 :** déplacer hors du thread UI les calculs coûteux d'emprise Mercator et de construction des chemins des frontières `.poly`.

Les changements ne modifient pas les règles d'acquisition GNSS, les seuils de qualité du fix, les règles GPX, les contrats de récupération ni la politique de conservation des copies récupérées.

## 2. R4.13 — Accessibilité et ergonomie

### 2.1 Cibles tactiles

Les contrôles interactifs déclarés dans les layouts XML ont une hauteur minimale visée de 48 dp. Les boutons construits dynamiquement dans `OfflineMapsActivity` reçoivent maintenant une hauteur minimale et des espacements convertis depuis les dp avec la densité de l'écran ; aucune dimension tactile n'est laissée en pixels bruts.

Le bouton de vérification des copies récupérées dans `RecoveryManagementActivity` suit également la cible de 48 dp. Les chaînes de tailles malformedes introduites par une première transformation (`48dpdp`) ont été corrigées et le parsing XML complet est relancé par l'audit statique.

La garde `tools/verify_ui_accessibility.py` vérifie les vues interactives recensées, les tailles minimales disponibles dans les layouts, les contrôles dynamiques connus et les variantes de l'écran Expert. Une vérification XML ne mesure toutefois pas la zone tactile réellement rendue par chaque combinaison de style, padding, densité et appareil ; cela restera à confirmer sur téléphone.

### 2.2 Écran principal

`activity_main.xml` regroupe les actions dans des rangées plus lisibles et donne davantage d'espace aux principales informations GNSS. Les identifiants de vues utilisés par les Activities sont conservés. Les coordonnées restent lisibles même lorsque le fix est mauvais ou ancien ; leur état est communiqué par les libellés de statut plutôt que par une forte réduction d'opacité.

### 2.3 Écran Expert adaptatif

Deux variantes de ressources sont fournies :

- `res/layout/activity_expert.xml` : sur téléphone, un contrôle d'onglets permet de passer entre les mesures et NMEA ; les zones disposent de leurs propres conteneurs de défilement et l'état d'onglet/position de défilement est restauré ;
- `res/layout-sw600dp/activity_expert.xml` : sur les fenêtres dont la largeur indépendante de la densité atteint le seuil `sw600dp`, les deux panneaux sont affichés côte à côte et les onglets mobiles sont masqués.

Les textes techniques les plus petits ciblés sont rehaussés, notamment les libellés NMEA et les informations secondaires. Les zones de texte utiles restent sélectionnables pour la copie.

Ce breakpoint `sw600dp` est une adaptation de ressources, pas un système complet de classes de largeur de fenêtre dynamique. Les modes multifenêtres, pliables et fenêtres redimensionnées en dessous/au-dessus du seuil doivent être contrôlés sur appareil, particulièrement avec les comportements de fenêtres des Android récents.

### 2.4 Vues Canvas et descriptions accessibles

Les vues suivantes sont maintenant focalisables et déclarent leur importance pour l'accessibilité :

- `SkyView` : décrit la synthèse des satellites visibles et utilisés dans le fix ;
- `CompassView` : décrit le cap et l'état de la boussole ;
- `SevenSegmentView` : expose la valeur affichée comme description textuelle ;
- `MapRegionSelectionView` : décrit l'état/la sélection de la carte et annonce la région sélectionnée.

La sélection cartographique dispose toujours d'une liste de régions utilisable sans interaction tactile directe avec le dessin. Les descriptions sont des résumés ; elles ne tentent pas d'énumérer une quantité excessive de points ou de mesures dans une seule annonce TalkBack.

Les tailles de texte des vues personnalisées utilisent des unités mises à l'échelle (`sp`) pour les libellés ciblés. Cela n'équivaut pas à une validation complète de TalkBack, Switch Access, navigation clavier ou de tous les réglages de taille/contraste : ces campagnes restent à exécuter sur un appareil réel.

### 2.5 Thème jour/nuit

`ThemeManager` utilise `AppCompatDelegate` plutôt que de modifier manuellement `Resources` avec `updateConfiguration()`. Les Activities qui appliquent ce mode étendent `AppCompatActivity` : `MainActivity`, `ExpertActivity`, `SettingsActivity`, `MapActivity`, `OfflineMapsActivity` et `RecoveryManagementActivity`.

`SettingsActivity` écrit la préférence et demande le changement global à `AppCompatDelegate`. Le changement de thème ne commande pas l'arrêt du `TrackingService`, qui reste un composant distinct. Les tests JVM couvrent le mapping logique des modes SYSTEM/LIGHT/DARK ; la recréation réelle des Activities et la continuité d'un enregistrement restent à vérifier sur appareil.

## 3. R4.14 — Politique de sauvegarde et confidentialité

### 3.1 Règle retenue dans cette candidate

La candidate adopte par défaut une politique de confidentialité stricte : **aucune donnée des domaines privés de l'application n'est incluse dans les sauvegardes/restaurations Android ou dans les transferts déclarés par les règles de cette application**. Les documents déjà publiés dans un fournisseur SAF restent hors de la portée de ces règles et suivent la politique propre du fournisseur.

Dans `AndroidManifest.xml` :

- `android:allowBackup="false"` ;
- `android:fullBackupContent="@xml/backup_rules"` pour l'ancien format ;
- `android:dataExtractionRules="@xml/data_extraction_rules"` pour les appareils qui utilisent les règles modernes.

`backup_rules.xml` exclut explicitement les domaines `root`, `file`, `database`, `sharedpref`, `external`, `device_root`, `device_file`, `device_database` et `device_sharedpref`.

`data_extraction_rules.xml` reprend ces exclusions pour les trois catégories : `cloud-backup`, `device-transfer` et `cross-platform-transfer`.

### 3.2 Conséquences fonctionnelles

Cette décision exclut des mécanismes Auto Backup de l'application les données de ses propres domaines : fichiers internes, copies privées de récupération, registres, préférences et données placées dans les répertoires app-specific couverts par les règles. Les URI SAF et réglages mémorisés dans les préférences ne sont pas restaurés.

**Limite de portée importante :** les documents GPX/CSV que l'utilisateur a explicitement créés ou publiés via un fournisseur SAF (par exemple un fournisseur de documents ou un espace cloud tiers) sont stockés hors des domaines privés de GPS-Test. Ces règles ne contrôlent pas la sauvegarde/synchronisation propre de ce fournisseur ni les copies que l'utilisateur a placées ailleurs. GPS-Test ne prétend donc pas désactiver la sauvegarde externe de ces documents.

**Contrepartie volontaire :** les préférences et réglages ne sont pas restaurés automatiquement après une réinstallation ou migration ; les cartes hors ligne et états app-specific ne sont pas non plus restaurés par ces mécanismes. Les utilisateurs doivent utiliser les fonctions d'export explicites pour transférer les traces qu'ils souhaitent conserver. Le lot ne supprime aucun fichier local et ne modifie aucun registre.

### 3.3 Transfert inter-plateforme

GPS-Test ne dispose pas d'une application iOS associée. La règle `cross-platform-transfer` contient une identité sentinelle non liée à une application iOS réelle et exclut tous les domaines de données. Elle ne constitue pas un identifiant Apple ou une configuration d'application iOS publiable.

Le contrôle `tools/verify_backup_policy.py` vérifie la présence des exclusions dans les trois modes et l'identité sentinelle documentée. Il s'agit d'une validation de configuration statique, pas d'un test de transport de sauvegarde sur chaque constructeur.

### 3.4 Justification et prudence

Android documente que les données de `getFilesDir()`, `getExternalFilesDir()`, des bases et des préférences sont normalement incluses par défaut dans Auto Backup. La documentation précise aussi que `allowBackup=false` peut ne pas bloquer le transfert appareil-à-appareil sur certains appareils de fabricants : les exclusions explicites de `device-transfer` servent donc de défense complémentaire. Les applications ciblant API 31+ utilisent `dataExtractionRules` et doivent également conserver `fullBackupContent` pour Android 11 et antérieurs. Référence : documentation Android officielle « Back up user data with Auto Backup ».

Cette politique est un choix de confidentialité mis en œuvre dans la candidate, pas une préférence utilisateur explicitement confirmée. Elle pourra être adaptée dans un lot distinct si l'utilisateur préfère une sauvegarde sélective (par exemple uniquement certains réglages, jamais les GPX/CSV).

## 4. R4.15 — Rendu cartographique et géométrie préparée

### 4.1 Problème ciblé

Le sélecteur régional peut charger jusqu'à 160 polygones, 180 000 points et 8 Mio de contours. `MapRegionProjection.fromPolygons()` collecte les longitudes, trie un tableau de doubles pour calculer l'emprise circulaire, puis la vue construit des `Path` Mercator. Exécuter ces opérations lors de la mise à jour ou du premier dessin peut provoquer une longue occupation du thread UI, même si les fichiers `.poly` eux-mêmes ont été chargés sur un worker.

### 4.2 Préparation hors UI

`MapRegionSelectionView.prepareGeometry(List<RegionItem>, BooleanSupplier)` :

1. rassemble les objets `Polygon` uniques par identité ;
2. calcule les limites Mercator via `MapRegionProjection.fromPolygons()` ;
3. construit les `Path` monde via `buildWorldPath()` et l'échantillonnage de sommets déjà existant (`MapsforgePolygonSampler.stride`) ;
4. vérifie le token d'annulation pendant la collecte, entre les polygones, à chaque anneau et par blocs de 1 024 sommets ;
5. publie un objet `PreparedGeometry` qui encapsule les limites et les chemins, ou retourne `null` si la demande a été annulée.

`OfflineMapsActivity.loadBoundariesForCurrentDirectory()` appelle cette préparation sur `boundaryWorker`, après le chargement/parse des contours et avant `ui.post()`, en transmettant `token::get`. Un changement de dossier ou l'annulation du chargement interrompt la préparation ; le résultat `null` est rejeté et n'est jamais publié. Le calcul du tri global des longitudes (`Arrays.sort`) n'est pas interruptible à l'intérieur de l'appel ; le token est vérifié immédiatement après ce calcul. Les chemins sont complètement construits avant leur remise au thread UI et ne sont ensuite plus mutés ; la vue les utilise uniquement pour `Canvas.drawPath()`.

Les deux branches de publication — résultat normal et résultat partiel après erreur — préparent également la géométrie sur le worker avant `ui.post()`. Le token d'annulation est recontrôlé après préparation pour éviter de publier un résultat devenu obsolète.

### 4.3 Validation du paquet et repli

`PreparedGeometry.matches()` compare les ensembles d'identités uniques, non le nombre d'entrées : deux entrées qui référencent le même objet `Polygon` ne provoquent pas un faux rejet du paquet. `setRegions(items, prepared)` vérifie la correspondance, adopte les bounds et copie les chemins dans son cache par identité. Si un appelant ancien fournit un paquet absent ou qui ne correspond pas, un repli conservateur recalcule les limites.

Le chemin historique `setRegions(items)` est conservé pour les appels simples (notamment le vidage de la sélection lors du changement de dossier). Dans le flux normal de chargement des frontières non vides, l'Activity utilise la surcharge avec le paquet préparé.

### 4.4 Dessin

`onDraw()` récupère le chemin via `geometryFor()` et applique une matrice Canvas pour le pan/zoom. Il ne re-projette plus les sommets et ne construit plus de Path pour toutes les frontières à chaque image. L'épaisseur visuelle du contour est compensée par l'échelle. Les filtres/états utilisent `setRegionsPreservingView()` et conservent limites, caméra et cache du même dossier.

Le cache reste borné par les limites déjà appliquées au chargement : 160 polygones, 180 000 points et 8 Mio de fichiers frontières cumulés. Aucun fournisseur de tuiles raster ni réseau n'est introduit ; la carte régionale reste dessinée localement depuis les fichiers `.poly`.

### 4.5 Limites de validation

Le contrôle `verify_map_region_geometry_cache.py` vérifie statiquement que les chemins et bounds sont préparés sur le worker avant `ui.post()`, que le paquet est vérifié par identité, que la préparation respecte l'annulation, que le cache reste réutilisé et que `onDraw()` ne reconstruit pas les chemins. Il passe **16 contrôles**. Les tests JVM existants couvrent la projection, les limites circulaires, l'antiméridien et l'échantillonnage. Ils ne mesurent pas la durée réelle du rendu `Canvas/Path` sur GPU, l'allocation native de `Path` ou la mémoire sur appareil bas de gamme. Un profilage Android réel reste nécessaire.

## 5. Contrôles et prévention intégrés à CI

Nouveaux scripts appelés dans `.github/workflows/android-build.yml` :

- `tools/verify_ui_accessibility.py` : contrôles de taille tactile, présence des descriptions, variantes téléphone/tablette, thème et activités AppCompat ; **112 contrôles réussis** dans ce snapshot ;
- `tools/verify_backup_policy.py` : manifeste et exclusions des différents modes ; **19 contrôles réussis** ;
- `tools/verify_map_region_geometry_cache.py` : cache par identité, préparation hors thread UI, validation du paquet, bornage et dessin ; **16 contrôles réussis**.

Le contrôle Android statique analyse également les ressources et le manifeste ; le contrôle de contraste calcule les ratios des jetons texte success/warning/error pour les surfaces principales claire et sombre. Ces contrôles ne sont pas des tests d'accessibilité Android automatisés de bout en bout.

## 6. Résultats effectivement exécutés

Sur cette candidate après les derniers changements :

- `bash tools/run_jvm_tests.sh` : **60 suites, 1 939 assertions, 0 échec** ;
- `python3 -m py_compile tools/*.py` : réussi ;
- les **22 scripts** `tools/verify_*.py` ont été exécutés individuellement : tous réussis ;
- `verify_android_project.py` : **23 XML / 100 sources Java** ;
- `verify_offline_map_architecture.py` : **124 fichiers Android analysés**, aucun moteur ou fournisseur de tuiles raster ;
- `verify_ui_accessibility.py` : **112 contrôles réussis** ;
- `verify_backup_policy.py` : **19 contrôles réussis** ;
- `verify_map_region_geometry_cache.py` : **16 contrôles réussis** ;
- `verify_text_contrast.py` : ratios texte ciblés au-dessus du seuil AA 4,5:1 pour les surfaces claire/sombre vérifiées ;
- huit contrats GPX/récupération réussis ; contrats GNSS R4.1–R4.12 réussis.

Une première boucle globale de vérificateurs a dépassé son délai global alors que le script de contraste était encore en cours ; ce dernier a été relancé individuellement et a réussi, puis les scripts restants ont été exécutés individuellement. Aucun échec statique final n'est présent.

## 7. Ce qui n'a pas été validé

Conformément à la consigne de l'utilisateur, aucun Gradle, `assembleDebug`, `lintDebug`, compilation Android, ADB, émulateur ou test appareil n'a été exécuté par l'assistant. La compilation Android et Android Lint de cette candidate doivent être validés par le prochain run GitHub Actions.

Restent également à effectuer sur appareils réels : TalkBack et Switch Access, navigation clavier, grandes tailles de police, petits écrans et tablettes/pliables, changement de thème pendant un suivi en cours, transferts/sauvegardes Android par constructeur, chargement de grands catalogues `.poly`, profilage CPU/mémoire/GPU et fluidité pan/zoom.

## 8. Fichiers principaux touchés ou ajoutés

- `app/src/main/AndroidManifest.xml` ;
- `app/src/main/res/xml/backup_rules.xml` et `data_extraction_rules.xml` ;
- `app/src/main/res/layout/activity_main.xml`, `activity_expert.xml`, `activity_offline_maps.xml`, `activity_recovery_management.xml`, `item_satellite.xml` ;
- `app/src/main/res/layout-sw600dp/activity_expert.xml`, `values-sw600dp/bools.xml`, `values/bools.xml`, palettes et chaînes ;
- `CompassView.java`, `SkyView.java`, `SevenSegmentView.java`, `MapRegionSelectionView.java`, `OfflineMapsActivity.java`, `ExpertActivity.java`, `ThemeManager.java`, `ThemeMode.java`, `SettingsActivity.java`, `MapActivity.java`, `RecoveryManagementActivity.java` ;
- `tests/ThemeTest.java` ;
- `.github/workflows/android-build.yml` ;
- `tools/verify_ui_accessibility.py`, `verify_backup_policy.py`, `verify_map_region_geometry_cache.py` ;
- `README.md` et la présente note.

## 9. État de reprise

La compilation GitHub de MAJ25 a été confirmée par l'utilisateur. La candidate R4.13–R4.15 est issue directement de cette base et passe localement les tests JVM et gardes statiques décrits ci-dessus. **Sa compilation Android et Android Lint restent à confirmer par GitHub Actions.**

La politique de sauvegarde actuelle est strictement privée et désactive la restauration automatique de toutes les données et préférences. Si l'utilisateur souhaite ultérieurement restaurer sélectivement les seuls réglages sans jamais restaurer les GPX/CSV, il faudra traiter cette décision dans un lot spécifique avec des règles séparées et des tests de transfert.
