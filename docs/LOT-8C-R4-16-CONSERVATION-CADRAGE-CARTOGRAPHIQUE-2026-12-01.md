# LOT 8C-R4.16 — conservation du cadrage cartographique (1er décembre 2026)

## 1. Constat de départ

La MAJ27 conservait déjà dans `MapActivityViewModel` la trace GPX préparée et le choix `followMe`, mais pas la caméra. Deux chemins appellent explicitement `recreate()` : le retour du gestionnaire de cartes hors ligne (`onActivityResult`, `REQ_OFFLINE_MAPS`) et la détection d'une révision de cartes installées. La recréation reconstruit le renderer ; `drawPreparedTrace()` réapplique la trace et son `replaceTrace()` refait le cadrage initial. Le panoramique/zoom manuel pouvait donc être perdu même si la trace et le mode de suivi étaient conservés.

## 2. Contrat indépendant du moteur

Nouveau modèle `MapViewportSnapshot`, pur Java, immuable et sans référence Android :

- `latitude` : centre vertical limité au domaine Web Mercator ;
- `longitude` : centre horizontal dans `[-180, 180]` ;
- `zoom` : facteur réel fini dans `[0.15, 24]`.

Le constructeur refuse NaN, infinis, coordonnées et zoom hors limites. Les trois propriétés sont `final`. `equals()` et `hashCode()` sont définis par valeur. Ce modèle ne contient ni `View`, ni `MapView`, ni `Context`, ni renderer, ni ressource Mapsforge.

