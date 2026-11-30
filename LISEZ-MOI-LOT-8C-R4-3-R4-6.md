# GPS-Test — LOT 8C-R4.3 à R4.6

## Intégration du correctif

1. Faire une sauvegarde ou un commit de la base R4.2 validée.
2. Décompresser `GPS-Test-LOT-8C-R4-3-R4-6-CORRECTIF-FICHIERS-A-REMPLACER-2026-11-30.zip` directement à la racine du dépôt local `GPS-Test/`.
3. Accepter les remplacements de fichiers.
4. Vérifier le diff Git avant commit : seules les sources, tests, outils, workflow et documents du lot doivent être ajoutés/modifiés.
5. Pousser sur la branche de travail habituelle et laisser GitHub Actions exécuter la CI.

Le correctif est construit à partir du projet complet R4.2. Il ne doit pas être appliqué à une base antérieure R4.1 ni à un arbre dont les modifications locales diffèrent de R4.2 sans comparer le diff.

## Vérifications locales déjà exécutées pendant la préparation

- 57 suites JVM / 1 862 assertions / 0 échec.
- Audit Android statique : 18 XML / 98 Java.
- Audit cartographique : 117 fichiers.
- Contrats GPX/récupération et snapshots/cycle de vie : tous réussis.

## Validation restant à effectuer par l'utilisateur

La compilation Android et Android Lint ne sont pas déclarés validés pour R4.3–R4.6. Les lancer exclusivement dans GitHub Actions :

- `JVM regression tests` ;
- `Assemble debug APK` ;
- `Run Android Lint`.

En cas d'échec, transmettre le journal complet et le rapport Lint HTML/TXT/SARIF si disponible. Ne pas masquer des erreurs Lint avec un baseline avant examen du rapport.

## Interdiction de régression

- Ne pas fusionner GGA, GSA et `GnssStatus` Android.
- Ne pas assimiler satellites annoncés par GGA et satellites utilisés par Android.
- Ne pas déduire une latence chipset depuis les intervalles ou durées de callback de l'application.
- Ne pas ajouter de `WAKE_LOCK` ou de permission pour « corriger » les observations.
- Ne pas modifier les seuils GNSS, la politique des fixes 2D/3D ou le rejet `(0,0)` sans décision explicite.

Voir `docs/LOT-8C-R4-3-A-4-6-COHERENCE-GNSS-2026-11-30.md` et le dossier MAJ19.
