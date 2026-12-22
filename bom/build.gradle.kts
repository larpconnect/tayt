plugins {
  id("tayt-platform")
}

dependencies {
  api(platform(project(":parent")))
  constraints {
    api(project(":test"))
    api(project(":common"))
    api(project(":server"))
  }
}
