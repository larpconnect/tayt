plugins {
  id("tayt-platform")
}

dependencies {
  api(platform(libs.junit.bom))
  api(platform(libs.spring.boot.dependencies))
  api(platform(libs.cucumber.bom))
  api(platform(libs.testcontainers.bom))
  constraints {
    api(libs.assertj.core)
    api(libs.slf4j.api)
    api(libs.guava)
    api(libs.jspecify)
    api(libs.errorprone.annotations)
    api(libs.json.schema.validator)
    api(libs.archunit.junit6)
  }
}
