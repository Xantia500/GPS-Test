# LOT 8C-R4.16 — correctif de typage de la projection inverse (MAJ29)

Date : 1er décembre 2026  
Base : R4.16 / MAJ28 — projet complet SHA-256 : 84093665e46ec59cdb5fd553e295fecc48d9879dfba4fc43e4433126faa3bef6  
Portée : correction d'une erreur Java double-vers-float dans le canevas de carte local et prévention statique.

## 1. Erreur observée

GitHub Actions échouait pendant `:app:compileDebugJavaWithJavac` :

```text
OfflinePlaceholderMapRenderer.java:137
error: incompatible types: possible lossy conversion from double to float
```

L'expression `getWidth() * 0.5d` / `getHeight() * 0.5d` fournit des doubles, alors que le helper local `unproject()` était déclaré avec deux paramètres float.

## 2. Correction

Le helper privé est maintenant déclaré :

```java
private double[] unproject(double screenX, double screenY)
```

Il transmet toujours les coordonnées à `MapRegionProjection.unproject(double, double, ...)`. Cela conserve le calcul du centre en double. Les coordonnées tactiles float et les dimensions entières sont élargies vers double sans conversion réductrice.

Aucun calcul Mercator, seuil, comportement tactile, zoom, pan, GNSS ou GPX n'est modifié.

## 3. Prévention

`tools/verify_map_viewport_retention.py` exige maintenant la signature double des deux helpers et la transmission directe des coordonnées. Il passe 23 contrôles. Le workflow exécutait déjà ce vérificateur ; aucun changement de workflow n'est requis.

## 4. Vérifications exécutées

- Tests JVM : **61 suites / 1 951 assertions / 0 échec**.
- 24 scripts `verify_*.py` : tous réussis, exécutés individuellement.
- `verify_map_viewport_retention.py` : 23 contrôles réussis.
- `python3 -m py_compile tools/*.py` : réussi.
- Audit Android : 23 XML / 101 Java, OK.
- Audit cartographique : 125 fichiers, OK.

Ces vérifications ne remplacent pas `assembleDebug` ou Lint. Aucun Gradle ni compilation Android n'a été lancé par l'assistant. MAJ29 doit être validée par l'utilisateur via GitHub Actions.
