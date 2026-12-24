package org.larpconnect.tayt.integration.arch;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static java.util.Arrays.stream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.ROOT_PKG;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.SIBLING_TEST_PROP;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.discoveredModules;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.extractModule;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.importLocs;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.inPackage;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.modulePkgs;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.parseModuleLoc;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.Source;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import java.util.Optional;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.integration.arch.ArchitectureClasspath.ModuleLoc;

final class ArchitectureIntegrationTest {

  private static final String SERVER_PKG = "org.larpconnect.tayt.server";
  private static final String CONFIG_ANN = "org.springframework.context.annotation.Configuration";
  private static final String BOOT_APP_ANN =
      "org.springframework.boot.autoconfigure.SpringBootApplication";
  private static final String COMP_SCAN_ANN =
      "org.springframework.context.annotation.ComponentScan";
  private static final String COMP_SCANS_ANN =
      "org.springframework.context.annotation.ComponentScans";
  private static final String TESTABLE_ANN = "org.junit.platform.commons.annotation.Testable";
  private static final String SUITE_ANN = "org.junit.platform.suite.api.Suite";
  private static final ImmutableSet<String> NON_LIBRARY_MODULES =
      ImmutableSet.of("migration", "server", "integration");
  private static final ImmutableSet<String> CONFIG_ANNS =
      ImmutableSet.of(CONFIG_ANN, "org.springframework.boot.SpringBootConfiguration", BOOT_APP_ANN);

  private static final ImmutableList<ModuleLoc> CLASSPATH_LOCS =
      ArchitectureClasspath.discoverLocations();
  private static final ImmutableList<Location> SIBLING_TEST_LOCS =
      ArchitectureClasspath.resolveSiblingTests();
  private static final ImmutableList<Location> INTEGRATION_MAIN_LOCS =
      ArchitectureClasspath.selectLocs(
          CLASSPATH_LOCS, loc -> "integration".equals(loc.name()) && !loc.test());
  private static final ImmutableList<Location> MAIN_LOCS =
      ArchitectureClasspath.selectLocs(CLASSPATH_LOCS, loc -> !loc.test());

