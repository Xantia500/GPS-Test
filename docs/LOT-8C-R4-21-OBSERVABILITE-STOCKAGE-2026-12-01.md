# LOT 8C-R4.21 — observabilité des erreurs de stockage et durabilité CSV GNSS

**Version candidate : R4.21 / MAJ32 — 1er décembre 2026**  
**Base :** R4.20 / MAJ31, dont l'utilisateur a confirmé la compilation Android.  
**Périmètre :** diagnostic des erreurs de stockage et distinction entre lignes CSV sérialisées et lignes couvertes par un `FileDescriptor.sync()` confirmé.

## 1. Objectifs

R4.21 ne remplace pas les files d'écriture ou compteurs existants. Il complète les diagnostics existants et évite de présenter des lignes CSV seulement remises au `BufferedWriter` comme si elles étaient déjà couvertes par une synchronisation disque réussie.

Les objectifs sont :

- classer de façon stable les principales erreurs de stockage remontées par Android/Linux ;
- conserver l'information de cause lorsqu'une exception d'enveloppe masque l'errno ;
- rendre explicite la différence entre lignes sérialisées et lignes couvertes par la dernière synchronisation confirmée ;
- signaler un échec du `sync()` final au callback de fermeture et dans l'écran Expert ;
- tester les chemins de panne sans provoquer une panne réelle ni remplir le stockage du poste de développement.

## 2. Classification des erreurs

Nouveau fichier : `app/src/main/java/com/example/gpstest/StorageFailureClassifier.java`.

Catégories :

| Catégorie | Codes / indices reconnus | Signification présentée |
|---|---|---|
| `NO_SPACE` | `ENOSPC`, `EDQUOT`, messages d'espace ou quota épuisé | Espace de stockage insuffisant / quota atteint |
| `READ_ONLY` | `EROFS`, messages de système de fichiers en lecture seule | Support en lecture seule |
| `PERMISSION_DENIED` | `EACCES`, `EPERM`, messages d'accès refusé | Accès au stockage refusé |
| `IO_ERROR` | `EIO` ou `IOException` sans errno plus précis | Erreur d'entrée/sortie |
| `UNKNOWN` | Cause non reconnue | Erreur non classée |

Le classificateur inspecte la chaîne `Throwable.getCause()` sur au plus 16 niveaux et détecte les cycles par identité d'objet. Un errno Android connu est prioritaire sur les messages textuels. Les messages ne sont utilisés qu'en repli, pour les couches qui ont déjà converti l'errno en texte.

Les diagnostics ajoutent un contexte fonctionnel sans inclure le chemin privé complet du fichier. Le classificateur est utilisé dans les chemins GPX, CSV, nettoyage et récupération concernés.

`android.system.ErrnoException` et `android.system.OsConstants` sont disponibles à partir de l'API 21 ; le `minSdk` du projet reste 24. Aucun changement de permission, de dépendance ou de SDK n'est nécessaire.

## 3. Contrat de durabilité du CSV Expert

`RawMeasurementsCsvLogger.Snapshot` expose maintenant deux compteurs distincts :

- `rowsWritten` : lignes complètement remises au `BufferedWriter` ; ce compteur n'implique pas que les données ont atteint un stockage durable ;
- `rowsSyncConfirmed` : lignes présentes au moment du dernier `FileDescriptor.sync()` qui a effectivement réussi après un `flush()`.

Le compteur sync-confirmé est mis à jour uniquement après le retour sans exception de la primitive de synchronisation. Un échec conserve la valeur du dernier sync réussi et pose un avertissement de durabilité. Si le sync final échoue, l'erreur est également transmise au callback `onClosed()` ; le service affiche alors `CSV fermé — durabilité non confirmée`.

Le compteur ne prétend pas certifier le matériel, le contrôleur, le cache interne du support ou la persistance après une panne électrique. Il rapporte strictement le succès de `FileDescriptor.sync()` tel qu'observé par l'application Android.

### Compatibilité des API internes

Les anciens overloads de `TrackingState.setRawCsvCounters()` sont conservés pour ne pas casser les consommateurs historiques. Ils ne peuvent pas prétendre qu'un sync a été confirmé ; le nouveau chemin du `TrackingService` passe explicitement les sept valeurs et le compteur sync-confirmé est borné à `rowsWritten`.

L'écran Expert affiche désormais séparément les lignes sérialisées et celles couvertes par un sync confirmé.

## 4. Tests de non-régression

Nouveau test : `tests/StorageFailureClassifierTest.java`.

Il vérifie les errno `ENOSPC`, `EDQUOT`, `EROFS`, `EACCES`, `EPERM`, `EIO`, la priorité d'un errno imbriqué, les messages système de repli, les causes cycliques/profondes et le bornage du compteur dans `TrackingState`.

`tests/RawMeasurementsCsvLoggerTest.java` couvre les scénarios normaux (lignes synchronisées après réussite du sync final) et injecte un échec de synchronisation finale après une ligne sérialisée. Il vérifie que :

