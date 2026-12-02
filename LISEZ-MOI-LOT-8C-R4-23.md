# LOT 8C-R4.23 — fichiers à remplacer

1. Fais une copie de sauvegarde du dépôt correspondant à R4.22 / MAJ33.
2. Extrais le ZIP à la racine du dépôt, en conservant exactement l'arborescence `GPS-Test/` de l'archive comme arborescence du dépôt (ne crée pas un dossier imbriqué supplémentaire). Si tu utilises l'archive « fichiers à remplacer », extrais son contenu à la racine du checkout existant.
3. Vérifie que le nouveau dossier de reprise est `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ34.md`.
4. Committe les changements sur ta branche de travail et lance GitHub Actions.
5. Contrôle les étapes `JVM regression tests`, `Assemble debug APK`, `Run Android Lint` et `GPX XSD validation`.

Le correctif minimal est additif : aucun fichier source existant n'est supprimé. Il contient les fichiers nouveaux et modifiés par rapport au projet complet R4.22.

**Important :** l'audit d'intégrité est strictement en lecture seule. Il ne répare pas les registres et ne supprime aucun GPX. Il ne certifie pas le contenu historique des préfixes sans ancre SHA-256 checkpointée et ne rouvre pas les documents SAF. L'assistant n'a exécuté ni Gradle ni compilation Android.
