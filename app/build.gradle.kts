plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.blackjackai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.blackjackai"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    jvmToolchain(17)
}

// Run the JVM unit tests as part of the debug build so CI verifies the strategy, card
// parser, table tracker and statistics logic even without a separate workflow step.
tasks.configureEach {
    if (name == "assembleDebug") {
        dependsOn("testDebugUnitTest")
    }
}
