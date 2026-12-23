import groovy.json.JsonSlurper
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Load keystore properties from external file
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "com.fixupxer"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fixupxer"
        minSdk = 21
        targetSdk = 36
        versionCode = 68
        versionName = "2.11.6"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        
        // Add build config fields
        buildConfigField("String", "VERSION_NAME", "\"2.11.6\"")
        buildConfigField("int", "VERSION_CODE", "68")
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("app/keystore/fixupxer.keystore")
            storePassword = (keystoreProperties["storePassword"] as? String)?.trim() ?: System.getenv("KEYSTORE_PASSWORD") ?: ""
            keyAlias = (keystoreProperties["keyAlias"] as? String)?.trim() ?: System.getenv("KEY_ALIAS") ?: ""
            keyPassword = (keystoreProperties["keyPassword"] as? String)?.trim() ?: System.getenv("KEY_PASSWORD") ?: ""
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs = listOf(
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi"
        )
    }
    
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
    
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Include LICENSE files in APK/AAB for GPL compliance
            // Note: includes are handled via assets folder
        }
    }
    
    testOptions {
        animationsDisabled = true
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "1536m"
            }
        }
    }
    
    // Google Play dependenciesInfo block for Play Store submissions
    dependenciesInfo {
        includeInBundle = false
        includeInApk = false
    }

    lint {
        abortOnError = true // still fail on real issues
        warningsAsErrors = false
        disable.addAll(listOf(
            "UnusedResources",
            "IconDuplicates",
            "VectorRaster",
            "IconDipSize",
            "IconLauncherShape",
            "IconLocation",
            "GradleDependency",
            "AndroidGradlePluginVersion",
            "UseTomlInstead",
            "ContentDescription",
            "LockedOrientationActivity",
            "DiscouragedApi",
            "UseAppTint"
        ))
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// AGP can generate different baseline.prof contents across identical builds.
// Disable these optional profiles so Windows and F-Droid Linux APKs reproduce.
// https://f-droid.org/docs/Reproducible_Builds/#bug-baselineprof-not-deterministic
tasks.configureEach {
    if (name.contains("ArtProfile")) enabled = false
}

// Offline deterministic codegen from catalog/rules-catalog.json (zero network, LF-only UTF-8).
@CacheableTask
abstract class GenerateRulesCatalogTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val catalogFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val source = catalogFile.get().asFile
        @Suppress("UNCHECKED_CAST")
        val root = JsonSlurper().parse(source, "UTF-8") as Map<String, Any?>
        val schemaVersion = (root["schemaVersion"] as? Number)?.toInt()
        require(schemaVersion == 1) { "Unsupported rules-catalog.json schemaVersion: $schemaVersion" }

        fun stringList(value: Any?, field: String): List<String> {
            @Suppress("UNCHECKED_CAST")
            val raw = value as? List<Any?> ?: error("Expected array for $field")
            return raw.map { it as? String ?: error("Expected string item in $field") }
        }

        fun escapeKotlin(value: String): String = buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '$' -> append("\\$")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(ch)
                }
            }
            append('"')
        }

        fun formatCollection(fn: String, items: List<String>, indent: String): String {
            if (items.isEmpty()) return if (fn == "setOf") "emptySet()" else "emptyList()"
            return items.joinToString(
                separator = ",\n$indent    ",
                prefix = "$fn(\n$indent    ",
                postfix = "\n$indent)"
            ) { escapeKotlin(it) }
        }

        @Suppress("UNCHECKED_CAST")
        val general = root["generalTracking"] as Map<String, Any?>
        val generalParams = stringList(general["params"], "generalTracking.params")
        val generalPrefixes = stringList(general["prefixes"], "generalTracking.prefixes")
        val stripFragmentPrefixes = stringList(
            general["stripFragmentPrefixes"],
            "generalTracking.stripFragmentPrefixes"
        )

        @Suppress("UNCHECKED_CAST")
        val rulesRaw = root["platformParameterRules"] as List<Map<String, Any?>>
        val allowedCategories = setOf(
            "SOCIAL_MEDIA", "E_COMMERCE", "SEARCH_ENGINES",
            "VIDEO_PLATFORMS", "NEWS_MEDIA", "GENERAL", "OTHER"
        )

        @Suppress("UNCHECKED_CAST")
        val frontends = root["frontends"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val igFrontends = frontends["instagram"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val ttFrontends = frontends["tiktok"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val xFrontends = frontends["x"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val bskyFrontends = frontends["bluesky"] as Map<String, Any?>

        val outFile = outputDir.get().file("com/fixupxer/cleaners/GeneratedRulesCatalog.kt").asFile
        outFile.parentFile.mkdirs()

        val sb = StringBuilder()
        sb.append("// SPDX-License-").append("Identifier: GPL-3.0-or-later\n")
        sb.append("// GENERATED FILE - DO NOT EDIT. Source: catalog/rules-catalog.json\n")
        sb.append("package com.fixupxer.cleaners\n\n")
        sb.append("internal object GeneratedRulesCatalog {\n")
        sb.append("    val generalTrackingParams: Set<String> = ")
            .append(formatCollection("setOf", generalParams, "    ")).append("\n\n")
        sb.append("    val generalTrackingPrefixes: List<String> = ")
            .append(formatCollection("listOf", generalPrefixes, "    ")).append("\n\n")
        sb.append("    val generalStripFragmentPrefixes: List<String> = ")
            .append(formatCollection("listOf", stripFragmentPrefixes, "    ")).append("\n\n")
        sb.append("    val platformParameterRules: List<PlatformParameterRule> = listOf(\n")
        rulesRaw.forEachIndexed { idx, rule ->
            val id = rule["id"] as String
            val displayName = rule["displayName"] as String
            val category = rule["category"] as String
            require(category in allowedCategories) { "Unknown CleanerCategory '$category' in rule '$id'" }
            val domains = stringList(rule["domains"], "$id.domains")
            val removeKeys = stringList(rule["removeKeys"], "$id.removeKeys")
            val removePrefixes = stringList(rule["removePrefixes"] ?: emptyList<String>(), "$id.removePrefixes")
            val preserveKeys = stringList(rule["preserveKeys"] ?: emptyList<String>(), "$id.preserveKeys")
            val includeSubdomains = (rule["includeSubdomains"] as? Boolean) ?: true
            val ignoreKeyCase = (rule["ignoreKeyCase"] as? Boolean) ?: false

            sb.append("        PlatformParameterRule(\n")
            sb.append("            id = ").append(escapeKotlin(id)).append(",\n")
            sb.append("            displayName = ").append(escapeKotlin(displayName)).append(",\n")
            sb.append("            category = CleanerCategory.").append(category).append(",\n")
            sb.append("            domains = ").append(formatCollection("listOf", domains, "            ")).append(",\n")
            sb.append("            removeKeys = ").append(formatCollection("setOf", removeKeys, "            ")).append(",\n")
            sb.append("            removePrefixes = ").append(formatCollection("listOf", removePrefixes, "            ")).append(",\n")
            sb.append("            preserveKeys = ").append(formatCollection("setOf", preserveKeys, "            ")).append(",\n")
            sb.append("            includeSubdomains = ").append(includeSubdomains).append(",\n")
            sb.append("            ignoreKeyCase = ").append(ignoreKeyCase).append("\n")
            sb.append("        )")
            if (idx < rulesRaw.lastIndex) sb.append(",")
            sb.append("\n")
        }
        sb.append("    )\n\n")
        sb.append("    val retiredUnsafeFrontendDomains: List<String> = ")
            .append(formatCollection("listOf", stringList(frontends["retiredUnsafe"], "frontends.retiredUnsafe"), "    ")).append("\n\n")
        sb.append("    val xEmbedDefault: String = ").append(escapeKotlin(xFrontends["embedDefault"] as String)).append("\n")
        sb.append("    val xLegacyEmbedDomains: List<String> = ")
            .append(formatCollection("listOf", stringList(xFrontends["legacyEmbed"], "frontends.x.legacyEmbed"), "    ")).append("\n\n")
        sb.append("    val instagramPrimaryProxies: List<String> = ")
            .append(formatCollection("listOf", stringList(igFrontends["embedPrimary"], "frontends.instagram.embedPrimary"), "    ")).append("\n")
        sb.append("    val instagramBackupProxies: List<String> = ")
            .append(formatCollection("listOf", stringList(igFrontends["embedBackup"], "frontends.instagram.embedBackup"), "    ")).append("\n")
        sb.append("    val instagramLegacyProxies: List<String> = ")
            .append(formatCollection("listOf", stringList(igFrontends["legacy"], "frontends.instagram.legacy"), "    ")).append("\n\n")
        sb.append("    val tiktokPrimaryProxies: List<String> = ")
            .append(formatCollection("listOf", stringList(ttFrontends["embedPrimary"], "frontends.tiktok.embedPrimary"), "    ")).append("\n")
        sb.append("    val tiktokBackupProxies: List<String> = ")
            .append(formatCollection("listOf", stringList(ttFrontends["embedBackup"], "frontends.tiktok.embedBackup"), "    ")).append("\n")
        sb.append("    val tiktokLegacyProxies: List<String> = ")
            .append(formatCollection("listOf", stringList(ttFrontends["legacy"], "frontends.tiktok.legacy"), "    ")).append("\n\n")
        sb.append("    val blueskyEmbedDefault: String = ").append(escapeKotlin(bskyFrontends["embedDefault"] as String)).append("\n")
        sb.append("}\n")

        outFile.writeText(sb.toString(), StandardCharsets.UTF_8)
    }
}

androidComponents {
    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { it.uppercaseChar() }
        val genTask = tasks.register<GenerateRulesCatalogTask>("generate${capName}RulesCatalog") {
            catalogFile.set(rootProject.file("catalog/rules-catalog.json"))
        }
        variant.sources.java?.addGeneratedSourceDirectory(genTask, GenerateRulesCatalogTask::outputDir)
    }
}

dependencies {
    // Core Android
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    
    // Material Design
    implementation(libs.material)
    implementation(libs.androidx.appcompat)
    
    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    
    // Dependency Injection
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    
    // Room Database
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    
    // Logging
    implementation(libs.timber)
    implementation(libs.re2j)
    
    // Memory leak detection (debug only)
    debugImplementation(libs.leakcanary)
    
    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.gson) // JsonBasedCleanerTest čita test-cases.json
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.espresso.contrib) // RecyclerView actions
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.espresso.accessibility)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.uiautomator)
} 