`MapRenderer` expose désormais deux opérations : `captureViewport()` (retourne un snapshot ou `null` si le viewport n'est pas mesurable) et `restoreViewport(snapshot)`.

## 3. Implémentation Mapsforge

`MapsforgeMapRenderer.captureViewport()` renvoie d'abord un snapshot différé s'il existe, sinon lit le centre et le zoom courants de `MapViewPosition` si la vue a une taille positive. `restoreViewport()` place le snapshot en attente et l'applique immédiatement si la vue est déjà mesurable. Sinon, le listener du premier layout applique ce snapshot **avant** le fit initial du catalogue ; le cadrage par défaut ne peut donc pas écraser le cadrage restauré. L'application retire un éventuel pivot de geste, restaure le centre et le zoom sans animation. Le zoom est borné aux limites du renderer Mapsforge (3 à 20), distinctes de la plage plus large du modèle partagé. Si le suivi GNSS déclenche `animateTo()` avant le premier layout, ce recentrage explicite annule le snapshot différé : il reste prioritaire sur le cadrage manuel. Les méthodes `MapViewPosition.getCenter()`, `getZoom()`, `setCenter()` et `setZoom(double, boolean)` sont celles exposées par l'API Mapsforge 0.25.0.

Référence API : https://javadoc.io/static/org.mapsforge/mapsforge-map/0.25.0/org/mapsforge/map/model/MapViewPosition.html

## 4. Implémentation du canevas local

`OfflinePlaceholderMapRenderer` capture le centre géographique correspondant au centre écran via `MapRegionProjection.unproject()` ainsi que le zoom. Le centre latitude est borné au domaine Mercator pour rester représentable.

La restauration peut arriver avant le premier layout. Le snapshot est alors conservé dans `pendingViewportSnapshot` et appliqué dans `onSizeChanged()` dès que largeur et hauteur sont positives. L'application calcule le point écran du centre cible puis ajuste `panX`/`panY` pour le ramener exactement au centre de la vue. Une interaction manuelle ou le remplacement par une nouvelle trace annule un snapshot différé devenu obsolète.

## 5. Cycle de vie dans MapActivity

`MapActivityViewModel` contient maintenant aussi `MapViewportSnapshot viewportSnapshot`.

- `onDestroy()` capture le cadrage avant `renderer.destroy()`, uniquement lorsque l'Activity n'est pas en train de finir réellement. Une capture indisponible ne remplace pas un état valide par un snapshot nul.
- `onCreate()` récupère le snapshot du ViewModel.
- La trace GPX conservée est réappliquée d'abord au nouveau renderer, car cette opération ajuste son cadrage par défaut.
- Le snapshot de caméra est restauré après la trace, puis consommé/effacé du ViewModel.
- Enfin, `updateMyPosition()` est appelé. Si `followMe` est actif et qu'un fix frais existe, le suivi GNSS reprend la priorité et recentre la carte ; si le suivi est désactivé, le cadrage manuel reste en place.

La rotation/cap vers le nord n'est pas stockée dans le snapshot : elle continue d'être contrôlée par la préférence `mapHeadingUp` et le capteur, comme avant. Aucun nouvel abonnement GNSS n'est ajouté au renderer.

## 6. Portée et limites

Cette conservation couvre les changements de configuration et les appels `Activity.recreate()`, notamment le retour du gestionnaire de cartes hors ligne. Elle ne couvre pas la mort du processus, le force-stop ni la restauration après réinstallation : le `ViewModel` reste un stockage mémoire. La sauvegarde persistante de l'URI GPX ou du viewport n'est pas introduite dans ce lot. Le Bundle n'est pas utilisé pour transporter la trace ou ses 20 000 points rendus.

Si le renderer n'a pas encore de dimensions mesurables, `captureViewport()` peut retourner `null` et l'écran garde son cadrage initial normal. Le canevas local diffère la restauration jusqu'à son premier `onSizeChanged()`. Les limites de zoom restent propres à chaque moteur.

## 7. Tests et prévention

Nouveau test JVM `MapViewportSnapshotTest` : validation des coordonnées/zoom, limites Mercator et ±180°, rejet de valeurs non finies/hors limites, égalité/hashCode et immutabilité.

Nouveau vérificateur `tools/verify_map_viewport_retention.py`, ajouté au workflow GitHub après le contrôle ViewModel existant. Il vérifie le contrat des deux moteurs, le caractère immuable du modèle, la restauration différée du canevas et de Mapsforge avant le fit initial, la capture d'un snapshot en attente, la capture avant destruction du renderer, l'ordre trace → viewport → position GNSS, et l'absence de références Android/renderer dans le ViewModel. Il passe **21 contrôles**.

## 8. Résultats effectivement exécutés

- `bash tools/run_jvm_tests.sh` : **61 suites / 1 951 assertions / 0 échec**.
- `python3 -m py_compile tools/*.py` : réussi.
- **24 scripts** `tools/verify_*.py` exécutés individuellement : tous réussis.
- `verify_map_viewport_retention.py` : **21 contrôles** réussis.
- `verify_android_project.py` : **23 XML / 101 sources Java**, OK.
- `verify_offline_map_architecture.py` : **125 fichiers Android**, architecture vectorielle locale hors ligne, OK.
- UI : 112 contrôles ; sauvegarde : 19 ; cache de géométrie : 16 ; ViewModel : 24 ; contrats GPX/récupération et GNSS : tous réussis.

Les tests JVM valident le modèle indépendant ; ils ne chargent pas réellement `MapView` Mapsforge ni le `ViewModelStore` AndroidX. Aucun Gradle, `assembleDebug`, `lintDebug`, émulateur, ADB ou appareil n'a été exécuté pendant la préparation de R4.16. La compilation Android/Lint doit être confirmée par GitHub Actions par l'utilisateur.

## 9. Fichiers

- `app/src/main/java/com/example/gpstest/MapViewportSnapshot.java` (nouveau).
- `app/src/main/java/com/example/gpstest/MapRenderer.java`.
- `app/src/main/java/com/example/gpstest/MapsforgeMapRenderer.java`.
- `app/src/main/java/com/example/gpstest/OfflinePlaceholderMapRenderer.java`.
- `app/src/main/java/com/example/gpstest/MapActivity.java`.
- `tests/MapViewportSnapshotTest.java` (nouveau).
- `tools/verify_map_viewport_retention.py` (nouveau).
- `.github/workflows/android-build.yml`.
- `README.md`, `LISEZ-MOI-LOT-8C-R4-16.md`, résultat de contrôles et dossier de reprise MAJ28.

**État R4.16 :** cadrage conservé lors des rotations et `recreate()` pour Mapsforge et le canevas local ; 61 suites / 1 951 assertions et 24 vérificateurs statiques réussis. Compilation Android/Lint MAJ28 à confirmer par GitHub Actions. Aucun test sur appareil ni restauration après mort du processus n'est revendiqué.
