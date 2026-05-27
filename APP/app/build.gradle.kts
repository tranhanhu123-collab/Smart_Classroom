plugins {
    id("com.android.application")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.example.aiot"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.aiot"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:34.11.0"))
    implementation("com.google.firebase:firebase-database")
    implementation("com.google.firebase:firebase-analytics")
    implementation(libs.org.eclipse.paho.client.mqttv3)
    implementation(libs.org.eclipse.paho.android.service)
    implementation(libs.mpandroidchart)
    implementation(libs.material.v1120)
    implementation(libs.appcompat.v170)
    implementation(libs.constraintlayout.v220)
    implementation(libs.swiperefreshlayout)
    implementation(libs.recyclerview)
    implementation(libs.okhttp)
}