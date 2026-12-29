plugins {
  id("tayt-library")
}

dependencies {
  implementation(platform(project(":parent")))
  api(project(":common"))
  compileOnly(libs.errorprone.annotations)
  implementation(libs.caffeine)
  implementation(libs.hikari)
  api(libs.spring.boot.jdbc)
  api(libs.spring.boot.health)
  api(libs.jspecify)
  implementation(libs.postgresql)
  testImplementation(project(":test"))
  testRuntimeOnly(libs.junit.platform.launcher)
}
