# Correctif R4.26 — intégration de l'audit d'intégrité GPX manquante sur main

## Pourquoi ce paquet est nécessaire

Le workflow exécute `tools/verify_recovery_integrity_audit.py`. Le vérificateur doit lire `IntegrityAuditExporter.java`, puis contrôler l'intégration UI, les chaînes et le chemin FileProvider. La branche `main` examinée au 2 décembre 2026 contient le modèle et le lecteur d'audit, mais ne contient pas l'exporteur et ne comporte pas encore l'intégration UI correspondante. Le correctif cumulatif SHA précédent était calculé depuis le projet complet R4.23 ; il supposait donc que les éléments inchangés depuis R4.23 existaient déjà sur la branche cible.

Ce paquet comble précisément ce delta de base manquant. Il ne neutralise aucun contrôle et ne modifie aucun comportement du checkpoint SHA-256.

## Fichiers à intégrer

- `app/src/main/java/com/example/gpstest/IntegrityAuditExporter.java` — export expurgé via cache FileProvider dédié, sync avant partage.
- `app/src/main/java/com/example/gpstest/RecoveryManagementActivity.java` — intégration du bouton, de l'audit en lecture seule et du partage du rapport.
- `app/src/main/res/layout/activity_recovery_management.xml` — bouton `btnIntegrityAudit`.
- `app/src/main/res/values/strings.xml` — chaînes localisées de l'audit.
- `app/src/main/res/xml/file_paths.xml` — ajout du seul sous-chemin cache `integrity-audit/` pour le rapport expurgé ; le provider et son autorité existent déjà dans le manifeste de la branche examinée.
- `tools/verify_recovery_integrity_audit.py` — précontrôle explicite des dépendances afin d'éviter un traceback `FileNotFoundError` opaque si un fichier requis manque à l'avenir.

## Procédure

1. Vérifier que le correctif cumulatif R4.26 checkpoint SHA a déjà été appliqué au dépôt. Ce paquet complète cette intégration ; il ne le remplace pas.
2. Extraire ce ZIP directement à la racine du dépôt (`app/`, `tools/`). Autoriser le remplacement des fichiers existants.
3. Vérifier que `IntegrityAuditExporter.java` existe à l'emplacement attendu.
4. Committer le complément dans le même dépôt.
5. Relancer `python3 tools/verify_recovery_integrity_audit.py`, puis le workflow GitHub Actions complet.

Ne pas créer un dossier `GPS-Test/GPS-Test` imbriqué.

## Validation effectuée dans la copie complète R4.26

- `verify_recovery_integrity_audit.py` : 31/31.
- `bash tools/run_jvm_tests.sh` : 72 suites / 2 832 assertions / 0 échec.
- `python3 -m py_compile tools/*.py` : réussi.
- Test négatif de précontrôle : retrait temporaire d'`IntegrityAuditExporter.java` ; le vérificateur s'arrête avec un message explicite listant les fichiers manquants, sans traceback.

Aucune compilation Android, Gradle, émulateur ou appareil n'a été exécuté ici.
