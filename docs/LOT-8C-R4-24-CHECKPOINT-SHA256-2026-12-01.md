# LOT 8C-R4.24 — empreintes SHA-256 des checkpoints GPX (MAJ35)

**Date :** 1er décembre 2026  
**Base de code :** projet complet R4.23 / MAJ34, SHA-256 `c435024f8694dcfbf10dc6276ff888da839715f6653c7d060305321dc13203e1`  
**Version du journal :** format 6  
**Périmètre :** checkpoint durable du préfixe GPX, migration du journal, registre multi-sessions, récupération vérifiée et audit de cohérence non destructif.

> R4.24 ajoute une ancre SHA-256 du préfixe exact au checkpoint GPX. L'empreinte n'est enregistrée qu'après `BufferedWriter.flush()` et réussite de `FileDescriptor.sync()` sur le fichier du segment concerné. Les formats historiques 1 à 5 restent lisibles, sans empreinte rétroactivement inventée.

## 1. Problème de départ

R4.23 pouvait comparer un offset durable avec la longueur courante d'un fichier GPX, mais ne pouvait pas prouver que les octets du préfixe `[0, safeLengthBytes)` étaient restés identiques depuis la synchronisation initiale. Un remplacement ou une modification de même longueur pouvait donc échapper au contrôle de longueur.

Le besoin de R4.24 est de lier le checkpoint à une empreinte calculée sur le flux d'octets réellement écrit et synchronisé, puis de vérifier cette empreinte avant toute récupération.

## 2. Calcul du digest à la sortie du writer

Nouveau fichier : `app/src/main/java/com/example/gpstest/GpxPrefixDigestOutputStream.java`.

`TrackingService.openRecordingSegmentOnIo()` enveloppe le `FileOutputStream` du segment dans `GpxPrefixDigestOutputStream`, puis construit `OutputStreamWriter` avec `StandardCharsets.UTF_8` et le `BufferedWriter` existant.

Le wrapper :

- transmet les octets sous-jacents avant de mettre à jour le digest et le compteur ; un échec d'écriture n'est donc pas compté comme une écriture réussie ;
- compte les octets encodés UTF-8 réellement transmis, pas les caractères Java ni le nombre de points ;
- protège le compteur contre un dépassement de `long` ;
- conserve un digest SHA-256 vivant pendant toute la durée du segment ;
- crée un snapshot sans réinitialiser le digest du flux actif.

`MessageDigest.clone()` est utilisé lorsque le provider le permet. Si le provider ne permet pas de cloner l'état du digest, le repli relit exactement le préfixe attendu depuis le fichier avec un tampon de 32 Kio et un digest indépendant. Le repli ne modifie pas le digest vivant et n'utilise pas de mémoire proportionnelle à la taille du GPX.

**Point de performance à mesurer sur appareil :** si le provider Android utilisé ne prend pas en charge le clonage, chaque snapshot relit le préfixe complet. Le coût I/O croît donc avec la longueur du segment et le nombre de checkpoints. Le résultat reste correct, mais le profilage OEM/longue durée est nécessaire avant de déclarer ce chemin optimal.

## 3. Ordre de validation d'un checkpoint

`TrackingService.syncSegmentAndCheckpoint()` reste l'unique point de synchronisation :

1. `segment.writer.flush()` pousse les caractères mis en tampon vers le flux UTF-8 ;
2. `segment.output.getFD().sync()` demande la synchronisation du fichier ;
3. la longueur réelle du fichier est lue ;
4. le wrapper produit le SHA-256 du préfixe de cette longueur et vérifie que compteur de flux et longueur de fichier concordent ;
5. `GpxCheckpoint.advance(fileName, length, sha256)` valide l'identité, la monotonie de longueur et l'absence de conflit d'empreinte ;
6. `SessionStore.updateCheckpoint(..., length, sha256)` persiste ensemble la longueur et l'ancre.

