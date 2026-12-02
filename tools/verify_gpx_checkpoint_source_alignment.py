#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Détecte un mélange de sources pré-SHA et R4.24+ dans le sous-système GPX."""
from __future__ import annotations

from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
TESTS = ROOT / "tests"
TOOLS = ROOT / "tools"
WORKFLOW = ROOT / ".github/workflows/android-build.yml"


def load(path: Path) -> str:
    if not path.is_file():
        return ""
    return path.read_text(encoding="utf-8")


def has(pattern: str, source: str) -> bool:
    return re.search(pattern, source, flags=re.MULTILINE | re.DOTALL) is not None


def main() -> int:
    failures: list[str] = []
    checks = 0

    def require(condition: bool, label: str) -> None:
        nonlocal checks
        checks += 1
        if condition:
            print(f"OK — {label}")
        else:
            failures.append(label)
            print(f"ÉCHEC — {label}", file=sys.stderr)

    names = {
        "journal": "SessionJournal.java",
        "store": "SessionStore.java",
        "checkpoint": "GpxCheckpoint.java",
        "registry": "RecoveryRegistry.java",
        "digest": "GpxPrefixDigestOutputStream.java",
        "metrics": "GpxDigestPerformanceSnapshot.java",
        "tracking": "TrackingService.java",
        "state": "TrackingState.java",
        "expert": "ExpertActivity.java",
    }
    src = {key: load(JAVA / value) for key, value in names.items()}

    for key, filename in names.items():
        require(bool(src[key]), f"source présent : {filename}")

    journal = src["journal"]
    store = src["store"]
    checkpoint = src["checkpoint"]
    registry = src["registry"]
    digest = src["digest"]
    metrics = src["metrics"]
    tracking = src["tracking"]
    state = src["state"]
    expert = src["expert"]

    require("FORMAT_VERSION = 6" in journal,
            "SessionJournal utilise le format 6 attendu par les ancres SHA-256")
    require("safePrefixSha256" in journal and "checkpointIntegrity" in journal
            and "hasConsistentCheckpointIntegrityState()" in journal,
            "SessionJournal persiste hash, marqueur d'intégrité et validation croisée")
    require("CHECKPOINT_INTEGRITY_LEGACY" in journal
            and "CHECKPOINT_INTEGRITY_SHA256" in journal
            and "format < 6" in journal,
            "SessionJournal conserve une migration explicite des formats historiques")

    require(has(r"(?m)^\s*public\s+static\s+boolean\s+updateCheckpoint\s*\([^)]*String\s+sha256\s*\)\s*\{", store),
            "SessionStore expose le overload updateCheckpoint avec SHA-256")
    require(has(r"(?m)^\s*private\s+static\s+boolean\s+updateCheckpointInternal\s*\(", store),
            "SessionStore contient updateCheckpointInternal (cause de l'échec CI actuel)")
    require("registry.advanceCheckpoint" in store and "safePrefixSha256" in store
            and "GpxPrefixDigestOutputStream.isSha256(sha256)" in store,
            "SessionStore vérifie et propage l'ancre dans le registre multi-segments")
    require(has(r"(?m)^\s*public\s+static\s+boolean\s+clearRecoverySegment\s*\([^)]*String\s+sha256\s*\)\s*\{", store),
            "SessionStore acquitte un segment en comparant également son empreinte")

    require("safePrefixSha256" in checkpoint
            and has(r"synchronized\s+boolean\s+advance\s*\([^)]*String\s+sha256\s*\)", checkpoint),
            "GpxCheckpoint associe longueur et hash dans son snapshot")
    require("safePrefixSha256" in registry
            and has(r"boolean\s+advanceCheckpoint\s*\([^)]*String\s+sha256\s*\)", registry)
            and has(r"boolean\s+removeSegment\s*\([^)]*String\s+sha256\s*\)", registry),
            "RecoveryRegistry préserve et acquitte les ancres SHA par segment")

    require("snapshotSha256(File file, long expectedLength)" in digest
            and "performanceSnapshot()" in digest
            and "isSha256(String value)" in digest,
            "GpxPrefixDigestOutputStream calcule, valide et mesure les snapshots SHA")
    require("class GpxDigestPerformanceSnapshot" in metrics
            and "fallbackBytesRead" in metrics,
            "GpxDigestPerformanceSnapshot est présent pour les diagnostics Expert")
    require("GpxPrefixDigestOutputStream" in tracking
            and "snapshotSha256(segment.file, length)" in tracking
            and "SessionStore.updateCheckpoint" in tracking
            and "prefixSha256" in tracking,
            "TrackingService écrit et persiste l'empreinte du préfixe synchronisé")
    require("GpxDigestPerformanceSnapshot" in state
            and "snapshotGpxDigestPerformance()" in state,
            "TrackingState transporte un snapshot de performance SHA immuable")
    require("snapshotGpxDigestPerformance()" in expert,
            "ExpertActivity affiche les diagnostics du digest GPX")

    required_tests = (
        "GpxPrefixDigestOutputStreamTest.java",
        "GpxCheckpointTest.java",
        "SessionJournalTest.java",
        "RecoveryRegistryTest.java",
        "TrackingStateGpxDigestPerformanceTest.java",
    )
    for filename in required_tests:
        require((TESTS / filename).is_file(), f"test de non-régression présent : {filename}")

    required_tools = ("verify_checkpoint_sha256.py", "verify_gpx_digest_performance.py")
    for filename in required_tools:
        require((TOOLS / filename).is_file(), f"vérificateur CI présent : {filename}")

    workflow = load(WORKFLOW)
    alignment_step = workflow.find("tools/verify_gpx_checkpoint_source_alignment.py")
    checkpoint_step = workflow.find("tools/verify_gpx_checkpoint.py")
    sha_step = workflow.find("tools/verify_checkpoint_sha256.py")
    performance_step = workflow.find("tools/verify_gpx_digest_performance.py")
    require(alignment_step >= 0 and checkpoint_step > alignment_step
            and sha_step > checkpoint_step and performance_step > sha_step,
            "la CI contrôle l'alignement des sources avant checkpoint, SHA et performance")

    workflow_python_tools = sorted(set(re.findall(
        r"\bpython3\s+(tools/[A-Za-z0-9_./-]+\.py)\b", workflow)))
    missing_workflow_tools = [name for name in workflow_python_tools if not (ROOT / name).is_file()]
    require(bool(workflow_python_tools) and not missing_workflow_tools,
            "tous les scripts Python référencés par GitHub Actions existent"
            + (" : " + ", ".join(missing_workflow_tools) if missing_workflow_tools else ""))

    checkpoint_verifier = load(TOOLS / "verify_gpx_checkpoint.py")
    require("method_body_regex" in checkpoint_verifier
            and r"private\s+static\s+boolean\s+updateCheckpointInternal\s*\(" in checkpoint_verifier,
            "le vérificateur de checkpoint utilise un résolveur de déclaration tolérant aux retours à la ligne")
    require("updateCheckpointInternal" in checkpoint_verifier
            and "SessionStore.java est antérieur au contrat checkpoint SHA-256" in checkpoint_verifier,
            "une API SessionStore absente reçoit un diagnostic de désynchronisation, pas un faux problème de formatage")

    if failures:
        print(
            f"ÉCHEC : {len(failures)}/{checks} contrôles de cohérence ; "
            "le dépôt mélange des fichiers de versions différentes.",
            file=sys.stderr,
        )
        print(
            "Action : appliquer le correctif de réalignement R4.24–R4.26 ; "
            "ne pas supprimer les vérifications SHA-256.",
            file=sys.stderr,
        )
        return 1
    print(f"OK : {checks}/{checks} contrôles ; le sous-système checkpoint SHA-256 est cohérent.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
