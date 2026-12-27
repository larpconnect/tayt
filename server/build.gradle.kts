plugins {
  id("tayt-application")
}

dependencies {
  implementation(platform(project(":parent")))
  implementation(project(":common"))
  implementation(project(":api"))
  implementation(project(":database"))
  implementation(libs.spring.boot.starter.webmvc)
  implementation(libs.spring.boot.starter.actuator)
  implementation(libs.spring.boot.starter.jdbc)
  implementation(libs.spring.boot.starter.opentelemetry)
  implementation(libs.spring.boot.starter.security)
  implementation(libs.spring.boot.starter.security.oauth2.client)
  implementation(libs.spring.boot.http.client)
  implementation(libs.spring.security.oauth2.jose)
  implementation(libs.caffeine)
  implementation(libs.jspecify)
  runtimeOnly(libs.postgresql)
  testImplementation(project(":test"))
  testImplementation(libs.spring.boot.starter.webmvc.test)
  testImplementation(libs.spring.boot.starter.security.test)
  testImplementation(libs.spring.boot.resttestclient)
  testImplementation(libs.spring.boot.micrometer.tracing.test)
  testRuntimeOnly(libs.junit.platform.launcher)
}

application {
  mainClass.set("org.larpconnect.tayt.server.ServerApplication")
}
