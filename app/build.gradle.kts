import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// La ficha de la firma: un .properties con «archivo» (el almacén PKCS12, relativo a la ficha), «alias» y «contrasena».
// Por defecto, en ~/.local/share/7tv2w/firma; otra ruta, con -Pseventv2w.firma=… o en ~/.gradle/gradle.properties.
val fichaFirma = file(
    providers.gradleProperty("seventv2w.firma")
        .getOrElse("${System.getProperty("user.home")}/.local/share/7tv2w/firma/firma.properties"),
)

android {
    namespace = "io.github.mateozariquiey.seventv2w"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mateozariquiey.seventv2w"
        // Android 11: desde ahí Bitmap.compress distingue WebP con pérdida y sin pérdida.
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("propia") {
            if (fichaFirma.isFile) {
                val ficha = Properties().apply { fichaFirma.inputStream().use(::load) }
                storeFile = fichaFirma.resolveSibling(ficha.getProperty("archivo"))
                storeType = "PKCS12"
                storePassword = ficha.getProperty("contrasena")
                keyAlias = ficha.getProperty("alias")
                keyPassword = ficha.getProperty("contrasena") // en PKCS12, la misma que la del almacén
            }
        }
    }

    buildTypes {
        debug {
            // Con otro id, la de depuración (firmada con la clave de depuración del SDK) convive con la
            // release en el mismo teléfono. WhatsApp las ve como dos apps de stickers distintas.
            applicationIdSuffix = ".debug"
            manifestPlaceholders["nombre"] = "7tv2w debug"
        }
        release {
            // Sin la ficha, el APK sale sin firmar (app-release-unsigned.apk) y no se puede instalar.
            signingConfig = if (fichaFirma.isFile) signingConfigs["propia"] else null
            manifestPlaceholders["nombre"] = "7tv2w"
            // R8 quita del APK el código y los recursos de las librerías que la app no usa, y lo deja
            // en una quinta parte. Las reglas de cada librería vienen dentro de ella.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
    }

    // Los tests del dispositivo usan las mismas imágenes de prueba que los de escritorio.
    sourceSets["androidTest"].resources.srcDir("src/test/resources")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Interfaz: Compose con Material 3. La BOM fija versiones compatibles entre sí.
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Red: OkHttp para la API de 7TV y las descargas, y Coil para pintar las miniaturas
    // (coil-gif es el que anima los WebP).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("io.coil-kt.coil3:coil-gif:3.3.0")

    testImplementation("junit:junit:4.13.2")
    // En los tests de escritorio, org.json de Android es un sucedáneo vacío. Este es el de verdad.
    testImplementation("org.json:json:20250517")

    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}

if (!fichaFirma.isFile) logger.warn("Sin la ficha de la firma ($fichaFirma): la release saldrá sin firmar.")
