# LOT 8C-R4.17 — vérité temporelle UTC et validité verticale GNSS

**Date :** 1er décembre 2026  
**MAJ :** MAJ30  
**Base immédiate :** archive projet MAJ29 fournie dans la conversation, SHA-256 `84e7901eee3eefd3efa78627f808ead77ed949c078df875d83c7e56ab505d605`.  
**Branche / dépôt :** aucune modification distante ; l'archive ne contient pas `.git`, donc aucun SHA de commit n'est revendiqué.

## 1. Objectif

Corriger deux défauts identifiés lors de l'audit MAJ29 sans modifier l'architecture Java/XML ni les invariants de capture :

1. ne pas fabriquer l'heure UTC d'un point GPX lorsque `Location.getTime()` est absent ou non positif ;
2. ne pas déclarer une altitude comme mesure verticale actuelle si le champ est absent, non fini, hors des bornes du projet ou contredit par un GSA 2D récent.

Les coordonnées horizontales, l'acceptation d'un fix 2D, la politique `(0,0)`, les seuils de qualité, la segmentation GPX et les workers ne sont pas volontairement modifiés.

## 2. Vérité temporelle des points GPX

### `TrackingService.java`

- Le service capture maintenant directement `location.getTime()` dans `fixWall`.
- `firstFixMs` n'est renseigné que lorsque cette valeur est strictement positive.
- L'époque GPX n'est établie que lorsqu'un fix est accepté et que `fixWall > 0`.
- Le repli par `System.currentTimeMillis()` a été retiré pour l'heure d'un point GNSS. `elapsedRealtime()` reste l'autorité pour la fraîcheur, les durées et le calcul des écarts entre points.
- Si les premiers fixes ne fournissent pas d'heure civile valide, ils peuvent être écrits avec leurs coordonnées et sans élément `<time>`. La première heure positive réellement fournie peut ancrer les points ultérieurs ; les points précédents ne sont pas antidatés rétroactivement.

### `FixQuality.Tracker`

- `beginEpoch()` refuse une heure civile non positive ou un temps monotone négatif et ne remplace jamais une époque déjà établie.
- `epochTimeMs()` retourne `-1` lorsque l'époque est absente, lorsque le temps monotone est antérieur à l'ancre, ou lorsque le calcul déborderait.
- `driftMs()` retourne `Long.MIN_VALUE` lorsque la dérive est inconnue, au lieu de déclarer artificiellement une dérive nulle.
- La monotonie des horodatages lorsqu'une ancre valide existe reste inchangée.

`GpxWriter.pointXml()` omet déjà `<time>` pour `timeUtcMs <= 0`. Cette capacité est maintenant explicitement testée avec le sentinelle `-1`.

**Précision de portée :** l'élément GPX `<metadata><time>` de l'en-tête de segment reste basé sur l'heure civile du début de création du segment, capturée séparément lors de son ouverture. Ce lot corrige l'heure des points `<trkpt><time>` ; il ne change pas la sémantique de la date de création du document.

## 3. Politique unique d'altitude

### Nouveau `GnssAltitudePolicy.java`

- `isValidAltitudeValue()` accepte uniquement les valeurs finies comprises entre −10 000 m et +10 000 m inclus.
- `isUsableAltitude()` exige également `Location.hasAltitude()` et refuse un `fixType == 2` provenant d'un snapshot GSA encore frais.
- Une dimension GSA inconnue ou absente (`0`) ne bloque pas une altitude Android présente et valide.

### `TrackingService.java` et `TrackingState.java`

- Le même verdict `altitudeAvailable` alimente `FixQuality`, la publication UI et le point GPX.
- `PositionSnapshot` remplace toute altitude non finie ou hors limites par `NaN` et ne peut pas conserver `hasAltitudeFix=true` dans ce cas.
- `publishAcceptedPosition()` ne remplace l'altitude conservée que si le candidat et son indicateur sont tous deux valides. Une ancienne altitude reste éventuellement visible comme valeur conservée, mais `hasAltitudeFix=false` indique qu'elle ne provient pas du fix courant.
- Les bornes d'altitude du projet restent inclusives aux deux extrémités.

