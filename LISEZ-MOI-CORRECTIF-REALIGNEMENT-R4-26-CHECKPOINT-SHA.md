# Correctif de réalignement du checkpoint SHA-256 — R4.26

## Cause racine confirmée

Le dépôt `main` consulté le 2 décembre 2026 contenait un ensemble hybride :

- `TrackingService.java` appelait déjà les API checkpoint avec `prefixSha256`.
- `SessionStore.java` était encore antérieur à R4.24 et ne déclarait pas `updateCheckpointInternal` ni les overloads SHA.
- `SessionJournal.java` restait au format 5.
- `GpxCheckpoint.java` n'avait que l'API sans empreinte.
- `RecoveryRegistry.java` ne transportait pas l'empreinte.
- `GpxPrefixDigestOutputStream.java`, `GpxDigestPerformanceSnapshot.java` et les deux scripts de vérification référencés par le workflow étaient absents.

L'échec du contrôle était donc légitime. Les correctifs limités au vérificateur ne pouvaient pas réparer un code de production incomplet.

## Portée de ce paquet

Ce paquet réaligne les 59 fichiers ajoutés/modifiés entre le projet complet R4.23 et le projet complet R4.26, puis ajoute un contrôle précoce de cohérence du jeu de sources. Les fichiers sont copiés exactement depuis l'archive projet complet R4.26, sauf le vérificateur checkpoint et le workflow, renforcés pour diagnostiquer explicitement les mélanges de versions. Aucun fichier n'est supprimé.

## Application

1. Faire une copie de sauvegarde du dépôt GitHub actuel.
2. Extraire le ZIP en fusionnant son dossier `GPS-Test/` à la racine du dépôt.
3. Vérifier que les fichiers se trouvent bien sous `app/src/main/java/...`, `tools/`, `tests/` et `.github/workflows/` — sans niveau de dossier supplémentaire.
4. Ne pas appliquer en plus les anciens micro-correctifs `METHOD-RESOLVER` ou `CI-GPX-CHECKPOINT` : ce paquet les remplace.
5. Relancer le workflow complet.

## Contrôles supplémentaires

Le nouveau `tools/verify_gpx_checkpoint_source_alignment.py` est exécuté avant `verify_gpx_checkpoint.py`. Il refuse explicitement un `SessionStore` pré-SHA, un journal format 5, un `GpxCheckpoint` sans hash, un registre sans hash, des classes SHA absentes, ou des outils/tests manquants. Il ne neutralise pas les contrôles historiques.

## Base de preuve et limites

Le paquet a été construit depuis le projet complet R4.26 présent dans la conversation. La validation locale porte sur cette copie cohérente : tests JVM, vérificateurs statiques et analyse YAML. L'assistant n'a pas accès au checkout de l'exécution GitHub qui a échoué et n'a pas modifié le dépôt distant. Après application, GitHub Actions reste la validation de référence pour le commit réellement poussé.


## Correctif cumulatif — 2 décembre 2026

Les essais GitHub successifs ont démontré que corriger uniquement la recherche de signatures dans `verify_gpx_checkpoint.py` ne suffisait pas : le `main` observé combinait des appels récents et des classes/stores antérieurs. Utiliser le paquet de synchronisation cumulatif R4.23 → R4.26, qui comprend le sous-système SHA complet et `tools/verify_gpx_checkpoint_source_alignment.py`. Les deux micro-correctifs `CI-GPX-CHECKPOINT` et `METHOD-RESOLVER` sont remplacés et ne doivent pas être appliqués séparément.

Résultats locaux : 72 suites / 2 832 assertions ; 34 vérificateurs statiques réussis ; garde d'alignement 32/32 ; SHA 42/42 ; performance digest 24/24. Aucun build Android n'a été exécuté ici.
