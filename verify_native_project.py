from pathlib import Path
import re
root = Path(__file__).parent
main = (root/'app/src/main/java/ru/apokali4/konspekt/MainActivity.kt').read_text()
store = (root/'app/src/main/java/ru/apokali4/konspekt/data/LibraryStore.kt').read_text()
gradle = (root/'app/build.gradle.kts').read_text()
manifest = (root/'app/src/main/AndroidManifest.xml').read_text()
checks = {
    'Jetpack Compose activity': 'setContent { KonspektApp(store) }' in main,
    'Glasmio native glass host': 'GlasmioBackdropHost' in main,
    'Glasmio native segmented control': 'GlasmioSegmentedControl' in main,
    'Glasmio native controls': 'GlasmioButton' in main and 'GlasmioGroupedList' in main,
    'No WebView wrapper': 'WebView' not in main and 'android.webkit' not in main,
    'SQLite materials compatibility': 'CREATE TABLE IF NOT EXISTS materials' in store and 'content_json' in store,
    'Old database import via SAF': 'OpenDocument()' in main and 'importDatabase(uri)' in main,
    'Questions and practice parsing': 'entries("questions")' in store and 'entries("practice")' in store,
    'Glasmio framework dependencies': 'glasmio-scaffold:0.1.6' in gradle and 'glasmio-preference:0.1.6' in gradle,
    'Android launcher activity': 'android.intent.action.MAIN' in manifest,
    'CI APK build workflow': (root/'.github/workflows/android.yml').exists(),
}
for name, ok in checks.items(): print(('PASS' if ok else 'FAIL') + '  ' + name)
if not all(checks.values()): raise SystemExit(1)
print(f'\n{len(checks)}/{len(checks)} source checks passed')
