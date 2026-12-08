from pathlib import Path
import json
import re
import xml.etree.ElementTree as ET

root = Path(__file__).parent
main = (root / "app/src/main/java/ru/apokali4/konspekt/MainActivity.kt").read_text()
speech = (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text()
quiz = (root / "app/src/main/java/ru/apokali4/konspekt/QuizGenerator.kt").read_text()
quiz_tests = (root / "app/src/test/java/ru/apokali4/konspekt/QuizGeneratorTest.kt").read_text()
store = (root / "app/src/main/java/ru/apokali4/konspekt/data/LibraryStore.kt").read_text()
asset = root / "app/src/main/assets/pharmacology.json"
gradle = (root / "app/build.gradle.kts").read_text()
manifest = (root / "app/src/main/AndroidManifest.xml").read_text()
root_build = (root / "build.gradle.kts").read_text()
readme = (root / "README.md").read_text(encoding="utf-8")
notices = (root / "THIRD_PARTY_NOTICES.md").read_text(encoding="utf-8")
illustration_assets = re.findall(r'"(\d+)" to "([^"]+\.webp)"', store)
missing_illustrations = [name for _, name in illustration_assets if not (root / "app/src/main/assets/servier-assets" / name).is_file()]
xml_files = [root / "app/src/main/AndroidManifest.xml", *list((root / "app/src/main/res").rglob("*.xml"))]
xml_errors = []
for xml_file in xml_files:
    try:
        ET.parse(xml_file)
    except ET.ParseError as failure:
        xml_errors.append(f"{xml_file}: {failure}")

course = json.loads(asset.read_text(encoding="utf-8")) if asset.exists() else {}
questions = course.get("questions", [])
glossary = course.get("glossary", {})
workflow = (root / ".github/workflows/android.yml").read_text()
# Fail early on verifier syntax errors before any project assertions.
compile(Path(__file__).read_text(encoding="utf-8"), __file__, "exec")

checks = {
    "Jetpack Compose activity": "setContent { KonspektApp() }" in main,
    "Custom LiquidGlass renderer samples a recorded backdrop and applies refraction": all(x in main + (root / "app/src/main/java/ru/apokali4/konspekt/glass/LiquidGlass.kt").read_text() for x in ("LiquidGlassHost(", "LiquidGlassPanel(", "GlassBackdrop", "refraction", "bleed", "RenderEffect")) and all(x not in main + gradle for x in ("Prismal", "prismal", "styropyr0")),
    "No WebView wrapper": "WebView" not in main and "android.webkit" not in main,
    "SQLite local materials": "CREATE TABLE IF NOT EXISTS materials" in store,
    "Bundled pharmacology asset exists": asset.is_file(),
    "Exactly 70 bundled questions": len(questions) == 70,
    "All 37 practice tasks restored": len(course.get("practice", [])) == 37,
    "Practice tab and its task screen remain available": '"Практика" to "Практика"' in main and '"Практика" -> LazyColumn' in main and "items(material.practice" in main,
    "Practice tasks contain condition, description and Latin prescription": all(str(x.get("q", "")).strip() and str(x.get("a", "")).strip() and str(x.get("rx", "")).strip() for x in course.get("practice", [])),
    "Duplicate Courses tab and screen removed": "COURSES(" not in main and "Page.COURSES" not in main and "CoursesScreen(" not in main and "Курсы" not in main,
    "Every practice task has a Latin prescription": all(str(x.get("rx", "")).strip() for x in course.get("practice", [])),
    "Latin tachycardia typo corrected": "тахикардия" in glossary and "tахикардия" not in glossary,
    "Question illustrations rendered": "QuestionIllustration(question.illustration)" in main,
    "Decorative sphere placeholders are not assigned": all(name not in store for name in ("general-items-09.webp", "general-items-10.webp", "general-items-11.webp", "general-items-12.webp", "general-items-13.webp", "general-items-14.webp", "general-items-15.webp", "receptors-channels-09.webp", "receptors-channels-10.webp", "receptors-channels-11.webp")),
    "Quiz always uses the complete question list": "QuizGenerator.create(entries, random = Random(quizSeed))" in main and "selectedQuizNumbers" not in main,
    "Quiz question and answer order is shuffled": ".shuffled(random)" in quiz,
    "Quiz auto-advances after an answer while cards expose a manual next action": "delay(700)" in main and "LaunchedEffect(selected, index, autoAdvance)" in main and "if (autoAdvance && selected != null)" in main and "if (selected != null && !autoAdvance)" in main,
    "Settings omit the supported-format list": "Поддерживаются PDF" not in main,
    "Bottom navigation is rendered as a fixed glass control": "Page.entries.map { it.key to it.title }" in main and "Alignment.BottomCenter" in main and "GlassSegmentedControl(" in main,
    "Study navigation exposes all four study modes in one glass segmented control": 'listOf("Конспект" to "Конспект", "Практика" to "Практика", "Тест" to "Тест", "Словарь" to "Словарь")' in main and "GlassSegmentedControl(" in main and "items.forEach" in main,
    "Four-choice quiz starts immediately": '"Тест" -> QuizScreen' in main and "item.options.forEachIndexed" in main and "Настройка теста" not in main,
    "Original course glossary restored": len(glossary) >= 100 and all(str(k).strip() and str(v).strip() for k, v in glossary.items()),
    "Existing installs receive glossary migration": "UPDATE materials SET content_json = ? WHERE id = ?" in store,
    "Every bundled question has a non-empty answer": all(str(x.get("q", "")).strip() and str(x.get("a", "")).strip() for x in questions),
    "Every question has four unique authored options and one correct answer": all(len(x.get("options", [])) == 4 and len(set(x.get("options", []))) == 4 and all(str(v).strip() for v in x.get("options", [])) and x.get("correctAnswer") in x.get("options", []) for x in questions),
    "Original question numbering preserved": len({str(x.get("n", "")) for x in questions}) == 70,
    "Bundled pharmacology and children-health materials are seeded during store construction": re.search(r"init\s*\{\s*ensureBundledPharmacology\(\)\s*ensureBundledChildrenHealth\(\)\s*\}", store) is not None and '"bundled-pharmacology"' in store and '"bundled-children-health"' in store,
    "Seed does not overwrite existing user material": "INSERT OR IGNORE INTO materials" in store,
    "Legacy SQLite import retained": "fun importDatabase(uri: Uri)" in store and "validateLegacyDatabase" in store,
    "No APK import feature": "importStudyApk" not in main + store and "StudyApkParser" not in main + store,
    "Questions and practice parsing": 'entries("questions")' in store and 'entries("practice")' in store,
    "Maven Central repository is configured for Vitro": "mavenCentral()" in (root / "settings.gradle.kts").read_text(),
    "No unused external Vitro renderer dependency remains": "io.github.itshedimisawi:vitro" not in gradle,
    "Bundled Dmitri voice archive is present and non-empty": (root / "app/src/main/assets/dmitri-int8.tar.bz2").is_file() and (root / "app/src/main/assets/dmitri-int8.tar.bz2").stat().st_size > 1_000_000,
    "Runtime voice controller has no network downloader": "MODEL_ASSET" in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text() and all(x not in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text() for x in ("HttpURLConnection", "MODEL_URL", "java.net.URL")),
    "Android launcher activity": "android.intent.action.MAIN" in manifest,
    "Branded launcher icon configured": 'android:icon="@mipmap/ic_launcher"' in manifest,
    "Native splash screen configured": "windowSplashScreenAnimatedIcon" in (root / "app/src/main/res/values/styles.xml").read_text(),
    "Book launcher artwork exists": (root / "app/src/main/res/drawable/ic_splash_book.xml").is_file() and (root / "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").is_file(),
    "About section shows actual app version and build": "BuildConfig.VERSION_NAME" in main and "BuildConfig.VERSION_CODE" in main and "О приложении" in main,
    "About section shows thanks without donation details": "Спасибо, что используешь" in main and "Реквизиты для поддержки автора" not in main,
    "Launcher artwork uses a transparent adaptive foreground": 'android:pathData="M0,0h108v108h-108z"' not in (root / "app/src/main/res/drawable/ic_splash_book.xml").read_text(),
    "Three persistent appearance modes are available": all(x in main for x in ('"light" to "Светлая"', '"dark" to "Тёмная"', '"system" to "Системная"', 'getString("theme_mode", "system")')),
    "System appearance follows Android setting": "isSystemInDarkTheme()" in main and "else -> systemDark" in main,
    "Splash follows selected appearance": "StartupSplashScreen(step = startupStep, isDark = darkTheme)" in main and "if (isDark)" in (root / "app/src/main/java/ru/apokali4/konspekt/StartupSplashScreen.kt").read_text(),
    "Animated Compose startup screen is implemented": "StartupSplashScreen(step = startupStep, isDark = darkTheme)" in main and "rememberInfiniteTransition" in (root / "app/src/main/java/ru/apokali4/konspekt/StartupSplashScreen.kt").read_text(),
    "SQLite helper and both bundled seeders initialize off the main thread": "withContext(Dispatchers.IO) { LibraryStore(context.applicationContext) }" in main and re.search(r"init\s*\{\s*ensureBundledPharmacology\(\)\s*ensureBundledChildrenHealth\(\)\s*\}", store) is not None,
    "Imported text files are visible in the study screen": "material.sourceText.isNotBlank()" in main and "SelectionContainer" in main and "material.sourceText" in main,
    "Imported database backup is retained until validation and seeding finish": store.find("backup.delete()", store.find("if (!temp.renameTo(target))")) > store.find("ensureBundledPharmacology()", store.find("if (!temp.renameTo(target))")) and "catch (failure: Throwable)" in store and "backup.copyTo(target, overwrite = true)" in store,
    "Library loads off the main thread before the home screen": "withContext(Dispatchers.IO) { library.all() }" in main and "startupComplete = true" in main,
    "Splash remains visible for at least four seconds": "minimumSplashDuration = 4_000L" in main and "startupStartedAt" in main,
    "Library loading stage has a visible two-and-a-half-second hold": "delay(2_500)" in main,
    "Startup animation includes a page turn and glow": all(x in (root / "app/src/main/java/ru/apokali4/konspekt/StartupSplashScreen.kt").read_text() for x in ("pageTurn", "glow-pulse", "Подготавливаем материалы")),
    "Adaptive launcher uses a safe-zone foreground": "ic_launcher_foreground" in (root / "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").read_text(),
    "Adaptive launcher exposes a monochrome layer": "ic_launcher_monochrome" in (root / "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").read_text(),
    "Release APK ProGuard rules file exists": (root / "app/proguard-rules.pro").is_file(),
    "Release APK enables R8 and resource shrinking": all(x in gradle for x in ("isMinifyEnabled = true", "isShrinkResources = true", "proguard-android-optimize.txt")) and 'signingConfig = signingConfigs.getByName("debug")' in gradle,
    "Legacy Glasmio renderer is fully removed": "Glasmio" not in main + gradle,
    "Quiz uses available vertical space": 'modifier = Modifier.weight(1f),' in main and 'modifier = modifier.fillMaxWidth(),' in main,
    "Quiz answers use full-width wrapping glass tiles": "item.options.forEachIndexed" in main and "UltraGlassSurface(" in main and "Modifier.fillMaxWidth()" in main and "heightIn(min = 68.dp)" in main and "padding(horizontal = 14.dp, vertical = 12.dp)" in main,
    "Quiz answers wrap without a max-line truncation": all(x in main for x in ("softWrap = true", "MaterialTheme.typography.bodyLarge", "heightIn(min = 68.dp)")) and "maxLines = 2" not in main,
    "Quiz renders all four answer choices": "item.options.forEachIndexed" in main and 'listOf("А", "Б", "В", "Г")' in main,
    "Quiz uses authored per-question options without generated truncation": "entry.options" in (root / "app/src/main/java/ru/apokali4/konspekt/QuizGenerator.kt").read_text() and "MAX_OPTION_LENGTH" not in (root / "app/src/main/java/ru/apokali4/konspekt/QuizGenerator.kt").read_text() and "correctAnswer" in store,
    "CI builds and verifies the optimized installable release APK": all(x in workflow for x in (":app:assembleRelease", "app-release.apk", '"$APKSIGNER" verify --verbose')) and ":app:assembleDebug" not in workflow,
    "Release assembly is gated behind dependency resolution and unit tests": all(x in workflow for x in ("  preflight:", "  release:", "    needs: preflight", ":app:compileDebugKotlin :app:compileReleaseKotlin", ":app:testDebugUnitTest", ":app:assembleRelease")),
    "AGP 9.4.1 uses the compatible Kotlin Compose compiler 2.5.0": 'id("com.android.application") version "9.4.1"' in root_build and 'id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"' in root_build,
    "CI uses Gradle 9.6.0 and JDK 21": "gradle-version: '9.6.0'" in workflow and "java-version: '21'" in workflow,
    "Legacy SQLite import is reachable from Settings": all(x in main for x in ("val importDatabaseFile =", "library.importDatabase(uri)", "onImportDatabase = { importDatabaseFile.launch(arrayOf(\"*/*\")) }", "onImportDatabase: () -> Unit", "Перенести базу из старой версии")),
    "Startup failures are shown instead of leaving the splash screen stuck": "startupError" in main and "Не удалось запустить приложение" in main,
    "All mapped question illustrations exist": bool(illustration_assets) and not missing_illustrations,
    "All Android XML resources are well formed": not xml_errors,
    "No stale Glasmio references remain": all(x not in main + gradle + readme + notices for x in ("Glasmio", "glasmio")),
    "Gradle Wrapper files exist and pin version 9.6.0": all((root / p).is_file() for p in ("gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties")) and "gradle-9.6.0-bin.zip" in (root / "gradle/wrapper/gradle-wrapper.properties").read_text(),
    "CI uses Gradle Wrapper for build tasks": all(x in workflow for x in ("./gradlew -p \"$PROJECT_DIR\" :app:compileDebugKotlin :app:compileReleaseKotlin", "./gradlew -p \"$PROJECT_DIR\" :app:testDebugUnitTest", "./gradlew -p \"$PROJECT_DIR\" :app:assembleRelease")) and "gradle :app:" not in workflow,
    "README documents Gradle Wrapper commands": all(x in readme for x in ("Gradle Wrapper", "Gradle: **9.6.0**", "./gradlew :app:assembleDebug", "./gradlew :app:assembleRelease", "gradlew.bat")),
    "Third-party notice identifies Vitro and Apache 2.0": all(x in notices for x in ("Vitro 0.1.0", "io.github.itshedimisawi:vitro:0.1.0", "Apache License 2.0")),
    "Quiz accepts a single question with four authored options": "selectedEntries.size < 4" not in quiz and "supportsSingleQuestionWithFourAuthoredOptions" in quiz_tests,
    "Quiz rejects blank prompts and answers": "entry.question.isBlank()" in quiz and "entry.answer.isBlank()" in quiz and "rejectsBlankQuestionAndAnswer" in quiz_tests,
    "Legacy database downgrade validates required columns": "override fun onDowngrade" in store and "PRAGMA table_info(materials)" in store and "columns.containsAll(required)" in store,
    "Unused direct Android dependencies are removed": all(x not in gradle for x in ("org.json:json", "lifecycle-runtime-ktx", "lifecycle-viewmodel-compose", "androidTestImplementation", "ui-test-manifest")),
    "CI uses the maintained Gradle setup action": "gradle/actions/setup-gradle@v6" in workflow,
    "Release APK alignment and checksum are verified": '"$ZIPALIGN" -c -v 4' in workflow and "sha256sum app/build/outputs/apk/release/app-release.apk" in workflow,
    "Rolling release tag is updated and stale debug APK is removed": "git tag -f latest-apk" in workflow and "gh release delete-asset latest-apk app-debug.apk --yes" in workflow,
    "Offline speech uses Sherpa-ONNX and Piper rather than Android system TTS": all(x in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text() for x in ("OfflineTts(", "piperPhonemizeInitialize", "piperPhonemizeText", "AudioTrack")) and "android.speech.tts" not in "".join(p.read_text(errors="ignore") for p in (root / "app/src/main/java").rglob("*.kt")),
    "Piper phonemizer initializes once per process": "processPhonemizerInitialized" in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text() and "phonemizerInitializationLock" in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text(),
    "Original Dmitri voice is bundled as a verified APK asset": all(x in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text() for x in ("tts/dmitri", "dmitri-int8.tar.bz2", "MODEL_ASSET", "assets.open(MODEL_ASSET)")) and "kat580" not in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text().lower(),
    "Kat580 cleanup preserves Dmitri model and library database": all(x in (root / "app/src/main/java/ru/apokali4/konspekt/speech/LegacySpeechDataCleanup.kt").read_text() for x in ('"tts/kat580"', '"tts/.kat580-staging"', '"kat580-medium.tar.bz2"')) and "tts/dmitri" in (root / "app/src/test/java/ru/apokali4/konspekt/speech/SpeechTextTest.kt").read_text() and "library.sqlite3" in (root / "app/src/test/java/ru/apokali4/konspekt/speech/SpeechTextTest.kt").read_text() and "legacySpeechCleanupRemovesKat580AndPreservesDmitriAndLibraryData" in (root / "app/src/test/java/ru/apokali4/konspekt/speech/SpeechTextTest.kt").read_text(),
    "Piper initialization failure is rejected before native phonemization": "check(sampleRate > 0)" in (root / "app/src/main/java/ru/apokali4/konspekt/speech/SpeechController.kt").read_text(),
    "Old Yandex speech manifest is removed": not (root / "app/src/main/assets/speech_manifest.json").exists(),
    "Piper eSpeak data and Sherpa/Piper native libraries are checked inside the APK": all(x in workflow for x in ("assets/espeak-ng-data/ru_dict", "lib/arm64-v8a/libpiper-phonemize-jni.so", "lib/arm64-v8a/libonnxruntime.so", "lib/arm64-v8a/libsherpa-onnx-jni.so")) and "assets/tts/kat580" not in workflow,
    "Dmitri voice archive SHA-256 is pinned in CI and Kat580 model packaging is gone": "29348a33ec521bb88ae466270d89223a0cd7bc57597e3c3581a5a4a40c81abd6" in workflow and "assets/tts/kat580" not in workflow.lower() and "prepare_kat580_model.py" not in workflow,
    "Sherpa-ONNX AAR is pinned by SHA-256 before use": "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50" in workflow,
    "Speech tests cover Russian Piper language and chunking": all(x in (root / "app/src/test/java/ru/apokali4/konspekt/speech/SpeechTextTest.kt").read_text() for x in ("russianLocaleIsMappedToPiperEspeakVoiceId", "missingModelLanguageFallsBackToRussianPiperVoice", "longSpeechTextIsSplitWithoutDroppingWords")),
    "Release ABI is restricted to arm64-v8a": 'abiFilters += "arm64-v8a"' in gradle,
    "Speech controller is app-scoped and survives study-screen navigation": "val speechController = remember(context) { SpeechController(context.applicationContext) }" in main and "speechController = speechController" in main and "rememberSpeechController" not in main,
    "Bundled offline voice is preloaded after the title splash": "LaunchedEffect(showTitleSplash, speechController)" in main and "if (!showTitleSplash) speechController.preload()" in main,
    "Speech runtime preparation is one-time and serialized": "private val preparationMutex = Mutex()" in speech and "if (runtimePrepared) return" in speech and "runtimePrepared = true" in speech and "prepareRuntime()" in speech,
    "Model cleanup and extraction are outside the per-utterance hot path": "cleanupLegacySpeechData" not in speech[speech.find("fun toggle("):speech.find("fun stop(")] and "downloadAndInstallModel()" not in speech[speech.find("fun toggle("):speech.find("fun stop(")],
    "Speech engine is initialized before first utterance during preload": "fun preload()" in speech and "prepareRuntime()" in speech and "getOrCreateEngine()" in speech[speech.find("private suspend fun prepareRuntime"):speech.find("fun toggle(")],
}
for name, ok in checks.items():
    print(("PASS" if ok else "FAIL") + "  " + name)
if not all(checks.values()):
    raise SystemExit(1)
print()
print(f"{sum(checks.values())}/{len(checks)} source checks passed")
