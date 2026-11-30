# Intégration — LOT 8C-R4.16

Base : projet complet MAJ27, dont la compilation GitHub a été confirmée par l’utilisateur.

1. Décompresser le ZIP `CORRECTIF-FICHIERS-A-REMPLACER` à la racine du dépôt GPS-Test.
2. Accepter les remplacements en conservant la structure des chemins.
3. Vérifier `git diff --stat` puis lancer le workflow GitHub Actions habituel.
4. Contrôler particulièrement `Verify MapActivity viewport camera state retention`, `JVM regression tests`, `Assemble debug APK` et `Run Android Lint`.

Le ZIP projet complet est fourni comme archive autonome de référence. Ne pas superposer le ZIP correctif sur une autre base que MAJ27.

Le lot conserve le centre et le zoom lors des rotations et `recreate()`. Il ne restaure pas l’état après mort du processus ou force-stop. Aucun fichier GPX source, registre de récupération ou document SAF n’est modifié.

Aucune compilation Android/Gradle n’a été exécutée durant la préparation.
