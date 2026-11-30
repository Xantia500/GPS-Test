# GPS-Test — LOT 8C-R4.13 à R4.15 — Correctif MAJ27 : rétention MapActivity via AndroidX ViewModel

**Date :** 1er décembre 2026  
**Base :** projet complet R4.13–R4.15 / MAJ26 (candidate dont `assembleDebug` a échoué)  
**Portée :** correction du cycle de vie de `MapActivity`; aucune modification de l'acquisition GNSS, de l'écriture GPX, de la logique de récupération ou du renderer de production.

## 1. Erreur GitHub reçue

La tâche `:app:compileDebugJavaWithJavac` échouait à `MapActivity.java:315` :

```text
onRetainNonConfigurationInstance() in MapActivity cannot override
onRetainNonConfigurationInstance() in ComponentActivity
  overridden method is final
```

`AppCompatActivity` hérite de `ComponentActivity`. La méthode `onRetainNonConfigurationInstance()` est finale dans `ComponentActivity` ; elle ne doit pas être redéfinie. La référence officielle AndroidX recommande `ViewModel` pour conserver l'état non lié à la configuration : https://developer.android.com/reference/androidx/activity/ComponentActivity.

## 2. Cause fonctionnelle

L'ancien code avait ajouté un `RetainedMapState` contenant `PreparedTrace` et `followMe`, puis tentait de le transporter par l'ancien callback. L'intention — conserver le GPX déjà préparé et le choix de suivi lors d'une rotation ou de `recreate()` — est valide ; seul le mécanisme de rétention était interdit par la classe de base.

## 3. Correction

`MapActivity` utilise maintenant :

```java
mapActivityViewModel = new ViewModelProvider(this).get(MapActivityViewModel.class);
currentPreparedTrace = mapActivityViewModel.preparedTrace;
followMe = mapActivityViewModel.followMe;
```

`MapActivityViewModel` est une classe `public static final` qui étend `androidx.lifecycle.ViewModel`, avec un constructeur public sans argument. Elle conserve exclusivement :

- `PreparedTrace preparedTrace` ;
- `boolean followMe`.

Elle ne retient ni `Activity`, ni `Context`, ni `View`, ni renderer, ni `Handler`, ni executor. Le panoramique manuel et le bouton de suivi passent par `setFollowMe()`, qui synchronise l'état Activity/ViewModel. Après application d'une nouvelle trace dans `drawPreparedTrace()`, la trace est enregistrée dans le ViewModel. À la recréation, le nouvel écran réapplique la trace au renderer fraîchement initialisé.

## 4. Données GPX immuables

Le constructeur de `PreparedTrace` copie la liste de segments et chaque liste interne, puis applique `Collections.unmodifiableList`. Les `MapPoint` sont déjà immuables et `GpxParser.Summary` utilise des champs `final`. Le ViewModel retient donc un modèle de données, pas un composant d'interface.

`onCleared()` met la référence à `PreparedTrace` à `null` afin de libérer la mémoire lorsque le ViewModel est définitivement détruit.

## 5. Portée

La conservation fonctionne pour les changements de configuration et `Activity.recreate()`, comme l'ancien hook. Elle ne survit pas à une mort du processus ; le code MAJ26 ne le permettait pas non plus. Une restauration process-death demanderait un mécanisme spécifique (URI SAF + permission persistante et réimport, ou état privé), qui n'est pas introduit dans ce correctif.

## 6. Garde CI

Nouveau script : `tools/verify_map_activity_viewmodel.py` (24 contrôles). Il vérifie la classe ViewModel, son constructeur, les champs autorisés, l'absence de références UI/Context/renderer/worker, l'immutabilité des segments, la restauration/synchronisation de l'état, et l'absence des anciens hooks illégaux ou dépréciés.

Le workflow GitHub exécute maintenant `python3 tools/verify_map_activity_viewmodel.py` après le contrôle UI adaptatif.

## 7. Résultats locaux

- 60 suites JVM / 1 939 assertions / 0 échec.
- `python3 -m py_compile tools/*.py` : OK.
- 23 scripts `verify_*.py` exécutés individuellement : tous OK.
- Nouveau `verify_map_activity_viewmodel.py` : 24 contrôles OK.
- Audit Android : 23 XML / 100 sources Java.
- Cartographie : 124 fichiers.
- UI : 112 contrôles ; sauvegarde : 19 ; géométrie : 16.
- Huit contrats GPX/récupération et contrôles GNSS : OK.

## 8. Validation non effectuée

Aucune compilation Gradle/Android, `assembleDebug`, `lintDebug`, ADB, émulateur ou appareil n'a été exécuté par l'assistant. La compilation MAJ27 doit être confirmée par GitHub Actions. Scénarios appareil recommandés : importer GPX, activer le suivi, panoramique manuel, rotation, retour du gestionnaire de cartes hors ligne (`recreate()`), vérifier restauration de la trace et de `followMe`, puis fermeture de l'Activity et pression mémoire.
