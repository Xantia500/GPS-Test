# Audit de code approfondi — GPS-Test Android R4.27 / MAJ41

**Date :** 2 décembre 2026 (Europe/Paris)  
**Base analysée :** projet complet R4.27 / MAJ38 fourni dans cette conversation  
**Nature :** audit statique approfondi, revue des flux critiques, exécution du banc JVM et des vérificateurs statiques ; aucun changement du code applicatif.  
**Conclusion générale :** la base a une maturité technique supérieure à un prototype et plusieurs protections sérieuses sont réellement présentes. Elle n'est cependant pas encore « sans réserve » : un défaut transactionnel reproductible peut supprimer des cartes hors ligne lors d'une interruption au mauvais moment. La validation Android R4.27 reste en attente.

---

## 1. Synthèse exécutive

L'audit ne met pas en évidence de vulnérabilité critique ou d'exploitation distante directe dans les surfaces examinées. Les permissions et composants Android sont globalement sobres, les entrées GPX sont encadrées, les URL de catalogue cartographique sont verrouillées sur des origines HTTPS précises et les partages FileProvider passent par des chemins de contrôle identifiables.

En revanche, j'ai confirmé **un défaut de résilience qui peut entraîner une perte des fichiers de cartes locales** lors d'une interruption pendant le remplacement des métadonnées. Le problème est reproductible hors appareil avec les classes de production du projet. Deux autres faiblesses fonctionnelles et de performance sont mises en évidence dans la cartographie, ainsi qu'un angle mort de bornage dans l'entrée du pipeline GNSS.

### Classement des constats

| ID | Gravité | Constat | Niveau de preuve |
|---|---|---|---|
| MAJ41-001 | **P1 / moyenne-haute** | Fenêtre de crash pendant le commit des métadonnées : le nettoyage peut supprimer l'ancienne et la nouvelle carte alors qu'un `.properties.bak` contient encore la dernière métadonnée validée. | **Reproduit** avec les classes de production |
| MAJ41-002 | P2 / moyenne | Une `IOException` pendant l'ouverture d'une carte Mapsforge sort de la boucle et fait échouer le renderer complet, même si d'autres régions peuvent être saines. | Défaut de flux de contrôle établi ; déclenchement dépendant d'un fichier/cas I/O |
| MAJ41-003 | P2 / moyenne | Inventaire, nettoyage disque et ouverture des `MapFile` Mapsforge synchrones dans `MapActivity.onCreate()`. Risque de latence/ANR sur stockage lent ou catalogue volumineux. | Chemin de code confirmé ; impact temporel non mesuré sur appareil |
| MAJ41-004 | P2 / moyenne | File `Handler` d'entrée GNSS non bornée par `GnssEventPipeline`; seule la file de traitement secondaire est bornée à 512. Les métriques ne décrivent pas le backlog ingress. | Architecture confirmée ; saturation réelle non reproduite |
| MAJ41-005 | P2 / moyenne | Audit d'intégrité multi-registres « best effort » : les fichiers sont lus successivement sans snapshot transactionnel global ; des écritures concurrentes peuvent produire des écarts transitoires. | Limite explicitement visible dans le contrat et le rapport |
| MAJ41-006 | P3 / faible-moyenne | Validation de cartes Mapsforge limitée à l'en-tête avant installation ; la structure complète n'est vérifiée qu'à l'ouverture du moteur. | Comportement explicitement documenté dans le code |
| MAJ41-007 | P3 / faible | Racine `external-files-path path="."` plus large que nécessaire ; les appels connus sont protégés par `ExportFilePolicy`, sans bypass trouvé. | Surface de configuration confirmée ; pas de fuite démontrée |
| MAJ41-008 | P3 / faible | Limite 256 Kio du rapport d'audit vérifiée après matérialisation complète de la chaîne et du tableau d'octets. | Code confirmé ; amplification mémoire non mesurée et bornée indirectement par les sources |
| MAJ41-009 | P3 / dette | Pas de Gradle Wrapper versionné, pas de dependency locking/verification complet, pas de pipeline Release/minification ; version applicative `1.0` en décalage avec les références historiques `v5.14`. | Configuration du projet confirmée |

**Aucun défaut P0 / critique n'a été démontré.** P1 ici désigne la priorité de correction la plus élevée de cet audit, pas une vulnérabilité d'exécution distante.

---

