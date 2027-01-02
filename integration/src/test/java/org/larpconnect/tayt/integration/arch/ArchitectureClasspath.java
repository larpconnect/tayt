package org.larpconnect.tayt.integration.arch;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static java.util.Arrays.stream;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.Source;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.core.importer.Locations;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

final class ArchitectureClasspath {

  static final String ROOT_PKG = "org.larpconnect.tayt";
  static final String SIBLING_TEST_PROP = "tayt.arch.siblingTestClassesDirs";
  private static final Pattern MODULE_SOURCE_PATTERN =
      Pattern.compile(
          "/(test|common|api|database|migration|server|integration)/build/"
              + "(?:classes/[^/]+/(main|test)|libs/[^/]+\\.jar!)(?:/|$)");

  private ArchitectureClasspath() {}

  static ImmutableList<ModuleLoc> discoverLocations() {
    return Locations.inClassPath().stream()
        .flatMap(loc -> parseModuleLoc(loc, loc.asURI().toString()).stream())
        .collect(toImmutableList());
  }

  static ImmutableList<Location> resolveSiblingTests() {
    @Nullable String raw = System.getProperty(SIBLING_TEST_PROP);
    if (raw == null || raw.isBlank()) {
      return ImmutableList.of();
    }
    return Splitter.on(File.pathSeparator)
        .omitEmptyStrings()
        .trimResults()
        .splitToStream(raw)
        .map(entry -> Path.of(entry).toAbsolutePath().normalize())
        .filter(Files::isDirectory)
        .map(Location::of)
        .collect(toImmutableList());
  }

  static ImmutableList<Location> selectLocs(
      ImmutableList<ModuleLoc> classpathLocs, Predicate<ModuleLoc> filter) {
    return classpathLocs.stream()
        .filter(filter)
        .map(ModuleLoc::location)
        .collect(toImmutableList());
  }

  @SafeVarargs
  static JavaClasses importLocs(boolean excludePackageInfos, ImmutableList<Location>... groups) {
    var locs = stream(groups).flatMap(ImmutableList::stream).collect(toImmutableList());
    var importer = new ClassFileImporter();
    if (excludePackageInfos) {
      importer = importer.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_PACKAGE_INFOS);
    }
    return importer.importLocations(locs);
  }

  static JavaClasses filterClasses(
      JavaClasses source, boolean excludePackageInfos, Predicate<ModuleLoc> filter) {
    return source.that(
        DescribedPredicate.describe(
            "classes matching module filter",
            cls -> matchesFilter(cls, excludePackageInfos, filter)));
  }

  private static boolean matchesFilter(
      JavaClass cls, boolean excludePackageInfos, Predicate<ModuleLoc> filter) {
    if (excludePackageInfos && "package-info".equals(cls.getSimpleName())) {
      return false;
    }
    return cls.getSource()
        .map(Source::getUri)
        .flatMap(uri -> parseModuleLoc(Location.of(uri), uri.toString()))
        .filter(filter)
        .isPresent();
  }

  static Optional<ModuleLoc> parseModuleLoc(Location loc, String uriText) {
    var matcher = MODULE_SOURCE_PATTERN.matcher(uriText);
    @Nullable ModuleLoc lastMatch = null;
    while (matcher.find()) {
      @Nullable String mod = matcher.group(1);
      if (mod != null) {
        lastMatch = new ModuleLoc(loc, mod, "test".equals(matcher.group(2)));
      }
    }
    return Optional.ofNullable(lastMatch);
  }

  static ImmutableSet<String> discoveredModules(JavaClasses classes) {
    return classes.stream()
        .flatMap(cls -> extractModule(cls.getPackageName()).stream())
        .collect(toImmutableSet());
  }

  static Optional<String> extractModule(String packageName) {
    if (!packageName.startsWith(ROOT_PKG + ".")) {
      return Optional.empty();
    }
    var rest = packageName.substring(ROOT_PKG.length() + 1);
    var dot = rest.indexOf('.');
    var segment = dot < 0 ? rest : rest.substring(0, dot);
    return segment.isEmpty() ? Optional.empty() : Optional.of(segment);
  }

  static boolean inPackage(String packageName, String prefix) {
    return packageName.equals(prefix) || packageName.startsWith(prefix + ".");
  }

  static String[] modulePkgs(String... modules) {
    return stream(modules).map(mod -> ROOT_PKG + "." + mod + "..").toArray(String[]::new);
  }

  record ModuleLoc(Location location, String name, boolean test) {}
}
