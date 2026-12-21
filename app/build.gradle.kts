import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.ProductFlavor
import com.android.build.api.variant.FilterConfiguration
import com.google.protobuf.gradle.id
import com.mikepenz.aboutlibraries.plugin.DuplicateMode
import com.mikepenz.aboutlibraries.plugin.DuplicateRule
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.protobuf)
    alias(libs.plugins.kotlin.plugin.serialization)
    alias(libs.plugins.aboutLibraries)
    alias(libs.plugins.openapi.generator)
}

val isCI = providers.environmentVariable("CI").orElse("false").map { it.toBoolean() }
val shouldSign =
    isCI.zip(
        providers.environmentVariable("KEY_ALIAS").orElse("").map { it.isNotBlank() },
    ) { isCI, hasKey ->
        isCI && hasKey
    }
val ffmpegModuleExists =
    providers.provider { project.file("libs/lib-decoder-ffmpeg-release.aar").exists() }
val av1ModuleExists =
    providers.provider { project.file("libs/lib-decoder-av1-release.aar").exists() }
val mpvModuleExists =
    providers.provider { project.file("libs/wholphin-mpv-release.aar").exists() }
val extensionsRepoActive =
    providers.provider { project.hasProperty("WholphinExtensionsUsername") }

// See https://issuetracker.google.com/issues/402800800
val isBuildingBundle =
    providers.provider {
        gradle.startParameter.taskNames.any { it.lowercase().contains("bundle") }
    }

val gitTags =
    providers
        .exec { commandLine("git", "tag", "--list", "v*", "p*") }
        .standardOutput.asText
        .get()

val gitDescribe =
    providers
        .exec { commandLine("git", "describe", "--tags", "--long", "--match=v*") }
        .standardOutput.asText
        .getOrElse("v0.0.0")

/** Fork: the upstream release the fork's version codes count from, see forkCommitsSinceBase */
val FORK_BASE_TAG = "v1.0.7"

// Fork: commits since the release the fork grew from. Unlike the count since the latest tag, this
// only ever goes up, so merging a newer upstream release (whose tag resets that count) can't number
// a build below the one already installed. Empty if that tag isn't fetched (eg a shallow clone).
val forkCommitsSinceBase =
    providers
        .exec {
            commandLine("git", "rev-list", "--count", "$FORK_BASE_TAG..HEAD")
            isIgnoreExitValue = true
        }.standardOutput.asText
        .getOrElse("")

kotlin {
    compilerOptions {
        languageVersion = org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4
        jvmTarget = JvmTarget.JVM_11
        javaParameters = true
    }
}

private fun Provider<String>.getInt() = get().toInt()