## 2. Périmètre et provenance

### Artefacts exacts

| Artefact | SHA-256 | Entrées ZIP / taille |
|---|---|---:|
| Dossier maître MAJ40 Markdown | `a8acd0fdc39d3c00edbde2f156b5f91bce4c9f69a63f6deb0fb739d798dce19a` | `2092459` octets |
| Archive documentaire MAJ40 | `c95543ea3f01bd6ba2167b7cb137118a3cdbc31ff8c0d80f087eda91096a0f46` | 177 entrées, CRC OK |
| Projet complet R4.27 | `8c6b61fcf127f449e6bbf60d942153988eeddb07f4a0975c96a4cc9bf36fc4e9` | 546 entrées, CRC OK |
| Patch R4.27 | `33e94c04009f29d1ff5521f86e047bb897ce130b76946f1dd2f63e91fc80d22e` | 19 entrées, CRC OK |

Les 19 entrées du patch R4.27 ont été comparées à leur homologue du projet complet : elles sont identiques octet pour octet. La base logicielle auditée est donc cohérente avec le candidat R4.27 livré, sans patch documentaire ou code caché appliqué pendant l'analyse.

### Inventaire du projet

- 111 sources Java applicatives.
- 75 fichiers de tests dans `tests/` ; 73 suites exécutées par `tools/run_jvm_tests.py`.
- 134 scripts Python dans `tools/`, dont 34 vérificateurs `verify_*.py`.
- 23 fichiers XML comptés par le contrôle Android : 22 ressources XML plus `AndroidManifest.xml`.
- Classes particulièrement volumineuses : `TrackingService.java` 4 542 lignes ; `TrackingState.java` 1 440 ; `MainActivity.java` 1 414 ; `OfflineMapsActivity.java` 1 048 ; `FixQuality.java` 970 ; `MapActivity.java` 957.

L'ampleur de `TrackingService` et des Activities ne constitue pas un bug en soi, mais elle augmente le coût d'analyse des états, les risques de régression et la difficulté à isoler les responsabilités.

---

## 3. Validation réellement effectuée

### Réexécutions sur l'archive exacte R4.27

- `bash tools/run_jvm_tests.sh` : **73 suites, 2 856 assertions réussies, 0 échec**.
- Les 34 scripts `tools/verify_*.py` ont été exécutés individuellement : **34/34 réussis, 0 échec, 0 timeout**.
- `python3 -m py_compile tools/*.py` : réussi.
- Parsing XML standard : **23/23 fichiers valides**.
- Parsing YAML de `.github/workflows/android-build.yml` : réussi ; jobs `android` et `gpx-xsd` détectés.
- CRC des quatre ZIP d'entrée : OK ; manifeste SHA vérifié.

### Limite importante du banc JVM

Une compilation `javac -verbose` du banc a permis de compter les sources applicatives effectivement chargées/compilées indirectement par les tests : **79 sur 111**. Les 32 autres sources, dont plusieurs Activities, `TrackingService`, `MapsforgeMapRenderer`, `OfflineMapInstallWorker`, `Destination`, certains workers SAF/WorkManager et vues Android, ne sont pas compilées par le banc JVM. Elles dépendent du vrai SDK Android ou de bibliothèques/frameworks qui ne sont pas intégrés dans ce banc.

En conséquence, « 73 suites JVM vertes » ne signifie pas que les 111 sources Java sont compilées, ni que les API Android réelles ont été validées.

### Non exécuté

- Aucun `gradle`, `assembleDebug`, `lintDebug`, APK Release ou R8/minification.
- Aucun émulateur, ADB, test instrumenté, instrumentation Android ou téléphone.
- Aucun test multi-OEM, GNSS écran éteint/Doze, longue session, process kill/force-stop ou coupure électrique.
- Aucun test réel SAF/DocumentProvider/Cloud/SD, grant révoqué, FileProvider et ouverture inter-application.
- Aucun scan externe CVE/SCA du graphe transitive de dépendances.

**Statut à conserver :** dernière compilation Android explicitement confirmée par l'utilisateur = R4.26 réaligné. R4.27 reste une candidate jusqu'au run GitHub Actions exact.

---

## 4. Constat MAJ41-001 — perte possible de cartes après interruption du commit

**Gravité : P1 / moyenne-haute. Catégorie : intégrité des données cartographiques / crash consistency.**

