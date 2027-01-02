package org.larpconnect.tayt.integration.arch;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.arch.ArchitectureChecks.COMP_SCANS_ANN;
import static org.larpconnect.tayt.integration.arch.ArchitectureChecks.COMP_SCAN_ANN;
import static org.larpconnect.tayt.integration.arch.ArchitectureChecks.SUITE_ANN;
import static org.larpconnect.tayt.integration.arch.ArchitectureChecks.condition;
import static org.larpconnect.tayt.integration.arch.ArchitectureChecks.exactPackageSliceAssignment;
import static org.larpconnect.tayt.integration.arch.ArchitectureChecks.hasTestableMethod;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.ROOT_PKG;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.SIBLING_TEST_PROP;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.discoveredModules;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.filterClasses;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.importLocs;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.inPackage;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.modulePkgs;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.Location;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.integration.arch.ArchitectureClasspath.ModuleLoc;

final class ArchitectureIntegrationTest {

  private static final ImmutableSet<String> NON_LIBRARY_MODULES =
      ImmutableSet.of("migration", "server", "integration");

  private static final ImmutableList<ModuleLoc> CLASSPATH_LOCS =
      ArchitectureClasspath.discoverLocations();
  private static final ImmutableList<Location> SIBLING_TEST_LOCS =
      ArchitectureClasspath.resolveSiblingTests();
  private static final ImmutableList<Location> INTEGRATION_MAIN_LOCS =
      ArchitectureClasspath.selectLocs(
          CLASSPATH_LOCS, loc -> "integration".equals(loc.name()) && !loc.test());

  private static final JavaClasses ALL_PROJECT =
      importLocs(
          false, ArchitectureClasspath.selectLocs(CLASSPATH_LOCS, loc -> true), SIBLING_TEST_LOCS);
  private static final JavaClasses ALL_MAIN_RAW =
      filterClasses(ALL_PROJECT, false, loc -> !loc.test());
  private static final JavaClasses PRODUCTION =
      filterClasses(ALL_PROJECT, true, loc -> !loc.test());
  private static final JavaClasses INTEGRATION_MAIN_RAW =
      filterClasses(ALL_PROJECT, false, loc -> "integration".equals(loc.name()) && !loc.test());
  private static final JavaClasses INTEGRATION_MAIN =
      filterClasses(ALL_PROJECT, true, loc -> "integration".equals(loc.name()) && !loc.test());
  private static final JavaClasses INTEGRATION_TEST =
      filterClasses(ALL_PROJECT, true, loc -> "integration".equals(loc.name()) && loc.test());
  private static final JavaClasses SIBLING_TESTS =
      filterClasses(ALL_PROJECT, true, loc -> !"integration".equals(loc.name()) && loc.test());
  private static final JavaClasses NON_INTEGRATION_ALL =
      filterClasses(ALL_PROJECT, true, loc -> !"integration".equals(loc.name()));
  private static final ImmutableSet<String> LIBRARY_MODULES =
      discoveredModules(ALL_MAIN_RAW).stream()
          .filter(mod -> !NON_LIBRARY_MODULES.contains(mod))
          .collect(toImmutableSet());
  private static final String[] libraryPkgs =
      LIBRARY_MODULES.stream().map(mod -> ROOT_PKG + "." + mod + "..").toArray(String[]::new);

  @Test
  void allProjectClasses_packageLayout_maintainsParityAndNullMarkedCoverage() {
    assertThat(ALL_PROJECT).as("imported project classes").isNotEmpty();
    assertThat(PRODUCTION).as("imported production classes").isNotEmpty();

    classes()
        .should()
        .resideInAnyPackage(
            modulePkgs("test", "common", "api", "database", "migration", "server", "integration"))
        .check(ALL_PROJECT);
    classes()
        .should(condition("match source Gradle module", ArchitectureChecks::checkParity))
        .check(ALL_PROJECT);
    verifyNullMarkedCoverage();
  }

  @Test
  void modulesAndPackages_dependencyGraph_containsNoCycles() {
    assertThat(PRODUCTION).as("imported production classes").isNotEmpty();
    assertThat(INTEGRATION_TEST).as("imported integration test classes").isNotEmpty();

    slices().matching("org.larpconnect.tayt.(*)..").should().beFreeOfCycles().check(PRODUCTION);
    slices()
        .assignedFrom(exactPackageSliceAssignment())
        .should()
        .beFreeOfCycles()
        .check(PRODUCTION);
    slices()
        .matching("org.larpconnect.tayt.integration.(*)..")
        .should()
        .beFreeOfCycles()
        .check(INTEGRATION_TEST);
  }

