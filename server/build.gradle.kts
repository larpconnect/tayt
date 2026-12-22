plugins {
  id("tayt-application")
}

dependencies {
  implementation(platform(project(":parent")))
  implementation(project(":common"))
  implementation(libs.jspecify)
  testImplementation(project(":test"))
  testRuntimeOnly(libs.junit.platform.launcher)
}

application {
  mainClass.set("org.larpconnect.tayt.server.ServerApplication")
}
