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

val joglOriginal by configurations.creating { isTransitive = false }

dependencies { joglOriginal("me.friwi:jogl-all:v2.4.0-rc-20210111") }

val joglNoTypecast by tasks.registering(Jar::class) {
    archiveFileName.set("jogl-all-v2.4.0-rc-20210111-notypecast.jar")
    destinationDirectory.set(layout.buildDirectory.dir("jogl"))
    from(zipTree(joglOriginal.singleFile)) { exclude("jogamp/graph/font/typecast/**") }
}

configurations.runtimeClasspath { exclude(group = "me.friwi", module = "jogl-all") }

dependencies { runtimeOnly(files(joglNoTypecast)) }

val hdBuild = layout.buildDirectory.dir("hachidori-android")

val hdAndroid by tasks.registering(Exec::class) {
    val hd = rootProject.file("hachidori")
    inputs.dir(File(hd, "extension"))
    inputs.files(File(hd, "android/popup.html"), File(hd, "android/popup.js"))
    outputs.dir(hdBuild)
    commandLine(System.getenv("KUMAHON_PYTHON") ?: "python", File(hd, "scripts/build-android.py").path, "--output-dir", hdBuild.get().asFile.path)
}

val hdExt by tasks.registering(Sync::class) {
    dependsOn(hdAndroid)
    from(hdBuild) { exclude("android/lib/**", "android/pc/**") }
    into(layout.projectDirectory.dir("appResources/common/hachidori-ext"))
}

val nativeDlls = listOf("archive.dll", "hachidori_native.dll").map { file("src/main/resources/native/$it") }

tasks.matching { it.name.contains("Distributable") || it.name.startsWith("package") || it.name.startsWith("prepareAppResources") }.configureEach {
    dependsOn(hdExt)
    val dlls = nativeDlls
    doFirst {
        dlls.forEach {
            check(it.isFile) { "${it.name} is missing: run libarchive.bat and copy hachidori_native.dll from C:/dojo/work/hachidori-native/build-win" }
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
            packageVersion = "1.0.10"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("appResources"))
            modules("java.instrument", "java.sql", "jdk.httpserver", "jdk.unsupported")
        }
    }
}
