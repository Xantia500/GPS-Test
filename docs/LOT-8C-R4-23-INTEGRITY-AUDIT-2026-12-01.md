# LOT 8C-R4.23 — audit croisé d'intégrité et rapport expurgé

**Date :** 1er décembre 2026  
**Référence :** MAJ34  
**Base immédiate :** R4.22 / MAJ33, projet complet SHA-256 `8b9cc9139598fb08acd98f66746bfae3b8c7256799db3ba22b5d6ad2aaae9d0d` (compilation Android confirmée par l'utilisateur).

## Objectif

Donner une vue cohérente, non destructive et partageable de l'état des quatre stores de récupération et des fichiers locaux associés, sans effectuer de réparation ou d'acquittement automatique.

## Architecture livrée

- `RecoveryIntegrityAudit` : modèle Java indépendant d'Android, résultats classés INFO/WARNING/ERROR, relations entre journal courant, registre récupération, publications SAF et rétention.
- `RecoveryIntegrityAuditReader` : lecture brute bornée des fichiers de stores et inspection de métadonnées de fichiers GPX sous confinement canonique ; pas d'`AtomicFile.openRead()` ni mutation/restauration. `.bak` est préféré comme dernier état engagé quand présent ; `.new`/`.bak` est signalé.
- `IntegrityAuditExporter` : rapport expurgé dans `cache/integrity-audit`, fichier temporaire, flush + `FileDescriptor.sync()`, renommage final et partage via FileProvider. Élagage limité à cinq anciens rapports du seul dossier dédié.
- `RecoveryManagementActivity` : audit sur worker I/O, affichage dans une fenêtre défilante et partage `ACTION_SEND` avec ClipData et permission de lecture.
- `file_paths.xml` : cache-path limité au sous-dossier `integrity-audit/`.

## Vérifications

L'audit identifie notamment : stores illisibles/manquants/en cours de transaction ; journal courant non indexé ; divergences de checkpoint ; source absente, hors racine ou trop courte ; checkpoint au-delà de l'EOF ; clés de segment ou sources dupliquées ; publication sans entrée de récupération ; copies locales absentes, non régulières, non lisibles ou de longueur divergente ; doublons de copies et conflit publication/rétention. L'état d'index plus récent que le journal est informatif (fenêtre possible entre commits) tandis que le journal plus récent que l'index est une incohérence plus grave.

## Confidentialité

Le rapport exporté n'inclut ni nom de trace, ni chemin, ni ID de session, ni URI SAF, ni coordonnée, ni contenu GPX. Il utilise des étiquettes séquentielles éphémères (`R1`, `R2`…) attribuées en mémoire et ne publie que des longueurs, statuts, compteurs, codes et horodatage de capture. Le partage est fourni en lecture seule par URI FileProvider.

## Résultats

- **67 suites JVM / 2 695 assertions / 0 échec**.
- **29/29** scripts `tools/verify_*.py` exécutés individuellement avec succès.
- Nouveau `verify_recovery_integrity_audit.py` : **31/31 contrôles**.
- `python3 -m py_compile tools/*.py` : OK.
- XML : 23 valides ; Java Android audité : 107 ; analyse cartographique : 131 fichiers sans moteur raster ; UI/accessibilité : 113 contrôles.
- Workflow YAML analysé : jobs `android` et `gpx-xsd` présents.

## Limites explicites

- L'offset de checkpoint n'est pas accompagné d'une ancre SHA-256 historique du préfixe source. La longueur présente peut être vérifiée, mais l'identité des octets depuis le checkpoint ne peut pas être prouvée rétroactivement.
- Les documents SAF ne sont pas rouverts en direct ; les hashes de publication décrivent la dernière relecture réussie.
- Les stores sont lus successivement, pas sous une transaction globale ; une écriture concurrente peut rendre le rapport transitoirement incohérent.
- `FileDescriptor.sync()` ne certifie pas une panne électrique ; aucun essai force-stop, appareil, ADB, émulateur, SAF réel, Gradle ou Android Lint n'a été exécuté par l'assistant.
- L'audit ne répare, n'acquitte, ne publie et ne supprime aucun état.

## Validation attendue

L'utilisateur a confirmé la compilation Android R4.22. R4.23 attend la validation GitHub Actions du commit candidat : `JVM regression tests`, `Assemble debug APK`, `Run Android Lint`, `GPX XSD validation`.
