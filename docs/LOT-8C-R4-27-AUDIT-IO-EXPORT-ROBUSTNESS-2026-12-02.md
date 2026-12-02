# LOT 8C-R4.27 — audit d'intégrité borné et export résilient

**Date : 2 décembre 2026 — MAJ38 — candidate locale, compilation Android à confirmer**  
**Base exacte :** R4.26 réaligné SHA-256 + audit GPX, projet complet SHA-256 `b82fe728bb5e51f107d9d4401f95ce2065896fb0275570456132cd4232975bc5`.  
**Projet :** Android natif Java/XML, minSdk 24, targetSdk 36.  
**Règle de validation :** aucune compilation Android, Gradle, émulateur, ADB ou test sur appareil n'est exécuté par l'assistant.

## 1. Objectifs

R4.27 traite les coûts et risques opérationnels de l'audit R4.23 intégré et réaligné dans R4.26 : relectures de préfixes potentiellement volumineuses, audits historiques sans ancre, interruption du travail après destruction de l'Activity, écriture et synchronisation du rapport sur le thread UI, confinement de l'export et rétention des rapports partagés.

Le lot ne modifie ni les données GPX, ni les registres de récupération, ni les empreintes de checkpoint, ni la cadence de durabilité. Il ne répare et n'acquitte jamais automatiquement un état signalé.

## 2. Budget global de relecture SHA-256

`RecoveryIntegrityAuditReader` impose par défaut un budget total de **128 MiB** d'octets de préfixes GPX relus pour l'ensemble d'une exécution d'audit.

- Le budget est global à l'audit, pas renouvelé pour chaque fichier.
- Les checkpoints doivent posséder une ancre SHA-256 valide pour déclencher une relecture.
- Les checkpoints historiques des formats 1 à 5 et entrées migrées sans ancre sont signalés `CHECKPOINT_HASH_UNATTESTED` et ne déclenchent pas de relecture SHA inutile.
- Si un checkpoint attesté ne peut être relu sans dépasser le budget, l'audit ajoute `CHECKPOINT_HASH_SKIPPED_BY_AUDIT_BUDGET`. Il n'annonce jamais ce préfixe comme vérifié.
- Le rapport publie `checkpointHashBytesRead` et `checkpointHashesDeferred`.
- Les conflits de longueur pour un même nom de fichier empêchent le calcul d'une empreinte ambiguë.

Le plafond est une limite d'I/O d'audit, pas une limite de taille de GPX ni une preuve qu'un checkpoint différé est correct. Un avertissement explicite reste présent dans le rapport.

## 3. Annulation et cycle de vie

La lecture du préfixe SHA utilise un tampon fixe de 32 Kio et vérifie le drapeau d'interruption entre les lectures. Une interruption provoque `InterruptedIOException`, qui remonte au worker ; elle n'est pas convertie en rapport partiel présenté comme réussi.

`RecoveryManagementActivity.onDestroy()` appelle `shutdownNow()` sur son exécuteur. Le callback UI vérifie l'interruption et l'état de l'Activity avant de publier un résultat. Le travail de lecture des petits registres reste borné par leurs limites de taille existantes.

Limite : une opération de système de fichiers déjà bloquée dans un appel natif ne peut pas être interrompue instantanément par le seul drapeau Java. Aucun test de stockage Android physiquement bloqué n'est revendiqué.

## 4. Export du rapport

`IntegrityAuditExporter` applique les protections suivantes :

- taille maximale du rapport : **256 Kio** après sérialisation UTF-8 ;
- dossier dédié `cache/integrity-audit/` ; comparaison des chemins canoniques pour refuser une redirection par lien symbolique hors du cache ;
- nom final avec UUID et verrou de processus pour sérialiser les exports ;
- écriture d'un temporaire dans le même répertoire, `flush()` puis `FileDescriptor.sync()`, puis renommage vers le nom final ;
- obtention de l'URI par le `FileProvider` applicatif existant ; échec de publication = retrait du fichier final orphelin ;
- nettoyage opportuniste uniquement des rapports générés vieux de plus de **30 jours** et des temporaires `.part` générés vieux de plus de **24 heures** ;
- conservation des rapports récents susceptibles d'être encore partagés et de tous les fichiers dont le nom ne relève pas de l'exporteur ;
- un échec du nettoyage opportuniste ne transforme pas un export déjà publié en échec.

