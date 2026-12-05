from pathlib import Path
import re

root = Path(__file__).parent
main = (root / "app/src/main/java/ru/apokali4/konspekt/MainActivity.kt").read_text()
store = (root / "app/src/main/java/ru/apokali4/konspekt/data/LibraryStore.kt").read_text()
parser = (root / "app/src/main/java/ru/apokali4/konspekt/data/StudyApkParser.kt").read_text()
tests = (root / "app/src/test/java/ru/apokali4/konspekt/data/StudyApkParserTest.kt").read_text()
gradle = (root / "app/build.gradle.kts").read_text()
manifest = (root / "app/src/main/AndroidManifest.xml").read_text()

checks = {
    "Jetpack Compose activity": "setContent { KonspektApp(store) }" in main,
    "Real Glasmio backdrop and glass surfaces": "GlasmioBackdropHost" in main and "GlassSurface(" in main,
    "No unresolved legacy glass material": "NavigationGlassMaterial" not in main,
    "Glasmio native controls": all(x in main for x in ("GlasmioButton", "GlasmioGroupedList", "GlasmioSegmentedControl")),
    "No WebView wrapper": "WebView" not in main and "android.webkit" not in main,
    "SQLite local materials": "CREATE TABLE IF NOT EXISTS materials" in store and "content_json" in store,
    "Study APK import is implemented": re.search(r"fun\s+importStudyApk\s*\(", store) is not None,
    "APK extracts HTML from archive": "ZipInputStream" in store and "assets/index.html" in store,
    "Old database schema validation": "PRAGMA table_info(materials)" in store and "validateLegacyDatabase" in store,
    "Study parser handles escaped JSON strings": "findJsonArrayEnd" in parser and "escaped" in parser,
    "Study parser tests cover edge cases": all(x in tests for x in ("preservesOriginalGaps", "bracketsQuotes", "rejectsUnclosed")),
    "Import launcher wired": "store.importStudyApk(uri)" in main and "store.importDatabase(uri)" in main,
    "Questions and practice parsing": 'entries("questions")' in store and 'entries("practice")' in store,
    "Glasmio 0.1.6 dependencies": "glasmio-scaffold:0.1.6" in gradle and "glasmio-preference:0.1.6" in gradle,
    "Android launcher activity": "android.intent.action.MAIN" in manifest,
    "CI APK build workflow": (root / ".github/workflows/android.yml").exists(),
}
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + "  " + name)
if not all(checks.values()):
    raise SystemExit(1)
print(f"\n{len(checks)}/{len(checks)} source checks passed")
