# LOT 8C-R2C.6 — Vérification manuelle du contenu des copies récupérées

**Date : 30 novembre 2026**  
**Base :** LOT 8C-R2C.5-AAPT.1 + LINT.1  
**État :** code, tests JVM et audits statiques préparés ; validation Android/Lint de cette nouvelle candidate à effectuer par l'utilisateur dans GitHub Actions.

## 1. Objectif

R2C.5 affichait la preuve SAF historique (vérification complète à la publication), contrôlait la présence/confinement/longueur de la copie privée et indiquait l'état de la permission persistante. Il ne recalculait pas le SHA-256 local et ne relisait pas le document SAF à l'ouverture.

R2C.6 ajoute une action **VÉRIFIER MAINTENANT** sur chaque copie inscrite dans `recovery-retention.registry`. L'utilisateur déclenche ainsi, à la demande et individuellement, un nouveau contrôle de la copie locale et du document SAF. Le registre sert de référence pour la longueur et le SHA-256 attendus.

## 2. Déroulement

1. Le bouton d'une entrée est activé dans `RecoveryManagementActivity`.
2. L'opération est envoyée sur l'executor d'E/S déjà utilisé par cet écran ; aucun hash ni accès SAF n'est exécuté sur le thread UI.
3. Le registre `recovery-retention.registry` est relu. L'entrée courante est retrouvée par `publicationId` et comparée intégralement avec `sameRecord()`. Une entrée absente ou modifiée depuis le rendu est refusée : l'utilisateur doit actualiser l'écran.
4. La copie locale `*_RECUPEREE.gpx` est vérifiée dans `getExternalFilesDir(null)` : chemin canonique directement contenu dans le dossier, fichier ordinaire, lisible, longueur attendue, lecture en flux et SHA-256.
5. L'état de permission persistante de l'URI d'arbre SAF est examiné. Si une permission de lecture est disponible, le document `documentUri` est ouvert en lecture seule, parcouru en flux et comparé en longueur/SHA-256.
6. Les deux résultats sont présentés séparément. La vérification locale et la vérification SAF restent indépendantes : l'échec de l'une n'empêche pas de diagnostiquer l'autre.

Une seule vérification est exécutée à la fois dans cet écran ; le bouton d'actualisation est désactivé pendant l'opération. Le résultat reste attaché à la carte concernée jusqu'au prochain rafraîchissement.

## 3. Moteur pur JVM — `GpxRecoveryVerifier`

Le nouveau `GpxRecoveryVerifier.java` ne dépend d'aucune API Android. Il reçoit l'entrée immuable du registre, le dossier local, et une interface SAF en lecture seule.

- Le calcul utilise `MessageDigest` SHA-256 et un tampon de 32 Kio ; aucun fichier GPX complet n'est chargé en mémoire.
- La lecture s'arrête dès qu'un octet excédentaire prouve une longueur supérieure à celle attendue (plafond de lecture : longueur attendue + 1 octet). Pour une longueur exactement égale, le flux est poursuivi jusqu'à EOF afin de vérifier qu'il n'existe pas d'octet supplémentaire.
- Les flux sont fermés par `try-with-resources`.
- Le chemin canonique local est contrôlé avant lecture. Un lien symbolique dont la cible sort du dossier de récupération est refusé.
- La longueur et la date de modification locales sont comparées avant/après lecture ; une modification observable pendant le calcul produit `CHANGED_DURING_READ`.
- La copie locale et le document SAF sont comparés séparément à la longueur et au SHA-256 enregistrés lors de la publication.

### États locaux

`VERIFIED`, `INVALID_ENTRY`, `DIRECTORY_UNAVAILABLE`, `OUTSIDE_RECOVERY_DIRECTORY`, `MISSING`, `NOT_A_REGULAR_FILE`, `NOT_READABLE`, `LENGTH_MISMATCH`, `HASH_MISMATCH`, `CHANGED_DURING_READ`, `READ_FAILED`.

### États SAF

`VERIFIED`, `VERIFIED_READ_ONLY_PERMISSION`, `INVALID_ENTRY`, `NO_PERMISSION`, `PERMISSION_CHECK_FAILED`, `LENGTH_MISMATCH`, `HASH_MISMATCH`, `READ_FAILED`.

Le statut `VERIFIED_READ_ONLY_PERMISSION` signifie que le document a bien été relu et que son contenu correspond, mais que seule une permission SAF de lecture persiste. Il ne prétend pas que la permission d'écriture est toujours disponible. Une permission entièrement absente/incomplète empêche l'ouverture du document.

## 4. Adaptateur Android SAF

`SafRecoveryAccess` implémente maintenant aussi l'interface `GpxRecoveryVerifier.SafAccess`.

La méthode tri-valuée `checkReadWritePermission()` distingue :

- `GRANTED` : permission persistante lecture + écriture sur l'URI d'arbre exacte ;
- `READ_ONLY` : permission persistante de lecture, sans écriture ; la relecture est autorisée et signalée ;
- `MISSING` : aucune permission de lecture exploitable ;
- `CHECK_FAILED` : impossible de consulter les permissions.