  private static final JavaClasses ALL_MAIN_RAW = importLocs(false, MAIN_LOCS);
  private static final JavaClasses PRODUCTION = importLocs(true, MAIN_LOCS);
  private static final JavaClasses INTEGRATION_MAIN_RAW = importLocs(false, INTEGRATION_MAIN_LOCS);
  private static final JavaClasses INTEGRATION_MAIN = importLocs(true, INTEGRATION_MAIN_LOCS);
  private static final JavaClasses INTEGRATION_TEST =
      importLocs(
          true,
          ArchitectureClasspath.selectLocs(
              CLASSPATH_LOCS, loc -> "integration".equals(loc.name()) && loc.test()));
  private static final JavaClasses SIBLING_TESTS = importLocs(true, SIBLING_TEST_LOCS);
  private static final JavaClasses NON_INTEGRATION_ALL =
      importLocs(
          true,
          ArchitectureClasspath.selectLocs(
              CLASSPATH_LOCS, loc -> !"integration".equals(loc.name())),
          SIBLING_TEST_LOCS);
  private static final JavaClasses ALL_PROJECT =
      importLocs(
          false, ArchitectureClasspath.selectLocs(CLASSPATH_LOCS, loc -> true), SIBLING_TEST_LOCS);
  private static final ImmutableSet<String> LIBRARY_MODULES =
      discoveredModules(ALL_MAIN_RAW).stream()
          .filter(mod -> !NON_LIBRARY_MODULES.contains(mod))
          .collect(toImmutableSet());
  private static final String[] LIBRARY_PKGS =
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
        .should(condition("match source Gradle module", ArchitectureIntegrationTest::checkParity))
        .check(ALL_PROJECT);
    verifyNullMarkedCoverage();
  }

  @Test
  void modulesAndPackages_dependencyGraph_containsNoCycles() {
    assertThat(PRODUCTION).as("imported production classes").isNotEmpty();
    assertThat(INTEGRATION_TEST).as("imported integration test classes").isNotEmpty();

    slices().matching("org.larpconnect.tayt.(*)..").should().beFreeOfCycles().check(PRODUCTION);
    slices()
        .assignedFrom(new ExactPackageSliceAssignment())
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
        .should(condition("not depend upward", ArchitectureIntegrationTest::checkNoUpwardDep))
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
              .filter(ArchitectureIntegrationTest::hasConfigAnn)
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
        .and(DescribedPredicate.describe("config class", ArchitectureIntegrationTest::hasConfigAnn))
        .should(condition("set proxyBeanMethods=false", ArchitectureIntegrationTest::checkNoProxy))
        .check(PRODUCTION);
  }

  @Test
  void springConfigurations_importsAndScanning_avoidSiblingsAndBroadScans() {
    noClasses()
        .that()
        .resideInAnyPackage(LIBRARY_PKGS)
        .should()
        .beMetaAnnotatedWith(COMP_SCAN_ANN)
        .orShould()
        .beMetaAnnotatedWith(COMP_SCANS_ANN)
        .check(PRODUCTION);
    classes()
        .that()
        .resideInAnyPackage(LIBRARY_PKGS)
        .should(condition("avoid sibling @Import", ArchitectureIntegrationTest::checkSiblingImport))
        .check(PRODUCTION);
    classes()
        .that()
        .resideInAPackage("org.larpconnect.tayt.server..")
        .should(condition("restrict :server scan", ArchitectureIntegrationTest::checkServerScan))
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
        .should(condition("use ArchUnit", ArchitectureIntegrationTest::checkArch))
        .check(INTEGRATION_TEST);
  }

  private static void checkCucumberTests() {
    classes()
        .that()
        .resideInAPackage("org.larpconnect.tayt.integration.cucumber..")
        .should(
            condition(
                "not declare @Testable methods", ArchitectureIntegrationTest::checkNoTestable))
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
        .should(condition("be Cucumber @Suite", ArchitectureIntegrationTest::checkCucumberSuite))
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

  private static void checkParity(JavaClass item, ConditionEvents events) {
    var loc =
        item.getSource()
            .map(Source::getUri)
            .flatMap(uri -> parseModuleLoc(Location.of(uri), uri.toString()));
    if (loc.isEmpty()) {
      events.add(violated(item, item.getName() + " has unknown module URI"));
      return;
    }
    var mod = loc.orElseThrow().name();
    if (!inPackage(item.getPackageName(), ROOT_PKG + "." + mod)) {
      events.add(violated(item, item.getName() + " in :" + mod + " has mismatched package"));
    }
  }

  private static void checkNoUpwardDep(JavaClass item, ConditionEvents events) {
    var originPkg = item.getPackageName();
    var originMod = extractModule(originPkg);
    if (originMod.isEmpty()) {
      return;
    }
    for (var dep : item.getDirectDependenciesFromSelf()) {
      var targetPkg = dep.getTargetClass().getPackageName();
      if (extractModule(targetPkg).equals(originMod) && originPkg.startsWith(targetPkg + ".")) {
        events.add(violated(item, "Upward dependency: " + dep.getDescription()));
      }
    }
  }

  private static void checkNoProxy(JavaClass item, ConditionEvents events) {
    for (var ann : item.getAnnotations()) {
      if (isConfigAnn(ann) && !Optional.of(Boolean.FALSE).equals(ann.get("proxyBeanMethods"))) {
        events.add(violated(item, item.getName() + " must set proxyBeanMethods = false"));
      }
    }
  }

  private static void checkSiblingImport(JavaClass item, ConditionEvents events) {
    var originMod = extractModule(item.getPackageName());
    if (originMod.isEmpty()) {
      return;
    }
    for (var ann : item.getAnnotations()) {
      if ("org.springframework.context.annotation.Import".equals(ann.getRawType().getName())
          && ann.get("value").orElse(null) instanceof JavaClass[] targets) {
        for (var target : targets) {
          var targetMod = extractModule(target.getPackageName());
          if (targetMod.isPresent() && !targetMod.equals(originMod)) {
            events.add(violated(item, item.getName() + " @Imports sibling " + target.getName()));
          }
        }
      }
    }
  }

  private static void checkServerScan(JavaClass item, ConditionEvents events) {
    for (var ann : item.getAnnotations()) {
      var type = ann.getRawType().getName();
      if (BOOT_APP_ANN.equals(type)) {
        checkScanProps(item, ann, events, "scanBasePackages", "scanBasePackageClasses");
      } else if (COMP_SCAN_ANN.equals(type)) {
        checkScanProps(item, ann, events, "value", "basePackages", "basePackageClasses");
      } else if (COMP_SCANS_ANN.equals(type)
          && ann.get("value").orElse(null) instanceof JavaAnnotation<?>[] scans) {
        for (var scan : scans) {
          checkScanProps(item, scan, events, "value", "basePackages", "basePackageClasses");
        }
      }
    }
  }

  private static void checkScanProps(
      JavaClass item, JavaAnnotation<?> ann, ConditionEvents events, String... props) {
    for (var prop : props) {
      switch (ann.get(prop).orElse(null)) {
        case String[] pkgs ->
            stream(pkgs)
                .filter(pkg -> !inPackage(pkg, SERVER_PKG))
                .forEach(pkg -> events.add(violated(item, item.getName() + " scans " + pkg)));
        case JavaClass[] targets ->
            stream(targets)
                .filter(target -> !inPackage(target.getPackageName(), SERVER_PKG))
                .forEach(target ->
                    events.add(violated(item, item.getName() + " scans " + target.getName())));
        case null, default -> {}
      }
    }
  }

  private static void checkArch(JavaClass item, ConditionEvents events) {
    if (item.getDirectDependenciesFromSelf().stream()
        .noneMatch(
            dep -> inPackage(dep.getTargetClass().getPackageName(), "com.tngtech.archunit"))) {
      events.add(violated(item, item.getName() + " under integration.arch.. must use ArchUnit"));
    }
  }

  private static void checkNoTestable(JavaClass item, ConditionEvents events) {
    if (hasTestableMethod(item)) {
      events.add(
          violated(item, item.getName() + " under integration.cucumber.. must not have @Testable"));
    }
  }

  private static void checkCucumberSuite(JavaClass item, ConditionEvents events) {
    if (!item.isAnnotatedWith(SUITE_ANN)) {
      events.add(violated(item, item.getName() + " missing @Suite"));
    }
    var hasOnlyCucumber =
        item.getAnnotations().stream()
            .filter(ann ->
                "org.junit.platform.suite.api.IncludeEngines".equals(ann.getRawType().getName()))
            .map(ann -> ann.get("value").orElse(null))
            .anyMatch(val ->
                val instanceof String[] arr
                    && ImmutableSet.of("cucumber").equals(ImmutableSet.copyOf(arr)));
    if (!hasOnlyCucumber) {
      events.add(
          violated(item, item.getName() + " must declare @IncludeEngines(\"cucumber\") only"));
    }
  }

  private static ArchCondition<JavaClass> condition(
      String description, BiConsumer<JavaClass, ConditionEvents> checker) {
    return new DelegatingArchCondition(description, checker);
  }

  private static boolean hasConfigAnn(JavaClass cls) {
    return cls.getAnnotations().stream().anyMatch(ArchitectureIntegrationTest::isConfigAnn);
  }

  private static boolean hasTestableMethod(JavaClass cls) {
    return cls.getMethods().stream().anyMatch(method -> method.isMetaAnnotatedWith(TESTABLE_ANN));
  }

  private static boolean isConfigAnn(JavaAnnotation<?> ann) {
    return CONFIG_ANNS.contains(ann.getRawType().getName())
        || ann.getRawType().isMetaAnnotatedWith(CONFIG_ANN);
  }

  private static final class DelegatingArchCondition extends ArchCondition<JavaClass> {
    private final BiConsumer<JavaClass, ConditionEvents> checker;

    private DelegatingArchCondition(
        String description, BiConsumer<JavaClass, ConditionEvents> checker) {
      super(description);
      this.checker = checker;
    }

    @Override
    public void check(JavaClass item, ConditionEvents events) {
      checker.accept(item, events);
    }
  }

  private static final class ExactPackageSliceAssignment implements SliceAssignment {
    @Override
    public SliceIdentifier getIdentifierOf(JavaClass cls) {
      var pkg = cls.getPackageName();
      return inPackage(pkg, ROOT_PKG) ? SliceIdentifier.of(pkg) : SliceIdentifier.ignore();
    }

    @Override
    public String getDescription() {
      return "exact package under " + ROOT_PKG;
    }
  }
}
