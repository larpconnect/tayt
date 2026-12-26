plugins {
  id("tayt-library")
}

dependencies {
  implementation(platform(project(":parent")))
  implementation(project(":common"))
  api(libs.spring.boot.webmvc)
  api(libs.spring.boot.health)
  implementation(libs.jackson.databind)
  api(libs.jspecify)
  compileOnlyApi(libs.jakarta.servlet.api)
  testImplementation(project(":test"))
  testImplementation(libs.spring.boot.starter.webmvc.test)
  testImplementation(libs.spring.boot.resttestclient)
  testRuntimeOnly(libs.junit.platform.launcher)
}