  @Test
  void productionPackages_dependencies_doNotReachUpwardAndRespectModuleDag() {
    assertThat(PRODUCTION).as("imported production classes").isNotEmpty();
    classes()
        .should(condition("not depend upward", ArchitectureChecks::checkNoUpwardDep))
        .check(PRODUCTION);
    forbidModuleDeps("common", "api", "database", "migration", "server", "test", "integration");
    forbidModuleDeps("test", "common", "api", "database", "migration", "server", "integration");
    forbidModuleDeps("api", "database", "migration", "server", "integration", "test");
    forbidModuleDeps("database", "api", "migration", "server", "integration", "test");
    forbidModuleDeps("migration", "api", "database", "server", "integration", "test");
    forbidModuleDeps("server", "migration", "integration", "test");
  }

  @Test
  void migrationAndRuntimeModules_frameworkIsolation_keepsMigrationSpringFreeAndRuntimeNoFlyway() {
    noClasses()
        .that()
        .resideInAPackage("org.larpconnect.tayt.migration..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework..")
        .check(PRODUCTION);
    noClasses()
        .that()
        .resideInAnyPackage(modulePkgs("test", "common", "api", "database", "server"))
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.flywaydb..")
        .check(PRODUCTION);
  }

  @Test
  void securityLibraries_nonServerAndApiModules_areForbidden() {
    assertThat(NON_INTEGRATION_ALL).as("non-:integration main and sibling tests").isNotEmpty();
    noClasses()
        .that()
        .resideInAnyPackage(modulePkgs("common", "database", "migration"))
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework.security..")
        .check(NON_INTEGRATION_ALL);
  }

  @Test
  void telemetryLibraries_nonServerModules_areForbidden() {
    assertThat(NON_INTEGRATION_ALL).as("non-:integration main and sibling tests").isNotEmpty();
    noClasses()
        .that()
        .resideInAnyPackage(modulePkgs("common", "api", "database", "migration"))
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("io.opentelemetry..", "io.micrometer.tracing..")
        .check(NON_INTEGRATION_ALL);
  }

  @Test
  void libraryModules_springConfiguration_exposeAtMostOneRootPublicConfiguration() {
    assertThat(LIBRARY_MODULES)
        .as("discovered library modules")
        .isNotEmpty()
        .contains("api", "common", "database", "test");
    for (var moduleName : LIBRARY_MODULES) {
      var rootPkg = ROOT_PKG + "." + moduleName;
      var configs =
          PRODUCTION.stream()
              .filter(cls -> inPackage(cls.getPackageName(), rootPkg) && !cls.isAnnotation())
              .filter(cls -> cls.getModifiers().contains(JavaModifier.PUBLIC))
              .filter(ArchitectureChecks::hasConfigAnn)
              .collect(toImmutableList());
      assertThat(configs)
          .as("public @Configuration in :%s", moduleName)
          .hasSizeLessThanOrEqualTo(1);
      configs.forEach(cls -> assertThat(cls.getPackageName()).isEqualTo(rootPkg));
    }
  }

  @Test
  void springConfigurations_proxyBeanMethods_disabledEverywhere() {
    classes()
        .that()
        .areNotAnnotations()
        .and(DescribedPredicate.describe("config class", ArchitectureChecks::hasConfigAnn))
        .should(condition("set proxyBeanMethods=false", ArchitectureChecks::checkNoProxy))
        .check(PRODUCTION);
  }

  @Test
  void springConfigurations_importsAndScanning_avoidSiblingsAndBroadScans() {
    noClasses()
        .that()
        .resideInAnyPackage(libraryPkgs)
        .should()
        .beMetaAnnotatedWith(COMP_SCAN_ANN)
        .orShould()
        .beMetaAnnotatedWith(COMP_SCANS_ANN)
        .check(PRODUCTION);
    classes()
        .that()
        .resideInAnyPackage(libraryPkgs)
        .should(condition("avoid sibling @Import", ArchitectureChecks::checkSiblingImport))
        .check(PRODUCTION);
    classes()
        .that()
        .resideInAPackage("org.larpconnect.tayt.server..")
        .should(condition("restrict :server scan", ArchitectureChecks::checkServerScan))
        .check(PRODUCTION);
  }

  @Test
  void productionClasses_configurationBinding_forbidValueAndConfigurationPropertiesScan() {
    assertThat(PRODUCTION).as("imported production classes").isNotEmpty();
    var valueAnnotation = "org.springframework.beans.factory.annotation.Value";
    var scanAnnotation = "org.springframework.boot.context.properties.ConfigurationPropertiesScan";
    noClasses()
        .should()
        .dependOnClassesThat()
        .haveFullyQualifiedName(valueAnnotation)
        .orShould()
        .dependOnClassesThat()
        .haveFullyQualifiedName(scanAnnotation)
        .orShould()
        .beMetaAnnotatedWith(valueAnnotation)
        .orShould()
        .beMetaAnnotatedWith(scanAnnotation)
        .check(PRODUCTION);
  }

