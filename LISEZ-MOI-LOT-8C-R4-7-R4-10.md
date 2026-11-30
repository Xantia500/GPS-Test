# LOT 8C-R4.7 à R4.10 — Lisez-moi

**Base obligatoire :** projet complet R4.3–R4.6 validé par l'utilisateur via GitHub.  
**Correctif :** archive `GPS-Test-LOT-8C-R4-7-R4-10-CORRECTIF-FICHIERS-A-REMPLACER-2026-11-30.zip`.  
**Projet complet :** archive `GPS-Test-LOT-8C-R4-7-R4-10-PROJET-COMPLET-2026-11-30.zip`.

## Intégration du correctif

1. Sauvegarder le dépôt local ou créer une branche dédiée.
2. Décompresser le ZIP correctif à la racine du dépôt `GPS-Test/`.
3. Accepter les remplacements en respectant les chemins relatifs.
4. Vérifier le diff Git avant commit : le correctif ne contient aucun fichier à supprimer.
5. Pousser sur la branche habituelle et laisser GitHub Actions exécuter les contrôles.

Le ZIP projet complet est autonome. Ne pas l'extraire par-dessus un dépôt existant sans sauvegarder les modifications locales non commitées.

## Ce que contient le lot

- R4.7 : machine de qualité du fix, cause/compteur de transitions, pertes watchdog et rejet des positions hors ordre.
- R4.8 : pipeline GNSS ingress/processing, file applicative en attente bornée à 512 tâches, drainage à l'arrêt, cycle de vie des callbacks, copies et ordre monotone des batches Location bornés à 256.
- R4.9 : limites NMEA 4 096 caractères, CSV brut 65 536 caractères par ligne, tampon Expert borné à 200 lignes / 1 024 caractères / 32 Kio.
- R4.10 : diagnostics de cadence, âge à réception, attente FIFO, saturation et durées de traitement locales.
- Horodatage à l'entrée avant file : position et NMEA ne sont pas artificiellement rajeunies par le délai de traitement.

## Résultats locaux

**59 suites JVM / 1 924 assertions / 0 échec** ; audits Android statique (18 XML / 99 Java), architecture carte hors ligne (118 fichiers), snapshots/cycle de vie GNSS et huit contrats GPX/récupération : OK.

## Compilation et validation

L'assistant n'exécute aucune compilation Android/Gradle ni Android Lint. L'utilisateur doit contrôler via GitHub Actions au minimum : `JVM regression tests`, `Assemble debug APK` et `Run Android Lint`, puis transmettre le résultat complet et le rapport Lint.

Aucune validation sur téléphone, ADB, fournisseur GNSS OEM ou fournisseur SAF réel n'est revendiquée pour ce lot.

## Documentation

- `docs/LOT-8C-R4-7-A-4-10-ROBUSTESSE-GNSS-2026-11-30.md`
- `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-11-30-MAJ20.md`
