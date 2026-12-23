plugins {
  id("tayt-application")
}

dependencies {
  implementation(platform(project(":parent")))
  implementation(project(":common"))
  implementation(libs.flyway.core)
  implementation(libs.jspecify)
  runtimeOnly(libs.flyway.database.postgresql)
  runtimeOnly(libs.postgresql)
  runtimeOnly(libs.logback.classic)
  testImplementation(project(":test"))
  testRuntimeOnly(libs.junit.platform.launcher)
}

application {
  mainClass.set("org.larpconnect.tayt.migration.MigrationApplication")
}
