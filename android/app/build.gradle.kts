import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.farma.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.farma.android"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"

        // Hosted-first: v0.2's default sync server. Self-hosters can override it in the app.
        buildConfigField("String", "HOSTED_BASE_URL", "\"https://farma.bantoo.app\"")
        // Built-in updater defaults (GitHub releases, same signing key as v0.1.0).
        buildConfigField(
            "String",
            "DEFAULT_UPDATE_MANIFEST",
            "\"https://github.com/dawoodjee/farma/releases/latest/download/update.json\""
        )
        buildConfigField(
            "String",
            "DEFAULT_UPDATE_PAGE",
            "\"https://github.com/dawoodjee/farma/releases/latest\""
        )
        buildConfigField(
            "String",
            "DEFAULT_APK_URL",
            "\"https://github.com/dawoodjee/farma/releases/latest/download/farma-android.apk\""
        )
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            resValue("string", "app_name", "Farma test")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            resValue("string", "app_name", "Farma")
            // Signed with the project's release key when one is supplied; otherwise
            // the release build is unsigned and cannot be installed.
            val props = rootProject.file("release-signing.properties")
            if (props.exists()) {
                val p = Properties().apply { props.inputStream().use { load(it) } }
                signingConfig = signingConfigs.create("release") {
                    storeFile = rootProject.file(p.getProperty("storeFile"))
                    storePassword = p.getProperty("storePassword")
                    keyAlias = p.getProperty("keyAlias")
                    keyPassword = p.getProperty("keyPassword")
                }
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
