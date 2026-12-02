# LOT 8C-R4.25 — performance et durabilité des checkpoints SHA-256

**Date : 2 décembre 2026 — MAJ36**  
**Base immédiate :** projet complet R4.24 / MAJ35, SHA-256 `d905737174407529c8acbc62ce82862404cd9dd393ba2a24b6f9b448c16bb128`.  
**Portée :** optimisation du snapshot SHA-256, diagnostic du coût des providers, centralisation des seuils de flush/sync et exposition des mesures dans l’écran Expert.

## 1. Objectif et invariants

R4.24 calcule une ancre SHA-256 du préfixe GPX dont la longueur a été synchronisée. Le clonage de `MessageDigest` permet un snapshot de l’état du digest sans relire le fichier. Certains providers peuvent toutefois ne pas prendre en charge `clone()` ; dans ce cas, le code relit le préfixe complet depuis le fichier. Ce repli reste borné en mémoire, mais son coût I/O/CPU croît avec la taille de la trace.

R4.25 vise à mesurer et maîtriser ce coût sans affaiblir la durabilité :

- aucun hash calculé sur un préfixe qui n’a pas passé `flush()` et `FileDescriptor.sync()` ;
- aucun `reset()` du digest d’écriture au moment d’un snapshot ;
- aucune modification du format GPX ni des valeurs GNSS ;
- aucune modification des formats de journal 1 à 6 ou du marqueur `checkpointIntegrity` ;
- aucune augmentation de la fenêtre de perte par adaptation automatique de cadence ;
- aucune nouvelle permission, dépendance Android ou technologie UI.

## 2. Détection et mémorisation de la capacité de clonage

`GpxPrefixDigestOutputStream` reçoit un `DigestCloner` interne injectable pour les tests. Le chemin de production utilise `MessageDigest.clone()`.

Au premier snapshot réel :

- si le clone réussit, `cloneCapabilityKnown=true` et `cloneSupported=true` ;
- si le provider lève `CloneNotSupportedException`, le code mémorise `cloneCapabilityKnown=true` et `cloneSupported=false`, puis utilise la relecture du préfixe ;
- les snapshots suivants ne retentent pas indéfiniment une opération de clonage déjà connue comme indisponible.

La capacité n’est pas supposée à partir du seul nom du provider. Elle est établie par le premier essai réel sur l’instance de digest utilisée.

## 3. Repli borné et comptabilisé

Quand le clone est indisponible, `sha256PrefixDetailed()` lit exactement `[0, expectedLength)` avec un buffer fixe de 32 Kio. Chaque lecture effectivement obtenue est notifiée au compteur, y compris si une lecture ultérieure échoue. Le compteur ne se base donc pas sur la longueur demandée, mais sur les octets réellement consommés.

Le code vérifie que le fichier contient au moins le préfixe attendu avant de lire et qu’il n’a pas été raccourci à la fin de l’opération. Le résultat est vérifié sous forme SHA-256 hexadécimale canonique. Le chemin de production du checkpoint revalide également la cohérence entre le compteur du flux et la longueur réelle du fichier.

Le coût du fallback demeure O(N) en temps et en lecture disque pour un préfixe de N octets ; la mémoire temporaire reste O(32 Kio). Le clonage est un snapshot de l’état du digest et évite cette relecture lorsqu’il est supporté.

## 4. Diagnostics immuables

Nouveau modèle : `GpxDigestPerformanceSnapshot`, publié par référence `volatile` et composé uniquement de valeurs immuables. Il expose notamment :

- nom du provider SHA-256 ;
- capacité de clonage connue/inconnue et prise en charge ;
- octets UTF-8 transmis au flux GPX ;
- nombre de snapshots, snapshots par clone, snapshots par fallback et échecs ;
- octets réellement relus par fallback ;
- durée du dernier snapshot, durée cumulée et durée maximale ;
- longueur du dernier checkpoint et stratégie/résultat du dernier snapshot.

Les compteurs cumulatifs utilisent une addition saturante pour éviter un overflow. Les durées utilisent `System.nanoTime()`, qui sert uniquement à mesurer une durée, jamais à créer une date GPX.

`TrackingState` publie le snapshot de diagnostic et le remet à zéro lors du démarrage d’une nouvelle session. Un ancien segment ne peut pas écraser les diagnostics du segment courant : le service vérifie l’identité du segment avant publication.

`ExpertActivity` affiche ces informations dans une section dédiée « CHECKPOINT GPX / PERFORMANCE SHA-256 ». Les noms de fichier, chemins privés, URI SAF, identifiants de session et coordonnées ne sont pas inclus dans cette section.

## 5. Cadence et chemin de synchronisation

Les seuils restent ceux de R4.24 :

| Opération | Cadence |
|---|---:|
| Flush du writer | 2 s |
| `FileDescriptor.sync()` et checkpoint | 30 s |
| Flush de secours en silence GNSS | 15 s |

Nouveau modèle pur Java : `GpxCheckpointPolicy`, avec comparaisons monotones et tests des frontières temporelles. `TrackingService` délègue à cette politique ses décisions périodiques.

À la frontière de 30 secondes, le chemin de checkpoint appelle déjà le flush avant `FileDescriptor.sync()`. R4.25 retire uniquement le flush de 2 secondes redondant qui précédait immédiatement ce même chemin. L’ordre durabilité reste :