## 4. Tests de non-régression ajoutés ou renforcés

- `GnssAltitudePolicyTest.java` : 15 cas, dont NaN, ±Infinity, champ absent, GSA 2D, GSA inconnu, bornes inclusives et bornes dépassées.
- `FixQualityTest.java` : absence d'ancre UTC, temps GPX inconnu, dérive inconnue, ancrage ultérieur valide, immutabilité de l'ancre et temps monotone antérieur.
- `TrackingStatePositionSnapshotTest.java` : normalisation des altitudes invalides, conservation sûre de la dernière altitude et cohérence de l'indicateur vertical.
- `AdvancedTest.java` : omission de `<time>` pour un point dont l'heure UTC est inconnue.

## 5. Résultats réellement exécutés

| Contrôle | Résultat |
|---|---:|
| `bash tools/run_jvm_tests.sh` | **62 suites / 1 979 assertions / 0 échec** |
| Scripts `tools/verify_*.py` exécutés individuellement | **25 / 25 réussis** |
| `python3 -m py_compile tools/*.py` | Réussi |
| Audit Android statique | **23 XML / 102 sources Java**, OK |
| Audit cartographique | **126 fichiers**, aucun moteur/provider raster détecté |
| Contrat viewport | **23 contrôles**, réussis |
| Workflow YAML | Valide, jobs `android` et `gpx-xsd` détectés |

Le banc JVM utilise des stubs pour certains composants Android et ne compile pas le projet contre le SDK Android. Les vérifications statiques ne remplacent ni `assembleDebug`, ni Android Lint, ni les essais réels.

## 6. Limites non couvertes

- **Aucune compilation Android, Gradle, Android Lint, émulateur, ADB ou appareil n'a été lancé** pendant cette préparation, conformément à la consigne de travail.
- Le comportement des fournisseurs Android/OEM qui délivrent des timestamps civils nuls ou erronés reste à mesurer sur appareil.
- L'heure `<metadata><time>` de création de segment reste issue de l'horloge civile système ; elle n'est pas une mesure UTC GNSS.
- Ce lot ne traite pas l'isolation du post-traitement GPX, la publication atomique du nettoyage, le bornage XML de récupération ni les sujets de sécurité P3 relevés dans l'audit MAJ29.
- Le projet complet fourni n'embarque pas `.git` ; la correspondance à un SHA Git distant doit être établie par l'utilisateur après application/commit.

## 7. Fichiers modifiés ou ajoutés

**Code :**
- `app/src/main/java/com/example/gpstest/TrackingService.java`
- `app/src/main/java/com/example/gpstest/FixQuality.java`
- `app/src/main/java/com/example/gpstest/TrackingState.java`
- `app/src/main/java/com/example/gpstest/GnssAltitudePolicy.java` (nouveau)

**Tests :**
- `tests/FixQualityTest.java`
- `tests/TrackingStatePositionSnapshotTest.java`
- `tests/AdvancedTest.java`
- `tests/GnssAltitudePolicyTest.java` (nouveau)

**Garde / CI :**
- `tools/verify_tracking_position_snapshot.py`
- `tools/verify_gnss_altitude_time_integrity.py` (nouveau)
- `.github/workflows/android-build.yml`

**Documentation :**
- `README.md`
- `LISEZ-MOI-LOT-8C-R4-17.md`
- `GPS-Test-LOT-8C-R4-17-RESULTATS.txt`
- `docs/LOT-8C-R4-17-GNSS-UTC-ALTITUDE-2026-12-01.md`
- `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-12-01-MAJ30.md`

## 8. Étape suivante

L'utilisateur applique l'archive complète ou les fichiers à remplacer, puis exécute GitHub Actions sur le commit obtenu. Vérifier séparément les étapes `JVM regression tests`, `Assemble debug APK`, `Run Android Lint` et `GPX XSD validation`. Ne pas considérer MAJ30 comme compilé Android avant le retour de cette exécution.
