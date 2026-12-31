import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Upload key credentials live in keystore.properties, which is git-ignored. A fresh clone without
// that file still builds; release then falls back to the debug key, which Play rejects on upload.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

// The app's Play licensing public key (Play Console > Monetization setup), used to check purchase signatures on the phone.
// It lives in billing.properties (git-ignored, key `licenseKey`); the release build refuses to run without it.
val billingPropsFile = rootProject.file("billing.properties")
val billingProps = Properties().apply { if (billingPropsFile.exists()) billingPropsFile.inputStream().use { load(it) } }
val playLicenseKey: String = billingProps.getProperty("licenseKey")?.trim().orEmpty()

// Duovue 2.0 has no ads, no analytics and no crash reporting, and no network permission at all (owner, 2026-12-14).
// verifyNoNetwork below fails any release build whose merged manifest asks for one again.

android {
    namespace = "com.bumustudios.dualcam"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        // The applicationId is permanent once uploaded to Play.
        applicationId = "com.bumustudios.dualcam"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 8
        versionName = "3.0.0"

        vectorDrawables.useSupportLibrary = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Only translated languages. Keep identical to res/xml/locales_config.xml.
        resourceConfigurations += listOf("en", "tr", "es", "pt", "ar", "my", "th", "vi", "fil", "in")
    }

    // play: Google Play build with Play Billing (Duovue Pro) and Play In-App Review.
    // fdroid: no proprietary library at all, every Pro feature unlocked, built from source with Gradle only. Same applicationId,
    // the same manifest without network permissions; verifyNoNetwork runs on both release variants.
    flavorDimensions += "store"
    productFlavors {
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "PLAY_BILLING", "true")
            buildConfigField("String", "PLAY_LICENSE_KEY", "\"" + playLicenseKey + "\"")
        }
        create("fdroid") {
            dimension = "store"
            buildConfigField("boolean", "PLAY_BILLING", "false")
        }
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("upload") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    // Only the Google Play build is signed with the Play upload key, and only when keystore.properties is present.
    productFlavors.getByName("play") { signingConfig = signingConfigs.findByName("upload") }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Unsigned here; the play flavour adds the upload key (below). F-Droid and the GitHub release sign fdroid builds themselves.
            vcsInfo { include = false }
        }
    }

    // Reproducible, verifiable builds (docs/VERIFY.md, tools/verify-apk.sh): no encrypted dependency block (F-Droid rejects it) and no
    // VCS info file, so the APK depends only on the source tree.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    bundle {
        // Language splits stay OFF: with them on, Play installs only the device-locale strings
        // and the in-app language picker silently does nothing (see the PDF Pages build file
        // for the long explanation). Density and ABI splits keep the download small.
        language { enableSplit = false }
        density { enableSplit = true }
        abi { enableSplit = true }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "DebugProbesKt.bin",
            "kotlin-tooling-metadata.json",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
        )
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

}

// The Play upload artifact (bundleRelease) must not be built without the upload key: Play rejects a debug-signed bundle.
// assembleRelease (local R8 and device checks) is not guarded. Escape hatch for a deliberate dry run: -PskipReleaseChecks.
val verifyReleaseInputs = tasks.register("verifyReleaseInputs") {
    group = "dualcam"
    description = "Fails bundleRelease with a clear message when keystore.properties or billing.properties is missing."
    val missing = buildList {
        if (!keystorePropsFile.exists()) add("keystore.properties (upload key)")
        if (playLicenseKey.isEmpty()) add("billing.properties with licenseKey (Play licensing public key)")
    }
    val skip = providers.gradleProperty("skipReleaseChecks").isPresent
    doLast {
        if (missing.isNotEmpty() && !skip) throw GradleException("Release bundle blocked, missing: " + missing.joinToString("; "))
    }
}
tasks.matching { it.name == "bundlePlayRelease" }.configureEach { dependsOn(verifyReleaseInputs) }

