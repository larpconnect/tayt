import com.github.spotbugs.snom.Confidence
import com.github.spotbugs.snom.Effort
import com.github.spotbugs.snom.SpotBugsExtension
import com.github.spotbugs.snom.SpotBugsTask
import net.ltgt.gradle.errorprone.errorprone

plugins {
  base
  id("com.diffplug.spotless")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

group = "org.larpconnect.tayt"

tasks.withType<AbstractArchiveTask>().configureEach {
  isPreserveFileTimestamps = false
  isReproducibleFileOrder = true
}

spotless {
  kotlinGradle {
    target("*.gradle.kts")
    trimTrailingWhitespace()
    leadingTabsToSpaces(2)
    endWithNewline()
  }
}

plugins.withType<JavaPlugin> {
  apply(plugin = "net.ltgt.errorprone")
  apply(plugin = "checkstyle")
  apply(plugin = "com.github.spotbugs")
  apply(plugin = "jacoco")

  extensions.configure<JavaPluginExtension> {
    toolchain {
      languageVersion.set(JavaLanguageVersion.of(25))
    }
  }

  dependencies {
    "errorprone"(libs.findLibrary("errorprone-core").get())
    "errorprone"(libs.findLibrary("nullaway").get())
    "spotbugsPlugins"(libs.findLibrary("findsecbugs-plugin").get())
  }

  tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("--enable-preview")
    options.errorprone {
      error("NullAway")
      option("NullAway:JSpecifyMode", "true")
      option("NullAway:AnnotatedPackages", "org.larpconnect.tayt")
    }
  }

  spotless {
    java {
      googleJavaFormat(libs.findVersion("google-java-format").get().requiredVersion)
    }
  }

  extensions.configure<CheckstyleExtension> {
    toolVersion = libs.findVersion("checkstyle").get().requiredVersion
    configFile = rootProject.layout.projectDirectory.file("config/checkstyle/checkstyle.xml").asFile
    isIgnoreFailures = false
    maxWarnings = 0
  }

  extensions.configure<SpotBugsExtension> {
    toolVersion.set(libs.findVersion("spotbugs").get().requiredVersion)
    effort.set(Effort.MAX)
    reportLevel.set(Confidence.DEFAULT)
    ignoreFailures.set(false)
    excludeFilter.set(rootProject.layout.projectDirectory.file("config/spotbugs/exclude.xml"))
  }

  tasks.withType<SpotBugsTask>().configureEach {
    reports.create("html") {
      required.set(true)
    }
    reports.create("xml") {
      required.set(true)
    }
  }

  extensions.configure<JacocoPluginExtension> {
    toolVersion = libs.findVersion("jacoco").get().requiredVersion
  }

  val jacocoTestReport =
    tasks.named<JacocoReport>("jacocoTestReport") {
      dependsOn(tasks.withType<Test>())
      reports {
        xml.required.set(true)
        html.required.set(true)
      }
    }

  val jacocoTestCoverageVerification =
    tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
      dependsOn(jacocoTestReport)
      violationRules {
        rule {
          limit {
            counter = "LINE"
            value = "COVEREDRATIO"
            minimum = "0.85".toBigDecimal()
          }
          limit {
            counter = "BRANCH"
            value = "COVEREDRATIO"
            minimum = "0.90".toBigDecimal()
          }
        }
      }
    }

  tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("--enable-preview", "-XX:+ExitOnOutOfMemoryError")
    timeout.convention(java.time.Duration.ofMinutes(10))
    finalizedBy(jacocoTestReport)
  }

  tasks.named("check") {
    dependsOn(jacocoTestCoverageVerification)
  }
}
