# LOT 8C-R4.18 + R4.19 — intégration R4.20 / MAJ31

**Date :** 1er décembre 2026  
**Projet :** GPS-Test Android, Java/XML  
**Base immédiate :** projet complet R4.17 / MAJ30, issu de l'archive `GPS-Test-LOT-8C-R4-17-PROJET-COMPLET-2026-12-01.zip`.  
**Statut :** candidate locale JVM/statique terminée ; compilation Android et Android Lint à exécuter par l'utilisateur via GitHub Actions.

## 1. Objectif et périmètre

Cette intégration regroupe deux chantiers sans les fusionner conceptuellement :

- **R4.18 — Durabilité GPX :** isoler le nettoyage du worker de métadonnées/checkpoints, publier les GPX nettoyés uniquement après écriture synchronisée et validation XML complète, et appliquer des limites de complexité au validateur de récupération.
- **R4.19 — Durcissement :** restreindre les URI FileProvider émises par le code aux exports GPX/CSV directs, transmettre correctement tous les droits ClipData, vérifier la cohérence du chemin de catalogue avant l'installation d'une carte et épingler les actions GitHub sur des commits immuables.

Aucune migration Kotlin/Compose, nouvelle permission Android, dépendance applicative ou modification volontaire des données GNSS/GPX n'est introduite.

## 2. R4.18 — nettoyage GPX et récupération

### 2.1 Publication du GPX nettoyé

`TrackCleaner.clean()` n'écrit plus directement dans un fichier portant déjà le nom final `_nettoye.GPX`.

Nouveau déroulement :

1. Contrôle de la limite source de 24 Mio et calcul de son empreinte SHA-256.
2. Première lecture SAX de la géométrie, puis seconde lecture de préservation.
3. Vérification du contenu source par taille, date et SHA-256 après les lectures et juste avant la publication.
4. Réservation du nom final par marqueur caché `.<nom>.reserve`, sans créer à l'avance un GPX vide.
5. Sérialisation dans un temporaire caché `.gpstest-clean-*.part` du même dossier.
6. `flush()` puis `FileDescriptor.sync()` sur le temporaire.
7. Validation du XML complet par le parseur SAX sécurisé commun à `GpxRecovery` : racine GPX 1.0/1.1 reconnue et structure trace/segment présente.
8. Publication par `android.system.Os.rename()` dans le même dossier ; le nom final n'apparaît qu'après la production et la validation du contenu.
9. Nettoyage du temporaire et du marqueur sur les sorties normales/erreurs interceptées.

L'original n'est jamais modifié. Un arrêt brutal peut laisser un temporaire `.part` ou un marqueur `.reserve` caché ; il ne laisse plus un GPX final partiel créé par le nettoyage. Ces orphelins ne sont pas purgés automatiquement : une purge concurrente pourrait supprimer le temporaire d'une opération encore active. Un marqueur orphelin peut simplement conduire à utiliser le suffixe suivant lors d'un prochain nettoyage.

Le calcul SHA-256 est borné au même plafond source de 24 Mio. Il détecte notamment une réécriture de même longueur avec date de modification inchangée.

### 2.2 Validateur de récupération XML

`GpxRecovery.isCompleteGpx()` est maintenant package-private afin que `TrackCleaner` réutilise le même validateur plutôt que de maintenir une deuxième implémentation.

`RootHandler` refuse désormais :

- une profondeur supérieure à `GpxParser.MAX_XML_DEPTH` (64) ;
- plus de 128 attributs sur un élément.

Les protections précédentes restent actives : `FEATURE_SECURE_PROCESSING`, DOCTYPE interdit, entités externes générales/paramètres désactivées, DTD externe désactivé et résolveur qui refuse les entités externes. Le validateur exige toujours un document GPX 1.0/1.1 et la présence de `trk` / `trkseg`.

Tests supplémentaires : dépassement de profondeur et élément portant 129 attributs ; dans les deux cas, aucune copie récupérée n'est publiée et la source reste octet pour octet identique.

### 2.3 Worker dédié

`TrackingService` démarre désormais `gpx-clean` (`ioCleanThread` / `ioClean`) séparément de :

- `gpx-io` : écriture ordonnée des points et fermeture des segments ;
- `gpx-meta` : journal, snapshots et checkpoints courts ;
- `gpx-publish` : publications SAF.

Après la barrière FIFO `ioFile`, `TrackCleaner.clean()` est posté sur `ioClean`, non plus sur `ioMeta`. Le nettoyage lourd (deux lectures SAX, post-traitement et réécriture) ne retarde donc plus les snapshots/checkpoints de métadonnées.

