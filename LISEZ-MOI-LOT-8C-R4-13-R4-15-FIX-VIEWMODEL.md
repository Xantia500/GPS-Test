# LOT 8C-R4.13 à R4.15 — Correctif MAJ27 (MapActivity ViewModel)

## Base

Appliquer ce correctif à la base complète R4.13–R4.15 / MAJ26 : `GPS-Test-LOT-8C-R4-13-R4-15-PROJET-COMPLET-2026-11-30.zip`.

## Intégration

1. Sauvegarder le dépôt.
2. Décompresser le ZIP « fichiers à remplacer » à la racine du dépôt GPS-Test, en conservant les chemins relatifs et en acceptant les remplacements.
3. Vérifier `git status` et examiner `MapActivity.java`, `.github/workflows/android-build.yml`, `tools/verify_map_activity_viewmodel.py`, le README et les documents MAJ27.
4. Pousser le lot et laisser GitHub Actions exécuter le workflow habituel.

Le ZIP projet complet est autonome. Ne pas superposer le projet complet et le correctif : choisir une seule méthode.

## Correction

MAJ26 ne compilait pas, car `MapActivity` redéfinissait `onRetainNonConfigurationInstance()`, méthode finale de `ComponentActivity`. MAJ27 utilise un `ViewModel` AndroidX pour conserver `PreparedTrace` et `followMe` pendant rotation/recreate. Les listes de trace sont copiées et non modifiables. Aucun `Activity`, `Context`, `View`, renderer ou worker n'est conservé.

La rétention ne survit pas à la mort du processus ; c'était également le cas du mécanisme précédent. Aucune logique GNSS/GPX n'est modifiée.

## Contrôles locaux exécutés

- 60 suites JVM / 1 939 assertions / 0 échec.
- 23 scripts `verify_*.py` réussis individuellement.
- `verify_map_activity_viewmodel.py` : 24 contrôles.
- Android statique : 23 XML / 100 Java.
- Cartographie : 124 fichiers ; UI : 112 contrôles ; sauvegarde : 19 ; géométrie : 16.

Ces contrôles ne remplacent pas la compilation Android ou Lint. L'assistant n'exécute aucune tâche Gradle/Android. Attendre la confirmation GitHub de `Assemble debug APK` et `Run Android Lint` avant de considérer MAJ27 validée.