Aucun checkpoint n'avance si `flush`, `sync`, le calcul de digest ou la validation échoue. Le premier checkpoint est établi immédiatement après l'écriture/synchronisation de l'en-tête. Le checkpoint final inclut le pied GPX, qui est écrit avant l'appel de synchronisation.

Le callback est toujours lié au `sessionId`, à la génération et au nom du fichier du segment d'origine. Une tâche tardive ne peut pas appliquer une ancre à une autre session ou à un autre segment.

## 4. Format 6 et compatibilité des journaux

`SessionJournal.FORMAT_VERSION` passe à **6** et ajoute `safePrefixSha256` plus `checkpointIntegrity` :

- `NONE` : `safeLengthBytes=0` et empreinte vide ;
- `SHA256` : longueur positive et empreinte canonique de 64 caractères hexadécimaux minuscules ;
- `LEGACY_UNATTESTED` : longueur positive et empreinte vide ;
- un hash absent avec marqueur `SHA256` est rejeté ;
- un checkpoint positif marqué `NONE`, une empreinte mal formée, une longueur négative/non numérique ou une clé de format 6 manquante sont rejetés ;
- les formats 1 à 5 peuvent être lus, mais leurs checkpoints positifs sont explicitement migrés en `LEGACY_UNATTESTED` sans empreinte rétroactive ;
- un simple déclassement du numéro de format vers 1–5 qui laisse une clé `safePrefixSha256` ou `checkpointIntegrity` est refusé.

Le triplet longueur/hash/marqueur est aussi vérifié par `RecoveryRegistry.isEligible()` et avant toute sérialisation canonique. Le mécanisme détecte l'effacement isolé du hash ou un état partiellement altéré ; il ne protège pas contre une réécriture coordonnée du numéro de format et de toutes les métadonnées par un acteur capable de modifier le journal privé.

`SessionJournal.isCheckpointIntegrityAttested()` n'annonce une attestation que si longueur positive et SHA canonique sont présentes. Les notices d'interruption signalent explicitement les checkpoints historiques non attestés.

## 5. Monotonie du registre et écriture atomique

Les classes `GpxCheckpoint`, `RecoveryRegistry` et `SessionStore` propagent l'ancre avec l'offset :

- une longueur décroissante est rejetée ;
- à longueur identique, deux empreintes non vides différentes sont rejetées ;
- une avancée après un checkpoint déjà attesté ne peut pas supprimer l'empreinte ;
- le retrait d'une entrée attestée exige le même SHA final ; l'ancien overload de suppression sans SHA ne fonctionne que pour les checkpoints legacy non attestés ;
- une entrée legacy peut être améliorée à longueur égale en calculant maintenant le hash du préfixe existant ; cela ne prétend pas que l'empreinte était connue à la date historique ;
- les checkpoints retardés restent routés vers l'entrée `(sessionId, segmentGeneration)` du segment exact.

L'ordre historique est conservé : mise à jour de `recovery.registry` avant écriture du journal courant. Un arrêt entre les deux commits peut donc laisser le registre en avance, mais pas perdre le checkpoint déjà enregistré. L'audit R4.23 sait distinguer cette fenêtre des incohérences plus graves.

## 6. Vérification avant récupération

`GpxRecovery.recover(directory, file, length, expectedPrefixSha256)` :

- valide la forme de l'empreinte attendue ;
- copie exactement `[0, safeLengthBytes)` vers le fichier temporaire, en calculant son SHA-256 pendant la copie ;
- synchronise la copie temporaire ;
- refuse avec `CHECKPOINT_HASH_MISMATCH` si l'empreinte calculée ne correspond pas ;
- n'effectue pas le parsing XML ni la publication de la copie en cas de divergence ;
- conserve le contrôle byte-for-byte déjà existant avant publication afin d'éviter une copie hybride si la source évolue pendant l'opération.

Le fichier source n'est jamais modifié. Le chemin de récupération historique sans paramètre SHA est conservé pour les anciens checkpoints ; le résultat indique explicitement `checkpointHashAvailable=false` et `checkpointHashVerified=false`. La longueur seule n'est pas présentée comme une validation SHA.