configure<ApplicationExtension> {
    namespace = "com.github.damontecres.wholphin"
    compileSdk {
        version =
            release(libs.versions.compileSdk.getInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.getInt()
            }
    }

    defaultConfig {
        applicationId = "com.github.damontecres.wholphin"
        minSdk = libs.versions.minSdk.getInt()
        targetSdk = libs.versions.targetSdk.getInt()
        // Upstream numbers releases by tag count. Fork builds come out between tags, all with
        // the same count, and Google Play needs every upload numbered above the last: they add
        // the commits since the tag, eg v1.0.7-97 is 59 tags * 10000 + 97 = 590097
        val tagCount = gitTags.trim().lines().size
        val sinceTag =
            Regex("-(\\d+)-g[0-9a-f]+$")
                .find(gitDescribe.trim())
                ?.groupValues
                ?.get(1)
                ?.toInt() ?: 0
        // Fork builds count from FORK_BASE_TAG instead (see forkCommitsSinceBase): v1.0.7-120 was
        // 590120, and after merging upstream v1.0.9 the count since the tag would drop to ~53
        val forkSince = forkCommitsSinceBase.trim().toIntOrNull() ?: sinceTag
        versionCode = if (project.hasProperty("forkBuild")) tagCount * 10000 + forkSince else tagCount
        versionName = gitDescribe.trim().removePrefix("v").ifBlank { "0.0.0" }
        testInstrumentationRunner = "com.github.damontecres.wholphin.test.WholphinTestRunner"

        buildConfigField("long", "BUILD_TIME", System.currentTimeMillis().toString())

        // Personal fork builds (-PforkBuild) check their own update feed, served by Scuffed, and
        // install updates themselves. Everything else keeps upstream's release feed. The upstream
        // URL is repeated in services/update/ForkUpdates.kt, which needs it to spot old installs.
        val forkBuild = project.hasProperty("forkBuild")
        val updateUrl =
            if (forkBuild) {
                providers.gradleProperty("forkUpdateUrl").getOrElse("https://add.beefmc.com/update")
            } else {
                "https://api.github.com/repos/damontecres/Wholphin/releases/latest"
            }
        buildConfigField("String", "DEFAULT_UPDATE_URL", "\"$updateUrl\"")
        buildConfigField("boolean", "SELF_UPDATE", forkBuild.toString())

        // Fork builds are GooseFlix: blue by default, and signed in to one built-in server
        // with no server setup. An empty HOME_SERVER_URL keeps upstream's server screens.
        val homeServerUrl =
            if (forkBuild) providers.gradleProperty("forkHomeServerUrl").getOrElse("https://jelly.grit.bot") else ""
        buildConfigField("boolean", "GOOSEFLIX", forkBuild.toString())
        buildConfigField("String", "HOME_SERVER_URL", "\"$homeServerUrl\"")
        // Fork: Scuffed's Seerr proxy, which every user is connected to with no setup (GooseFlix
        // #1516). Set -PforkSeerrProxyUrl= (empty) to turn it off and keep upstream's
        // add-a-Seerr-server-by-hand.
        val seerrProxyUrl =
            if (forkBuild) {
                providers.gradleProperty("forkSeerrProxyUrl").getOrElse("https://add.beefmc.com/api/gooseflix/seerr")
            } else {
                ""
            }
        buildConfigField("String", "SEERR_PROXY_URL", "\"$seerrProxyUrl\"")
        // Fork: the backup Jellyfin server the app fails over to (GooseFlix #1733). Scuffed's
        // backup-login answer wins; this is where to look for a sign-in saved by hand.
        val backupServerUrl =
            if (forkBuild) providers.gradleProperty("forkBackupServerUrl").getOrElse("https://jellybean.grit.bot") else ""
        buildConfigField("String", "BACKUP_SERVER_URL", "\"$backupServerUrl\"")
        // Fork: Scuffed base URL for Phase 1 Direct TorBox VOD & Scuffed-native APIs (GooseFlix #1817).
        val scuffedBaseUrl =
            if (forkBuild) providers.gradleProperty("forkScuffedBaseUrl").getOrElse("https://add.beefmc.com") else ""
        buildConfigField("String", "SCUFFED_BASE_URL", "\"$scuffedBaseUrl\"")
    }

    signingConfigs {
        if (shouldSign.get()) {
            create("ci") {
                file("ci.keystore").writeBytes(
                    Base64.getDecoder().decode(System.getenv("SIGNING_KEY")),
                )
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
                storePassword = System.getenv("KEY_STORE_PASSWORD")
                storeFile = file("ci.keystore")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            isDebuggable = false
            // Personal fork builds (-PforkBuild) install side-by-side with the official app
            if (project.hasProperty("forkBuild")) {
                applicationIdSuffix = ".fork"
            }
            if (shouldSign.get()) {
                signingConfig = signingConfigs.getByName("ci")
            } else {
                val localPropertiesFile = project.rootProject.file("local.properties")
                if (localPropertiesFile.exists()) {
                    val properties = Properties()
                    properties.load(localPropertiesFile.inputStream())
                    val signingConfigName = properties["release.signing.config"]?.toString()
                    if (signingConfigName != null) {
                        signingConfig = signingConfigs.getByName(signingConfigName)
                    }
                }
            }
        }

        debug {
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = true
            applicationIdSuffix = ".debug"
        }
    }
    flavorDimensions += "version"
    productFlavors {
        val featureLeanback = "leanback"
        val featureUpdate = "UPDATING_ENABLED"
        val featureDiscover = "DISCOVER_ENABLED"

        fun ProductFlavor.setFeatureFlag(
            name: String,
            enabled: Boolean,
        ) {
            this.buildConfigField("boolean", name, "Boolean.parseBoolean(\"${enabled}\")")
        }
        // Fork: game cores. Google Play doesn't allow downloading native code, so the appstore
        // build ships the cores inside the app instead (see app/src/appstore/libretro-cores.txt and
        // scripts/fetch-libretro-cores.sh) and never downloads them. BUNDLED_CORES lists the core
        // ids whose .so files were present for the build.
        val featureCoreDownloads = "CORE_DOWNLOADS"
        val bundledCores =
            file("src/appstore/jniLibs/arm64-v8a")
                .listFiles()
                .orEmpty()
                .mapNotNull { Regex("^lib(.+)_libretro\\.so$").find(it.name)?.groupValues?.get(1) }
                .sorted()
                .joinToString(",")
        create("default") {
            dimension = "version"
            isDefault = true
            manifestPlaceholders += mapOf(featureLeanback to false)
            setFeatureFlag(featureUpdate, true)
            setFeatureFlag(featureDiscover, true)
            setFeatureFlag(featureCoreDownloads, true)
            buildConfigField("String", "BUNDLED_CORES", "\"\"")
        }
        create("appstore") {
            dimension = "version"
            // Fork: Play's automatic protection needs API 24+. Sideload and Fire TV keep 23.
            minSdk = 24
            manifestPlaceholders += mapOf(featureLeanback to true)
            setFeatureFlag(featureUpdate, false)
            setFeatureFlag(featureDiscover, true)
            setFeatureFlag(featureCoreDownloads, false)
            buildConfigField("String", "BUNDLED_CORES", "\"$bundledCores\"")
        }
        create("firetv") {
            dimension = "version"
            manifestPlaceholders += mapOf(featureLeanback to true)
            setFeatureFlag(featureUpdate, false)
            setFeatureFlag(featureDiscover, false)
            setFeatureFlag(featureCoreDownloads, true)
            buildConfigField("String", "BUNDLED_CORES", "\"\"")
        }
        // Fork (GooseFlix #1817): side-by-side "Gooseflix (Testing)" APK for opt-in Phase 1 Direct
        // TorBox VOD validation. Named "gooseflixTesting" because AGP forbids ProductFlavor names
        // starting with "test". Installs alongside production GooseFlix under ".testing" with
        // self-updating disabled so it never touches or gets overwritten by the prod TV feed.
        create("gooseflixTesting") {
            dimension = "version"
            applicationIdSuffix = ".testing"
            if (!shouldSign.get()) {
                // Fork (GooseFlix #1825): local gooseflixTestingRelease builds fall back to the
                // debug keystore so R8-minified testing APKs upgrade in-place over debug-signed
                // .testing installs via adb install -r. Never alters defaultRelease signing.
                signingConfig = signingConfigs.getByName("debug")
            }
            manifestPlaceholders += mapOf(featureLeanback to false)
            setFeatureFlag(featureUpdate, false)
            setFeatureFlag(featureDiscover, true)
            setFeatureFlag(featureCoreDownloads, true)
            buildConfigField("String", "BUNDLED_CORES", "\"\"")
            buildConfigField("boolean", "GOOSEFLIX", "true")
            buildConfigField("boolean", "SELF_UPDATE", "false")
            val testingHomeServerUrl =
                providers.gradleProperty("forkHomeServerUrl").getOrElse("https://jelly.grit.bot")
            val testingSeerrProxyUrl =
                providers.gradleProperty("forkSeerrProxyUrl").getOrElse("https://add.beefmc.com/api/gooseflix/seerr")
            val testingBackupServerUrl =
                providers.gradleProperty("forkBackupServerUrl").getOrElse("https://jellybean.grit.bot")
            val testingScuffedBaseUrl =
                providers.gradleProperty("forkScuffedBaseUrl").getOrElse("https://add.beefmc.com")
            buildConfigField("String", "HOME_SERVER_URL", "\"$testingHomeServerUrl\"")
            buildConfigField("String", "SEERR_PROXY_URL", "\"$testingSeerrProxyUrl\"")
            buildConfigField("String", "BACKUP_SERVER_URL", "\"$testingBackupServerUrl\"")
            buildConfigField("String", "SCUFFED_BASE_URL", "\"$testingScuffedBaseUrl\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    // Native retro-game playback (app/src/main/cpp). CI installs the NDK it names in
    // NDK_VERSION; a local build falls back to the version the checked-in code was
    // ported against.
    ndkVersion = providers.environmentVariable("NDK_VERSION").orElse("28.2.13676358").get()
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    splits {
        abi {
            // Disable split abis when building bundles
            isEnable = !isBuildingBundle.get()

            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }
    packaging {
        jniLibs {
            // Work around because libass-android & wholphin-mpv both (incorrectly) package libc++_shared.so
            pickFirsts += "lib/*/libc++_shared.so"
        }
    }

    sourceSets {
        getByName("main") {
            kotlin.directories += "$buildDir/generated/seerr_api/src/main/kotlin"
        }
        // Personal fork builds (-PforkBuild) carry the GooseFlix name and artwork. Flavour
        // resources win over main, so these override rather than collide, and no shared file
        // has to be touched. They sit on the flavours, not the build types, because the debug
        // build type has its own app_name: there it wins, where on the same source set the
        // two would be duplicates and the build would fail.
        if (project.hasProperty("forkBuild")) {
            listOf("default", "appstore", "firetv").forEach { getByName(it) { res.srcDir("src/fork/res") } }
        }
        // Fork (GooseFlix #1817): Gooseflix (Testing) badged artwork & strings
        getByName("gooseflixTesting") {
            res.srcDir("src/testing/res")
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    lint {
        disable.add("MissingTranslation")
    }
    androidResources {
        generateLocaleConfig = true
    }
}

androidComponents {
    // Fork: the Google Play build of GooseFlix has its own permanent app id. The sideloaded
    // builds keep .fork until they can hand their sign-in over to the new id, so they aren't
    // stranded on a package their updater would refuse.
    if (project.hasProperty("forkBuild")) {
        onVariants(selector().withFlavor("version" to "appstore").withBuildType("release")) { variant ->
            variant.applicationId.set("bot.grit.gooseflix")
        }
    }
    // Fork (GooseFlix #1817): keep the testing flavor's package ID ending cleanly in ".testing"
    // for both gooseflixTestingDebug and gooseflixTestingRelease (never ".testing.debug" or
    // ".testing.fork") so it installs side-by-side alongside production GooseFlix.
    onVariants(selector().withFlavor("version" to "gooseflixTesting")) { variant ->
        variant.applicationId.set("com.github.damontecres.wholphin.testing")
    }
    onVariants(selector().all()) { variant ->
        variant.outputs
            .map { it as com.android.build.api.variant.impl.VariantOutputImpl }
            .forEach { output ->
                val abi =
                    output
                        .getFilter(FilterConfiguration.FilterType.ABI)
                        .let { if (it != null) "-${it.identifier}" else "" }
                val outputFileName =
                    "Wholphin-${variant.flavorName}-${variant.buildType}-${output.versionName.get()}-${output.versionCode.get()}$abi.apk"
                output.outputFileName = outputFileName
            }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${libs.protobuf.kotlin.lite.get().version}"
    }
    generateProtoTasks {
        all().forEach {
            it.plugins {
                id("java") {
                    option("lite")
                }
            }
            it.builtins {
                id("kotlin") {
                    option("lite")
                }
            }
        }
    }
}
aboutLibraries {
    collect {
        configPath = file("config")
    }
    library {
        duplicationMode = DuplicateMode.MERGE
        duplicationRule = DuplicateRule.SIMPLE
    }
}

openApiGenerate {
    generatorName.set("kotlin")
    inputSpec.set("$projectDir/src/main/seerr/seerr-api.yml")
    templateDir.set("$projectDir/src/main/seerr/templates")
    outputDir.set("$buildDir/generated/seerr_api")
    apiPackage.set("com.github.damontecres.wholphin.api.seerr")
    modelPackage.set("com.github.damontecres.wholphin.api.seerr.model")
    groupId.set("com.github.damontecres.wholphin.api.seerr")
    id.set("seerr-api")
    packageName.set("com.github.damontecres.wholphin.api.seerr")
    additionalProperties.apply {
        put("serializationLibrary", "kotlinx_serialization")
        put("sortModelPropertiesByRequiredFlag", true)
        put("sortParamsByRequiredFlag", true)
        put("useCoroutines", true)
        put("enumPropertyNaming", "UPPERCASE")
        put("modelMutable", false)

        // Note: this is only for downloading files, so it's not necessary to enable
        put("supportAndroidApiLevel25AndBelow", false)
    }
}

tasks.named("preBuild") {
    dependsOn.add(tasks.named("openApiGenerate"))
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.tv.foundation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.protobuf.kotlin.lite)
    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.profileinstaller)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.ass.media)
    implementation(libs.exoplayerhdrutils)

    implementation(libs.coil.core)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.cachecontrol)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)

    implementation(libs.jellyfin.core)
    implementation(libs.jellyfin.api)
    implementation(libs.jellyfin.api.okhttp)

    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.material3.adaptive.navigation3)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.hilt.android)
    implementation(libs.androidx.room.common.jvm)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.preference.ktx)
    implementation(libs.androidx.room.testing)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.runner)
    ksp(libs.androidx.room.compiler)
    ksp(libs.hilt.android.compiler)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.timber)
    implementation(libs.slf4j2.timber)
    implementation(libs.aboutlibraries.core)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.multiplatform.markdown.renderer)
    implementation(libs.multiplatform.markdown.renderer.m3)
    implementation(libs.programguide)
    implementation(libs.acra.http)
    implementation(libs.acra.dialog)
    implementation(libs.acra.limiter)
    compileOnly(libs.auto.service.annotations)
    ksp(libs.auto.service.ksp)
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)
    implementation(libs.kache)
    implementation(libs.kache.file)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    if (ffmpegModuleExists.get()) {
        logger.info("Using local ffmpeg decoder")
        implementation(files("libs/lib-decoder-ffmpeg-release.aar"))
    } else if (extensionsRepoActive.get()) {
        logger.info("Using prebuilt ffmpeg decoder")
        implementation(libs.wholphin.extensions.ffmpeg)
    } else {
        logger.warn("Media3 ffmpeg decoder was NOT found")
    }
    if (av1ModuleExists.get()) {
        logger.info("Using local av1 decoder")
        implementation(files("libs/lib-decoder-av1-release.aar"))
    } else if (extensionsRepoActive.get()) {
        logger.info("Using prebuilt av1 decoder")
        implementation(libs.wholphin.extensions.av1)
    } else {
        logger.warn("Media3 av1 decoder was NOT found")
    }
    if (mpvModuleExists.get()) {
        logger.info("Using local libMPV build")
        implementation(files("libs/wholphin-mpv-release.aar"))
    } else if (extensionsRepoActive.get()) {
        logger.info("Using prebuilt libMPV")
        implementation(libs.wholphin.extensions.mpv)
    } else {
        logger.warn("libMPV was NOT found, using stub library")
        implementation(project(":wholphin-mpv-stub"))
    }

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.mockk.android)
    testImplementation(libs.mockk.agent)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.core.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.android.compiler)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.mockk.android)
    androidTestImplementation(libs.hilt.android.testing)
    androidTestImplementation(libs.androidx.compose.ui.test.manifest)

    // Fork: draws the GooseFlix sign-in QR code, which carries the live Quick Connect code.
    // Kept out of the version catalog so upstream's catalog stays untouched.
    implementation("com.google.zxing:core:3.5.3")
}