### Emplacement

- `app/src/main/java/com/example/gpstest/OfflineMapRepository.java:403-439` — `cleanupUnreferencedMapFiles()`.
- `OfflineMapRepository.java:453-471` — `commitMetadata()`.
- Test actuel : `tests/OfflineMapRepositoryTest.java`, notamment le scénario `commit-fail`.

### Mécanisme exact

Le remplacement d'une région suit cette séquence :

1. Le nouveau fichier `.map` est déplacé dans `maps/` sous son nom versionné par SHA.
2. La nouvelle propriété est écrite et `FileDescriptor.sync()` est appelé sur le fichier temporaire `region.properties.part`.
3. L'ancienne `region.properties` est renommée en `region.properties.bak`.
4. Le temporaire est renommé en `region.properties`.
5. Le backup est supprimé.

Une interruption entre les étapes 3 et 4 laisse l'état suivant : absence de `region.properties`, présence de `.properties.bak` (dernière métadonnée validée), présence possible de `.properties.part` (nouvelle métadonnée), et deux fichiers `.map` versionnés.

Or `cleanupUnreferencedMapFiles()` énumère uniquement les noms finissant par `.properties`. Il ignore donc le `.bak` et le `.part`, ne passe pas `uncertain` à `true`, puis supprime tous les `.map` qui ne sont pas référencés par les seuls fichiers `.properties` trouvés. `listInstalledMaps()` ne rétablit pas non plus le `.bak`.

### Reproduction exécutée

J'ai utilisé les classes de production `OfflineMapRepository`, `MapsforgeMapHeader` et `MapFileLeaseRegistry` dans un petit harnais temporaire, sans modifier l'archive projet. Le harnais crée une région existante, simule le nouvel artefact puis l'état de crash entre le renommage ancien→backup et temporaire→cible, et appelle la méthode de nettoyage.

```text
PRE: oldMap=true, newMap=true, .bak=true, .part=true, .properties=false
POST: deleted=2, deferred=0, uncertain=false
DATA_LOSS: oldMap=false, newMap=false, backup=true, listedMaps=0
```

La reproduction est conservée dans le paquet documentaire MAJ41. Elle prouve que le code présent supprime les deux fichiers sous cet état de crash synthétique ; elle ne prétend pas simuler une coupure d'alimentation réelle du système de fichiers.

### Pourquoi les tests actuels ne l'attrapent pas

Le test `commit-fail` actuel crée un dossier bloquant `commit-fail.properties.part` alors qu'il n'existe pas encore de métadonnée précédente pour cette région. Il vérifie le retour du fichier depuis le stockage permanent vers le staging, mais il n'exerce pas la branche `hadTarget=true` ni l'état « backup seul » après crash.

Le test de mise à jour normale vérifie que la nouvelle carte est listée et que l'ancienne version reste physiquement isolée ; il ne simule pas le crash au point précis de la transaction.

### Correction recommandée

Avant toute suppression d'un fichier `.map`, le dépôt doit réconcilier la transaction de métadonnées :

- détecter les `.properties.bak` et `.properties.part` par région ;
- si la cible absente et le backup valide, rétablir/considérer le backup comme dernière version validée ;
- si l'état est ambigu, suspendre tout nettoyage destructif et conserver les cartes ;
- vérifier que le `fileName` référencé est syntaxiquement sûr, canonique, présent et cohérent en taille/hachage avant de valider la restauration ;
- faire remonter explicitement un échec de rollback (`backup.renameTo(target)` est actuellement appelé sans vérifier le résultat) ;
- envisager `AtomicFile` ou une petite transaction d'état formalisée, avec test de chaque point de panne.

**Tests de non-régression obligatoires :** crash après création `.part`, après sync du temporaire, après ancien→`.bak`, après nouveau→`.properties`, et pendant suppression du `.bak`; nettoyage idempotent après chaque état; aucune carte référencée par une métadonnée de récupération ne doit être détruite.

---

## 5. Constat MAJ41-002 — une carte défectueuse peut neutraliser toutes les cartes

**Gravité : P2 / moyenne. Catégorie : robustesse cartographique.**

