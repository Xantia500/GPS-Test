# LOT 8C-R4.11 / R4.12 — correctif Java `TextView.setText()` — MAJ25

Date : 30 novembre 2026  
Base : projet complet `GPS-Test-LOT-8C-R4-11-R4-12-FIX-VERIFY-DOP-PROJET-COMPLET-2026-11-30.zip` (MAJ24)  
Portée : correction d'une erreur de typage Java et prévention statique des ternaires incompatibles dans `setText()`.

## 1. Erreur GitHub communiquée

La tâche `:app:compileDebugJavaWithJavac` échouait dans `MainActivity.java`, ligne 971 de la candidate MAJ24 :

```java
 tvConstellationSummary.setText(snapshot.isEmpty()
         ? R.string.satellite_status_none_value
         : SatelliteFilter.constellationSummary(snapshot));
```

Les deux branches n'avaient pas le même type Java :

- `R.string.satellite_status_none_value` est un identifiant de ressource Android de type `int` ;
- `SatelliteFilter.constellationSummary(snapshot)` retourne `String` (voir `SatelliteFilter.java`, méthode `constellationSummary`).

`TextView.setText()` possède un overload `setText(int)` et un overload `setText(CharSequence)`, mais le compilateur doit d'abord typer l'expression ternaire entière. Il ne peut pas convertir automatiquement une branche `int` en `String` ou `CharSequence`. Il s'agit d'une vraie erreur de compilation Java, et non d'un faux échec de vérificateur.

## 2. Correction

Le code utilise désormais :

```java
// Les deux branches retournent un CharSequence : ne pas mélanger
// un identifiant R.string (int) et le résumé calculé (String) dans
// le même ternaire passé à TextView.setText().
tvConstellationSummary.setText(snapshot.isEmpty()
        ? getString(R.string.satellite_status_none_value)
        : SatelliteFilter.constellationSummary(snapshot));
```

Les deux branches retournent maintenant une `String`. Le texte affiché et le comportement fonctionnel sont conservés ; l'identifiant de ressource est résolu via `Activity.getString()`.

## 3. Revue des autres ternaires et appels de texte

Une revue des appels `.setText()` dans les 100 sources Java a identifié cette seule expression qui mélangeait directement un `R.string.*` (int) et une valeur textuelle (`String`). Les autres cas examinés sont compatibles :

- les ternaires `btnToggle`, `btnGpx`, `btnFollow`, `tvSamplingIntro` et `tvCompassNorth` choisissent entre deux identifiants `R.string.*` ; ils restent dans l'overload `setText(int)` ;
- les ternaires utilisant deux chaînes, ou `getString(...)` face à une autre `CharSequence`, restent textuels ;
- les ternaires transmis à `getString(int, ...)` choisissent des identifiants de ressource, ce qui est attendu ;
- les descriptions d'accessibilité vérifiées utilisent des `CharSequence`, pas des identifiants `R.string` bruts.

Aucun autre mélange de type comparable n'a été relevé dans ce scan ciblé. Cela ne remplace pas le compilateur Android.

## 4. Prévention ajoutée au contrôle statique

`tools/verify_android_project.py` inclut désormais un analyseur lexical ciblé qui examine les premiers arguments des appels Java `setText(...)` dans toutes les sources applicatives :

- il ignore commentaires, chaînes et littéraux caractères ;
- il extrait les arguments en respectant parenthèses, crochets et accolades ;
- il identifie les ternaires de premier niveau et leurs branches ;
- il distingue les identifiants `R.string.*` bruts des expressions renvoyant une `CharSequence` ;
- il comprend également les branches imbriquées composées uniquement d'identifiants de ressources ;
- il signale un mélange direct `R.string` / `String` et recommande `getString()`.

Auto-tests du validateur : ressource brute contre `String`, deux identifiants de ressource, `getString()` contre texte, parenthèses, ternaires imbriqués, commentaires.

Le workflow `.github/workflows/android-build.yml` exécutait déjà `tools/verify_android_project.py` ; aucune modification du workflow n'est nécessaire.

## 5. Résultats réellement exécutés après correction

- `python3 -m py_compile tools/*.py` : réussi.
- `python3 tools/verify_android_project.py` : réussi, **18 XML / 100 sources Java** ; ressources R, AAPT2, manifeste, permissions, FGS et configuration SDK cohérents.
- Test négatif MAJ24 : le validateur échoue volontairement avec le diagnostic précis sur le ternaire `setText` ; test positif MAJ25 : le validateur réussit.
- `bash tools/run_jvm_tests.sh` : **60 suites / 1 936 assertions / 0 échec**.
- Les **19 scripts** `tools/verify_*.py` ont été exécutés individuellement avec un délai de garde : tous réussis.
- `python3 tools/verify_offline_map_architecture.py` : **119 fichiers** ; architecture hors ligne conforme.
- `verify_tracking_position_snapshot.py` et `verify_tracking_receiver_dop_snapshot.py` : tous deux réussis ; les corrections MAJ23/MAJ24 restent valides.
- Les huit contrats GPX/récupération : tous réussis.

Les tests JVM compilent les suites et classes Java autonomes avec stubs ; ils ne compilent pas l'ensemble des Activities Android et ne remplacent pas `:app:compileDebugJavaWithJavac`.

## 6. Statut de compilation et limites

L'utilisateur a communiqué un run GitHub où `:app:compileDebugJavaWithJavac` échouait sur le ternaire `setText` de `MainActivity.java`. Le présent correctif règle le défaut de typage observé et ajoute une prévention statique, mais **le nouveau code MAJ25 n'a pas encore été compilé par GitHub**. Il faut relancer le workflow et vérifier `Assemble debug APK` et `Run Android Lint` ; aucun statut de ces étapes n'est déduit de l'extrait initial.

Conformément à la demande de l'utilisateur, l'assistant n'a exécuté aucun Gradle, `assembleDebug`, `lintDebug`, SDK Android, ADB, émulateur, test instrumenté ou test sur appareil.

## 7. Fichiers modifiés

- `app/src/main/java/com/example/gpstest/MainActivity.java` — conversion explicite du `R.string` en `String` par `getString()`.
- `tools/verify_android_project.py` — contrôle de typage des ternaires `setText` et auto-tests.
- `README.md` — état opérationnel MAJ25.
- `docs/LOT-8C-R4-11-R4-12-CORRECTIF-JAVAC-SETTEXT-2026-11-30.md` — présente note.
- `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-11-30-MAJ25.md` — dossier de reprise actualisé.
- `GPS-Test-LOT-8C-R4-11-R4-12-CORRECTIF-JAVAC-SETTEXT-RESULTATS.txt` — résultats.
- `GPS-Test-LOT-8C-R4-11-R4-12-CORRECTIF-JAVAC-SETTEXT-LISEZ-MOI.md` — instructions.
