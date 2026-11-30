#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Guard the rule that asynchronous GNSS callbacks never notify Activity listeners directly."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SERVICE = ROOT / "app/src/main/java/com/example/gpstest/TrackingService.java"


def require(condition: bool, label: str) -> None:
    if not condition:
        raise SystemExit("ERREUR — " + label)
    print("OK — " + label)


def main() -> int:
    source = SERVICE.read_text(encoding="utf-8")
    start = source.find("private GnssMeasurementsEvent.Callback createRegisteredMeasurementsCallback()")
    end = source.find("private LocationListener createRegisteredLocationListener()", start)
    require(start >= 0 and end > start, "callback de mesures brutes trouvé")
    callback = source[start:end]

    catch_start = callback.find("catch (RuntimeException error)")
    finally_start = callback.find("finally", catch_start)
    require(catch_start >= 0 and finally_start > catch_start,
            "chemin catch/finally du callback identifié")
    catch_block = callback[catch_start:finally_start]
    finally_block = callback[finally_start:]
    require("state.notifyChanged()" not in catch_block,
            "aucune notification synchrone des listeners depuis le thread mesures brutes")
    require("state.setRawCsvStatus(" in catch_block and "state.setRawCsvError(" in catch_block,
            "le diagnostic d'erreur reste enregistré dans l'état partagé")
    require("notifyTrackingStateChanged();" in finally_block,
            "le rafraîchissement est demandé même après exception via le chemin coalescé")

    method_start = source.find("private void notifyTrackingStateChanged()")
    method_end = source.find("// ==================================================================", method_start)
    require(method_start >= 0 and method_end > method_start,
            "méthode centrale de notification GNSS trouvée")
    dispatcher = source[method_start:method_end]
    require("ui.post(() ->" in dispatcher and "state.notifyChanged();" in dispatcher,
            "les listeners sont notifiés depuis le Handler principal")
    require("gnssUiRefreshPending.compareAndSet(false, true)" in dispatcher,
            "les rafraîchissements GNSS rapprochés restent coalescés")
    print("OK : contrat de notification UI GNSS vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
