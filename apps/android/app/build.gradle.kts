plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

// The release lane hands these in — `-PversionName=0.2.0 -PversionCode=12`. Absent, they
// keep the development values, so a local build is exactly what it was.
val releaseVersionName = providers.gradleProperty("versionName").getOrElse("0.1.0")
val releaseVersionCode = providers.gradleProperty("versionCode").map(String::toInt).getOrElse(1)

// The upload keystore never lives in the repository. The release workflow decodes it from a
// secret and names the path here; with no path there is no signing config and a release build
// stays unsigned, which is what every build before the first release did.
val uploadKeystore = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull

android {
    namespace = "app.storyarc"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.mecedric.storyarc"
        // ADR-0003: API 31 is the floor because that is where dynamic colour
        // starts. Compose renders Material 3 Expressive identically below 36.
        minSdk = 31
        targetSdk = 37
        versionCode = releaseVersionCode
        versionName = releaseVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // `localization`: only the four supported languages are packaged.
    androidResources {
        localeFilters += listOf("en", "fr", "de", "es")
    }

    signingConfigs {
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The bundle carries the native symbols, so Play names the frames of a crash in
            // `libstoryarc_rar.so`, which parses untrusted archives.
            ndk { debugSymbolLevel = "FULL" }
            // Unsigned unless the workflow supplied a keystore — see README, "Signing and release".
            if (uploadKeystore != null) signingConfig = signingConfigs.getByName("upload")
        }
        debug {
            applicationIdSuffix = ".debug"
            // `localization` asks for the interface to survive "an expanded pseudo-locale".
            // Without this the `en-XA` resources are never generated, so setting the device
            // to en-XA falls back to English and the test passes without testing anything.
            // Debug only: the pseudo-locales are a development aid and would be dead weight
            // in a release APK.
            isPseudoLocalesEnabled = true
        }
    }

    buildFeatures { compose = true }

    // Robolectric composes real widgets, and this module's cells reach for string resources.
    // `:feature:library` carries the same line for the same reason.
    testOptions { unitTests { isIncludeAndroidResources = true } }

    lint {
        lintConfig = file("lint.xml")
        warningsAsErrors = true
        abortOnError = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        // Required by Readium, which states it in its AAR metadata rather than
        // leaving it to be discovered at runtime. It backfills java.time and
        // friends on API levels that lack them.
        isCoreLibraryDesugaringEnabled = true
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
            // Warnings are errors so the codebase never accumulates a tolerated tail.
            allWarningsAsErrors.set(true)
        }
    }

    bundle {
        language {
            // Every language ships in the base install. `localization` lets a reader choose
            // one from inside the app, and a bundle split by language delivers only the
            // device's own -- the other three would resolve to English on a device that
            // never asked for them.
            enableSplit = false
        }
    }
}

roborazzi { outputDir.set(layout.projectDirectory.dir("src/test/snapshots")) }

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    // Added for the open-in flow. The system hands the app a `Uri` and the app layer is
    // where routing lives, so the app is what has to decide what those bytes are.
    implementation(project(":core:format"))
    // The player, and the service that keeps it running once every screen has gone. The
    // manifest is what actually matters here: `PlaybackService`, its `mediaPlayback`
    // foreground type and both `FOREGROUND_SERVICE` permissions merge in from this module,
    // and `PlayerServiceIsDeclaredTest` asks the installed package for them.
    implementation(project(":core:playback"))
    implementation(project(":feature:library"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:epubreader"))
    implementation(project(":feature:settings"))
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":core:persistence"))
    implementation(project(":core:catalogue"))
    implementation(project(":core:audiobookshelf"))
    implementation(project(":core:kavita"))
    implementation(project(":core:komga"))
    implementation(project(":core:kosync"))
    implementation(project(":core:smb"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // ProcessLifecycleOwner: the widget snapshot is written when the whole app leaves the foreground.
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    // viewModel(), to hand the library screen its state holder. :feature:library
    // already depends on this; the app needs it to construct one.
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    // The three destinations' own glyphs. Already in the APK by way of :feature:library;
    // the app needs the compile dependency to name them.
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // The home-screen widget. libs.versions.toml records the check against the material3 pin.
    implementation(libs.androidx.glance.appwidget)

    testImplementation(libs.junit)
    testImplementation(project(":core:snapshots"))
    testImplementation(libs.kotlinx.coroutines.test)
    // A composition on the JVM, so this module's own cells can be asserted in the unit gate.
    //
    // `ShelvesDrawOneWellTest` and `CoverlessWellTest` both used to say, correctly, that
    // `:app` declared neither Robolectric nor a Compose test rule — which is why the shelf the
    // coverless-well defect was actually *reported* on had nothing but a source grep behind
    // it, and why a mutation reinstating the blank well passed the whole suite. The same five
    // declarations `:feature:library` already carried, plus the `isIncludeAndroidResources`
    // line above.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.androidx.glance.appwidget.testing)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

/*
 * `ShelvesAskOneRuleTest` reads Kotlin source, so Kotlin source is one of its inputs.
 *
 * Gradle knows nothing about a file a test opens by path: it tracks the classpath, and every
 * module's *test* sources are outside `:app`'s. So appending the cover ladder to, say,
 * `:core:designsystem`'s test sources left `:app:testDebugUnitTest` UP-TO-DATE with the
 * assertion violated — reproduced, and it is what this declaration fixes. Declaring the tree
 * makes the task re-run when any of it changes, which is the only thing that makes the test's
 * own promise — that it fails the moment a shelf stops asking — true on an incremental build.
 *
 * The tree is the same one the test walks: every `.kt` under the Gradle root, `build/`
 * excluded because it holds generated and copied sources nothing a reviewer writes.
 * Relative path sensitivity, so moving the checkout does not invalidate it.
 */
tasks.withType<Test>().configureEach {
    inputs.files(
        fileTree(rootDir) {
            include("**/*.kt")
            exclude("**/build/**")
        },
    )
        .withPropertyName("androidKotlinSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    // And the strings, for the same reason and by the same lesson.
    // `ProtectedAudiobookPromptsForNothingTest` reads `open_in_protected` out of the
    // resource a reader actually sees — the point being that rewording *that* is what the
    // guard notices. A `Test` task tracks its classpath, and a string resource is not on
    // it, so without this the guard would go UP-TO-DATE across the one edit it exists for.
    inputs.files(
        fileTree(rootDir) {
            include("**/src/main/res/values*/strings.xml")
            exclude("**/build/**")
        },
    )
        .withPropertyName("androidStringResources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