Dans `MapsforgeMapRenderer.java:84-123`, chaque `MapFile` est ouvert dans une boucle. L'ouverture est dans un `try` local qui ne capture que `RuntimeException` (ligne 112). Le constructeur du renderer, lui, déclare `throws IOException` (ligne 60) et un catch extérieur couvre `IOException` après la boucle. Une erreur I/O déclenchée par l'ouverture/lecture d'un fichier de carte remonte donc au niveau global, détruit le renderer et provoque dans `MapActivity` un repli vers le canevas local. Cela peut rendre indisponibles les autres régions pourtant valides.

Les erreurs `RuntimeException` sont déjà isolées par carte ; il faut aligner le cas `IOException` sur ce traitement, tout en fermant le `MapDataStore` partiellement créé et en libérant le lease de la carte fautive. Conserver un échec global uniquement si aucune carte exploitable ne reste.

Le fait que `MapsforgeMapHeader.inspect()` valide l'en-tête seulement augmente l'intérêt de ce cas : un fichier peut passer ce contrôle préliminaire mais échouer plus tard pendant l'ouverture complète.

**Test recommandé :** deux cartes valides et une carte qui échoue avec `IOException` à l'ouverture ; le renderer doit garder les deux cartes valides. Vérifier également release du lease et fermeture de la ressource partiellement ouverte.

---

## 6. Constat MAJ41-003 — initialisation cartographique sur le thread UI

**Gravité : P2 / moyenne. Catégorie : performance / ANR.**

`MapActivity.onCreate()` appelle `initializeMapRenderer()` directement (`MapActivity.java:248`). La méthode (`327-374`) construit le dépôt, exécute `cleanupUnreferencedMapFiles()`, `listInstalledMaps()`, puis crée `MapsforgeMapRenderer`. Cette dernière boucle ouvre réellement les fichiers avec `new MapFile(installed.file)` (`MapsforgeMapRenderer.java:103`). Ces opérations comprennent des appels de fichiers, des lectures d'en-têtes/métadonnées et l'initialisation Mapsforge, avant la première frame de l'écran.

Aucune mesure appareil n'a démontré un ANR. Le chemin de code établit toutefois que le coût dépend de la vitesse du stockage, du nombre et de la taille des cartes et du travail d'ouverture des index Mapsforge. Sur SD lente ou collection étendue, il peut retarder l'affichage et bloquer la boucle principale.

**Recommandation :** séparer préflight/inventaire/ouverture de données de la création/attachement de la `View`; exécuter les E/S et l'ouverture des fichiers dans un worker; publier uniquement le résultat et attacher la vue sur le main thread. Prévoir annulation/génération et destruction propre en cas de rotation/Activity détruite. Instrumenter durée de chaque phase et StrictMode sur build debug.

---

## 7. Constat MAJ41-004 — entrée GNSS non bornée avant la FIFO bornée

**Gravité : P2 / moyenne. Catégorie : mémoire / latence / observabilité.**

`GnssEventPipeline` possède deux `HandlerThread` (`gnss-ingress` et `gnss-events`). `handler()` expose le `Handler` de la file ingress (`GnssEventPipeline.java:171-176`). Les callbacks inscrits via ce handler sont ensuite redirigés vers `dispatchCallback()`, puis vers `post()` qui impose `MAX_PENDING_TASKS = 512` sur la file de traitement (`230-265`).

La borne de 512 protège donc la deuxième file. Elle ne limite pas la `MessageQueue` Android du `HandlerThread` ingress. Les snapshots comptabilisent la file de traitement (`pending`, `peakPending`, délai), pas une profondeur d'entrée distincte. Un écart prolongé entre réception et redirection peut donc accumuler des messages ingress sans apparaître entièrement dans les métriques de surcharge actuelles.

Les callbacks sont normalement courts, les contenus sont bornés ailleurs et aucune accumulation réelle n'a été observée dans le banc. Il s'agit d'une lacune de garantie en charge anormale, notamment rafale/status/NMEA, pas d'un bug de perte de données reproduit.

**Recommandation :** faire converger legacy et API Executor vers une même primitive réellement bornée; limiter/coalescer les callbacks de statut remplaçables; préserver les NMEA que le contrat veut enregistrer, avec politique d'overflow visible; exposer compteurs ingress reçus/traités/dropped, queue delay ingress et high-water mark. Ajouter un test qui bloque le worker ingress/consumer puis soumet un flot soutenu.

---

## 8. Audit sécurité et confidentialité

### Points positifs observés

