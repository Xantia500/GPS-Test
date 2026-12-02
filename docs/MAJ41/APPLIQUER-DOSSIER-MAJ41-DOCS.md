# Patch documentaire MAJ41 — GPS-Test R4.27

Base attendue : archive/projet R4.27 fournie dans cette conversation, SHA-256 `8c6b61fcf127f449e6bbf60d942153988eeddb07f4a0975c96a4cc9bf36fc4e9`.

Ce patch ne modifie aucun fichier Java/XML/Gradle/workflow. Il ajoute le dossier de reprise MAJ41, le rapport d'audit, le harnais de reproduction du défaut de commit cartographique, ses résultats et les logs de validation locale.

Décompresser à la racine du dépôt en acceptant les nouveaux fichiers sous `docs/MAJ41/` et remplacer/ajouter `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-02-MAJ41.md`.

La reproduction est un harnais d'audit, pas une classe de production et ne doit pas être incluse dans l'APK. Aucun correctif logiciel de MAJ41 n'est fourni ; le défaut MAJ41-001 est documenté et doit faire l'objet du prochain lot de code.
