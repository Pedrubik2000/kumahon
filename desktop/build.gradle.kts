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
    implementation(project(":hachidori-pc"))
    implementation(libs.org.json)
    implementation(libs.sqlite.jdbc)
    implementation(libs.jna)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

val hdExt by tasks.registering(Sync::class) {
    val hd = rootProject.file("hachidori")
    from(File(hd, "extension"))
    from(File(hd, "android")) { include("popup.html", "popup.js"); into("android") }
    into(layout.projectDirectory.dir("appResources/common/hachidori-ext"))
}

tasks.matching { it.name.contains("Distributable") || it.name.startsWith("package") || it.name.startsWith("prepareAppResources") }.configureEach {
    dependsOn(hdExt)
    doFirst {
        listOf("archive.dll", "hachidori_native.dll").forEach {
            check(file("src/main/resources/native/$it").isFile) { "$it is missing: run libarchive.bat and copy hachidori_native.dll from C:/dojo/work/hachidori-native/build-win" }
        }
    }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("-Xss16m")
    System.getProperty("kumahon.shots")?.let { systemProperty("kumahon.shots", it) }
    System.getProperty("kumahon.window")?.let { systemProperty("kumahon.window", it) }
}

compose.desktop {
    application {
        mainClass = "kumahon.desktop.MainKt"
        jvmArgs += "-Xss16m"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "kumahon"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("appResources"))
            modules("java.instrument", "java.sql", "jdk.httpserver", "jdk.unsupported")
        }
    }
}