- `AndroidManifest.xml` : `TrackingService` et Activities secondaires non exportés ; `DownloadCompleteReceiver` non exporté ; seul `MainActivity` est exporté comme launcher ; `FileProvider` est `exported=false` et `grantUriPermissions=true`.
- Permissions cohérentes avec un diagnostic GNSS : fine/coarse, FGS et type location, notifications, réseau pour catalogue/cartes ; pas de `ACCESS_BACKGROUND_LOCATION`, pas de `READ/WRITE_EXTERNAL_STORAGE`, pas de `MANAGE_EXTERNAL_STORAGE`.
- `allowBackup=false`; traces et registres restent dans les espaces app-specific ; politique de sauvegarde cohérente avec la confidentialité des données de localisation.
- Aucun `WebView`, `addJavascriptInterface`, chargement de code dynamique, `Runtime.exec`, `ProcessBuilder` ou trust manager permissif n'a été trouvé par le balayage ciblé des sources.
- Les clients réseau Mapsforge utilisent des origines HTTPS fixées dans le code, valident le schéma/hôte/port/chemin et bornent les redirections et le contenu analysé. Aucun endpoint URL arbitraire fourni directement par l'utilisateur n'est visible dans ces flux.
- Le parsing GPX utilise un `EntityResolver` qui refuse les entités externes, un `LexicalHandler` pour rejeter les déclarations DTD, des limites de taille/profondeur/attributs/scalaires/points et des tests de robustesse. Cette stratégie doit toutefois être exercée sur les implémentations SAX Android API 24+ réelles ; la compatibilité des propriétés parser JDK ne doit pas être présumée.
- Les appels FileProvider connus pour GPX/CSV passent par `ExportHelper.uriFor()` puis `ExportFilePolicy.isAllowed()` : fichier régulier, lisible, chemin canonique, directement dans le répertoire export, extension GPX/CSV. L'export d'audit utilise un sous-dossier cache distinct et rapport expurgé.

### Réserves sécurité

1. `res/xml/file_paths.xml` expose toute la racine `getExternalFilesDir(null)` via `external-files-path path="."`. Le contrôle `ExportFilePolicy` réduit les appels applicatifs connus, et aucun bypass n'a été trouvé, mais le périmètre de configuration FileProvider est plus large que le strict répertoire GPX/CSV. À terme, isoler les exports dans un répertoire dédié, ou ajouter des chemins FileProvider limités.
2. Le fichier Mapsforge est une entrée binaire complexe consommée par une bibliothèque tierce. Le hash calculé localement détecte une modification ultérieure, mais ne prouve pas l'authenticité du fournisseur. Le contrôle de header ne valide pas toute la structure. Maintenir les bibliothèques à jour et isoler/borner l'ouverture des fichiers non fiables.
3. SHA-256 non clé n'est pas une signature ni un HMAC ; un acteur capable de modifier à la fois GPX et registres privés peut recalculer les deux. Le code et le rapport le précisent correctement.
4. Aucun audit CVE/SCA récent des dépendances transitives n'a été réalisé. Les versions directes sont explicites, mais l'absence de lock/verification rend les résolutions transitives moins reproductibles.
5. Le contrôle d'export du rapport vérifie la limite 256 Kio après `toRedactedText().getBytes(...)`. Les sources lues sont plafonnées, donc ce n'est pas une allocation arbitraire issue d'un fichier illimité ; une construction bornée en streaming serait néanmoins plus stricte.

**Conclusion sécurité :** aucune faille d'accès distant ou d'exposition inter-app évidente n'a été prouvée. La priorité de sécurité est le durcissement des frontières des données (fichiers Mapsforge, FileProvider, dépendances), mais le problème le plus concret identifié demeure la perte locale des cartes durant le commit.

---

## 9. GPX, récupération, durabilité et audit d'intégrité

### Protections vérifiées

- `GpxParser` et `GpxPreservation` lisent en flux et rejettent DTD/entités externes ; limites de taille et de structure, profondeur et nombre de points ; préservation des extensions tierces dans un budget borné.
- `GpxRecovery` copie uniquement le préfixe checkpointé dans un temporaire, vérifie les longueurs/hashes disponibles et valide le XML avant publication ; l'original reste préservé.
- Le contrat de checkpoint suit flush → `FileDescriptor.sync()` → taille réelle → SHA préfixe → journal/registres ; les échecs ne doivent pas faire progresser le checkpoint.
- `SessionStore`, `SessionJournal`, `RecoveryRegistry` et registres publication/rétention utilisent des écritures atomiques individuelles et des identités de segment ; les tâches asynchrones capturent la session/segment.
- `GpxRecoveryWorkflow` / publication SAF comparent les copies et gardent les sources en cas d'incertitude ; WorkManager est réservé aux travaux persistants différés.
- Le rapport d'intégrité explicite clairement les checkpoints legacy non attestés, les hashes différés par budget, l'interruption et les limites SHA.

