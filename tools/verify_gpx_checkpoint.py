#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Vérifie les invariants structurels du checkpoint GPX durable SHA-256.

Ce contrôle distingue un écart de formatage Java d'un assemblage incohérent
entre TrackingService, SessionStore, SessionJournal et RecoveryRegistry.
"""
from __future__ import annotations

from pathlib import Path
import re
import sys

from verify_gpx_async_open import method_body, require

ROOT = Path(__file__).resolve().parents[1]
SERVICE = ROOT / "app/src/main/java/com/example/gpstest/TrackingService.java"
JOURNAL = ROOT / "app/src/main/java/com/example/gpstest/SessionJournal.java"
STORE = ROOT / "app/src/main/java/com/example/gpstest/SessionStore.java"
CHECKPOINT = ROOT / "app/src/main/java/com/example/gpstest/GpxCheckpoint.java"
REGISTRY = ROOT / "app/src/main/java/com/example/gpstest/RecoveryRegistry.java"


def method_body_regex(source: str, declaration_pattern: str, description: str) -> str:
    """Extrait une méthode par déclaration, sans dépendre de l'espacement.

    Une seule correspondance est exigée : zéro indique un jeu de sources
    incomplet ; plusieurs indiquent une ambiguïté que le contrôle ne doit pas
    résoudre arbitrairement.
    """
    matches = list(re.finditer(declaration_pattern, source, flags=re.MULTILINE | re.DOTALL))
    if len(matches) != 1:
        if not matches:
            raise ValueError(f"déclaration absente : {description}")
        raise ValueError(f"déclaration ambiguë ({len(matches)} occurrences) : {description}")
    return method_body(source, matches[0].group(0))


def main() -> int:
    failures: list[str] = []
    paths = (SERVICE, JOURNAL, STORE, CHECKPOINT, REGISTRY)
    missing = [path.name for path in paths if not path.is_file()]
    if missing:
        print("ERREUR : fichiers checkpoint absents : " + ", ".join(missing), file=sys.stderr)
        print("Action : appliquer ensemble les sources du sous-système R4.26 SHA-256.", file=sys.stderr)
        return 2

    service = SERVICE.read_text(encoding="utf-8")
    journal = JOURNAL.read_text(encoding="utf-8")
    store = STORE.read_text(encoding="utf-8")
    checkpoint = CHECKPOINT.read_text(encoding="utf-8")
    registry = REGISTRY.read_text(encoding="utf-8")

    # Diagnostic en amont : l'ancien SessionStore est la cause des erreurs CI
    # « updateCheckpointInternal absente ». Ne pas les masquer par une regex
    # plus permissive ni par une neutralisation du contrôle.
    if not re.search(
        r"\bprivate\s+static\s+boolean\s+updateCheckpointInternal\s*\(",
        store,
        flags=re.MULTILINE | re.DOTALL,
    ):
        print(
            "ERREUR : SessionStore.java est antérieur au contrat checkpoint SHA-256 R4.24+. "
            "La méthode updateCheckpointInternal est réellement absente ; "
            "corriger uniquement ce vérificateur ne peut pas résoudre le problème.",
            file=sys.stderr,
        )
        print(
            "Action : remplacer ensemble SessionStore.java, SessionJournal.java, "
            "GpxCheckpoint.java, RecoveryRegistry.java et les outils/tests SHA-256 "
            "par le paquet de réalignement cumulatif R4.26.",
            file=sys.stderr,
        )
        return 2

    try:
        persist = method_body_regex(
            service, r"\bprivate\s+void\s+persistSessionTo\s*\(\s*final\s+Handler\s+meta\s*\)",
            "private void persistSessionTo(Handler meta)",
        )
        open_worker = method_body_regex(
            service, r"\bprivate\s+void\s+openRecordingSegmentOnIo\s*\(",
            "private void openRecordingSegmentOnIo(...) ",
        )
        append = method_body_regex(
            service, r"\bprivate\s+void\s+appendPoint\s*\(\s*final\s+GpxWriter\.TrackPoint\s+p\s*\)",
            "private void appendPoint(GpxWriter.TrackPoint)",
        )
        sync = method_body_regex(
            service, r"\bprivate\s+void\s+syncSegmentAndCheckpoint\s*\(\s*RecordingSegment\s+segment\s*\)",
            "private void syncSegmentAndCheckpoint(RecordingSegment)",
        )
        register = method_body_regex(
            service, r"\bprivate\s+void\s+queueSegmentRegistration\s*\(\s*final\s+RecordingSegment\s+segment\s*\)",
            "private void queueSegmentRegistration(RecordingSegment)",
        )
        update = method_body_regex(
            service, r"\bprivate\s+void\s+queueSegmentCheckpoint\s*\(",
            "private void queueSegmentCheckpoint(...) ",
        )
        flush = method_body_regex(
            service, r"\bprivate\s+void\s+flushNow\s*\(\s*\)",
            "private void flushNow()",
        )
        close = method_body_regex(
            service, r"\bprivate\s+void\s+closeSegmentOnIo\s*\(\s*final\s+RecordingSegment\s+segment\s*\)",
            "private void closeSegmentOnIo(RecordingSegment)",
        )
        write = method_body_regex(
            store, r"\bpublic\s+static\s+boolean\s+write\s*\(\s*Context\s+ctx\s*,\s*SessionJournal\s+journal\s*\)",
            "public static boolean write(Context, SessionJournal)",
        )
        update_sha = method_body_regex(
            store,
            r"\bpublic\s+static\s+boolean\s+updateCheckpoint\s*\([^)]*\bString\s+sha256\s*\)",
            "public static boolean updateCheckpoint(..., String sha256)",
        )
        register_store = method_body_regex(
            store, r"\bpublic\s+static\s+boolean\s+registerSegment\s*\(",
            "public static boolean registerSegment(...) ",
        )
        checkpoint_store = method_body_regex(
            store, r"\bprivate\s+static\s+boolean\s+updateCheckpointInternal\s*\(",
            "private static boolean updateCheckpointInternal(...) ",
        )
    except ValueError as error:
        print(f"ERREUR : {error}", file=sys.stderr)
        return 2

    signature_match = re.search(
        r"\bprivate\s+void\s+queueSegmentCheckpoint\s*\((.*?)\)\s*\{",
        service,
        flags=re.DOTALL,
    )
    if signature_match is None:
        print("ERREUR : déclaration de queueSegmentCheckpoint introuvable", file=sys.stderr)
        return 2
    actual_parameters = re.sub(r"\s+", " ", signature_match.group(1)).strip()
    expected_parameters = (
        "final RecordingSegment segment, final long length, final String prefixSha256"
    )
    require(
        actual_parameters == expected_parameters,
        "queueSegmentCheckpoint reçoit segment, longueur durable et empreinte SHA-256",
        failures,
    )

    flush_pos = sync.find("segment.writer.flush()")
    fd_sync_pos = sync.find("segment.output.getFD().sync()")
    length_pos = sync.find("long length = segment.file.length()")
    advance_pos = sync.find("segment.checkpoint.advance(segment.file.getName(), length, prefixSha256)")
    queue_pos = sync.find("queueSegmentCheckpoint(segment, length, prefixSha256)")
    require(
        flush_pos >= 0 and fd_sync_pos > flush_pos and length_pos > fd_sync_pos
        and advance_pos > length_pos and queue_pos > advance_pos,
        "flush → FileDescriptor.sync → longueur réelle → SHA-256 → journal respectent cet ordre",
        failures,
    )
    require(
        "segment.file.length()" in sync and "segment.checkpoint.advance" in sync,
        "la longueur provient du fichier réel et le checkpoint reste monotone par segment",
        failures,
    )
    require(
        "segment.output.getFD().sync()" not in append
        and "segment.output.getFD().sync()" not in flush,
        "toutes les synchronisations GPX passent par le helper unique",
        failures,
    )
    require(
        "syncSegmentAndCheckpoint(segment)" in append
        and "syncSegmentAndCheckpoint(segment)" in flush
        and "syncSegmentAndCheckpoint(segment)" in close,
        "points, jalon sans fix et fermeture utilisent le même mécanisme checkpoint",
        failures,
    )
    registration_pos = open_worker.find("queueSegmentRegistration(segment)")
    initial_sync_pos = open_worker.find("syncSegmentAndCheckpoint(segment)")
    require(
        "segment.checkpoint.register(file.getName())" in open_worker
        and registration_pos >= 0 and initial_sync_pos > registration_pos,
        "le fichier est associé au journal avant son premier checkpoint d'en-tête",
        failures,
    )
    require(
        "SessionStore.registerSegment" in register
        and "segment.id" in register and "segment.sessionId" in register,
        "l'association au journal est protégée par session et génération",
        failures,
    )
    require(
        "SessionStore.updateCheckpoint" in update
        and "segment.id" in update and "name" in update
        and "length" in update and "prefixSha256" in update,
        "longueur et empreinte sont envoyées ensemble avec fichier et génération",
        failures,
    )
    require(
        "journalSegment.checkpoint.snapshot()" in persist
        and "checkpoint.safeLengthBytes" in persist
        and "journalSegment.id" in persist,
        "le snapshot final reprend le checkpoint réel du segment",
        failures,
    )
    require(
        "serviceDestroying && !stopRequested && serviceDestroyedWhileRecording" in persist
        and "serviceDestroyedWhileRecording = !stopRequested && state.isRecording()" in service,
        "une destruction non volontaire conserve l'indicateur d'enregistrement",
        failures,
    )
    require(
        "FORMAT_VERSION = 6" in journal and '"segmentGeneration="' in journal
        and 'case "segmentGeneration"' in journal and '"safePrefixSha256="' in journal
        and '"checkpointIntegrity="' in journal
        and "hasConsistentCheckpointIntegrityState()" in journal,
        "le format 6 persiste génération, SHA-256 et statut d'intégrité explicite",
        failures,
    )
    require(
        "journal.segmentGeneration < current.segmentGeneration" in write
        and "journal.safeLengthBytes < current.safeLengthBytes" in write
        and "journal.setCheckpointAnchor(current.safePrefixSha256)" in write,
        "les snapshots retardés ne font régresser ni offset, ni SHA, ni marqueur",
        failures,
    )
    require(
        "current.segmentGeneration == segmentGeneration" in checkpoint_store
        and "current.file.equals(probe.file)" in checkpoint_store
        and "safeLengthBytes < current.safeLengthBytes" in checkpoint_store
        and "registry.advanceCheckpoint" in checkpoint_store
        and "SessionJournal detached" in checkpoint_store
        and "segmentGeneration, sha256" in checkpoint_store
        and "safeLengthBytes, now, sha256" in checkpoint_store,
        "le store propage l'ancre et route les callbacks retardés vers le registre",
        failures,
    )
    require(
        "GpxPrefixDigestOutputStream.isSha256(sha256)" in update_sha
        and "updateCheckpointInternal" in update_sha
        and "sha256" in update_sha,
        "la surcharge SHA publique valide l'empreinte avant l'entrée dans le store interne",
        failures,
    )
    require(
        "segmentGeneration < current.segmentGeneration" in register_store
        and "current.safeLengthBytes = 0L" in register_store
        and 'current.setCheckpointAnchor("")' in register_store,
        "l'ouverture d'un segment réinitialise offset, hash et marqueur",
        failures,
    )
    require(
        "byteLength <= 0L || byteLength < safeLengthBytes" in checkpoint
        and "GpxPrefixDigestOutputStream.isSha256(sha256)" in checkpoint,
        "le modèle pur rejette les offsets invalides et exige une empreinte canonique",
        failures,
    )
    require(
        "safePrefixSha256" in registry
        and "sha256" in registry
        and "removeSegment" in registry,
        "le registre de récupération transporte et compare les empreintes SHA-256",
        failures,
    )
    require(
        "safeLengthBytes" in journal and "octets" in journal,
        "la notice décrit la longueur sûre en octets, sans la confondre avec les points",
        failures,
    )

    if failures:
        print(f"ÉCHEC : {len(failures)} invariant(s) non respecté(s).", file=sys.stderr)
        return 1
    print("OK : invariants structurels du checkpoint durable et du routage multi-segments vérifiés.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
