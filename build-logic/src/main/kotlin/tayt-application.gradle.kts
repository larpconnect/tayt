import java.util.zip.ZipFile
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskAction

plugins {
  id("tayt-common")
  application
}

application {
  applicationDefaultJvmArgs = listOf("--enable-preview")
}

abstract class VerifyNoTestLogbackTask : DefaultTask() {
  @get:InputDirectory
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val distDir: DirectoryProperty

  @TaskAction
  fun verify() {
    val libDir = distDir.get().asFile.resolve("lib")
    val jars =
      libDir
        .listFiles { file -> file.isFile && file.extension == "jar" }
        ?.sortedBy { it.name }
        .orEmpty()
    if (jars.isEmpty()) {
      throw GradleException(
        "Expected runtime distribution JARs under ${libDir.absolutePath}, but found none."
      )
    }
    val offendingJars =
      jars.filter { jar ->
        ZipFile(jar).use { zip -> zip.getEntry("logback-test.xml") != null }
      }
    if (offendingJars.isNotEmpty()) {
      val names = offendingJars.joinToString(", ") { it.name }
      throw GradleException(
        "Runtime distribution must not contain logback-test.xml, but found it in: $names"
      )
    }
  }
}

val installDist = tasks.named<Sync>("installDist")
val verifyNoTestLogbackInRuntimeDist =
  tasks.register<VerifyNoTestLogbackTask>("verifyNoTestLogbackInRuntimeDist") {
    distDir.fileProvider(installDist.map { it.destinationDir })
  }

tasks.named("check") { dependsOn(verifyNoTestLogbackInRuntimeDist) }
