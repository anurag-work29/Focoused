plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.focoused.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.focoused.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.2.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    constraints {
        implementation("androidx.collection:collection:1.4.4")
        implementation("androidx.lifecycle:lifecycle-runtime:2.8.7")
        implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.8.7")
    }
    implementation("androidx.activity:activity:1.9.3")
    implementation("androidx.core:core-ktx:1.16.0")
    testImplementation("junit:junit:4.13.2")
}
