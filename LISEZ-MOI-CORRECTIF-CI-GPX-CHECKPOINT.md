# Correctif CI — Verify durable GPX checkpoint contract

## Symptôme corrigé

Le job GitHub Actions utilise une ancienne version de `tools/verify_gpx_checkpoint.py` qui cherche la signature à deux paramètres :

`queueSegmentCheckpoint(final RecordingSegment segment, final long length)`

Le contrat actuel de R4.26 est à trois paramètres :

`queueSegmentCheckpoint(final RecordingSegment segment, final long length, final String prefixSha256)`

L'empreinte SHA-256 est transmise avec la longueur durable au registre de session. Le code de production `TrackingService.java` n'est pas modifié par ce correctif.

## Application

L'archive contient un dossier de premier niveau `GPS-Test/`.

- Si tu te trouves dans le dossier parent qui contient ton dépôt `GPS-Test`, extrais l'archive à cet endroit en fusionnant/remplaçant les fichiers.
- Si ton terminal est déjà à la racine du dépôt, copie le contenu de `GPS-Test/` dans ton dépôt, de façon à remplacer directement `tools/verify_gpx_checkpoint.py` (sans créer un sous-dossier `GPS-Test/GPS-Test`).

Vérifie ensuite que le fichier remplacé est bien celui exécuté par `.github/workflows/android-build.yml`, puis relance GitHub Actions.

## Contrôles effectués sur cette version du vérificateur

- Détection de méthode résistante aux changements d'espacement et de retour à la ligne.
- Vérification explicite des trois paramètres (`segment`, `length`, `prefixSha256`).
- Vérification de l'ordre `flush → FileDescriptor.sync → longueur → SHA-256 → avancement → journal`.
- Vérification de la transmission conjointe de la longueur et de l'empreinte.

Validation locale sur l'archive R4.26 :

- `python3 tools/verify_gpx_checkpoint.py` : réussi.
- `python3 -m py_compile tools/verify_gpx_checkpoint.py` : réussi.
- `bash tools/run_jvm_tests.sh` : 72 suites / 2 832 assertions / 0 échec.

Aucune compilation Android n'a été exécutée.