`writer.flush()` → `FileDescriptor.sync()` → longueur exacte → snapshot SHA-256 → `GpxCheckpoint.advance()` → mise en file de la persistance.

Le flush de secours à 15 secondes en absence de fix et la synchronisation à 30 secondes ne sont pas modifiés. Aucun seuil adaptatif n’est introduit.

## 6. Benchmark local — indication, pas validation Android

Le script facultatif `tools/benchmark_gpx_digest.sh` compare le chemin provider/clone et un fallback forcé sur des fichiers synthétiques. Il vérifie l’égalité des empreintes avant d’afficher les temps. Il n’est pas intégré comme gate CI afin d’éviter un test chronométrique instable selon la machine.

Mesures exécutées dans l’environnement de préparation **OpenJDK 21, provider `SUN`** :

| Préfixe | Clone provider | Relecture forcée | Octets relus par fallback |
|---:|---:|---:|---:|
| 1 Mio | 0,134 ms | 2,406 ms | 1 048 576 |
| 16 Mio | 0,278 ms | 13,845 ms | 16 777 216 |
| 64 Mio | 0,138 ms | 52,885 ms | 67 108 864 |

Ces chiffres montrent, sur cet environnement uniquement, la différence entre un snapshot par clonage et une relecture linéaire du préfixe. Ils ne permettent pas de conclure sur Android : les versions d’Android, providers cryptographiques, stockage flash, politiques d’E/S et OEM peuvent changer le résultat. Les diagnostics de l’écran Expert doivent être relevés sur plusieurs appareils avant toute décision de cadence.

## 7. Tests et contrôles

- `GpxPrefixDigestOutputStreamTest` : vecteurs SHA-256 connus, snapshot roulant sans reset, compteur d’octets UTF-8, longueur incohérente, provider simulé non clonable, mémorisation de l’échec du clone et comptage exact des octets relus.
- `GpxCheckpointPolicyTest` : seuils 2 s / 30 s / 15 s, égalité aux bornes, écoulement monotone et recul de l’horloge rejeté.
- `TrackingStateGpxDigestPerformanceTest` : publication d’un snapshot immuable et reset sur nouvelle session.
- `GpxDigestBenchmark` et `tools/benchmark_gpx_digest.sh` : comparaison facultative clone/fallback avec vérification de l’égalité du hash.
- `tools/verify_checkpoint_sha256.py` : **42/42 contrôles** ; vérifie notamment le repli instrumenté, exact et borné.
- `tools/verify_gpx_digest_performance.py` : **24/24 contrôles** ; vérifie cache du clone, compteurs, cadence et présentation Expert.

Résultats complets : `bash tools/run_jvm_tests.sh` — **70 suites / 2 792 assertions / 0 échec** ; **31/31 scripts `tools/verify_*.py` réussis individuellement** ; `python3 -m py_compile tools/*.py` réussi ; YAML du workflow valide, job `android` de 44 étapes ; audit Android 23 XML / 110 sources Java ; cartographie 134 fichiers sans moteur raster/osmdroid ; UI/accessibilité 113 contrôles.

## 8. Fichiers ajoutés et modifiés

**Ajoutés (7) :**
- `app/src/main/java/com/example/gpstest/GpxCheckpointPolicy.java` ;
- `app/src/main/java/com/example/gpstest/GpxDigestPerformanceSnapshot.java` ;
- `tests/GpxCheckpointPolicyTest.java` ;
- `tests/GpxDigestBenchmark.java` ;
- `tests/TrackingStateGpxDigestPerformanceTest.java` ;
- `tools/benchmark_gpx_digest.sh` ;
- `tools/verify_gpx_digest_performance.py`.

**Modifiés (7) :**
- `.github/workflows/android-build.yml` ;
- `app/src/main/java/com/example/gpstest/ExpertActivity.java` ;
- `app/src/main/java/com/example/gpstest/GpxPrefixDigestOutputStream.java` ;
- `app/src/main/java/com/example/gpstest/TrackingService.java` ;
- `app/src/main/java/com/example/gpstest/TrackingState.java` ;
- `tests/GpxPrefixDigestOutputStreamTest.java` ;
- `tools/verify_checkpoint_sha256.py`.

Aucun fichier n’est supprimé. Les formats de données, la cadence et l’architecture générale GNSS/GPX sont conservés.

## 9. Limites et validation restante

- Le support de `MessageDigest.clone()` n’a pas été profilé sur des appareils Android OEM dans cette préparation.
- Les benchmarks JVM ne mesurent ni la latence flash Android, ni l’énergie, ni les conditions de charge réelles.
- Aucun test de longues sessions, de stockage lent, de process death ou de batterie n’a été effectué sur téléphone.
- Aucun Gradle, `:app:assembleDebug`, `:app:lintDebug`, émulateur, ADB ou appareil n’a été lancé par l’assistant. La compilation Android et Android Lint R4.25 doivent être confirmés par l’utilisateur via GitHub Actions.
- La base exacte est l’archive R4.24 indiquée en tête ; son build Android n’avait pas été explicitement confirmé dans la conversation avant ce lot. Cette incertitude ne doit pas être effacée de la passation.

**Conclusion :** R4.25 instrumente le coût du digest, mémorise la capacité du provider et évite un flush redondant sans réduire la cadence de durabilité. Le profilage Android réel reste le prochain jalon de performance.
