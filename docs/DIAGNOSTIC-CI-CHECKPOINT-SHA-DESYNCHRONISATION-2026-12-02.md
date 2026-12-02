# Diagnostic des échecs CI — checkpoint SHA-256 — 2 décembre 2026

## Symptôme observé

GitHub Actions échoue à :

```text
Run python3 tools/verify_gpx_checkpoint.py
ERREUR : méthode absente : private static boolean updateCheckpointInternal(...)
Error: Process completed with exit code 2.
```

## Cause racine

Le sous-système checkpoint est composé de plusieurs contrats qui doivent évoluer ensemble. Le `TrackingService` observé sur le `main` public utilise `GpxPrefixDigestOutputStream`, calcule `prefixSha256`, appelle `GpxCheckpoint.advance(..., prefixSha256)` et `SessionStore.updateCheckpoint(..., prefixSha256)`. En revanche, les sources `SessionStore`, `SessionJournal`, `GpxCheckpoint` et `RecoveryRegistry` sur le même `main` observé sont encore les versions antérieures à l'introduction du checkpoint SHA :

- `SessionStore` ne déclare qu'un `updateCheckpoint` avec longueur, sans overload SHA et sans `updateCheckpointInternal` ;
- `SessionJournal` persiste le format 5, sans empreinte ni marqueur d'intégrité ;
- `GpxCheckpoint.Snapshot` ne transporte que le nom et la longueur ;
- `RecoveryRegistry.advanceCheckpoint` et `removeSegment` ne comparent pas une empreinte.

Les deux scripts SHA appelés par le workflow observé (`verify_checkpoint_sha256.py` et `verify_gpx_digest_performance.py`) n'étaient pas présents dans le `main` consulté. Le workflow n'exécutait pas de contrôle d'alignement avant le contrôle historique du checkpoint.

Sources observées :

- https://raw.githubusercontent.com/Xantia500/GPS-Test/main/app/src/main/java/com/example/gpstest/TrackingService.java
- https://raw.githubusercontent.com/Xantia500/GPS-Test/main/app/src/main/java/com/example/gpstest/SessionStore.java
- https://raw.githubusercontent.com/Xantia500/GPS-Test/main/app/src/main/java/com/example/gpstest/SessionJournal.java
- https://raw.githubusercontent.com/Xantia500/GPS-Test/main/app/src/main/java/com/example/gpstest/GpxCheckpoint.java
- https://raw.githubusercontent.com/Xantia500/GPS-Test/main/app/src/main/java/com/example/gpstest/RecoveryRegistry.java
- https://raw.githubusercontent.com/Xantia500/GPS-Test/main/tools/verify_gpx_checkpoint.py
- https://raw.githubusercontent.com/Xantia500/GPS-Test/main/.github/workflows/android-build.yml

## Pourquoi les micro-correctifs ont échoué

Les deux micro-correctifs précédents ne remplaçaient que `tools/verify_gpx_checkpoint.py`. Ils pouvaient améliorer le diagnostic de déclaration/mise en forme, mais ils ne créaient pas l'API absente dans `SessionStore`, ne migraient pas le journal au format 6, et ne propageaient pas le SHA dans le modèle de checkpoint et le registre de récupération.

La correction n'est donc pas de rendre la recherche plus permissive. Elle consiste à appliquer un ensemble de sources cohérent.

## Contrat R4.26 attendu

Ordre de durabilité : `writer.flush()` → `FileDescriptor.sync()` → lecture de la longueur réelle du fichier → snapshot SHA-256 du préfixe exact → progression monotone de `GpxCheckpoint` → mise en file de la mise à jour `SessionStore`.

Le `SessionStore` doit exposer un overload SHA qui valide le digest, et une méthode interne capable de mettre à jour le journal courant ou l'entrée de registre correspondant à un ancien segment. `SessionJournal` format 6 doit garder l'état de checkpoint explicite : `NONE`, `SHA256` ou `LEGACY_UNATTESTED`. Le registre doit conserver la même empreinte et l'exiger lors d'un acquittement d'un segment attesté.

## Contrôle précoce ajouté

`tools/verify_gpx_checkpoint_source_alignment.py` s'exécute désormais avant `verify_gpx_checkpoint.py`. Il contrôle conjointement les sources de production, les modèles, les diagnostics, les tests, les outils et l'ordre du workflow. Il échoue explicitement si une source pré-SHA est mélangée avec les appels SHA récents.

`verify_gpx_checkpoint.py` utilise un extracteur de déclarations regex tolérant aux retours à la ligne, vérifie l'unicité de la déclaration, et signale clairement un `SessionStore` antérieur au contrat SHA. Il contrôle toujours l'ordre flush/sync/longueur/hash/journal ; le contrôle n'est pas neutralisé.

## Règle de correction

Appliquer l'overlay cumulatif R4.23 → R4.26 en entier à la racine du dépôt, ou remplacer le dépôt par le projet complet R4.26. Ne pas appliquer uniquement le vérificateur, ne pas mélanger le micro-correctif `METHOD-RESOLVER`, et ne pas retirer l'étape SHA du workflow.

La validation Android reste celle de GitHub Actions après commit. Les tests JVM et gardes statiques locaux ne remplacent pas la compilation Android, Lint ou les tests réels.