La méthode existante `hasReadWriteAccess()` conserve son contrat booléen et retourne vrai uniquement pour `GRANTED`. Les opérations de publication antérieures conservent donc leur exigence lecture/écriture.

Pour R2C.6, l'adaptateur utilise `ContentResolver.openInputStream(documentUri)`. Il n'appelle ni `openOutputStream`, ni `createDocument`, ni aucune suppression.

## 5. Interface et concurrence

Chaque carte affiche un bouton individuel et un résultat initial « aucune vérification en direct ». Pendant le contrôle, le bouton est désactivé et un état de progression est affiché. Le résultat distingue conformité complète, diagnostic incomplet, permission absente/incomplète, permission lecture seule, fournisseur SAF indisponible, différence de longueur ou SHA-256, chemin local absent/non sûr et entrée de registre obsolète/illisible.

Avant le contrôle, le registre est relu et l'entrée comparée par `sameRecord()`. Cela empêche une carte restée à l'écran d'appliquer un diagnostic à un enregistrement qui aurait changé.

## 6. Invariants de sécurité

1. R2C.6 est strictement en lecture seule.
2. Aucun appel de suppression de fichier ou de document SAF.
3. Aucun appel d'écriture SAF (`openWrite`, `openOutputStream`, `createDocument`).
4. Aucun ajout, retrait ou réécriture de `recovery-retention.registry`.
5. Aucun acquittement ni changement de `recovery.registry`, `session.state` ou `recovery-publications.registry`.
6. Le GPX source interrompu n'est jamais ouvert ni modifié par ce vérificateur.
7. L'absence de permission, une erreur du fournisseur ou une divergence n'entraîne aucune réparation automatique.
8. Les entrées et fichiers restent conservés ; la durée minimale de 30 jours et le seuil indicatif de 512 Mio ne sont pas modifiés.
9. Le contrôle local/SAF est exécuté hors thread UI.
10. La lecture d'un flux externe reste en mémoire constante et est plafonnée au premier octet excédentaire.

## 7. Tests ajoutés

`GpxRecoveryVerifierTest.java` couvre notamment :

- local + SAF conformes ;
- divergence locale de même longueur (SHA différent) et longueur locale différente ;
- divergence SAF de même longueur et longueur SAF différente ;
- permission absente, permission lecture seule, échec de consultation des permissions ;
- fournisseur SAF qui refuse/échoue à la lecture ;
- copie locale manquante, dossier indisponible, répertoire au lieu d'un fichier ;
- lien symbolique sortant du dossier de récupération, si la plateforme de test l'autorise ;
- flux qui renvoie temporairement zéro ;
- arrêt au plus à longueur attendue + 1 octet ;
- entrée invalide ;
- non-altération des octets locaux et externes dans les fixtures.

Résultat de la livraison : **52 suites JVM / 1 780 assertions / 0 échec**.

## 8. Vérifications disponibles dans cette préparation

| Contrôle | Résultat |
|---|---:|
| `python3 tools/run_jvm_tests.py` | **52 suites / 1 780 assertions / 0 échec** |
| `python3 -m py_compile tools/*.py` | OK |
| `tools/verify_android_project.py` | **18 XML / 98 sources Java**, ressources AAPT2 et manifeste OK |
| `tools/verify_offline_map_architecture.py` | **117 fichiers**, aucun moteur/provider raster |
| Contrats async-open, checkpoint, recovery, publication, retry, retention | Tous OK |
| `tools/verify_gpx_recovery_management.py` | OK |
| `tools/verify_gpx_recovery_verification.py` | OK |

Le nouveau contrôle statique est intégré au workflow GitHub Actions avant les tests JVM.

**Aucune tâche Gradle, aucun `assembleDebug`, aucun `lintDebug` et aucune compilation Android n'ont été lancés par l'assistant.** L'utilisateur a confirmé que la version antérieure R2C.5-LINT.1 passait sous GitHub ; le SHA et le numéro du run ne sont pas disponibles ici. La nouvelle candidate R2C.6 doit être intégrée puis validée par l'utilisateur via GitHub Actions.

## 9. Limites restantes

- Les vrais fournisseurs SAF Android, DocumentsUI, MediaProvider, cloud, MTP et cartes SD ne sont pas exercés par les tests JVM ; ils restent à tester sur appareils réels.
- Les tests ne simulent pas toutes les courses de remplacement simultané de fichier sur tous les systèmes de fichiers OEM. Les contrôles longueur/date avant/après réduisent le risque et tout résultat ambigu reste un échec conservateur.
- La comparaison porte sur les octets et le SHA-256 enregistré ; elle ne revalide pas le schéma GPX ni la sémantique du XML. Cette validité a été établie lors de la récupération/publication.
- Aucun mécanisme de purge/suppression n'est introduit. Une éventuelle suppression manuelle restera un lot séparé, après validation en direct et essais réels.

**Prochaine validation :** intégrer les fichiers R2C.6 dans le dépôt local, laisser GitHub Actions exécuter le workflow, puis transmettre les rapports complets en cas d'erreur ou de nouvelle alerte Lint.
