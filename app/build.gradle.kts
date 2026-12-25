import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    testOptions { unitTests.isIncludeAndroidResources = true }
    namespace = "app.khutru"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "app.khutru"
        minSdk = 26
        targetSdk = 37
        versionCode = 37
        versionName = "0.3.31"
        // Sign in with Google goes only to the project named in the git-ignored private/google.properties (never to
        // a project a link names: its server would get the person's Google token). Without the file, no Google button.
        val google = rootProject.file("private/google.properties").takeIf { it.exists() }?.let { f ->
            Properties().apply { f.inputStream().use { load(it) } }
        }
        buildConfigField("String", "GOOGLE_PROJECT_URL", "\"${google?.getProperty("projectUrl").orEmpty()}\"")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"${google?.getProperty("webClientId").orEmpty()}\"")
        // Updates come from this GitHub repo's latest release (a fork sets its own: -PupdateRepo=owner/repo, or "" for none).
        buildConfigField("String", "UPDATE_REPO", "\"${(project.findProperty("updateRepo") as String?) ?: "aasutossh/Khutru"}\"")
    }

    // Release signing reads the git-ignored private/release.properties; without it the release build is unsigned.
    val releaseProps = rootProject.file("private/release.properties").takeIf { it.exists() }?.let { f ->
        Properties().apply { f.inputStream().use { load(it) } }
    }
    signingConfigs {
        if (releaseProps != null) create("release") {
            storeFile = file(releaseProps.getProperty("storeFile"))
            storePassword = releaseProps.getProperty("storePassword")
            keyAlias = releaseProps.getProperty("keyAlias")
            keyPassword = releaseProps.getProperty("keyPassword")
        }
    }
    sourceSets {
        // Room migration tests (Robolectric) read the exported schemas from the debug variant's assets; release is unaffected.
        getByName("debug").assets.directories.add("$projectDir/schemas")
    }
    buildTypes {
        release {
            if (releaseProps != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "TEST_TOOLS", "false")
        }
        debug {
            buildConfigField("boolean", "TEST_TOOLS", "true")
        }
        // Speed checks: release optimisations, but debug-signed (installs over a debug build, keeping its data) and with
        // the test tools (50,000 test entries, opening any screen directly). Never shipped.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "TEST_TOOLS", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { compose = true; buildConfig = true }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    // Installs the bundled baseline profile (src/main/baseline-prof.txt) on first launch, so start-up and first
    // scrolls run pre-compiled code even for an APK installed from a file.
    implementation("androidx.profileinstaller:profileinstaller:1.4.0")
    // Drag-to-reorder in lists (Edit home). Apache-2.0.
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    testImplementation(libs.room.testing)
    implementation(libs.work.runtime.ktx)
    implementation(libs.datastore.preferences)
    implementation(libs.biometric)
    implementation(libs.okhttp)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.material.kolor)
    implementation(libs.mlkit.docscanner)
    implementation(libs.code.scanner)
    implementation(libs.zxing.core)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    // Screens rendered in Robolectric at big phone text and display sizes (see LayoutScaleTest).
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
