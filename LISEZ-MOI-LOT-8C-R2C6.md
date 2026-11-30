# GPS-Test — Correctif LOT 8C-R2C.6

Cette archive contient les fichiers à ajouter/remplacer pour la vérification manuelle des copies GPX récupérées.

1. Décompresser le ZIP à la racine du dépôt local `GPS-Test/`.
2. Accepter les remplacements en conservant les chemins relatifs.
3. Vérifier les changements dans `GpxRecoveryVerifier.java`, `SafRecoveryAccess.java`, `RecoveryManagementActivity.java`, les ressources, le test JVM et le workflow.
4. Pousser le lot dans le dépôt GitHub et laisser le workflow normal s'exécuter.
5. Transmettre le run/SHA et les rapports complets si une étape échoue.

Le lot ajoute, pour chaque copie récupérée, un bouton **VÉRIFIER MAINTENANT**. Il recalcule en flux le SHA-256 local et relit le document SAF en lecture seule. La permission SAF en lecture seule est distinguée d'une permission lecture/écriture complète.

**Sécurité :** aucune écriture, création, suppression, modification de registre ou purge. Les erreurs et divergences n'entraînent aucune réparation automatique.

**Tests de préparation :** 52 suites JVM / 1 780 assertions / 0 échec ; audits statiques passés. La compilation Android et Android Lint de R2C.6 doivent être exécutés par l'utilisateur via GitHub Actions. L'assistant ne lance aucune tâche Gradle/Android.

Documentation : `docs/LOT-8C-R2C6-VERIFICATION-CONTENU-RECUPERE-2026-11-30.md` et `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-11-30-MAJ16.md`.
