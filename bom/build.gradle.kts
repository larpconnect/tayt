plugins {
  id("tayt-platform")
}

dependencies {
  api(platform(project(":parent")))
  constraints {
    api(project(":test"))
    api(project(":common"))
    api(project(":api"))
    api(project(":server"))
    api(project(":integration"))
  }
}
