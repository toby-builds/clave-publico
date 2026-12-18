plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.ksp)
}

// Los avisos del portal necesitan la configuracion de Firebase. Si el archivo
// no esta (por ejemplo en una copia del codigo sin la configuracion), la app se
// compila igual y simplemente no recibe avisos: no se rompe la compilacion.
val hayFirebase = file("google-services.json").exists()
if (hayFirebase) {
    apply(plugin = "com.google.gms.google-services")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "com.kunzisoft.keepass"
    compileSdk = 36

    // La version sale de version.properties, el archivo que se edita a mano por paquete.
    // El workflow solo lo lee: dos compilaciones del mismo paquete dan el mismo numero.
    val versionProps = run {
        val archivo = rootProject.file("version.properties")
        if (!archivo.exists()) emptyMap() else archivo.readLines()
            .filter { it.contains("=") && !it.trimStart().startsWith("#") }
            .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
    }

    val gmsPackage = "com.google.android.gms"
    val credManagerPackage = "com.android.credentialmanager"

    defaultConfig {
        applicationId = "com.cesarronier.clave"
        // 21 por firebase-messaging; el telefono de Toby es Android 12.
        minSdk = 21
        targetSdk = 36
        versionCode = (versionProps["VERSION_CODE"] ?: "50000").toInt()
        versionName = versionProps["VERSION_NAME"] ?: "0.0.0"
        multiDexEnabled = true

        testApplicationId = "com.kunzisoft.keepass.tests"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "GOOGLE_PLAY_SERVICES_PACKAGE", "\"$gmsPackage\"")
        buildConfigField("String", "CREDENTIAL_MANAGER_SERVICES_PACKAGE", "\"$credManagerPackage\"")
        buildConfigField("String[]", "ICON_PACKS", "{\"classic\",\"material\"}")
        
        manifestPlaceholders["googleAndroidBackupAPIKey"] = "unused"
        manifestPlaceholders["googlePlayServicesPackage"] = gmsPackage
        manifestPlaceholders["credentialManagerPackage"] = credManagerPackage
    }

    signingConfigs {
        create("clave") {
            // Firma propia de Clave. Las cuatro variables llegan del workflow
            // (secretos del repo). Si no estan, no se toca nada y el build sigue igual.
            val storePath = System.getenv("SIGNING_STORE_FILE")
            if (!storePath.isNullOrBlank()) {
                storeFile = file(storePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val storePath = System.getenv("SIGNING_STORE_FILE")
            if (!storePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("clave")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    flavorDimensions += "version"
    productFlavors {
        create("libre") {
            dimension = "version"
            buildConfigField("String", "BUILD_VERSION", "\"libre\"")
            buildConfigField("boolean", "CLOSED_STORE", "false")
            buildConfigField(
                "String[]", "STYLES_DISABLED",
                "{\"KeepassDXStyle_Red\"," +
                    "\"KeepassDXStyle_Red_Night\"," +
                    "\"KeepassDXStyle_Reply\"," +
                    "\"KeepassDXStyle_Reply_Night\"," +
                    "\"KeepassDXStyle_Purple\"," +
                    "\"KeepassDXStyle_Purple_Dark\"," +
                    "\"KeepassDXStyle_Dynamic_Light\"," +
                    "\"KeepassDXStyle_Dynamic_Night\"}"
            )
            buildConfigField("String[]", "ICON_PACKS_DISABLED", "{}")
        }
        create("free") {
            dimension = "version"
            applicationIdSuffix = ".free"
            buildConfigField("String", "BUILD_VERSION", "\"free\"")
            buildConfigField("boolean", "CLOSED_STORE", "true")
            buildConfigField(
                "String[]", "STYLES_DISABLED",
                "{\"KeepassDXStyle_Blue\"," +
                    "\"KeepassDXStyle_Blue_Night\"," +
                    "\"KeepassDXStyle_Red\"," +
                    "\"KeepassDXStyle_Red_Night\"," +
                    "\"KeepassDXStyle_Reply\"," +
                    "\"KeepassDXStyle_Reply_Night\"," +
                    "\"KeepassDXStyle_Purple\"," +
                    "\"KeepassDXStyle_Purple_Dark\"," +
                    "\"KeepassDXStyle_Dynamic_Light\"," +
                    "\"KeepassDXStyle_Dynamic_Night\"}"
            )
            buildConfigField("String[]", "ICON_PACKS_DISABLED", "{}")
            manifestPlaceholders["googleAndroidBackupAPIKey"] = "AEdPqrEAAAAIbRfbV8fHLItXo8OcHwrO0sSNblqhPwkc0DPTqg"
        }
        // Copia de PRUEBA: mismo codigo, otro paquete y otro nombre visible, para
        // que conviva instalada al lado de la oficial sin pisarla. Sus datos van
        // aparte (cada paquete tiene su propia carpeta) y su boveda es otra.
        create("prueba") {
            dimension = "version"
            applicationIdSuffix = ".prueba"
            buildConfigField("String", "BUILD_VERSION", "\"prueba\"")
            buildConfigField("boolean", "CLOSED_STORE", "false")
            buildConfigField(
                "String[]", "STYLES_DISABLED",
                "{\"KeepassDXStyle_Red\"," +
                    "\"KeepassDXStyle_Red_Night\"," +
                    "\"KeepassDXStyle_Reply\"," +
                    "\"KeepassDXStyle_Reply_Night\"," +
                    "\"KeepassDXStyle_Purple\"," +
                    "\"KeepassDXStyle_Purple_Dark\"," +
                    "\"KeepassDXStyle_Dynamic_Light\"," +
                    "\"KeepassDXStyle_Dynamic_Night\"}"
            )
            buildConfigField("String[]", "ICON_PACKS_DISABLED", "{}")
        }
    }

    sourceSets {
        getByName("libre") {
            res.srcDirs("src/libre/res")
        }
        getByName("free") {
            res.srcDirs("src/free/res")
        }
        getByName("prueba") {
            res.srcDirs("src/prueba/res")
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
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
            pickFirsts.add("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
            // Same MIT license file in bcprov, bcutil and bcpkix since 1.85
            pickFirsts.add("META-INF/LICENSE.md")
        }
    }

    @Suppress("UnstableApiUsage")
    androidResources {
        generateLocaleConfig = true
    }
}

dependencies {
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.multidex)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.preference.ktx)
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.viewpager2)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.media)
    // Lifecycle - ViewModel - Coroutines
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.google.material)
    // Token auto complete
    // From sources until https://github.com/splitwise/TokenAutoComplete/pull/422 fixed
    implementation(libs.tokenautocomplete)
    // Database
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    // Utilities
    implementation(libs.androidx.autofill)
    implementation(libs.joda.time)
    implementation(libs.chroma)
    implementation(libs.taptargetview)
    implementation(libs.commons.io)
    // Credentials
    implementation(libs.nbvcxz)
    // Leer el codigo QR de una imagen, dentro del telefono (sin servicios de Google).
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.work.runtime)
    // Avisos del portal por Firebase. La libreria va siempre para que el codigo
    // compile; sin google-services.json no hay configuracion y no llega ningun
    // aviso, pero la app funciona igual.
    implementation(libs.firebase.messaging)
    // Modules import
    implementation(project(":database"))
    implementation(project(":icon-pack"))
    // Tests
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}
