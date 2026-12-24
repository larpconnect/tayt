import com.github.gradle.node.npm.task.NpmTask

plugins {
  id("tayt-common")
  id("com.github.node-gradle.node")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
val nodeVersion = libs.findVersion("node").get().requiredVersion
val biomeVersion = libs.findVersion("biome").get().requiredVersion

node {
  version.set(nodeVersion)
  download.set(true)
  distBaseUrl.set(null as String?)
  npmInstallCommand.set("ci")
  workDir.set(rootProject.layout.projectDirectory.dir(".gradle/nodejs"))
  npmWorkDir.set(rootProject.layout.projectDirectory.dir(".gradle/npm"))
}

val biomeConfigDir = layout.projectDirectory.asFile

spotless {
  typescript {
    target("src/**/*.ts", "src/**/*.tsx", "vite.config.ts")
    biome(biomeVersion).configPath(biomeConfigDir)
  }
  javascript {
    target("scripts/**/*.mjs")
    biome(biomeVersion).configPath(biomeConfigDir)
  }
  css {
    target("src/**/*.css")
    biome(biomeVersion).configPath(biomeConfigDir)
  }
  json {
    target("package.json", "tsconfig.json", "biome.json", "public/manifest.webmanifest")
    biome(biomeVersion).configPath(biomeConfigDir)
  }
  format("html") {
    target("index.html")
    trimTrailingWhitespace()
    leadingTabsToSpaces(2)
    endWithNewline()
  }
}

val openApiSpecFile =
  rootProject.layout.projectDirectory.file("api/src/main/resources/openapi/openapi.json")

val verifyFrontendToolchainVersions =
  tasks.register("verifyFrontendToolchainVersions") {
    group = "verification"
    description =
      "Verifies frontend package.json and Dockerfile toolchain versions match gradle/libs.versions.toml."
    val expectedNodeVersion = nodeVersion
    val expectedBiomeVersion = biomeVersion
    val packageJsonFile = layout.projectDirectory.file("package.json")
    val frontendDockerfile = rootProject.layout.projectDirectory.file("docker/frontend/Dockerfile")
    val markerFile = layout.buildDirectory.file("reports/verifyFrontendToolchainVersions.ok")

    inputs.property("nodeVersion", expectedNodeVersion)
    inputs.property("biomeVersion", expectedBiomeVersion)
    inputs.file(packageJsonFile).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(frontendDockerfile).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(markerFile)

    doLast {
      val packageJsonText = packageJsonFile.asFile.readText()
      val biomeMatch =
        Regex("\"@biomejs/biome\"\\s*:\\s*\"([^\"]+)\"").find(packageJsonText)?.groupValues?.get(1)
      require(biomeMatch == expectedBiomeVersion) {
        "frontend/package.json @biomejs/biome version ($biomeMatch) does not match " +
          "gradle/libs.versions.toml biome ($expectedBiomeVersion)."
      }
      val dockerfileText = frontendDockerfile.asFile.readText()
      val nodeMatch =
        Regex("^FROM\\s+node:([^\\s-]+)-", RegexOption.MULTILINE)
          .find(dockerfileText)
          ?.groupValues
          ?.get(1)
      require(nodeMatch == expectedNodeVersion) {
        "docker/frontend/Dockerfile Node version ($nodeMatch) does not match " +
          "gradle/libs.versions.toml node ($expectedNodeVersion)."
      }
      markerFile.get().asFile.apply {
        parentFile.mkdirs()
        writeText("ok\n")
      }
    }
  }

val verifyOpenApiTypes =
  tasks.register<NpmTask>("verifyOpenApiTypes") {
    group = "verification"
    description = "Verifies generated OpenAPI TypeScript definitions match :api openapi.json."
    val markerFile = layout.buildDirectory.file("reports/verifyOpenApiTypes.ok")
    dependsOn("npmInstall")
    args.set(listOf("run", "openapi:check"))
    inputs.file(openApiSpecFile).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
      .file(layout.projectDirectory.file("src/api/openapi-schema.d.ts"))
      .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
      .file(layout.projectDirectory.file("scripts/verify-openapi-types.mjs"))
      .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("biome.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("package.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
      .file(layout.projectDirectory.file("package-lock.json"))
      .withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(markerFile)
    doLast {
      markerFile.get().asFile.apply {
        parentFile.mkdirs()
        writeText("ok\n")
      }
    }
  }

val frontendTypecheck =
  tasks.register<NpmTask>("frontendTypecheck") {
    group = "verification"
    description = "Runs strict TypeScript typechecking without emitting files."
    val markerFile = layout.buildDirectory.file("reports/frontendTypecheck.ok")
    dependsOn("npmInstall")
    args.set(listOf("run", "typecheck"))
    inputs.dir(layout.projectDirectory.dir("src")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("tsconfig.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("vite.config.ts")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("package.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
      .file(layout.projectDirectory.file("package-lock.json"))
      .withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(markerFile)
    doLast {
      markerFile.get().asFile.apply {
        parentFile.mkdirs()
        writeText("ok\n")
      }
    }
  }

val frontendLint =
  tasks.register<NpmTask>("frontendLint") {
    group = "verification"
    description = "Runs Biome static lint rules across frontend sources."
    val markerFile = layout.buildDirectory.file("reports/frontendLint.ok")
    dependsOn("npmInstall")
    args.set(listOf("run", "lint"))
    inputs.dir(layout.projectDirectory.dir("src")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(layout.projectDirectory.dir("scripts")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(layout.projectDirectory.dir("public")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("vite.config.ts")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("tsconfig.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("biome.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("package.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
      .file(layout.projectDirectory.file("package-lock.json"))
      .withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(markerFile)
    doLast {
      markerFile.get().asFile.apply {
        parentFile.mkdirs()
        writeText("ok\n")
      }
    }
  }

val frontendTest =
  tasks.register<NpmTask>("frontendTest") {
    group = "verification"
    description = "Runs Vitest unit and DOM tests with coverage thresholds."
    dependsOn("npmInstall")
    args.set(listOf("run", "test"))
    inputs.dir(layout.projectDirectory.dir("src")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("vite.config.ts")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("tsconfig.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("package.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
      .file(layout.projectDirectory.file("package-lock.json"))
      .withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(layout.buildDirectory.dir("reports/vitest-coverage"))
  }

val frontendBuild =
  tasks.register<NpmTask>("frontendBuild") {
    group = "build"
    description = "Assembles the production Vite static bundle."
    dependsOn("npmInstall")
    args.set(listOf("run", "build"))
    inputs
      .files(
        fileTree(layout.projectDirectory.dir("src")) {
          exclude("**/*.test.ts", "**/*.test.tsx")
        },
      )
      .withPropertyName("frontendProductionSources")
      .withPathSensitivity(PathSensitivity.RELATIVE)
      .ignoreEmptyDirectories()
    inputs.dir(layout.projectDirectory.dir("public")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("index.html")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("vite.config.ts")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("tsconfig.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("package.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
      .file(layout.projectDirectory.file("package-lock.json"))
      .withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(layout.buildDirectory.dir("dist"))
  }

tasks.named("check") {
  dependsOn(
    verifyFrontendToolchainVersions,
    verifyOpenApiTypes,
    frontendTypecheck,
    frontendLint,
    frontendTest,
  )
}

tasks.named("assemble") {
  dependsOn(frontendBuild)
}