  @Test
  void integrationModule_contents_containsOnlyArchAndCucumberTests() {
    assertThat(INTEGRATION_MAIN_LOCS).as(":integration main locations").isNotEmpty();
    assertThat(INTEGRATION_MAIN).as(":integration production classes").isEmpty();
    assertThat(INTEGRATION_MAIN_RAW)
        .extracting(JavaClass::getName)
        .containsExactly("org.larpconnect.tayt.integration.package-info");
    assertThat(INTEGRATION_TEST).as(":integration test classes").isNotEmpty();
    assertThat(ArchitectureIntegrationTest.class.getResource("/features/healthcheck.feature"))
        .as("Cucumber feature resource")
        .isNotNull();

    classes()
        .should()
        .resideInAnyPackage(
            "org.larpconnect.tayt.integration.arch..",
            "org.larpconnect.tayt.integration.cucumber..")
        .check(INTEGRATION_TEST);
    checkArchTests();
    checkCucumberTests();
  }

  @Test
  void testcontainersAndSelenium_nonIntegrationModules_areForbidden() {
    assertThat(NON_INTEGRATION_ALL).as("non-:integration main and sibling tests").isNotEmpty();
    assertThat(System.getProperty(SIBLING_TEST_PROP))
        .as("required system property %s", SIBLING_TEST_PROP)
        .isNotBlank();
    assertThat(SIBLING_TESTS).as("sibling tests from %s", SIBLING_TEST_PROP).isNotEmpty();
    noClasses()
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.testcontainers..")
        .orShould()
        .dependOnClassesThat()
        .resideInAPackage("org.openqa.selenium..")
        .check(NON_INTEGRATION_ALL);
    assertThat(discoveredModules(SIBLING_TESTS))
        .as("audited sibling test modules")
        .contains("api", "common", "database", "migration", "server", "test");
  }

  private static void checkArchTests() {
    classes()
        .that()
        .resideInAPackage("org.larpconnect.tayt.integration.arch..")
        .and(
            DescribedPredicate.describe(
                "ArchUnit test class",
                cls ->
                    (cls.getSimpleName().endsWith("Test") && cls.isTopLevelClass())
                        || hasTestableMethod(cls)))
        .should(condition("use ArchUnit", ArchitectureChecks::checkArch))
        .check(INTEGRATION_TEST);
  }

  private static void checkCucumberTests() {
    classes()
        .that()
        .resideInAPackage("org.larpconnect.tayt.integration.cucumber..")
        .should(condition("not declare @Testable methods", ArchitectureChecks::checkNoTestable))
        .check(INTEGRATION_TEST);
    classes()
        .that()
        .resideInAPackage("org.larpconnect.tayt.integration.cucumber..")
        .and(
            DescribedPredicate.describe(
                "Cucumber suite class",
                cls ->
                    (cls.getSimpleName().endsWith("Test") && cls.isTopLevelClass())
                        || cls.isMetaAnnotatedWith(SUITE_ANN)))
        .should(condition("be Cucumber @Suite", ArchitectureChecks::checkCucumberSuite))
        .check(INTEGRATION_TEST);
  }

  private static void forbidModuleDeps(String sourceModule, String... forbiddenModules) {
    noClasses()
        .that()
        .resideInAPackage(ROOT_PKG + "." + sourceModule + "..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(modulePkgs(forbiddenModules))
        .check(PRODUCTION);
  }

  private static void verifyNullMarkedCoverage() {
    var nullMarked =
        ALL_MAIN_RAW.stream()
            .filter(cls -> "package-info".equals(cls.getSimpleName()))
            .filter(cls -> cls.isAnnotatedWith("org.jspecify.annotations.NullMarked"))
            .map(JavaClass::getPackageName)
            .collect(toImmutableSet());
    var moduleRoots =
        discoveredModules(ALL_MAIN_RAW).stream()
            .map(mod -> ROOT_PKG + "." + mod)
            .collect(toImmutableSet());
    var prodPkgs = PRODUCTION.stream().map(JavaClass::getPackageName).collect(toImmutableSet());
    assertThat(moduleRoots)
        .as("observed module root packages")
        .contains(
            ROOT_PKG + ".api",
            ROOT_PKG + ".common",
            ROOT_PKG + ".database",
            ROOT_PKG + ".migration",
            ROOT_PKG + ".server",
            ROOT_PKG + ".test",
            ROOT_PKG + ".integration");
    assertThat(nullMarked).containsAll(moduleRoots).containsAll(prodPkgs);
  }
}
