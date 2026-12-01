# GPS-Test — LOT 8C-R4.17 / MAJ30

Cette livraison dérive de l'archive complète MAJ29 fournie. Elle corrige la vérité temporelle des points GPX et la validité des altitudes GNSS.

## Fichiers à remplacer

Utiliser l'archive `GPS-Test-LOT-8C-R4-17-FICHIERS-A-REMPLACER-2026-12-01.zip` à la racine du dépôt. Elle contient les fichiers de code, tests, gardes, workflow et documentation modifiés ou ajoutés.

## Corrections

- Une heure `Location.getTime()` absente/non positive n'est plus remplacée par l'heure courante pour les timestamps des points GPX.
- Les points sans ancre UTC restent sans `<time>` ; la première heure civile réelle peut ancrer les points ultérieurs.
- Une politique unique d'altitude impose présence, valeur finie, bornes inclusives ±10 000 m et absence d'un GSA 2D récent.
- Les snapshots ne peuvent pas annoncer une altitude invalide comme mesure verticale courante.

## Vérifications locales

- 62 suites JVM / 1 979 assertions / 0 échec.
- 25 scripts `tools/verify_*.py` réussis individuellement.
- Audit Android : 23 XML / 102 sources Java.
- Audit cartographique : 126 fichiers, aucun moteur/provider raster.
- Python `py_compile` et YAML du workflow : réussis.

## Validation restant à faire

La compilation Android (`:app:assembleDebug`) et Android Lint (`:app:lintDebug`) n'ont pas été lancés par l'assistant. Les exécuter via GitHub Actions sur le commit exact après intégration. La validation GNSS sur appareil/OEM reste distincte.

## Base et empreinte

Archive MAJ29 reçue : SHA-256 `84e7901eee3eefd3efa78627f808ead77ed949c078df875d83c7e56ab505d605`.
Le ZIP source ne contient pas `.git` ; aucun SHA de commit GitHub n'est revendiqué.
