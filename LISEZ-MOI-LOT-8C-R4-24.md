# LOT 8C-R4.24 — fichiers à remplacer (MAJ35)

1. Faire une sauvegarde du dépôt correspondant au projet complet R4.23 / MAJ34.
2. Extraire cette archive à la racine du checkout existant, sans créer de dossier `GPS-Test/GPS-Test` supplémentaire.
3. Vérifier la présence de `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ35.md` et `tools/verify_checkpoint_sha256.py`.
4. Committer les fichiers sur la branche de travail puis lancer GitHub Actions.
5. Contrôler les étapes `JVM regression tests`, `Assemble debug APK`, `Run Android Lint` et `GPX XSD validation` sur le commit exact.

Le correctif minimal est additif : **7 fichiers ajoutés, 19 modifiés, aucune suppression** (3 nouveaux fichiers de code/outillage, 4 documents de livraison parmi les ajouts ; 18 autres fichiers de code/tests/outils/workflow et le README sont modifiés). Il a été reconstruit sur une copie de la base R4.23 ; le résultat correspond exactement au projet complet R4.24 livré.

## Ce que change R4.24

Le journal de session passe au format 6 et stocke une empreinte SHA-256 du préfixe GPX uniquement après `flush()` et `FileDescriptor.sync()` réussis, avec le marqueur `checkpointIntegrity=NONE|SHA256|LEGACY_UNATTESTED`. Le format 6 refuse notamment l'effacement isolé du hash marqué SHA256 et les états longueur/hash/marqueur incohérents. Les journaux formats 1 à 5 restent lisibles sans empreinte historique fabriquée ; leurs offsets positifs deviennent `LEGACY_UNATTESTED`. Avant récupération, le préfixe copié est haché et comparé à l'ancre persistée ; une divergence bloque la récupération et ne modifie jamais la source.

SHA-256 est une ancre d'intégrité non clé, pas une signature/MAC. Le marqueur v6 protège contre l'effacement isolé du hash ; une réécriture coordonnée du format et des métadonnées par un acteur pouvant modifier le journal privé n'est pas couverte. La validation Android, le profilage OEM du provider de digest et les tests de panne réelle restent à faire.

**Important :** l'assistant n'a exécuté aucun Gradle, `assembleDebug` ou `lintDebug`. La compilation et Android Lint R4.24 sont à confirmer par GitHub Actions.
