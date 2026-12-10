
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}

android {
    namespace = "com.example.hotspot"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.hotspot"
        minSdk = 28
        targetSdk = 36
        versionCode = 7
        versionName = "3.4.0"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
                ?: throw GradleException(
                    "ANDROID_KEYSTORE_PATH is missing."
                )

            val keystoreFile = file(keystorePath)

            require(keystoreFile.isFile) {
                "Release Keystore not found: $keystoreFile"
            }

            val storePasswordValue =
                System.getenv("KEYSTORE_PASSWORD")
                    ?: throw GradleException(
                        "KEYSTORE_PASSWORD is missing."
                    )

            val keyAliasValue =
                System.getenv("KEY_ALIAS")
                    ?: throw GradleException(
                        "KEY_ALIAS is missing."
                    )

            val keyPasswordValue =
                System.getenv("KEY_PASSWORD")
                    ?: throw GradleException(
                        "KEY_PASSWORD is missing."
                    )

            val detectedStoreType =
                System.getenv("ANDROID_KEYSTORE_TYPE")
                    ?: throw GradleException(
                        "ANDROID_KEYSTORE_TYPE is missing."
                    )

            require(storePasswordValue.isNotBlank()) {
                "KEYSTORE_PASSWORD is empty."
            }

            require(keyAliasValue.isNotBlank()) {
                "KEY_ALIAS is empty."
            }

            require(keyPasswordValue.isNotBlank()) {
                "KEY_PASSWORD is empty."
            }

            require(
                detectedStoreType == "JKS" ||
                    detectedStoreType == "PKCS12"
            ) {
                "Unsupported Keystore type: $detectedStoreType"
            }

            storeFile = keystoreFile
            storeType = detectedStoreType
            storePassword = storePasswordValue
            keyAlias = keyAliasValue
            keyPassword = keyPasswordValue
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true

            signingConfig = signingConfigs.getByName("release")

            proguardFiles(
                getDefaultProguardFile(
                    "proguard-android-optimize.txt"
                ),
                "proguard-rules.pro"
            )
        }

        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kapt {
    correctErrorTypes = true
}

dependencies {
    implementation(
        platform("androidx.compose:compose-bom:2024.12.01")
    )

    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation(
        "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0"
    )

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")

    implementation("androidx.work:work-runtime-ktx:2.10.0")

    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation(
        "androidx.security:security-crypto:1.1.0-alpha06"
    )

    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")

    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.zxing:core:3.5.3")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
