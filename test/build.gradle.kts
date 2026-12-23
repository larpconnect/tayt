plugins {
  id("tayt-library")
}

dependencies {
  implementation(platform(project(":parent")))
  api(libs.junit.jupiter)
  api(libs.assertj.core)
  api(libs.guava)
  api(libs.jspecify)
  api(libs.errorprone.annotations)
  implementation(libs.json.schema.validator)
  implementation(libs.jackson.databind)
  testRuntimeOnly(libs.junit.platform.launcher)
}
