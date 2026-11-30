# GPS-Test — correctif Java setText MAJ25

Base : MAJ24 / projet complet R4.11–R4.12 FIX-VERIFY-DOP.

1. Décompresser cette archive à la racine du dépôt GPS-Test.
2. Accepter les remplacements des sept fichiers.
3. Ne pas appliquer ce correctif à une base antérieure à MAJ24.
4. Relancer le workflow GitHub complet.

La correction Java remplace l'identifiant `R.string` brut dans une branche ternaire de `TextView.setText()` par `getString(R.string...)`, afin que les deux branches soient de type `String`. Le validateur statique Android vérifie désormais toutes les ternaires `setText` pour prévenir ce mélange de types.

Le correctif ne change pas le comportement GNSS/GPX ni les ressources affichées. Il ne constitue pas une confirmation de compilation : `assembleDebug` et Android Lint doivent réussir dans GitHub après intégration.

Voir `docs/LOT-8C-R4-11-R4-12-CORRECTIF-JAVAC-SETTEXT-2026-11-30.md`.
