plugins {
  id("tayt-library")
}

dependencies {
  implementation(platform(project(":parent")))
  api(libs.junit.jupiter)
  api(libs.assertj.core)
  api(libs.mockito.core)
  api(libs.mockito.junit.jupiter)
  api(libs.guava)
  api(libs.jspecify)
  api(libs.errorprone.annotations)
  api(libs.logback.classic)
  implementation(libs.json.schema.validator)
  implementation(libs.jackson.databind)
  testRuntimeOnly(libs.junit.platform.launcher)
}