### Limites à garder visibles

- Les registres ne sont pas engagés dans une transaction globale unique. Le lecteur lit successivement journal et registres ; un writer concurrent peut provoquer un instantané transitoirement incohérent. Le rapport le déclare « best effort » : ne pas traiter une divergence isolée comme preuve certaine d'une corruption disque sans second audit stabilisé.
- `FileDescriptor.sync()` ne constitue pas une preuve de résistance à toute panne électrique/OEM/contrôleur de stockage ; il faut des tests crash/force-stop réels.
- Les grants SAF, les fournisseurs cloud/SD, l'ouverture réelle du document et leur révocation ne sont pas couverts par les stubs JVM.
- Le budget 128 Mio de l'audit est explicite et correct dans son interprétation : un hash différé n'est jamais présenté comme vérifié.

---

## 10. GNSS et service de suivi

`TrackingService` centralise l'acquisition `LocationManager`, les callbacks GNSS/status/NMEA/mesures brutes, les états, la segmentation GPX, les workers d'écriture, de métadonnées, nettoyage et publication, la reprise et la notification. Les quatre workers principaux et les workers de secours ont des responsabilités explicites.

Points positifs : génération de callback, snapshots atomiques, FIFO position/status/NMEA, file de traitement bornée, file CSV bornée, counters de durabilité écrite vs sync confirmée, horloge monotone pour les âges, séparation de l'heure civile, watchdog, permission fine vérifiée et absence de permission background ajoutée sans justification.

Risques/limites : la classe `TrackingService` de 4 542 lignes concentre trop de responsabilités et rend la vérification des interactions difficile ; les métriques ingress doivent être complétées (MAJ41-004) ; les threads et les chemins de destruction nécessitent une matrice instrumentée sur Android réel. Le comportement en arrière-plan des mesures brutes dépend du système/OEM et ne doit pas être promis au-delà des événements réellement livrés par Android.

Les cadences de flush/sync actuelles ne doivent pas être modifiées sur la seule base de benchmarks JVM. Les essais 2 h/8 h/24 h, batterie, température, écran éteint et multi-OEM restent à exécuter par l'utilisateur.

---

## 11. Cartographie hors ligne

Points positifs : architecture abstraite `MapRenderer`; Mapsforge vectoriel local uniquement ; aucun moteur raster/osmdroid actif ; clients/catalogues et limites de contenu explicites ; cartes installées versionnées SHA ; vérification canonique des noms/chemins ; `MapFileLeaseRegistry` protège les fichiers ouverts des suppressions ; simplification deterministe plafonnée à 20 000 points/2 000 overlays ; segmentation antiméridien ; trace source non mutée.

Points à corriger : transaction métadonnées (MAJ41-001), isolement du mauvais fichier par carte (MAJ41-002), initialisation asynchrone (MAJ41-003), validation intégrale de la structure `.map` avant de déclarer l'installation saine. Le fallback local sans réseau est une bonne propriété de confidentialité et de disponibilité, mais il ne doit pas masquer la perte des données installées.

---

## 12. Architecture et dette technique

