plugins {
  id("tayt-library")
}

dependencies {
  implementation(platform(project(":parent")))
  api(libs.slf4j.api)
  api(libs.guava)
  api(libs.jspecify)
  testImplementation(project(":test"))
  testRuntimeOnly(libs.junit.platform.launcher)
}
