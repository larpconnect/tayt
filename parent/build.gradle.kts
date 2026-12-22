plugins {
  id("tayt-platform")
}

dependencies {
  api(platform(libs.junit.bom))
  constraints {
    api(libs.assertj.core)
    api(libs.slf4j.api)
    api(libs.guava)
    api(libs.jspecify)
  }
}