1. **`TrackingService` trop massif :** découper progressivement en orchestration de cycle de vie, contrôleur d'acquisition, session GPX, publication et diagnostic. Extraire seulement des frontières mesurables, sans réécriture big-bang.
2. **Activities riches :** `MainActivity`, `OfflineMapsActivity`, `MapActivity`, `RecoveryManagementActivity`, `ExpertActivity` portent encore du stockage, orchestration, logique de rendu et état UI. Déplacer les E/S vers des repositories/workers et garder le main thread pour l'UI.
3. **Abstraction Android insuffisante dans les tests :** les stubs valident les contrats purs mais simulent certaines API et l'ordre du cycle de vie. Introduire des tests instrumentés minimaux pour FGS, permissions, SAF, FileProvider, WorkManager, Mapsforge et storage.
4. **Registres multiples :** l'audit « best effort » est raisonnable comme diagnostic, mais les transitions critiques doivent rester idempotentes et les décisions destructives attendre un état stable.
5. **Supply chain :** versionner le Gradle Wrapper, activer dependency locking/verification avec empreintes vérifiées, ajouter génération SBOM et scan SCA/CVE périodique ; conserver les actions GitHub épinglées SHA.
6. **Release :** construire un build Release séparé, tester R8/minification/signature, vérifier ressources/ProGuard et comportement des bibliothèques Mapsforge ; `minifyEnabled false` reste le paramètre actuel.
7. **Version produit :** harmoniser `versionCode=1`, `versionName="1.0"`, README et anciennes références v5.14 avant toute diffusion publique.
8. **Altitude :** formaliser le datum vertical annoncé par Android et les limites de comparaison altitude GNSS / MSL ; ne pas étiqueter ellipsoïdal comme orthométrique sans conversion.

---

## 13. Plan d'action recommandé pour la prochaine étape

### Priorité immédiate — correction de MAJ41-001

Livrer un lot correctif étroit sur `OfflineMapRepository` et `OfflineMapRepositoryTest` :

- formaliser la reprise de métadonnées `.bak` / `.part` avant `listInstalledMaps()` et avant tout cleanup ;
- suspendre tout nettoyage si un état transactionnel est ambigu ;
- vérifier chaque rollback et les retours des suppressions/renommages ;
- tester les crash points de commit et l'idempotence de la reprise.

### En parallèle — robustesse renderer

- capturer les `IOException` au niveau de chaque carte dans `MapsforgeMapRenderer` ;
- garder les autres cartes disponibles ;
- faire l'initialisation I/O en worker sans bloquer `onCreate()`.

### Puis — GNSS

- borner ou coalescer explicitement la file ingress ;
- rendre visibles les compteurs d'entrée, d'attente et de rejet ;
- tests longue rafale et contention.

### Avant validation finale

- l'utilisateur lance GitHub Actions sur le commit R4.27 exact ou sur le nouveau correctif ;
- archiver SHA commit, URL/run id, `assembleDebug`, rapport Lint complet et GPX XSD ;
- essais appareil/API/OEM, stockage, SAF, process death, Doze et longues sessions.

---

## 14. Matrice de vérité — MAJ41

| Domaine | Résultat MAJ41 | Ce que cela prouve / ne prouve pas |
|---|---|---|
| Provenance ZIP | SHA et CRC vérifiés | Les artefacts transmis sont intègres, pas que le commit GitHub est identique |
| Patch R4.27 | 19 fichiers identiques au projet complet | Le patch reproduit les sources ciblées, pas le `main` distant |
| JVM | 73 suites / 2 856 assertions / 0 échec | Contrats exécutables sur JVM/stubs ; 79/111 sources app chargées, pas un build Android |
| Vérificateurs | 34/34 | Assertions statiques ciblées ; pas une preuve d'absence de bugs |
| XML/Python/YAML | 23 XML, py_compile OK, YAML jobs android/gpx-xsd | Syntaxe et structure statique, pas AAPT2/Lint |
| Android assembleDebug | **Non exécuté** | À confirmer sur GitHub Actions |
| Android Lint | **Non exécuté** | À confirmer et rapport complet à lire |
| Tests appareil/SAF/OEM | **Non exécutés** | À planifier |
| Crash metadata map | **Défaut reproduit** | État de fichiers après interruption simulé dans un test JVM externe au projet |

---

## 15. Non-objectifs respectés pendant cet audit

- Aucun fichier applicatif du projet R4.27 n'a été modifié.
- Aucun dépôt GitHub n'a été poussé ni modifié.
- Aucune compilation Android, Gradle, ADB ou émulateur n'a été lancée.
- Aucune modification de seuil GNSS, cadence checkpoint, permission, format GPX ou politique cartographique n'a été faite.
- Les constats potentiels restent explicitement séparés des défauts reproduits.

**Verdict :** R4.27 est une base techniquement sérieuse et bien instrumentée côté tests JVM/statique, mais le défaut transactionnel MAJ41-001 doit être corrigé avant d'affirmer que le cycle de vie des cartes hors ligne résiste correctement aux interruptions. Le build Android R4.27 doit toujours être confirmé sur le commit exact.
