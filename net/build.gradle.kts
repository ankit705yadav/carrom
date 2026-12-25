import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_21 }
}

dependencies {
    api(project(":core"))
    api(libs.kotlinx.coroutines.core)

    // Compile against the iroh bindings but do not pass them on. Each consumer
    // brings its own packaging: :peer the desktop jar, :app the Android AAR.
    // Passing the desktop jar on to the app would drag in a second copy of JNA.
    compileOnly(libs.iroh.jvm)

    testImplementation(libs.iroh.jvm)
    testImplementation(libs.junit)
}

tasks.test {
    testLogging { events("failed"); showStandardStreams = true }
}