// The promise of 2.0: no network. Any dependency that brings INTERNET, ACCESS_NETWORK_STATE or the advertising id back
// into the merged release manifest fails the build here, so a human decides instead of the store listing silently lying.
// Groups that must never be on the release runtime classpath (ads, analytics, crash reporting, ML that downloads models).
val forbiddenGroups = listOf("com.google.firebase", "com.google.android.gms:play-services-ads", "com.google.android.gms:play-services-measurement",
    "com.google.android.ump", "com.unity3d.ads", "com.vungle", "com.google.mlkit", "com.google.android.datatransport", "com.google.ads")
val forbiddenPermissions = listOf(
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "com.google.android.gms.permission.AD_ID",
)
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        // Only plain values and providers are captured below, so the configuration cache can store the task.
        val manifest = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
        val name = variant.name
        val cap = name.replaceFirstChar { it.uppercase() }
        val forbidden = forbiddenPermissions.toList()
        val badGroups = forbiddenGroups.toList()
        val runtime = configurations.named("${name}RuntimeClasspath").flatMap { c -> c.incoming.resolutionResult.rootComponent }
            .map { root -> buildList<String> { fun walk(c: org.gradle.api.artifacts.result.ResolvedComponentResult, seen: MutableSet<Any>) { for (d in c.dependencies) if (d is org.gradle.api.artifacts.result.ResolvedDependencyResult && seen.add(d.selected.id)) { add(d.selected.moduleVersion?.let { "${it.group}:${it.name}" } ?: ""); walk(d.selected, seen) } }; walk(root, HashSet()) } }
        val check = tasks.register("verifyNoNetwork$cap") {
            group = "dualcam"
            description = "Fails when the merged $name manifest asks for a network or advertising-id permission."
            inputs.file(manifest)
            inputs.property("modules", runtime)
            doLast {
                val text = manifest.get().asFile.readText()
                val found = forbidden.filter { Regex("uses-permission[^>]*\"" + Regex.escape(it) + "\"").containsMatchIn(text) }
                if (found.isNotEmpty()) throw GradleException("Merged $name manifest asks for " + found.joinToString() + ". Duovue 2.0 must not use the network.")
                val mods = runtime.get().filter { m -> badGroups.any { m == it || m.startsWith("$it:") || m.startsWith("$it-") || m.startsWith("$it.") || m.substringBefore(':') == it } }
                if (mods.isNotEmpty()) throw GradleException("$name runtime classpath contains " + mods.distinct().joinToString() + ". Duovue 2.0 ships no ads, analytics or tracking SDKs.")
            }
        }
        tasks.matching { it.name == "assemble$cap" || it.name == "bundle$cap" }.configureEach { dependsOn(check) }
    }
}

dependencies {
    // Play Billing: the one-time Duovue Pro unlock (billing/). Purchases go through the Play Store app over IPC and need
    // only com.android.vending.BILLING. The library also declares Google's datatransport (its own usage logging to
    // Google's servers, which is what would add INTERNET and ACCESS_NETWORK_STATE) and play-services-location, which none
    // of its classes reference. Both are left out: the library builds its logger inside a catch-all and, when the classes
    // are missing, logs "Skipping logging since initialization failed" and carries on (checked in the 9.2.1 bytecode, and
    // on the emulator by BillingSmokeTest). verifyNoNetwork keeps it that way.
    "playImplementation"(libs.play.billing) {
        exclude(group = "com.google.android.datatransport")
        exclude(group = "com.google.android.gms", module = "play-services-location")
    }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)

    // Play In-App Review: IPC to the Play Store app, no permission. In-App Updates are dropped in 2.0 (PRO-PLAN.md 5.1).
    "playImplementation"(libs.play.review)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    // CameraX: concurrent front and back preview. Capture and encoding are our own GL and MediaCodec pipeline.
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.androidx.exifinterface)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.coroutines.test)
    androidTestImplementation(libs.uiautomator)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.espresso.core)
}