L'export et son `fsync()` s'exécutent sur le worker I/O, et non sur le thread UI. L'Intent utilise une URI `content://` FileProvider, `ClipData` et un grant de lecture.

## 5. Confidentialité

Le rapport continue d'exclure les noms GPX, chemins locaux, identifiants de session/segment, URI SAF et coordonnées. Les identifiants de constats utilisent des étiquettes opaques séquentielles, éphémères à chaque rapport (`R1`, `R2`…), et non des hashes courts devinables. Le texte partageable ne contient pas les octets GPX ni les registres bruts.

## 6. Tests ajoutés/étendus

`IntegrityAuditExporterTest` couvre l'URI FileProvider, la génération de noms distincts, le confinement dans le cache, le refus d'un répertoire de rapport symlinké, l'absence de fichiers temporaires résiduels et le nettoyage sélectif des seuls fichiers générés expirés.

`RecoveryIntegrityAuditTest` couvre le budget global, le nombre réel d'octets hachés, l'avertissement de vérification différée, l'absence de relecture SHA pour les entrées legacy non attestées et le refus de produire un rapport partiel lorsqu'un thread déjà interrompu démarre l'audit.

## 7. Résultats locaux

- `bash tools/run_jvm_tests.sh` : **73 suites / 2 856 assertions / 0 échec**.
- **34 scripts** `tools/verify_*.py` exécutés individuellement : **34/34 réussis**.
- `verify_recovery_integrity_audit.py` : **44/44**.
- `verify_checkpoint_sha256.py` : **43/43**.
- `verify_gpx_checkpoint_source_alignment.py` : **34/34**.
- `verify_csv_worker_performance.py` : **19/19**.
- `verify_tracking_service_lifecycle.py` : **38/38**.
- `verify_map_activity_viewmodel.py` : **26/26**.
- `python3 -m py_compile tools/*.py` : réussi.
- YAML GitHub Actions : parsing réussi ; jobs `android` et `gpx-xsd` reconnus.
- Audit Android : **23 XML / 111 sources Java**.
- Architecture cartographique : **135 fichiers**, sans raster/osmdroid actif.
- UI/accessibilité : **113 contrôles**.

Les tests JVM utilisent les stubs du projet. Ils ne compilent pas les classes AndroidX/Android contre le SDK ni ne simulent les vrais grants FileProvider, le cycle réel de l'Activity ou les fournisseurs SAF.

## 8. Fichiers modifiés/ajoutés par le code

Modifiés :
- `app/src/main/java/com/example/gpstest/IntegrityAuditExporter.java`.
- `app/src/main/java/com/example/gpstest/RecoveryIntegrityAudit.java`.
- `app/src/main/java/com/example/gpstest/RecoveryIntegrityAuditReader.java`.
- `app/src/main/java/com/example/gpstest/RecoveryManagementActivity.java`.
- `app/src/main/res/values/strings.xml`.
- `tests/RecoveryIntegrityAuditTest.java`.
- `tools/verify_checkpoint_sha256.py`.
- `tools/verify_recovery_integrity_audit.py`.
- Stubs JVM `Context`, `Uri`, `FileProvider` et `R.java` générés depuis les ressources.

Ajouté :
- `tests/IntegrityAuditExporterTest.java`.

Aucun code Java GNSS, GPX writer/checkpoint, format de registre, permission, service ou moteur cartographique n'est modifié.

## 9. Validation Android et terrain encore requise

L'utilisateur a confirmé la compilation Android de **R4.26 réaligné SHA-256 + audit GPX**. R4.27 n'a pas encore été compilé par GitHub Actions. Il reste à exécuter sur le commit R4.27 exact : `JVM regression tests`, `Assemble debug APK`, `Run Android Lint` et `GPX XSD validation`.

Restent aussi les essais réels : audit sur un stockage lent, interruption pendant lecture d'un fichier volumineux, destruction/rotation de l'Activity pendant l'audit, partage vers plusieurs applications, révocation de grants URI, nettoyage de cache sous pression disque, SAF réel et tests OEM.
