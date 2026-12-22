plugins {
  id("tayt-library")
}

dependencies {
  implementation(platform(project(":parent")))
  api(libs.junit.jupiter)
  api(libs.assertj.core)
  api(libs.jspecify)
  testRuntimeOnly(libs.junit.platform.launcher)
}
