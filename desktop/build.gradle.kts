import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    alias(androidxCompose.plugins.multiplatform)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(projects.kumahonCore)
    implementation(projects.kumahonOcr)
    implementation(libs.org.json)
    implementation(libs.sqlite.jdbc)
    implementation(libs.jna)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.matching { it.name.contains("Distributable") || it.name.startsWith("package") }.configureEach {
    doFirst {
        listOf("archive.dll", "hoshidicts_jni.dll").forEach {
            check(file("src/main/resources/native/$it").isFile) { "$it is missing: run desktop/native/build.bat and libarchive.bat" }
        }
    }
}

tasks.test {
    useJUnitPlatform()
    System.getProperty("kumahon.shots")?.let { systemProperty("kumahon.shots", it) }
}

compose.desktop {
    application {
        mainClass = "kumahon.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "kumahon"
        }
    }
}
