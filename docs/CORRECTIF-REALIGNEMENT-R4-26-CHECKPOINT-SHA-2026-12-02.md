# Correctif R4.26 — réalignement du sous-système de checkpoint durable

## Symptôme

GitHub Actions échouait dans `tools/verify_gpx_checkpoint.py` avec :

```text
ERREUR : méthode absente : private static boolean updateCheckpointInternal(...)
```

La cause n'était pas un problème de retours à la ligne : le `SessionStore.java` réellement présent sur `main` ne contenait pas cette méthode. La branche associait des appels SHA récents dans `TrackingService.java` à des modèles et stores antérieurs.

## Réalignement livré

- `SessionJournal` format 6 : longueur, `safePrefixSha256` et `checkpointIntegrity` cohérents, formats 1–5 conservés comme legacy non attesté.
- `GpxCheckpoint` : snapshot et avancement associant nom, longueur et SHA.
- `RecoveryRegistry` : propagation monotone des empreintes et retrait exigeant l'ancre attendue.
- `SessionStore` : surcharge SHA de `updateCheckpoint`, `updateCheckpointInternal`, `clearRecoverySegment` SHA-aware et mises à jour coordonnées du journal/registre.
- `GpxPrefixDigestOutputStream` : digest calculé sur les octets écrits, snapshot du préfixe synchronisé, repli borné et mesures.
- `GpxDigestPerformanceSnapshot` : modèle de diagnostics.
- Tests actualisés pour les formats, registres, snapshots et performances.
- `verify_checkpoint_sha256.py` et `verify_gpx_digest_performance.py` réintégrés, car le workflow les appelait mais les fichiers étaient absents du dépôt observé.
- Nouveau contrôle CI de cohérence de l'ensemble des sources, exécuté avant le vérificateur de checkpoint.

## Résultats locaux sur le projet complet R4.26 cohérent

Résultats exécutés sur la copie cohérente R4.26 : 72 suites JVM / 2 832 assertions / 0 échec ; 34 scripts statiques `verify_*.py` réussis individuellement ; garde d’alignement 32/32 ; SHA-256 42/42 ; digest performance 24/24 ; `verify_gpx_checkpoint.py` réussi ; `py_compile` et YAML réussis ; tous les scripts Python référencés par le workflow existent. Le contrôle négatif avec l’ancien `SessionStore` R4.23 échoue comme attendu. Le relevé détaillé est dans `GPS-Test-CORRECTIF-REALIGNEMENT-RESULTATS.txt`. Aucun Gradle, `assembleDebug`, `lintDebug`, émulateur, ADB ou appareil n'a été lancé par l'assistant.


## Addendum final — 2 décembre 2026

La branche publique `main` a été relue directement après les échecs CI répétés. Elle présente toujours l'ancien `SessionStore` (sans `updateCheckpointInternal`), `SessionJournal` format 5, `GpxCheckpoint` sans SHA et `RecoveryRegistry` sans propagation/acquittement SHA, alors que `TrackingService` appelle déjà le chemin SHA. Les scripts `verify_checkpoint_sha256.py` et `verify_gpx_digest_performance.py` référencés par cette version du workflow renvoient 404 sur le `main` consulté. Le problème est donc un mélange de sources, pas un motif regex isolé.

Le vérificateur `verify_gpx_checkpoint.py` a été consolidé : toutes ses méthodes sont résolues par déclarations regex tolérantes aux retours à la ligne et aux espaces ; une déclaration absente/ambiguë est refusée ; le cas `SessionStore` pré-SHA affiche maintenant une explication d'action explicite. Le contrôle source-alignment vérifie aussi l'ordre des étapes du workflow et l'existence de chaque script `python3 tools/*.py` référencé.

Résultats finaux sur la copie cohérente : 72 suites JVM / 2 832 assertions / 0 échec ; 34/34 scripts `verify_*.py` réussis individuellement ; `verify_gpx_checkpoint_source_alignment.py` 34/34 ; `verify_gpx_checkpoint.py` réussi ; `py_compile` réussi ; 36 scripts Python référencés par le workflow, aucun manquant ; YAML analysé avec deux jobs (`android`, `gpx-xsd`) et ordre source-alignment → checkpoint → SHA → performance confirmé. Essai négatif : le vérificateur checkpoint refuse explicitement le `SessionStore` pré-SHA et la garde d'alignement échoue sur ce jeu de sources, comme attendu.

L'overlay cumulatif final contient les fichiers ajoutés/modifiés entre R4.23 et R4.26, sans suppression, avec chemins relatifs à la racine du dépôt. Les anciens ZIP de micro-correctifs ne doivent pas être appliqués séparément. Les nouvelles archives ont été récréées et vérifiées par CRC/extraction avant livraison.
