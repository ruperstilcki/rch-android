import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Version name: `appVersion` in gradle.properties, changed by hand when a release gets a new label.
val appVersion: String = providers.gradleProperty("appVersion").get()
require(Regex("""\d{1,2}\.\d{1,2}\.\d{1,2}""").matches(appVersion)) {
    "appVersion must look like 1.2.3 (each part 0-99), got '$appVersion'"
}

// Every Play upload needs a higher version code. CI passes the commit count of main
// (-PappVersionCode=…); local builds keep 1.
val appVersionCode: Int = providers.gradleProperty("appVersionCode").orNull
    ?.let { requireNotNull(it.toIntOrNull()) { "appVersionCode must be a number, got '$it'" } }
    ?: 1

// Upload-key signing for release builds: keystore.properties next to this project (kept out of
// git), or SIGNING_* environment variables on CI. Without either, release builds are unsigned.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProperties.getProperty(key) ?: providers.environmentVariable(env).orNull

// Backend config (SPEC §4.3): local.properties (not in git), or environment variables on CI.
// Firebase is set up from these values (no google-services.json, no Google Services plugin).
// A build without them shows a "server not set up" screen instead of crashing.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
fun config(key: String, env: String): String =
    localProps.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: providers.environmentVariable(env).orNull.orEmpty()

android {
    namespace = "app.rch"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.rch"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersion

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${config("firebase.projectId", "FIREBASE_PROJECT_ID")}\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"${config("firebase.appId", "FIREBASE_APP_ID")}\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${config("firebase.apiKey", "FIREBASE_API_KEY")}\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${config("google.webClientId", "GOOGLE_WEB_CLIENT_ID")}\"")
        buildConfigField("String", "MAP_STYLE_URL", "\"${config("map.styleUrl", "MAP_STYLE_URL")}\"")
        // Privacy policy, terms and account deletion (play/site, served by GitHub Pages).
        buildConfigField("String", "LEGAL_BASE_URL", "\"${config("legal.baseUrl", "LEGAL_BASE_URL").ifEmpty { "https://ruperstilcki.github.io/rch-android/play/site" }}\"")
    }

    androidResources {
        // Per-app language in Android 13+ settings: English, Serbian Cyrillic and Serbian Latin.
        generateLocaleConfig = true
        // Only the app's languages, so library strings in other languages don't mix in.
        localeFilters += listOf("en", "sr", "b+sr+Latn")
    }

    bundle {
        // Languages can be switched inside the app, so every language must be in the base APK.
        language { enableSplit = false }
    }

    signingConfigs {
        create("release") {
            signingValue("storeFile", "SIGNING_STORE_FILE")?.let { path ->
                storeFile = rootProject.file(path)
                storePassword = signingValue("storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
            // Whole-app R8 shrinking. Library keep rules plus app/proguard-rules.pro.
            optimization {
                enable = true
            }
            proguardFiles("proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

/**
 * Serbian Cyrillic strings (`values-sr`) are generated from the Latin ones (`values-b+sr+Latn`) on
 * every build (SPEC §13), so only English and Latin are written by hand and Cyrillic never lags.
 */
abstract class CyrillicStrings : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val latin: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val body = Regex("""(<(string|item)(?:\s[^>]*)?>)(.*?)(</\2>)""", RegexOption.DOT_MATCHES_ALL)
        val converted = body.replace(latin.get().asFile.readText()) { m ->
            m.groupValues[1] + toCyrillic(m.groupValues[3]) + m.groupValues[4]
        }.replaceFirst(
            Regex("""(?s)(<\?xml[^>]*\?>).*?<resources"""),
            "$1\n<!-- Generated from values-b+sr+Latn/strings.xml by the CyrillicStrings task. Do not edit. -->\n<resources",
        )
        val dir = outputDir.get().asFile.resolve("values-sr")
        dir.mkdirs()
        dir.resolve("strings.xml").writeText(converted)
    }

    private fun toCyrillic(text: String): String {
        // Placeholders, escapes, entities and inline tags stay as they are; only words change.
        val token = Regex("""km/h|%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]|\\.|&#?[a-zA-Z0-9]+;|<[^>]+>|\p{L}+""")
        return token.replace(text) { m ->
            val t = m.value
            when {
                t == "km/h" -> "км/ч"
                !t[0].isLetter() -> t
                else -> word(t)
            }
        }
    }

    private fun word(w: String): String {
        // Names and acronyms stay Latin: RCH, GPS, GPX, Strava, Google…
        if (w in KEEP || (w.length in 2..4 && w.all { it in 'A'..'Z' })) return w
        UNITS[w]?.let { return it }
        val lower = w.lowercase()
        EXCEPTIONS.entries.firstOrNull { lower.startsWith(it.key) }?.let { (stem, cyr) ->
            if (w == lower) return cyr + letters(w.substring(stem.length))
        }
        return letters(w)
    }

    private fun letters(w: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < w.length) {
            if (i + 1 < w.length) {
                DIGRAPHS[w.substring(i, i + 2)]?.let { out.append(it); i += 2; continue }
            }
            out.append(SINGLE[w[i]] ?: w[i])
            i++
        }
        return out.toString()
    }

    private companion object {
        val KEEP = setOf(
            "Google", "Play", "Nike", "Run", "Club", "Cycle", "Hike", "Android",
            "OpenFreeMap", "MapLibre", "Instagram", "WhatsApp", "Viber", "Xiaomi", "Samsung", "Huawei",
            "Health", "Connect", "English", "Firebase", "Firestore",
        )
        // Unit symbols whose Cyrillic form is not letter by letter.
        val UNITS = mapOf("kcal" to "ккал")
        // Words where "nj", "lj" or "dž" are two letters, not one.
        val EXCEPTIONS = mapOf("injekc" to "инјекц", "konjunk" to "конјунк", "nadživ" to "наджив", "podžup" to "поджуп")
        val DIGRAPHS = mapOf(
            "Lj" to "Љ", "LJ" to "Љ", "lj" to "љ", "Nj" to "Њ", "NJ" to "Њ", "nj" to "њ",
            "Dž" to "Џ", "DŽ" to "Џ", "dž" to "џ",
        )
        val SINGLE: Map<Char, Char> = run {
            val latin = "ABVGDĐEŽZIJKLMNOPRSTĆUFHCČŠabvgdđežzijklmnoprstćufhcčš"
            val cyril = "АБВГДЂЕЖЗИЈКЛМНОПРСТЋУФХЦЧШабвгдђежзијклмнопрстћуфхцчш"
            latin.indices.associate { latin[it] to cyril[it] }
        }
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val task = tasks.register<CyrillicStrings>("generate${name}CyrillicStrings") {
            latin.set(layout.projectDirectory.file("src/main/res/values-b+sr+Latn/strings.xml"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(task, CyrillicStrings::outputDir)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    // Backend and Google sign-in (SPEC §4.4)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    // App Check (SPEC §4.4): Play Integrity in release builds, a debug token in debug builds.
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)

    // Recording (SPEC §5.1): local database, GPS, sea-level altitude, map
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.play.services.location)
    implementation(libs.core.location.altitude)
    implementation(libs.maplibre)

    // Import (SPEC §10): a background job with progress in a notification
    implementation(libs.work.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Room keeps each database version's schema in app/schemas (in git), for migrations later.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
