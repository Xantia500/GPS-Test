# GPS-Test — LOT 8C-R4.11 / R4.12

Date : 30 novembre 2026  
Base à utiliser : `GPS-Test-LOT-8C-R4-7-R4-10-PROJET-COMPLET-2026-11-30.zip` (SHA-256 `d052dfb4834e632614d572a2354cf07f7d91d27c8895411b8412519cb42da691`).

## Intégration du correctif

1. Conserver une copie de sauvegarde du projet R4.7–R4.10 validé.
2. Décompresser `GPS-Test-LOT-8C-R4-11-R4-12-CORRECTIF-FICHIERS-A-REMPLACER-2026-11-30.zip` à la racine du dépôt `GPS-Test/`.
3. Accepter les remplacements. Le correctif ne supprime aucun fichier.
4. Commit/pousser dans la branche habituelle et laisser GitHub Actions exécuter le workflow.

Le ZIP projet complet est autonome et inclut les mêmes changements. Ne pas appliquer le correctif sur une base autre que R4.7–R4.10 sans comparaison préalable.

## Contenu

- **R4.11 :** aucun appel de notification synchrone depuis le callback de mesures GNSS brutes ; rafraîchissement coalescé sur le Handler principal, y compris après exception.
- **R4.12 :** fraîcheur satellite visible dans le panneau principal et le HUD compact ; conservation des dernières valeurs comme historique ; âge monotone de la dernière position valide ; suppression de l'alpha qui atténuait les coordonnées ; tokens de texte sémantiques et contrôle de contraste clair/sombre.
- Trois gardes statiques sont branchées dans `.github/workflows/android-build.yml`.
- Dossier autonome de reprise MAJ22 et rapport d'audit MAJ21 inclus dans `docs/`.

## Contrôles locaux effectués

- 60 suites JVM / 1 936 assertions / 0 échec.
- Android statique : 18 XML / 100 sources Java.
- Cartographie : 119 fichiers ; architecture vectorielle hors ligne intacte.
- Nouveaux contrôles UI dispatch, fraîcheur satellites et contraste : réussis.
- Snapshots satellites, cycle de vie, pipeline R4.7–R4.10 : réussis.
- Huit scripts `verify_gpx_*.py` : réussis.

Les ratios de contraste calculés sur `gps_bg` et `gps_card` pour warning/error/success sont tous supérieurs à 4,5:1 dans les palettes claire et sombre. Cette vérification ciblée ne remplace pas un audit visuel complet de toutes les surfaces.

## Validation restant à faire par l'utilisateur

L'assistant n'a exécuté aucun Gradle ni compilation Android. Après intégration, vérifier dans GitHub Actions :

1. JVM regression tests ;
2. contrôles statiques ;
3. Assemble debug APK ;
4. Run Android Lint.

Les essais sur appareils (erreur fournisseur GNSS, callbacks tardifs, silence satellites, accessibilité, TalkBack, police agrandie, thème clair/sombre) restent ultérieurs.

La politique Android Auto Backup des GPX/CSV demeure volontairement inchangée et doit faire l'objet d'une décision distincte.

Voir `docs/LOT-8C-R4-11-R4-12-CORRECTIF-THREAD-UI-FRAICHEUR-IHM-2026-11-30.md` et `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-11-30-MAJ22.md`.
