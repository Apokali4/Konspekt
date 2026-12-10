import java.io.File
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Expand the uploaded course archive during the build so the app receives the
// validated JSON payload and all 38 illustrations as ordinary offline assets.
val pediatricsArchive = layout.projectDirectory.file("src/main/assets/Konspekt-pediatrics-course-upload.zip")
val generatedPediatricsAssets = layout.buildDirectory.dir("generated/pediatricsAssets")
val pediatricsTheoryDocx = rootProject.file("Конспект_Сестринское_дело_в_педиатрии.docx")

val extractPediatricsAssets by tasks.registering {
    inputs.file(pediatricsArchive)
    inputs.file(pediatricsTheoryDocx)
    outputs.dir(generatedPediatricsAssets)
    doLast {
        val archiveFile = pediatricsArchive.asFile
        require(archiveFile.isFile) { "Не найден архив курса педиатрии: ${archiveFile.path}" }
        val outputRoot = generatedPediatricsAssets.get().asFile
        outputRoot.deleteRecursively()
        outputRoot.mkdirs()
        require(pediatricsTheoryDocx.isFile) {
            "Не найден DOCX-конспект педиатрии: ${pediatricsTheoryDocx.path}"
        }
        pediatricsTheoryDocx.copyTo(File(outputRoot, "Конспект_Сестринское_дело_в_педиатрии.docx"), overwrite = true)
        val prefix = "pediatrics-github-upload/app/src/main/assets/"
        ZipFile(archiveFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
                val relativePath = entry.name.removePrefix(prefix)
                val output = File(outputRoot, relativePath)
                require(output.canonicalPath.startsWith(outputRoot.canonicalPath + File.separator)) {
                    "Недопустимый путь в архиве курса педиатрии: ${entry.name}"
                }
                output.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    output.outputStream().use { target -> input.copyTo(target) }
                }
            }
        }
        require(File(outputRoot, "pediatrics.json.gz.b64").isFile) {
            "В архиве отсутствует pediatrics.json.gz.b64"
        }
        val illustrationDir = File(outputRoot, "pediatrics-illustrations")
        val illustrationCount = illustrationDir.listFiles()?.count {
            it.isFile && it.name.matches(Regex("pediatrics-\\d{2}\\.webp"))
        } ?: 0
        require(illustrationCount == 38) {
            "В архиве должно быть 38 иллюстраций педиатрии, найдено: $illustrationCount"
        }
    }
}

android {
    namespace = "ru.apokali4.konspekt"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "ru.apokali4.konspekt"
        minSdk = 31
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 20003
        versionName = "2.0.5"
    }
    buildTypes {
        getByName("release") {
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets.getByName("main").assets.srcDir(generatedPediatricsAssets.get().asFile)
}

tasks.configureEach {
    // Both asset merging and the release lint model read the generated assets.
    // Wire the producer task explicitly so Gradle 9 can validate task ordering.
    if (
        (name.startsWith("merge") && name.endsWith("Assets")) ||
        name.contains("Lint", ignoreCase = true)
    ) {
        dependsOn(extractPediatricsAssets)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
