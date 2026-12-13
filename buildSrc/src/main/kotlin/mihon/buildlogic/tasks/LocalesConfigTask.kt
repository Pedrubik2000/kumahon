package mihon.buildlogic.tasks

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.tasks.TaskProvider
import java.io.File

private val emptyResourcesElement = "<resources>\\s*</resources>|<resources\\s*/>".toRegex()

fun Project.getLocalesConfigTask(outputResourceDir: File): TaskProvider<Task> {
    val sourceDir = file("src/commonMain/moko-resources/")
    val output = outputResourceDir.resolve("xml/locales_config.xml")
    return tasks.register("generateLocalesConfig") {
        inputs.dir(sourceDir)
        outputs.file(output)
        doLast {
            val locales = sourceDir.walkTopDown()
                .filter { it.name == "strings.xml" && !it.readText().contains(emptyResourcesElement) }
                .map {
                    it.parentFile.name
                        .replace("base", "en")
                        .replace("-r", "-")
                        .replace("+", "-")
                }
                .sorted()
                .joinToString("\n") { "|   <locale android:name=\"$it\"/>" }

            val content = """
            |<?xml version="1.0" encoding="utf-8"?>
            |<locale-config xmlns:android="http://schemas.android.com/apk/res/android">
            $locales
            |</locale-config>
            """.trimMargin()

            output.apply {
                parentFile.mkdirs()
                writeText(content)
            }
        }
    }
}