`GpxRecoveryWorkflow` fournit l'ancre persistée et indique dans le message utilisateur si elle a été vérifiée ou si le checkpoint est historique/non attesté.

## 7. Audit global R4.23 enrichi

`RecoveryIntegrityAuditReader` détermine les checkpoints par nom de fichier. Si plusieurs stores présentent des longueurs différentes pour le même nom, il ne choisit pas arbitrairement un offset : le hash n'est pas calculé pour ce fichier ambigu.

Pour un checkpoint non ambigu et un fichier accessible, le lecteur calcule SHA-256 du préfixe exact en streaming, avec mémoire bornée, et vérifie que longueur et date de modification n'ont pas changé pendant la lecture. `RecoveryIntegrityAudit` expose maintenant :

- `CHECKPOINT_HASH_UNATTESTED` — aucune ancre persistée, notamment pour les données legacy ;
- `CHECKPOINT_HASH_UNVERIFIABLE` — le fichier ou le calcul n'a pas permis de vérifier l'ancre ;
- `CHECKPOINT_HASH_MISMATCH` — les octets actuels du préfixe divergent de l'ancre ;
- `CHECKPOINT_ANCHOR_DIVERGENCE` — journal courant et registre ont des empreintes différentes à même longueur.

Les constats strictement identiques du journal courant et de son entrée de registre sont dédupliqués dans le rapport. L'audit reste en lecture seule : pas de réparation, pas d'acquittement et pas de suppression.

L'analyse lit tout le préfixe attesté des fichiers concernés. Elle est déclenchée par l'utilisateur et exécutée sur le worker I/O ; son coût est proportionnel au volume total relu. Les stores sont lus successivement : l'audit n'est pas une transaction globale et son résultat reste un instantané best-effort.

## 8. Modèle de menace et limites

SHA-256 est une empreinte non clé. Elle détecte notamment une corruption ou modification du GPX lorsque l'ancre du journal/registre reste intègre. **Ce n'est pas un MAC ni une signature** : elle n'authentifie pas les données contre un attaquant qui peut réécrire à la fois le GPX et les stores privés contenant l'ancre (par exemple un environnement rooté/compromis).

`FileDescriptor.sync()` est le meilleur jalon système utilisé ici, mais ne constitue pas une certification matérielle contre toute perte électrique ou tout défaut du contrôleur de stockage. La synchronisation réelle doit être testée sur les appareils visés.

Les formats 1 à 5 ne contiennent pas l'empreinte historique. R4.24 ne fabrique aucune empreinte rétroactive. Ils restent récupérables par l'ancien chemin conservateur, mais sont étiquetés non attestés. Une migration vers le format 6 peut conserver un offset legacy avec un champ SHA vide tant qu'un préfixe existant n'a pas été réellement recalculé et enregistré.

## 9. Tests et prévention CI

Nouveau :

- `GpxPrefixDigestOutputStream.java` et `tests/GpxPrefixDigestOutputStreamTest.java` — vecteurs SHA-256 connus, snapshot roulant sans reset, comptage des octets et refus des longueurs incohérentes ;
- `tools/verify_checkpoint_sha256.py` — **41 contrôles** couvrant l'intégration de bout en bout et exécutés dans GitHub Actions.

Tests étendus :

- `GpxCheckpointTest` — monotonie, format du hash et divergences à longueur identique ;
- `GpxRecoveryTest` — modification de même longueur rejetée avant publication et compatibilité legacy explicite ;
- `SessionJournalTest` — format 6, lecture du format 5 sans ancre, rejet de valeur mal formée/tronquée et factory fail-closed ;
- `SessionStoreTest` / `RecoveryRegistryTest` — propagation, upgrade legacy à longueur identique, refus de conflits et suppression conditionnelle avec ancre ;
- `RecoveryIntegrityAuditTest` — mismatch source, legacy non attesté, divergence inter-registres et déduplication.

