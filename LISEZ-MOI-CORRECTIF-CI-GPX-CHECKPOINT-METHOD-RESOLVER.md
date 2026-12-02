# Correctif CI — résolution de `updateCheckpointInternal`

## Symptôme

Après la correction de la signature `queueSegmentCheckpoint(segment, length, prefixSha256)`, GitHub Actions signale :

```text
ERREUR : méthode absente : private static boolean updateCheckpointInternal(
```

Le vérificateur appelait `method_body()` avec une chaîne littérale. Cette recherche dépendait de l'espacement exact entre les mots-clés, le nom de méthode et la parenthèse ouvrante. Un retour à la ligne ou un espacement différent dans la déclaration Java pouvait donc produire un faux négatif, même si la méthode et son corps étaient présents.

## Correction

`tools/verify_gpx_checkpoint.py` utilise maintenant une recherche regex de la déclaration :

- `private`, `static` et `boolean` sont reconnus avec un espacement variable ;
- les retours à la ligne entre le nom et `(` sont acceptés ;
- le corps Java est ensuite extrait par le parseur d'accolades existant, qui ignore chaînes et commentaires ;
- tous les contrôles du corps restent inchangés : identité session/génération/fichier, monotonie de l'offset, mise à jour du registre, snapshot détaché et ancre SHA-256.

Ce changement ne supprime aucun invariant et ne modifie aucun fichier Java de production.

## Contenu

- `GPS-Test/tools/verify_gpx_checkpoint.py`
- `GPS-Test/LISEZ-MOI-CORRECTIF-CI-GPX-CHECKPOINT-METHOD-RESOLVER.md`

## Vérifications locales sur l'archive projet R4.26 fournie

- `python3 tools/verify_gpx_checkpoint.py` : réussi.
- `python3 tools/verify_checkpoint_sha256.py` : 42 contrôles réussis.
- `python3 -m py_compile tools/verify_gpx_checkpoint.py` : réussi.
- Test de fixture avec retour à la ligne entre le nom `updateCheckpointInternal` et la parenthèse : réussi.
- `bash tools/run_jvm_tests.sh` : 72 suites / 2 832 assertions / 0 échec.

Aucune compilation Android, Gradle ou modification du dépôt distant n'a été effectuée.

## Application

Extraire l'archive en fusionnant le dossier `GPS-Test/` à la racine du dépôt. Remplacer uniquement `tools/verify_gpx_checkpoint.py`, puis relancer le workflow.
