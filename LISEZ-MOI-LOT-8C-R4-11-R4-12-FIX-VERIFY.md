# LOT 8C-R4.11/R4.12 — correctif du vérificateur PositionSnapshot

Le contrôle `tools/verify_tracking_position_snapshot.py` rejetait la signature étendue de `MainActivity.renderHud()` introduite avec le statut de fraîcheur satellite R4.12. Le code Java transmettait toujours le même `PositionSnapshot` au HUD et aux données détaillées ; seule l'assertion textuelle du script était devenue obsolète.

## Intégration

Décompresser l'archive à la racine du dépôt GPS-Test et accepter le remplacement de :

`tools/verify_tracking_position_snapshot.py`

La note technique et le dossier MAJ23 sont fournis pour traçabilité. Aucun fichier Java Android ou fichier de ressources n'est changé.

## Contrôle local ciblé

```bash
python3 tools/verify_tracking_position_snapshot.py
```

Résultat attendu :

```text
OK — le bandeau et les données détaillées utilisent le même snapshot de rendu
OK — datum et calculs astronomiques utilisent le snapshot du rendu courant
OK : contrat statique LOT 8C-R4.1 vérifié.
```

L'utilisateur doit ensuite relancer GitHub Actions. Aucune compilation Android/Gradle n'est exécutée par l'assistant.
