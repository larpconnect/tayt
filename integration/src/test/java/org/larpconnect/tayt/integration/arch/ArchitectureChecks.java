package org.larpconnect.tayt.integration.arch;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static java.util.Arrays.stream;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.ROOT_PKG;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.extractModule;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.inPackage;
import static org.larpconnect.tayt.integration.arch.ArchitectureClasspath.parseModuleLoc;

import com.google.common.collect.ImmutableSet;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.Source;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import java.util.Optional;
import java.util.function.BiConsumer;

final class ArchitectureChecks {

  static final String SERVER_PKG = "org.larpconnect.tayt.server";
  static final String CONFIG_ANN = "org.springframework.context.annotation.Configuration";
  static final String BOOT_APP_ANN = "org.springframework.boot.autoconfigure.SpringBootApplication";
  static final String COMP_SCAN_ANN = "org.springframework.context.annotation.ComponentScan";
  static final String COMP_SCANS_ANN = "org.springframework.context.annotation.ComponentScans";
  static final String TESTABLE_ANN = "org.junit.platform.commons.annotation.Testable";
  static final String SUITE_ANN = "org.junit.platform.suite.api.Suite";
  private static final ImmutableSet<String> CONFIG_ANNS =
      ImmutableSet.of(CONFIG_ANN, "org.springframework.boot.SpringBootConfiguration", BOOT_APP_ANN);

  private ArchitectureChecks() {}

  static ArchCondition<JavaClass> condition(
      String description, BiConsumer<JavaClass, ConditionEvents> checker) {
    return new DelegatingArchCondition(description, checker);
  }

  static SliceAssignment exactPackageSliceAssignment() {
    return new ExactPackageSliceAssignment();
  }

  static boolean hasConfigAnn(JavaClass cls) {
    return cls.getAnnotations().stream().anyMatch(ArchitectureChecks::isConfigAnn);
  }

  static boolean hasTestableMethod(JavaClass cls) {
    return cls.getMethods().stream().anyMatch(method -> method.isMetaAnnotatedWith(TESTABLE_ANN));
  }

  static void checkParity(JavaClass item, ConditionEvents events) {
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

  static void checkNoUpwardDep(JavaClass item, ConditionEvents events) {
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

  static void checkNoProxy(JavaClass item, ConditionEvents events) {
    for (var ann : item.getAnnotations()) {
      if (isConfigAnn(ann) && !Optional.of(Boolean.FALSE).equals(ann.get("proxyBeanMethods"))) {
        events.add(violated(item, item.getName() + " must set proxyBeanMethods = false"));
      }
    }
  }

  static void checkSiblingImport(JavaClass item, ConditionEvents events) {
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

  static void checkServerScan(JavaClass item, ConditionEvents events) {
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

  static void checkArch(JavaClass item, ConditionEvents events) {
    if (item.getDirectDependenciesFromSelf().stream()
        .noneMatch(
            dep -> inPackage(dep.getTargetClass().getPackageName(), "com.tngtech.archunit"))) {
      events.add(violated(item, item.getName() + " under integration.arch.. must use ArchUnit"));
    }
  }

  static void checkNoTestable(JavaClass item, ConditionEvents events) {
    if (hasTestableMethod(item)) {
      events.add(
          violated(item, item.getName() + " under integration.cucumber.. must not have @Testable"));
    }
  }

  static void checkCucumberSuite(JavaClass item, ConditionEvents events) {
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
