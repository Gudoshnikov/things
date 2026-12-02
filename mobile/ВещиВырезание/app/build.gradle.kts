plugins {
    id("com.android.application")
}

android {
    namespace = "ru.things.cutout"
    compileSdk = 34

    defaultConfig {
        applicationId = "ru.things.cutout"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }
        externalNativeBuild {
            cmake {
                val includeFromGradle = providers.gradleProperty("onecInclude").orNull
                val includeDir = if (!includeFromGradle.isNullOrBlank()) {
                    includeFromGradle
                } else {
                    val localPropertiesFile = rootProject.file("local.properties")
                    if (localPropertiesFile.isFile) {
                        val properties = java.util.Properties()
                        localPropertiesFile.inputStream().use { properties.load(it) }
                        properties.getProperty("onecInclude").orEmpty()
                    } else {
                        ""
                    }
                }
                arguments += "-DONEC_INCLUDE=${includeDir}"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    externalNativeBuild {
        cmake {
            path = file("../native/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
}
