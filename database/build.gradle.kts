plugins {
  id("tayt-library")
}

dependencies {
  implementation(platform(project(":parent")))
  implementation(project(":common"))
  implementation(libs.hikari)
  api(libs.spring.boot.jdbc)
  api(libs.spring.boot.health)
  api(libs.jspecify)
  runtimeOnly(libs.postgresql)
  testImplementation(project(":test"))
  testRuntimeOnly(libs.junit.platform.launcher)
}
