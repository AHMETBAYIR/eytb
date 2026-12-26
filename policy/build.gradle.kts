plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure Kotlin/JVM: no Android types, ever (ADR-0001, "policy is a pure function").
//
// JVM target is 17 on purpose, not 21: if the policy jar is later consumed by
// :app, D8 rejects class files newer than Java 17. The build itself runs on
// JDK 21; only the bytecode level is 17.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    // Gradle 9 no longer adds the JUnit Platform launcher implicitly.
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlin.test.junit5)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}
