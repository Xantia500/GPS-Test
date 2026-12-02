# R4.26 — complément d'intégration de l'audit d'intégrité GPX pour la branche main

Date de vérification : 2 décembre 2026.

## Diagnostic

Le workflow `android-build.yml` appelle `tools/verify_recovery_integrity_audit.py`. Ce vérificateur lit `IntegrityAuditExporter.java`, puis contrôle l'intégration de l'audit dans `RecoveryManagementActivity`, le bouton XML, les chaînes et le chemin FileProvider cache.

La branche publique `main` examinée au 2 décembre contient le modèle et le lecteur `RecoveryIntegrityAudit`, ainsi que le test correspondant, mais ne contient pas `IntegrityAuditExporter.java`. L'activité n'appelle pas encore l'audit, le layout ne contient pas `btnIntegrityAudit`, les chaînes `integrity_audit_*` sont absentes, et `file_paths.xml` ne déclare pas `cache/integrity-audit/`. Le script échouait donc dès son initialisation avec `FileNotFoundError` et, après le simple ajout de l'exporteur, aurait rencontré les autres contrats UI manquants.

Le ZIP cumulatif SHA précédent était calculé par différence depuis le projet complet R4.23. Il n'incluait pas des fichiers déjà présents dans cette base R4.23 mais absents de la branche distante réellement ciblée. Le présent paquet comble explicitement cet écart de base.

## Contenu

Le correctif cumulatif comprend les 67 chemins du réalignement précédent, plus les éléments d'intégration R4.23 absents de `main` :

- `IntegrityAuditExporter.java` ;
- `RecoveryManagementActivity.java` avec le bouton, l'audit en lecture seule et l'action de partage ;
- `activity_recovery_management.xml` avec `btnIntegrityAudit` ;
- `strings.xml` avec les chaînes `integrity_audit_*` ;
- `file_paths.xml` avec le seul nouveau `cache-path` dédié `integrity-audit/` ;
- `verify_recovery_integrity_audit.py` renforcé par un précontrôle explicite de tous les fichiers requis.

Le manifeste Android conserve le FileProvider existant (`${applicationId}.files`). La dépendance AndroidX Core est déjà déclarée dans `app/build.gradle`.

## Intégration

1. Sauvegarder le commit `main` actuel.
2. Extraire ce ZIP directement à la racine du dépôt. Les entrées commencent par `app/`, `tools/` ou `docs/` ; ne pas créer un dossier `GPS-Test/GPS-Test`.
3. Autoriser les remplacements des fichiers présents.
4. Committer tous les fichiers de ce paquet dans un seul commit.
5. Relancer `python3 tools/verify_recovery_integrity_audit.py`, puis le workflow complet.

Le paquet est conçu pour pouvoir être réappliqué après l'ancien correctif cumulatif : les remplacements sont idempotents. Il peut aussi être appliqué directement à `main` et contient les 67 chemins de l'ancien réalignement.

## Validation locale

- `verify_recovery_integrity_audit.py` : 31/31.
- `bash tools/run_jvm_tests.sh` : 72 suites / 2 832 assertions / 0 échec.
- `python3 -m py_compile tools/*.py` : réussi.
- 34 vérificateurs statiques : 34/34.
- Test négatif : suppression temporaire de `IntegrityAuditExporter.java` ; le précontrôle termine avec un message contrôlé et la liste du fichier manquant, sans traceback.
- Extraction et contrôle CRC des ZIP : réussis.

Aucune compilation Android, Gradle, émulateur, ADB ou validation sur appareil n'a été exécutée ici.