L'arrêt attend la fin des nettoyages comptabilisés avant de drainer et arrêter le worker `gpx-clean`. Ses références sont retirées avec celles des autres workers. La garde historique `verify_gpx_async_open.py` a été mise à jour : elle continue de vérifier la barrière de fermeture et contrôle maintenant la séparation `gpx-clean` / `gpx-meta`.

## 3. R4.19 — partage, cartes et chaîne CI

### 3.1 FileProvider et exports

Nouvelle classe pure Java `ExportFilePolicy` : une URI exportable doit désigner un fichier régulier et lisible, dont le chemin canonique est un enfant direct du dossier `getExternalFilesDir(null)`, avec extension `.gpx` ou `.csv`.

`ExportHelper.uriFor()` applique cette politique avant d'appeler `FileProvider.getUriForFile()`. Le partage du CSV Expert utilise désormais ce helper commun au lieu d'appeler FileProvider directement.

Pour `ACTION_SEND_MULTIPLE`, `ClipData` contient maintenant chaque URI, pas uniquement la première ; les droits de lecture temporaires sont ainsi transmis pour tous les fichiers. Le partage CSV Expert définit également son `ClipData`.

Le `<files-path path="."/>` qui exposait la racine du stockage interne privé a été supprimé de `file_paths.xml`. Le chemin `external-files-path` reste nécessaire : les GPX et CSV historiques sont stockés directement dans `getExternalFilesDir(null)`. La défense de code vérifie donc les chemins canoniques au moment où une URI est émise.

**Limite explicitement conservée :** le XML FileProvider autorise toujours le périmètre external-files app-specific déclaré par `path="."`. Le provider reste `exported=false`, et les chemins connus qui émettent une URI passent par `ExportFilePolicy`, mais ce n'est pas une restriction d'extension implémentée à l'intérieur du provider. Toute future invocation directe de `FileProvider.getUriForFile()` devra rester interdite hors de `ExportHelper` ou être accompagnée d'un durcissement provider/migration des exports vers un sous-dossier dédié.

Tests JVM : GPX/CSV directs acceptés ; fichiers `.part`, texte, répertoires, sous-répertoires et chemins externes refusés ; lien symbolique qui sort du dossier refusé lorsque le système de test autorise sa création.

### 3.2 Installation Mapsforge

`MapsforgeCatalogParser.regionIdForRelativePath()` recalcule l'identifiant stable depuis un chemin relatif validé : segments conformes à `SAFE_NAME`, aucun chemin absolu, séparateur Windows, traversal, query, fragment, encodage `%` ou extension autre que `.map`.

`OfflineMapInstallWorker` relit maintenant `KEY_PATH`, vérifie qu'il peut produire une URL par `MapsforgeCatalogClient.downloadUrl()`, recalcule le `regionId` et exige l'égalité avec l'identifiant persistant. Il vérifie également que le fichier local est directement dans le staging canonique et porte exactement le nom `<regionId>.map`.

Cela protège la cohérence du triplet tâche DownloadManager / chemin de catalogue / région installée contre des préférences obsolètes ou incohérentes. Le SHA-256 local du dépôt prouve l'intégrité de la copie installée après téléchargement ; il ne constitue pas un checksum fournisseur authentifié. Aucun checksum upstream signé ou fourni par le catalogue n'est ajouté dans ce lot.

### 3.3 Actions GitHub épinglées

Le workflow remplace les tags flottants par les commits complets vérifiés suivants :

| Action | Version documentée | Commit épinglé |
|---|---|---|
| `actions/checkout` | v7.0.1 | `3d3c42e5aac5ba805825da76410c181273ba90b1` |
| `actions/setup-java` | v6.2.0 | `77dd5b2ce225ea11469928ac317850245a74ae78` |
| `gradle/actions/setup-gradle` | v6.4.1 | `8da46b539cd8fe6ab27ca75128919a18d757604c` |
| `android-actions/setup-android` | v4.0.4 | `be39fa834029ff78f1a44aa3bb0819b8fc2bd8fd` |
| `actions/upload-artifact` | v7.0.2 | `cf430e030ddbb5b0abf93d22962f4752f3646cd9` |

Le workflow conserve `permissions: contents: read`, JDK 17, Gradle 9.9.2, Android SDK 37.2, Build Tools 36.0.0, les tâches JVM/Android/Lint, les artefacts et la validation XSD GPX. Aucun secret ni token supplémentaire n'est introduit.

## 4. Fichiers modifiés/ajoutés

### Code Android