- `rowsWritten` conserve la ligne complète remise au writer ;
- `rowsSyncConfirmed` reste à zéro lorsque le seul sync de cette ligne échoue ;
- l'avertissement est classé `NO_SPACE` pour le message ENOSPC simulé ;
- le callback de fermeture ne rapporte pas une finalisation sans réserve.

Le point d'injection `SyncOperation` est package-private et sert exclusivement à rendre ce scénario déterministe en JVM. Le constructeur de production conserve `FileDescriptor.sync()`.

## 5. CI et contrôles statiques

Nouveau vérificateur : `tools/verify_storage_diagnostics.py`, exécuté par `.github/workflows/android-build.yml` après le contrôle R4.18/R4.19.

La garde vérifie notamment les errno reconnus, la traversée de causes bornée, les compteurs sérialisé/sync-confirmé, la remontée de l'échec final, l'affichage Expert, les usages dans les chemins de stockage, les tests et le branchement dans GitHub Actions.

## 6. Fichiers modifiés ou ajoutés

### Code Android

- `app/src/main/java/com/example/gpstest/StorageFailureClassifier.java` — nouveau classificateur.
- `app/src/main/java/com/example/gpstest/RawMeasurementsCsvLogger.java` — compteur sync-confirmé, injection de test du sync, avertissement final.
- `app/src/main/java/com/example/gpstest/TrackingState.java` — snapshot/compteur de durabilité et overload compatible.
- `app/src/main/java/com/example/gpstest/TrackingService.java` — classification des erreurs et publication du compteur/état de fermeture.
- `app/src/main/java/com/example/gpstest/ExpertActivity.java` — affichage des deux compteurs.
- `app/src/main/java/com/example/gpstest/TrackCleaner.java` et `GpxRecovery.java` — messages d'erreurs de stockage contextualisés.

### Tests, stubs, outils et CI

- `tests/StorageFailureClassifierTest.java` — nouveau.
- `tests/RawMeasurementsCsvLoggerTest.java` — scénarios de synchronisation finale en échec.
- `tools/stubs/android/system/OsConstants.java` — constantes errno utilisées par le banc JVM.
- `tools/verify_storage_diagnostics.py` — nouveau contrôle statique.
- `.github/workflows/android-build.yml` — nouvelle étape de vérification.

## 7. Résultats effectivement exécutés

Sur le projet autonome R4.21 / MAJ32 :

- `bash tools/run_jvm_tests.sh` : **65 suites / 2 027 assertions / 0 échec**.
- **27 scripts `tools/verify_*.py` exécutés individuellement : 27 réussis**.
- `tools/verify_storage_diagnostics.py` : **14 contrôles réussis**.
- `python3 -m py_compile tools/*.py` : réussi.
- `tools/verify_android_project.py` : **23 XML / 104 sources Java**, OK.
- `tools/verify_offline_map_architecture.py` : **128 fichiers Android**, aucun moteur/provider de tuiles raster.
- `tools/verify_ui_accessibility.py` : 112 contrôles réussis.
- `tools/verify_backup_policy.py` : 19 contrôles réussis.
- Le workflow YAML est analysé séparément.

Le banc JVM utilise des stubs pour certains types Android ; il ne compile pas les classes contre le SDK Android et ne teste pas le comportement du noyau ou d'un support physique.

## 8. Limites et validations restantes

**Aucune compilation Android, Gradle, `assembleDebug`, `lintDebug`, émulateur, ADB ou test sur appareil n'a été exécuté par l'assistant.** La compilation Android R4.21 et Android Lint doivent être effectués par l'utilisateur via GitHub Actions.

La classification ne peut pas retrouver un errno qu'une couche inférieure a entièrement perdu, sauf si le message résiduel contient un indice reconnu. `IOException` non classée est présentée comme erreur d'entrée/sortie générique ; ce n'est pas une attribution certaine à ENOSPC, EROFS ou EIO.

Un `FileDescriptor.sync()` réussi constitue le niveau de preuve rapporté par l'API, pas une garantie absolue de survie à une panne matérielle ou électrique. La campagne sur appareil reste nécessaire pour examiner stockage lent/saturé, arrêt brutal, fermeture du service, longues sessions et comportement OEM.

## 9. Validation demandée

Dans GitHub Actions, vérifier les étapes `JVM regression tests`, `Assemble debug APK`, `Run Android Lint` et `GPX XSD validation` sur le commit R4.21 exact. Après cela, tester sur téléphone : arrêt pendant écriture, espace presque épuisé, stockage passé en lecture seule si le banc le permet, CSV de plusieurs minutes, arrêt du foreground service et lecture du CSV dans un outil indépendant.

**Fin R4.21 / MAJ32 — classification des incidents de stockage et observabilité explicite des lignes CSV sync-confirmées ; JVM/statique réussis ; compilation Android/Lint à confirmer.**
