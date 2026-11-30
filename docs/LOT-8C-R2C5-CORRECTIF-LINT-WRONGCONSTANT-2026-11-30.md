# LOT 8C-R2C.5-LINT.1 — Correctif Lint WrongConstant

Date : 30 novembre 2026  
Base : LOT 8C-R2C.5-AAPT.1  
Portée : suppression d'un réglage TextView redondant qui déclenchait `WrongConstant` dans Android Lint.

## 1. Rapport reçu

Le journal GitHub Actions transmis par l'utilisateur indique :

- tâche en échec : `:app:lintDebug` ;
- fichier : `app/src/main/java/com/example/gpstest/RecoveryManagementActivity.java` ;
- ligne signalée : 282 dans le snapshot du rapport ;
- contrôle : `WrongConstant` ;
- erreur : `Must be one of: LineBreaker.BREAK_STRATEGY_SIMPLE, LineBreaker.BREAK_STRATEGY_HIGH_QUALITY, LineBreaker.BREAK_STRATEGY_BALANCED` ;
- bilan Lint : 1 erreur et 215 avertissements ;
- résultat final : `BUILD FAILED`, avec `:app:lintDebug FAILED`.

La ligne source signalée était :

```java
line.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY);
```

Le message « This issue has been automatically fixed » figure dans l'extrait, mais le même journal termine sur un échec et reproduit la ligne utilisant `android.text.Layout`. Ce message ne prouve donc pas que le changement a été appliqué au commit réellement exécuté par GitHub.

## 2. Analyse et choix du correctif

La documentation de `TextView.setBreakStrategy(int)` indique que la stratégie par défaut d'un `TextView` est déjà `Layout.BREAK_STRATEGY_HIGH_QUALITY`. L'appel explicite de l'écran R2C.5 réaffirmait donc exactement le comportement par défaut, sans apporter de fonctionnalité.

La documentation de l'API précise également que `TextView.setBreakStrategy(int)` existe depuis API 23, alors que la classe publique `android.graphics.text.LineBreaker` et les constantes qui y sont déclarées ont été ajoutées à API 29. Le projet conserve `minSdk 24` ; remplacer mécaniquement `Layout.*` par une référence directe à `LineBreaker.*` n'est pas nécessaire pour cet écran et aurait ajouté une question de compatibilité API à examiner.

Décision : **supprimer l'appel redondant** et conserver `line.setTextIsSelectable(true)`. Le `TextView` garde sa stratégie native par défaut, HIGH_QUALITY.

Références Android officielles :

- `TextView.setBreakStrategy(int)` et sa stratégie par défaut : https://developer.android.com/reference/android/widget/TextView#setBreakStrategy(int)
- constantes `Layout.BREAK_STRATEGY_*` : https://developer.android.com/reference/android/text/Layout
- classe `LineBreaker` et niveau d'API 29 : https://developer.android.com/reference/android/graphics/text/LineBreaker

## 3. Modification effectuée

Dans `RecoveryManagementActivity.java`, le bloc devient :

```java
if (selectable) {
    // TextView utilise déjà BREAK_STRATEGY_HIGH_QUALITY par défaut.
    // Ne pas appeler setBreakStrategy() ici : cela est redondant et
    // déclenchait le contrôle Lint WrongConstant avec les constantes Layout.
    line.setTextIsSelectable(true);
}
```

Aucune autre logique de l'écran n'est modifiée. Sont conservés :

- sélection/copier-coller des URI et empreintes ;
- lecture asynchrone du registre ;
- affichage des états locaux et de la permission SAF ;
- absence de lecture SAF spontanée ;
- absence de suppression, d'écriture ou de modification du registre.

## 4. Prévention contre la régression

`tools/verify_gpx_recovery_management.py` ajoute un contrôle structurel qui exige que `setBreakStrategy(` soit absent de cette Activity, en plus de vérifier la présence de `setTextIsSelectable(true)`.

Ce contrôle protège le choix retenu pour cet écran. Il ne remplace ni Android Lint ni la compilation Android.

## 5. Fichiers modifiés / livrés

1. `app/src/main/java/com/example/gpstest/RecoveryManagementActivity.java` — suppression de l'appel redondant.
2. `tools/verify_gpx_recovery_management.py` — garde anti-régression.
3. `README.md` — état courant mis à jour.
4. `docs/LOT-8C-R2C5-CORRECTIF-LINT-WRONGCONSTANT-2026-11-30.md` — présente note.
5. `docs/DOSSIER-REPRISE-ULTRA-EXHAUSTIF-2026-11-30-MAJ15.md` — dossier de reprise complet actualisé.
6. `GPS-Test-LOT-8C-R2C5-LINT1-RESULTATS.txt` — périmètre et état des vérifications.
7. `LISEZ-MOI-LOT-8C-R2C5-CORRECTIF-LINT.md` — instructions de remplacement.

## 6. Vérifications et limites

Les contrôles statiques Python prévus pour la livraison sont exécutés séparément et rapportés dans `GPS-Test-LOT-8C-R2C5-LINT1-RESULTATS.txt`.

**Aucune compilation Gradle/Android, aucun `assembleDebug` et aucun `lintDebug` n'ont été exécutés par l'assistant.** L'utilisateur effectue exclusivement ces validations dans GitHub Actions.

Le résultat Lint après ce correctif reste donc **à confirmer par l'utilisateur**. Les 215 avertissements du rapport initial ne peuvent pas être qualifiés ni corrigés individuellement à partir de l'extrait reçu ; le rapport HTML/SARIF complet sera nécessaire pour les trier.

## 7. Intégration

Décompresser l'archive « fichiers à remplacer » à la racine du dépôt local, accepter les remplacements, puis committer/pousser normalement afin de lancer GitHub Actions.

Ne pas modifier `minSdk`, `targetSdk`, les règles Lint ou la baseline pour contourner cette erreur. Ne pas traiter les 215 avertissements sans leur rapport détaillé.