- `TrackCleaner.java` — fingerprint source, temporaire, validation, publication native par rename.
- `GpxRecovery.java` — validateur réutilisable et limites XML depth/attributs.
- `TrackingService.java` — worker `gpx-clean` indépendant et arrêt drainé.
- `ExportFilePolicy.java` — nouveau contrat d'autorisation d'export.
- `ExportHelper.java` — filtrage avant URI et ClipData multiple complet.
- `ExpertActivity.java` — partage CSV via politique commune et ClipData.
- `MapsforgeCatalogParser.java` — recalcul sûr de regionId depuis le chemin relatif.
- `OfflineMapInstallWorker.java` — cohérence chemin/id/nom de staging.
- `res/xml/file_paths.xml` — suppression de l'exposition de la racine interne privée.

### Tests, stubs, gardes, CI

- Nouveau `tests/ExportFilePolicyTest.java`.
- Nouveau `tests/TrackCleanerDurabilityTest.java`.
- `GpxRecoveryTest.java` étendu pour profondeur et nombre d'attributs.
- `MapsforgeCatalogParserTest.java` étendu pour le recalcul d'identité.
- Nouveaux stubs JVM `tools/stubs/android/system/Os.java` et `ErrnoException.java` ; le stub simule le rename par `File.renameTo`, tandis que le code Android utilise `android.system.Os.rename`.
- Nouveau `tools/verify_gpx_durability_security.py` ajouté à GitHub Actions.
- `tools/verify_gpx_async_open.py` mis à jour pour le worker dédié.
- `.github/workflows/android-build.yml` épingle les actions et ajoute la garde R4.18/R4.19.

### Documentation

- `README.md` — nouvel état opérationnel.
- `LISEZ-MOI-LOT-8C-R4-18-R4-19.md`.
- `docs/LOT-8C-R4-18-R4-19-DURABILITE-GPX-SECURITE-2026-12-01.md`.
- `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ31.md`.
- `GPS-Test-LOT-8C-R4-18-R4-19-RESULTATS.txt`.

## 5. Résultats effectivement exécutés

Sur le projet autonome R4.20 / MAJ31 :

- `bash tools/run_jvm_tests.sh` : **64 suites / 2 001 assertions / 0 échec**.
- `python3 -m py_compile tools/*.py` : réussi.
- **26 scripts `tools/verify_*.py`** exécutés individuellement : tous réussis.
- `verify_gpx_durability_security.py` : 19 contrôles réussis.
- `verify_android_project.py` : 23 XML / 103 sources Java ; OK.
- `verify_offline_map_architecture.py` : 127 fichiers Android ; aucun moteur/fournisseur de tuiles raster ; OK.
- `verify_ui_accessibility.py` : 112 contrôles ; OK.
- `verify_backup_policy.py` : 19 contrôles ; OK.
- Workflow YAML analysé séparément ; aucune tâche Gradle exécutée.

Ces résultats ne remplacent ni la compilation Android ni Android Lint.

## 6. Limites et validations restantes

**Non exécuté par l'assistant :** Gradle, `:app:assembleDebug`, `:app:lintDebug`, émulateur, ADB, SAF réel, téléphone, test force-stop ou panne électrique.

À réaliser par GitHub Actions :

1. `JVM regression tests`.
2. `Assemble debug APK`.
3. `Run Android Lint`.
4. `GPX XSD validation`.

À réaliser sur appareil/fournisseurs réels :

- tuer le processus pendant la sérialisation `.part`, après `sync`, avant/après `Os.rename`, puis vérifier que le GPX original reste intact et qu'aucun résultat final incomplet n'est exposé ;
- lancer deux nettoyages proches et vérifier réservation/suffixes ;
- démarrer un nouvel enregistrement pendant un nettoyage ancien et vérifier que `gpx-meta` poursuit les snapshots/checkpoints ;
- partager plusieurs GPX et CSV vers plusieurs destinataires Android et vérifier tous les URI/grants ClipData ;
- vérifier les cas où un fournisseur FileProvider/partage ouvre la pièce jointe différée ;
- télécharger/installer une carte Mapsforge réelle, interrompre/reprendre, vérifier l'idempotence et les messages d'échec.

La compilation Android R4.17 a été confirmée comme réussie par l'utilisateur. La candidate R4.20 / MAJ31 n'a pas encore reçu cette confirmation.

## 7. Suite recommandée

Après validation GitHub, priorité à une campagne instrumentée sur la chaîne GPX (arrêt brutal, espace disque faible, fournisseur SAF lent/révoqué, récupération et publication). Ensuite, profiler l'usage CPU/mémoire du nettoyage sur des traces proches du plafond 24 Mio. Ne pas augmenter les limites ou ajouter une purge automatique sans mesures et consentement explicite.
