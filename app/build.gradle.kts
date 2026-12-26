plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// -PemulatorAbi добавляет x86_64 для прогона на эмуляторе в CI; в APK для телефона он не нужен.
val emulatorAbi = providers.gradleProperty("emulatorAbi").isPresent

android {
    namespace = "app.rakurs"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.rakurs.camera"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            if (emulatorAbi) abiFilters += "x86_64"
        }
    }

    // Ключ берём из явного места: на серверах GitHub Gradle ищет его в другой папке
    // и молча создаёт новый, а с другим ключом обновление не встаёт поверх старой версии.
    val savedKey = File(System.getProperty("user.home"), ".android/debug.keystore")
    if (savedKey.exists()) signingConfigs.getByName("debug") { storeFile = savedKey }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Ключ отладки: APK ставится напрямую на телефон. Для Google Play нужен свой ключ.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures.compose = true
    buildFeatures.buildConfig = true
    androidResources.localeFilters += listOf("ru", "en")
    // Библиотеки ML Kit сжимаются внутри APK: файл для скачивания заметно меньше.
    packaging.jniLibs.useLegacyPackaging = true
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

kotlin.compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core)
    implementation(libs.androidx.splash)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.exif)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.mlkit.objects)
    implementation(libs.mlkit.faces)
    implementation(libs.mlkit.pose)
    implementation(libs.mlkit.labels)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.uiautomator)
}