Les vérificateurs historiques `verify_gpx_checkpoint.py` et `verify_recovery_integrity_audit.py` ont été adaptés pour vérifier les nouveaux contrats, et non assouplis.

## 10. Résultats effectivement exécutés

- `bash tools/run_jvm_tests.sh` : **68 suites / 2 759 assertions / 0 échec**.
- **30 scripts** `tools/verify_*.py` exécutés individuellement : tous réussis.
- `verify_checkpoint_sha256.py` : **41/41 contrôles**.
- `verify_recovery_integrity_audit.py` : **31/31 contrôles**.
- `python3 -m py_compile tools/*.py` : réussi.
- YAML GitHub Actions : job `android` validé, nouvelle garde SHA-256 branchée.
- `verify_android_project.py` : **23 XML / 108 sources Java**, OK.
- `verify_offline_map_architecture.py` : **132 fichiers Android**, pas de moteur/provider raster/osmdroid.
- `verify_ui_accessibility.py` : **113 contrôles**, OK.

Ces résultats ne remplacent pas une compilation Android. Aucun Gradle, `assembleDebug`, `lintDebug`, émulateur, ADB ou appareil n'a été exécuté par l'assistant. La compilation Android et Android Lint R4.24 restent à confirmer par l'utilisateur via GitHub Actions.

## 11. Campagne appareil recommandée après CI

1. Démarrer un nouveau GPX, écrire points, attendre plusieurs checkpoints, arrêter proprement et vérifier l'empreinte du fichier complet.
2. Comparer un préfixe connu avec SHA-256 externe sur copie de test.
3. Modifier un octet avant le checkpoint sans changer la longueur : la récupération doit refuser `CHECKPOINT_HASH_MISMATCH` et conserver la source.
4. Modifier uniquement des octets situés après le checkpoint : le préfixe attesté doit rester identique ; la récupération ne doit jamais copier au-delà de l'offset.
5. Simuler un crash après `fd.sync()` et avant commit du registre, puis l'inverse (journal/registre divergents) sur un environnement jetable ; vérifier la cohérence/diagnostic.
6. Mettre à niveau un ancien journal format 5 et vérifier qu'il reste « non attesté » tant qu'aucun hash réel n'est établi.
7. Mesurer le temps CPU/I/O du snapshot sur des traces de plusieurs heures, notamment si le provider SHA-256 ne supporte pas `clone()`.
8. Refaire le test sur plusieurs OEM/API et sur stockage lent/rempli, puis comparer les audits avant/après.

Ne pas injecter de fichiers modifiés dans le stockage de production utilisateur. Les scénarios de corruption doivent utiliser un dossier de banc de test.

## 12. Fichiers du lot

**Ajoutés :**

- `app/src/main/java/com/example/gpstest/GpxPrefixDigestOutputStream.java` ;
- `tests/GpxPrefixDigestOutputStreamTest.java` ;
- `tools/verify_checkpoint_sha256.py`.

**Modifiés :**

- `.github/workflows/android-build.yml` ;
- `GpxCheckpoint.java`, `GpxRecovery.java`, `GpxRecoveryWorkflow.java` ;
- `RecoveryIntegrityAudit.java`, `RecoveryIntegrityAuditReader.java`, `RecoveryRegistry.java` ;
- `SessionJournal.java`, `SessionStore.java`, `TrackingService.java` ;
- `GpxCheckpointTest.java`, `GpxRecoveryTest.java`, `RecoveryIntegrityAuditTest.java`, `RecoveryRegistryTest.java`, `SessionJournalTest.java`, `SessionStoreTest.java` ;
- `tools/verify_gpx_checkpoint.py`, `tools/verify_recovery_integrity_audit.py` ;
- `README.md`, documentation de lot, lisezmoi et résultats MAJ35.

**Aucun fichier supprimé.**

**Fin du LOT 8C-R4.24 / MAJ35 — candidate validée par les tests JVM et gardes statiques ; validation Android/Lint par GitHub et essais appareil restent requis.**
