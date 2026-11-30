# LOT 8C-R4.11/R4.12 — FIX VERIFY DOP

Le correctif résout un faux négatif de `tools/verify_tracking_receiver_dop_snapshot.py`.
Le code R4.12 passe six arguments à `renderHud()` depuis l'ajout légitime de `satelliteFreshness`, mais le vérificateur exigeait encore l'ancien appel littéral à cinq arguments.

Le contrôle est désormais structurel : il vérifie qu'une seule capture `ReceiverDopSnapshot` est utilisée à la fois pour les valeurs DOP détaillées et comme argument du bandeau, tout en autorisant les paramètres HUD supplémentaires.

## Intégration

Décompresser l'archive à la racine du dépôt GPS-Test et accepter les remplacements. Le fichier de code remplacé est :

`tools/verify_tracking_receiver_dop_snapshot.py`

Les autres fichiers du correctif sont la note, les résultats et le dossier de reprise MAJ24. Aucun code Java Android, XML, manifeste ou workflow n'est modifié.

## Contrôle local ciblé

```bash
python3 tools/verify_tracking_receiver_dop_snapshot.py
```

Résultat attendu :

```text
OK — bandeau et écran utilisent le même snapshot GSA du rendu
OK : contrat statique LOT 8C-R4.2 vérifié.
```

Relancer ensuite le workflow GitHub complet. Aucune compilation Android/Gradle n'est exécutée par l'assistant.
