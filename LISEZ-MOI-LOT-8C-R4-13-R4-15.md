# Intégration — LOT 8C-R4.13 à R4.15

**Base obligatoire :** projet complet R4.11/R4.12 MAJ25, dont la compilation GitHub a été confirmée par l'utilisateur.

## Installation du correctif

1. Sauvegarder le dépôt local avant remplacement.
2. Décompresser `GPS-Test-LOT-8C-R4-13-R4-15-CORRECTIF-FICHIERS-A-REMPLACER-2026-11-30.zip` à la racine du dépôt `GPS-Test/`.
3. Accepter les remplacements en conservant les chemins relatifs.
4. Vérifier `git status` et examiner les modifications des layouts, du manifeste et des règles `res/xml/backup_rules.xml` / `data_extraction_rules.xml`.
5. Pousser le lot et laisser GitHub Actions exécuter les contrôles, la compilation APK et Android Lint.

Le ZIP projet complet est autonome, mais il n'est pas nécessaire de le superposer au correctif : choisir l'une ou l'autre méthode, jamais les deux.

## Changement de confidentialité important

Cette candidate désactive Auto Backup et exclut tous les domaines privés de l'application des règles Cloud, D2D et cross-platform. Les préférences, registres de récupération, fichiers app-specific et cartes locales ne sont pas restaurés automatiquement. Les documents GPX/CSV publiés via un fournisseur SAF externe ne sont pas contrôlés par ces règles et suivent la politique propre du fournisseur. L'export explicite demeure le moyen de transfert. Vérifier que ce compromis correspond à la politique produit souhaitée avant une publication publique.

## Vérifications préparatoires déjà effectuées

- 60 suites JVM / 1 939 assertions / 0 échec ;
- 22 scripts `tools/verify_*.py` exécutés individuellement avec succès ;
- Android statique : 23 XML / 100 Java ;
- cartographie vectorielle locale : 124 fichiers ;
- UI : 112 contrôles ; sauvegarde : 19 contrôles ; géométrie : 15 contrôles.

Ces contrôles locaux ne remplacent ni `:app:assembleDebug` ni `:app:lintDebug`. L'assistant n'a exécuté aucune compilation Android ni tâche Gradle.

## Après GitHub

Transmettre le résultat `JVM regression tests`, `Assemble debug APK`, `Run Android Lint` et le détail des éventuels avertissements. Les tests TalkBack, petits/grands écrans, sauvegarde/transfert, changement de thème en suivi et profilage cartographique restent à faire sur appareils réels.
