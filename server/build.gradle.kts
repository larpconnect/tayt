plugins {
  id("tayt-application")
}

dependencies {
  implementation(platform(project(":parent")))
  implementation(project(":common"))
  implementation(project(":api"))
  implementation(libs.spring.boot.starter.webmvc)
  implementation(libs.spring.boot.starter.actuator)
  implementation(libs.jspecify)
  testImplementation(project(":test"))
  testImplementation(libs.spring.boot.starter.webmvc.test)
  testImplementation(libs.spring.boot.resttestclient)
  testRuntimeOnly(libs.junit.platform.launcher)
}

application {
  mainClass.set("org.larpconnect.tayt.server.ServerApplication")
}
