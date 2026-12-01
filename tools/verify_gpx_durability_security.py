#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Static contracts for R4.18 GPX durability and R4.19 export/catalog security."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest"
TESTS = ROOT / "tests"
WORKFLOW = ROOT / ".github/workflows/android-build.yml"
FILE_PATHS = ROOT / "app/src/main/res/xml/file_paths.xml"


def read(path: Path) -> str:
    if not path.is_file():
        raise SystemExit("ERREUR — fichier absent : " + str(path.relative_to(ROOT)))
    return path.read_text(encoding="utf-8")


def require(condition: bool, label: str) -> None:
    if not condition:
        raise SystemExit("ERREUR — " + label)
    print("OK — " + label)


def main() -> int:
    cleaner = read(JAVA / "TrackCleaner.java")
    recovery = read(JAVA / "GpxRecovery.java")
    service = read(JAVA / "TrackingService.java")
    export_policy = read(JAVA / "ExportFilePolicy.java")
    export_helper = read(JAVA / "ExportHelper.java")
    expert = read(JAVA / "ExpertActivity.java")
    worker = read(JAVA / "OfflineMapInstallWorker.java")
    catalog = read(JAVA / "MapsforgeCatalogParser.java")
    file_paths = read(FILE_PATHS)
    workflow = read(WORKFLOW)
    cleaner_test = read(TESTS / "TrackCleanerDurabilityTest.java")
    recovery_test = read(TESTS / "GpxRecoveryTest.java")
    export_test = read(TESTS / "ExportFilePolicyTest.java")
    catalog_test = read(TESTS / "MapsforgeCatalogParserTest.java")

    require('File.createTempFile(".gpstest-clean-", ".part"' in cleaner
            and "output.getFD().sync()" in cleaner
            and "android.system.Os.rename(temp.getAbsolutePath()" in cleaner,
            "le nettoyage écrit dans un temporaire synchronisé puis le publie par renommage dans le même dossier")
    require('new File(parent, "." + candidate.getName() + ".reserve")' in cleaner
            and "candidate.createNewFile()" not in cleaner,
            "la réservation ne crée jamais prématurément un GPX final visible")
    require("MessageDigest.getInstance(\"SHA-256\")" in cleaner
            and "sourceUnchanged(gpxFile" in cleaner
            and "MAX_INPUT_BYTES" in cleaner,
            "la source est bornée et vérifiée par empreinte avant publication")
    require("GpxRecovery.isCompleteGpx(temp)" in cleaner
            and "static boolean isCompleteGpx(File file)" in recovery,
            "une sortie nettoyée doit passer le parseur XML sécurisé avant publication")

    require("MAX_XML_DEPTH = GpxParser.MAX_XML_DEPTH" in recovery
            and "MAX_ATTRIBUTES_PER_ELEMENT = 128" in recovery
            and "elements.size() >= MAX_XML_DEPTH" in recovery
            and "attrs.getLength() > MAX_ATTRIBUTES_PER_ELEMENT" in recovery,
            "la récupération impose les plafonds de profondeur et d'attributs XML")
    require("rejectsExcessiveXmlDepthAndAttributeCounts" in recovery_test
            and "TrackCleanerDurabilityTest" in cleaner_test
            and "GpxRecovery.isCompleteGpx(outcome.file)" in cleaner_test,
            "les tests couvrent les limites XML, la sortie complète et la préservation de l'original")

    require("private android.os.HandlerThread ioCleanThread" in service
            and 'new android.os.HandlerThread("gpx-clean"' in service
            and "ioClean = new Handler(ioCleanThread.getLooper())" in service,
            "un worker gpx-clean distinct est initialisé")
    require("final Handler cleanHandler = ioClean" in service
            and "cleanHandler.post(() -> {" in service
            and "TrackCleaner.clean(src" in service,
            "le post-traitement lourd est déporté hors de gpx-meta")
    require("postQuitSafely(cleanHandler, cleanThread)" in service
            and "ioClean = null" in service and "ioCleanThread = null" in service,
            "le worker de nettoyage est drainé et libéré à l'arrêt du service")

    require("getCanonicalFile()" in export_policy
            and "root.equals(parent)" in export_policy
            and 'name.endsWith(".gpx") || name.endsWith(".csv")' in export_policy
            and "file.isFile()" in export_policy,
            "la politique d'export n'autorise que des GPX/CSV directs, réguliers et canoniquement confinés")
    require("ExportFilePolicy.isAllowed(dataDir(ctx), f)" in export_helper
            and "clip.addItem(new ClipData.Item(uris.get(i)))" in export_helper,
            "ExportHelper filtre les URI et propage tous les grants ClipData")
    require("ExportHelper.uriFor(this, file)" in expert
            and "setClipData(android.content.ClipData.newRawUri" in expert
            and "FileProvider.getUriForFile" not in expert,
            "le partage CSV Expert passe par la même liste d'autorisation")
    require("<external-files-path" in file_paths and "<files-path" not in file_paths,
            "FileProvider n'expose plus la racine du stockage interne privé")
    require("public final class ExportFilePolicyTest" in export_test
            and "lien symbolique sortant du dossier refusé" in export_test,
            "les tests de partage couvrent chemins imbriqués, extensions et liens symboliques")

    require("regionIdForRelativePath" in catalog
            and "relativePath.split(\"/\", -1)" in catalog
            and "!region.equals(MapsforgeCatalogParser.regionIdForRelativePath(relativePath))" in worker,
            "le worker recalcule l'identité de région depuis un chemin de catalogue validé")
    require("MapsforgeCatalogClient.downloadUrl(relativePath)" in worker
            and '!(region + ".map").equals(staged.getName())' in worker
            and "canonicalStagingRoot" in worker,
            "l'installation vérifie URL, nom de fichier et confinement du staging")
    require("regionIdForRelativePath" in catalog_test
            and "traversal et chemins absolus" in catalog_test,
            "les tests couvrent recalcul et rejet des chemins cartographiques malformés")

    pinned = [
        "actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1",
        "actions/setup-java@77dd5b2ce225ea11469928ac317850245a74ae78",
        "gradle/actions/setup-gradle@8da46b539cd8fe6ab27ca75128919a18d757604c",
        "android-actions/setup-android@be39fa834029ff78f1a44aa3bb0819b8fc2bd8fd",
        "actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9",
    ]
    require(all(pin in workflow for pin in pinned),
            "les actions tierces du workflow sont épinglées sur des commits immuables")
    require("Verify GPX durability and outbound export security" in workflow
            and "tools/verify_gpx_durability_security.py" in workflow,
            "le nouveau contrat R4.18/R4.19 est exécuté par GitHub Actions")

    print("OK : contrats statiques de durabilité GPX, sécurité d'export et installation Mapsforge vérifiés.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
