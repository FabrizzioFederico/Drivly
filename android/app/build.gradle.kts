import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Configuración local de cada desarrollador (local.properties no se sube al repo):
//   drivly.apiUrl=https://<dominio-ngrok>/api/
//   drivly.googleWebClientId=<client ID web de Google, el mismo que usa la web>
//   drivly.firebaseProjectId / firebaseAppId / firebaseApiKey / firebaseSenderId: notificaciones push
//     (consola de Firebase > Configuración del proyecto > tu app Android). Vacíos: la app anda sin push.
val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun local(clave: String, porDefecto: String = "") = local.getProperty(clave, porDefecto)

// Firma de la versión de producción (Play Store): keystore.properties + drivly-release.jks, fuera del repo.
// Sin esos archivos la versión release se compila sin firmar (sirve igual para probar que compila).
val firma = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.drivly.app"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.drivly.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_URL", "\"${local("drivly.apiUrl", "http://10.0.2.2:8000/api/")}\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${local("drivly.googleWebClientId")}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${local("drivly.firebaseProjectId")}\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"${local("drivly.firebaseAppId")}\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${local("drivly.firebaseApiKey")}\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"${local("drivly.firebaseSenderId")}\"")
        // Clave PÚBLICA de Mapbox (pk.): viaja dentro de la app, como en cualquier sitio que muestra mapas de Mapbox
        buildConfigField("String", "MAPBOX_TOKEN", "\"${local("drivly.mapboxToken")}\"")
    }

    signingConfigs {
        if (firma.getProperty("storeFile") != null) {
            create("produccion") {
                storeFile = rootProject.file(firma.getProperty("storeFile"))
                storePassword = firma.getProperty("storePassword")
                keyAlias = firma.getProperty("keyAlias")
                keyPassword = firma.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("produccion")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // API de Drivly
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)

    // Login con Google, pago con Mercado Pago (Custom Tabs) y QR del ticket
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.androidx.browser)
    implementation(libs.zxing.core)

    // Notificaciones push (Firebase Cloud Messaging). Se configura desde local.properties, sin google-services.json
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    // Escaneo del QR por el playero (ML Kit con el modelo incluido en la app)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode)

    // Mapa (Mapbox) y ubicación del conductor
    implementation(libs.mapbox)
    // "Cómo llegar" dentro de la app: ruta, indicaciones giro a giro con voz y recálculo
    implementation(libs.mapbox.navegacion)
    implementation(libs.mapbox.navegacion.ui)
    implementation(libs.androidx.constraintlayout) // el panel de maniobras de Mapbox está hecho con ConstraintLayout
    implementation(libs.play.services.location)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
