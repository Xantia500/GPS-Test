#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Contrat statique de la vérification manuelle et non destructive des copies récupérées."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
VERIFIER = JAVA / "GpxRecoveryVerifier.java"
SAF = JAVA / "SafRecoveryAccess.java"
ACTIVITY = JAVA / "RecoveryManagementActivity.java"
STRINGS = ROOT / "app/src/main/res/values/strings.xml"
WORKFLOW = ROOT / ".github/workflows/android-build.yml"


def require(condition: bool, label: str) -> None:
    if not condition:
        raise SystemExit("ERREUR — " + label)
    print("OK — " + label)


def read(path: Path) -> str:
    if not path.is_file():
        raise SystemExit("ERREUR — fichier absent : " + str(path.relative_to(ROOT)))
    return path.read_text(encoding="utf-8")


def main() -> int:
    verifier = read(VERIFIER)
    saf = read(SAF)
    activity = read(ACTIVITY)
    workflow = read(WORKFLOW)
    strings_root = ET.parse(STRINGS).getroot()
    string_names = {node.attrib.get("name") for node in strings_root.findall("string")}

    require("public static Result verify(" in verifier,
            "service de vérification pure et testable exposé")
    require("MessageDigest.getInstance(\"SHA-256\")" in verifier
            and "toHex(digest.digest())" in verifier,
            "recalcul SHA-256 en flux, sans chargement intégral en mémoire")
    require("candidate.getCanonicalFile()" in verifier
            and "canonicalBefore.getParentFile()" in verifier,
            "confinement canonique de la copie locale avant lecture")
    require("LocalStatus.LENGTH_MISMATCH" in verifier
            and "LocalStatus.HASH_MISMATCH" in verifier
            and "LocalStatus.CHANGED_DURING_READ" in verifier,
            "diagnostics locaux distincts : longueur, empreinte et modification concurrente")
    require("SafStatus.NO_PERMISSION" in verifier
            and "SafStatus.VERIFIED_READ_ONLY_PERMISSION" in verifier
            and "SafStatus.PERMISSION_CHECK_FAILED" in verifier
            and "SafStatus.READ_FAILED" in verifier,
            "diagnostics SAF distincts : permission absente, contrôle impossible et lecture")
    require("long remaining = expectedLength - total" in verifier
            and "expectedLength + 1" in verifier,
            "lecture bornée au premier octet excédentaire")
    require("try (InputStream input = new FileInputStream(candidate))" in verifier
            and "try (InputStream input = safAccess.openRead(entry.documentUri))" in verifier,
            "fermeture systématique des flux locaux et SAF")
    require("android." not in verifier,
            "moteur de vérification indépendant d'Android et exécutable en tests JVM")

    for forbidden in ("openWrite(", "createDocument(", "delete(", "removeIfUnchanged(",
                      "FileOutputStream", "RecoveryRetentionStore", "AtomicFile"):
        require(forbidden not in verifier,
                "aucune écriture/suppression/évolution du registre dans le vérificateur : " + forbidden)

    require("GpxRecoveryVerifier.SafAccess" in saf
            and "checkReadWritePermission(String treeUri)" in saf,
            "adaptateur SAF implémente le contrôle tri-valué de permission persistante")
    require("getPersistedUriPermissions()" in saf
            and "permission.isReadPermission()" in saf
            and "permission.isWritePermission()" in saf,
            "permission persistante de lecture et écriture vérifiée sur l'URI d'arbre exacte")
    require("@Override public InputStream openRead(String documentUri)" in saf,
            "la vérification SAF utilise exclusivement l'ouverture en lecture")

    require("new RecoveryRetentionStore(app).read()" in activity
            and "currentEntry.sameRecord(expected)" in activity,
            "relecture du registre et refus d'une entrée périmée avant vérification")
    require("io.execute" in activity
            and "GpxRecoveryVerifier.verify" in activity
            and "new SafRecoveryAccess(app)" in activity,
            "hash local et relecture SAF exécutés hors thread UI")
    require("verifyButton.setOnClickListener" in activity
            and "retention_verify_now" in activity,
            "action de vérification déclenchée individuellement depuis chaque copie")
    require("verifyingPublications.isEmpty()" in activity,
            "une seule vérification à la fois et actualisation suspendue pendant le contrôle")
    for forbidden in ("openWrite(", "createDocument(", ".delete(", "deleteDocument(",
                      "removeIfUnchanged(", "addOrVerify("):
        require(forbidden not in activity,
                "écran de vérification sans mutation de données : " + forbidden)

    required_strings = (
        "retention_verify_now", "retention_verify_idle", "retention_verify_running",
        "retention_verify_success", "retention_verify_attention",
        "retention_verify_local_ok", "retention_verify_local_hash",
        "retention_verify_saf_ok", "retention_verify_saf_ok_read_only",
        "retention_verify_saf_permission_missing",
        "retention_verify_saf_permission_error", "retention_verify_saf_hash",
        "retention_verify_saf_read_failed", "retention_verify_registry_changed",
        "retention_verify_registry_error", "retention_permission_read_only_attention",
        "retention_permission_check_attention", "retention_permission_read_only",
        "retention_permission_check_failed")
    for name in required_strings:
        require(name in string_names, "ressource UI déclarée : " + name)

    require("Verify manual recovered GPX content and SAF snapshot" in workflow
            and "tools/verify_gpx_recovery_verification.py" in workflow,
            "le contrôle statique R2C.6 est branché dans GitHub Actions")
    print("OK : contrat statique LOT 8C-R2C.6 vérifié.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
