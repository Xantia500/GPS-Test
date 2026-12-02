# Correctif cumulatif de réalignement R4.23 → R4.26 — 2 décembre 2026

## À utiliser à la place des micro-correctifs précédents

Les archives `CORRECTIF-CI-GPX-CHECKPOINT` et `METHOD-RESOLVER` ne suffisent pas : elles remplacent seulement le vérificateur sans restaurer les classes de production auxquelles il s'attend. Ne les appliquez pas séparément.

La branche publique `main` inspectée le 2 décembre 2026 présente un assemblage hybride :

- `TrackingService.java` calcule déjà `prefixSha256`, le transmet à `queueSegmentCheckpoint` et appelle les overloads SHA de `SessionStore` ;
- `SessionStore.java` ne possède que l'API historique fondée sur `safeLengthBytes` et ne déclare pas `updateCheckpointInternal` ;
- `SessionJournal.java` déclare encore `FORMAT_VERSION = 5` ;
- `GpxCheckpoint.java` ne conserve que `fileName` et `safeLengthBytes` ;
- `RecoveryRegistry.java` n'avance ni ne retire les entrées en comparant l'empreinte SHA ;
- le workflow ne lance pas encore la garde source-alignment et référence des outils SHA qui ne sont pas présents sur cette branche.

Le message `méthode absente : private static boolean updateCheckpointInternal(...)` est donc une conséquence réelle de ce jeu de sources incomplet. Ce n'est pas un problème d'espacement, et il ne doit pas être corrigé en affaiblissant ou supprimant le contrôle.

## Contenu de l'overlay

Cette archive est un overlay cumulatif : ses chemins sont relatifs à la racine du dépôt. Elle contient tous les fichiers ajoutés ou modifiés entre le projet complet R4.23 et le projet complet R4.26 réaligné, plus cette notice.

Elle rétablit ensemble :

- `SessionJournal` format 6, y compris `safePrefixSha256` et `checkpointIntegrity` ;
- les deux API `SessionStore.updateCheckpoint`, leur validation et le routage multi-segments ;
- le modèle `GpxCheckpoint` avec nom, longueur et SHA ;
- les opérations SHA du `RecoveryRegistry`, y compris l'acquittement par empreinte ;
- `GpxPrefixDigestOutputStream` et `GpxDigestPerformanceSnapshot` ;
- les appels correspondants dans `TrackingService`, `TrackingState` et `ExpertActivity` ;
- les tests de non-régression, les deux vérificateurs SHA, le contrôle source-alignment et le workflow CI mis à jour.

Les changements R4.24 à R4.26 présents dans le projet de base (performance SHA, diagnostics Expert, simplification/budget cartographique) sont aussi inclus lorsqu'ils diffèrent de R4.23.

## Procédure d'application — important

1. Sur GitHub, ouvrir le dépôt `GPS-Test`, branche `main`.
2. Télécharger une archive ou créer une branche de sauvegarde avant toute modification.
3. Télécharger **le correctif cumulatif** ; ne pas réutiliser les deux anciens micro-correctifs.
4. Extraire le ZIP directement à la racine du dépôt, en fusionnant les chemins `app/`, `tools/`, `tests/`, `.github/`, `docs/` et les fichiers racine. L'archive ne contient pas de dossier enveloppe `GPS-Test/` : ne créez pas de sous-dossier supplémentaire.
5. Vérifier dans l'éditeur GitHub que `app/src/main/java/com/example/gpstest/SessionStore.java` contient `updateCheckpointInternal`, que `SessionJournal.java` est au format 6 et que `tools/verify_gpx_checkpoint_source_alignment.py` est présent.
6. Vérifier que `.github/workflows/android-build.yml` lance `verify_gpx_checkpoint_source_alignment.py` avant `verify_gpx_checkpoint.py`.
7. Committer **tous** les fichiers modifiés/ajoutés par l'overlay dans le même commit, puis relancer le workflow.

Ne choisissez pas uniquement `verify_gpx_checkpoint.py` ou `SessionStore.java` : les classes, tests, outils et workflow forment un contrat versionné.

## Validation effectuée sur la copie locale cohérente

Les contrôles locaux doivent être relancés sur le ZIP final : banc JVM, tous les `verify_*.py`, `py_compile`, existence de chaque outil Python référencé par le workflow, analyse YAML et test négatif sur un `SessionStore` pré-SHA.

Aucune compilation Android, Gradle, émulateur, ADB ou validation appareil n'est revendiquée par cette notice. La confirmation `assembleDebug` et Android Lint doit provenir de GitHub Actions sur le commit réellement poussé.
