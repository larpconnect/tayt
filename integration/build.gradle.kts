import java.io.File
import java.time.Duration
import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.process.CommandLineArgumentProvider

plugins {
  id("tayt-library")
}

class SiblingTestClassesArgumentProvider(
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  @get:IgnoreEmptyDirectories
  val testClassesDirs: FileCollection,
) : CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> {
    val paths =
      testClassesDirs.files
        .filter(File::isDirectory)
        .map(File::getAbsolutePath)
        .sorted()
    return if (paths.isEmpty()) {
      emptyList()
    } else {
      listOf("-Dtayt.arch.siblingTestClassesDirs=${paths.joinToString(File.pathSeparator)}")
    }
  }
}

dependencies {
  implementation(platform(project(":parent")))
  implementation(libs.jspecify)

  testImplementation(project(":test"))
  testImplementation(project(":common"))
  testImplementation(project(":api"))
  testImplementation(project(":database"))
  testImplementation(project(":migration"))
  testImplementation(project(":server"))
  testImplementation(libs.cucumber.java)
  testImplementation(libs.cucumber.junit.platform.engine)
  testImplementation(libs.junit.platform.suite)
  testImplementation(libs.testcontainers)
  testImplementation(libs.testcontainers.junit.jupiter)
  testImplementation(libs.testcontainers.selenium)
  testImplementation(libs.selenium.java)
  testImplementation(libs.jackson.databind)
  testImplementation(libs.archunit.junit6)
  testRuntimeOnly(libs.junit.platform.launcher)
}

val auditedSiblingModules =
  listOf(":test", ":common", ":api", ":database", ":migration", ":server")
val siblingTestClasses = objects.fileCollection()
auditedSiblingModules.forEach { modulePath ->
  evaluationDependsOn(modulePath)
  siblingTestClasses.from(
    project(modulePath)
      .tasks
      .named<JavaCompile>("compileTestJava")
      .flatMap { it.destinationDirectory },
  )
}

val rootDir = rootProject.layout.projectDirectory
val frontendInputs =
  fileTree(rootDir.dir("frontend")) {
    exclude("node_modules/**", "build/**", "**/*.test.*")
  }

tasks.named<Test>("test") {
  maxHeapSize = "2g"
  timeout.set(Duration.ofMinutes(20))
  mustRunAfter(project(":server").tasks.named("test"))
  testLogging {
    events(
      TestLogEvent.STARTED,
      TestLogEvent.PASSED,
      TestLogEvent.SKIPPED,
      TestLogEvent.FAILED,
    )
    exceptionFormat = TestExceptionFormat.SHORT
    showCauses = true
    showExceptions = true
    showStackTraces = true
  }
  jvmArgumentProviders.add(SiblingTestClassesArgumentProvider(siblingTestClasses))
  inputs
    .files(
      rootDir.file("compose.yaml"),
      rootDir.file(".dockerignore"),
      rootDir.dir("docker"),
      frontendInputs,
    )
    .withPropertyName("servingInfrastructureInputs")
    .withPathSensitivity(PathSensitivity.RELATIVE)
    .ignoreEmptyDirectories()
    .optional()
}
