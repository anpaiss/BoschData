import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
}

// Release identity comes from CI: the tag gives the version name, the run
// number the version code. A local build keeps fixed values.
val releaseVersion: String =
    System.getenv("RELEASE_VERSION")?.removePrefix("v")?.takeIf { it.isNotBlank() } ?: "1.0"
val buildNumber: Int = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0
val appVersionCode: Int = if (buildNumber > 0) 100 + buildNumber else 100

// The keystore travels as a base64 secret and is decoded next to the module,
// outside build/ so `clean` cannot remove it mid-build. *.keystore is ignored.
val keystoreBase64: String? = System.getenv("KEYSTORE_BASE64")?.takeIf { it.isNotBlank() }

android {
    namespace  = "com.anpaiss.boschdata"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.anpaiss.boschdata"
        // 31: AdvertiseData.addServiceSolicitationUuid, what the bike looks for. The Karoo 3 runs Android 12.
        minSdk        = 31
        targetSdk     = 34
        versionCode   = appVersionCode
        versionName   = releaseVersion
    }

    buildFeatures {
        buildConfig = true   // BuildConfig.VERSION_NAME for the KarooExtension version
    }

    if (keystoreBase64 != null) {
        signingConfigs {
            create("release") {
                val ksFile = layout.projectDirectory.file(".release.keystore").asFile
                ksFile.writeBytes(Base64.getDecoder().decode(keystoreBase64))
                storeFile     = ksFile
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias      = System.getenv("KEY_ALIAS")
                keyPassword   = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
}

// Karoo extension manifest: the JSON the Karoo fetches from MANIFEST_URL (see
// AndroidManifest.xml). Published next to the APK with every release; the APK
// is uploaded under the fixed name BoschData.apk so releases/latest/download
// works. Schema: io.hammerhead.karooext.models.KarooAppManifest.
val generateManifest by tasks.registering {
    val out  = layout.projectDirectory.file("manifest.json")
    val repo = "https://github.com/anpaiss/BoschData"
    val version = releaseVersion
    val code = appVersionCode
    // What's new, shown by the Karoo's extension library: the env wins, else app/release-notes.txt
    val notes = System.getenv("RELEASE_NOTES")?.takeIf { it.isNotBlank() }
        ?: layout.projectDirectory.file("release-notes.txt").asFile.takeIf { it.exists() }?.readText()?.trim()
        ?: "See the GitHub release."
    inputs.property("version", version)
    inputs.property("code", code)
    inputs.property("notes", notes)
    outputs.file(out)
    doLast {
        fun q(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
        out.asFile.writeText(
            """
            {
              "label": "E-Bike Data",
              "packageName": "com.anpaiss.boschdata",
              "iconUrl": ${q("https://raw.githubusercontent.com/anpaiss/BoschData/master/docs/icon.png")},
              "latestApkUrl": ${q("$repo/releases/latest/download/BoschData.apk")},
              "latestVersion": ${q(version)},
              "latestVersionCode": $code,
              "developer": "Andrea Paissan",
              "description": ${q("Your Bosch Smart System e-bike on the Karoo: battery, rider power, speed, cadence, odometer and light as data fields, the bike as a Karoo sensor, the battery % in the FIT file of every ride. Needs a small BEStie board (about 54 euro of parts, no soldering) that keeps the link with the bike: guide at lagorai.bike/extensions/boschdata/board/")},
              "releaseNotes": ${q(notes)},
              "screenshotUrls": [
                ${q("https://raw.githubusercontent.com/anpaiss/BoschData/master/docs/app.png")},
                ${q("https://raw.githubusercontent.com/anpaiss/BoschData/master/docs/on-the-bike.jpg")},
                ${q("https://raw.githubusercontent.com/anpaiss/BoschData/master/docs/board-in-case.jpg")}
              ],
              "tags": ["sensors"]
            }
            """.trimIndent()
        )
    }
}
tasks.named("preBuild") { dependsOn(generateManifest) }

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.hammerhead.karoo.ext)
    implementation("com.github.anpaiss:karoopanels:0.1.3")   // the panels, the look of every extension (Andrea 17/12/2026)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
