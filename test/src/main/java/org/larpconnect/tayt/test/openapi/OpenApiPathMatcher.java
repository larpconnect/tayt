package org.larpconnect.tayt.test.openapi;

import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.util.List;

/** Resolves concrete HTTP routes against declared OpenAPI 3.1 literal and templated paths. */
final class OpenApiPathMatcher {
  private static final Splitter PATH_SPLITTER = Splitter.on('/');
  private static final PathSegment VARIABLE_SEGMENT = new VariableSegment();

  private final ImmutableSet<OpenApiRoute> literalRoutes;
  private final ImmutableListMultimap<String, CompiledTemplate> templatesByMethod;

  private OpenApiPathMatcher(
      ImmutableSet<OpenApiRoute> literalRoutes,
      ImmutableListMultimap<String, CompiledTemplate> templatesByMethod) {
    this.literalRoutes = literalRoutes;
    this.templatesByMethod = templatesByMethod;
  }

  static OpenApiPathMatcher compile(ImmutableSet<OpenApiRoute> declaredRoutes) {
    var compiled = partitionRoutes(declaredRoutes);
    return create(compiled.literalRoutes(), compiled.templatesByMethod());
  }

  MatchResult resolve(OpenApiRoute concreteRoute) {
    if (literalRoutes.contains(concreteRoute)) {
      return new MatchResult.Exact(concreteRoute);
    }
    var candidates = templatesByMethod.get(concreteRoute.method());
    var concreteSegments = PATH_SPLITTER.splitToList(concreteRoute.path());
    var matches =
        candidates.stream()
            .filter(template -> template.matches(concreteSegments))
            .map(CompiledTemplate::route)
            .collect(toImmutableList());
    if (matches.isEmpty()) {
      return new MatchResult.Unmatched();
    }
    if (matches.size() == 1) {
      return new MatchResult.Matched(matches.getFirst());
    }
    return new MatchResult.Ambiguous(matches);
  }

  private static OpenApiPathMatcher create(
      ImmutableSet<OpenApiRoute> literalRoutes,
      ImmutableListMultimap<String, CompiledTemplate> templatesByMethod) {
    return new OpenApiPathMatcher(literalRoutes, templatesByMethod);
  }

  private static CompiledRoutes partitionRoutes(ImmutableSet<OpenApiRoute> declaredRoutes) {
    var literalRoutes = ImmutableSet.<OpenApiRoute>builder();
    var templatesByMethod = ImmutableListMultimap.<String, CompiledTemplate>builder();
    for (var route : declaredRoutes) {
      if (hasTemplateBraces(route.path())) {
        templatesByMethod.put(route.method(), compileTemplate(route));
      } else {
        literalRoutes.add(route);
      }
    }
    return new CompiledRoutes(literalRoutes.build(), templatesByMethod.build());
  }

  private static CompiledTemplate compileTemplate(OpenApiRoute route) {
    var path = route.path();
    var segments =
        PATH_SPLITTER
            .splitToStream(path)
            .map(segment -> compileSegment(path, segment))
            .collect(toImmutableList());
    return new CompiledTemplate(route, segments);
  }

  private static PathSegment compileSegment(String path, String segment) {
    return hasTemplateBraces(segment)
        ? compileParameterizedSegment(path, segment)
        : new LiteralSegment(segment);
  }

  private static boolean hasTemplateBraces(String text) {
    return text.indexOf('{') >= 0 || text.indexOf('}') >= 0;
  }

  private static PathSegment compileParameterizedSegment(String path, String segment) {
    var closeBrace = segment.indexOf('}');
    if (!segment.startsWith("{") || closeBrace <= 1) {
      throw unsupportedTemplate(path, segment);
    }
    var paramName = segment.substring(1, closeBrace);
    if (!isValidTemplateToken(paramName)) {
      throw unsupportedTemplate(path, segment);
    }
    if (closeBrace == segment.length() - 1) {
      return VARIABLE_SEGMENT;
    }
    return compileCustomMethodSegment(path, segment, segment.substring(closeBrace + 1));
  }

  private static PathSegment compileCustomMethodSegment(
      String path, String segment, String suffix) {
    if (!suffix.startsWith(":") || !isValidTemplateToken(suffix.substring(1))) {
      throw unsupportedTemplate(path, segment);
    }
    return new CustomMethodSegment(suffix);
  }

  private static boolean isValidTemplateToken(String token) {
    return !token.isEmpty()
        && token.indexOf('{') < 0
        && token.indexOf('}') < 0
        && token.indexOf(':') < 0;
  }

  private static IllegalStateException unsupportedTemplate(String path, String segment) {
    return new IllegalStateException(
        "Unsupported OpenAPI path template segment '" + segment + "' in path: " + path);
  }

  /** Outcome of resolving a concrete HTTP route against declared OpenAPI paths. */
  @Immutable
  sealed interface MatchResult
      permits MatchResult.Exact, MatchResult.Matched, MatchResult.Unmatched, MatchResult.Ambiguous {
    /** Exact match against a literal declared OpenAPI route. */
    @Immutable
    record Exact(OpenApiRoute route) implements MatchResult {}

    /** Unique match against a single templated OpenAPI route. */
    @Immutable
    record Matched(OpenApiRoute route) implements MatchResult {}

    /** No declared literal or templated OpenAPI route matched the concrete route. */
    @Immutable
    record Unmatched() implements MatchResult {}

    /** Multiple templated OpenAPI routes matched the concrete route. */
    @Immutable
    record Ambiguous(ImmutableList<OpenApiRoute> candidates) implements MatchResult {}
  }

  private sealed interface PathSegment
      permits LiteralSegment, VariableSegment, CustomMethodSegment {
    boolean matches(String candidate);
  }

  private record LiteralSegment(String literal) implements PathSegment {
    @Override
    public boolean matches(String candidate) {
      return literal.equals(candidate);
    }
  }

  private record VariableSegment() implements PathSegment {
    @Override
    public boolean matches(String candidate) {
      return !candidate.isEmpty();
    }
  }

  private record CustomMethodSegment(String colonSuffix) implements PathSegment {
    @Override
    public boolean matches(String candidate) {
      var prefixLength = candidate.length() - colonSuffix.length();
      return prefixLength > 0
          && candidate.endsWith(colonSuffix)
          && candidate.indexOf(':') == prefixLength;
    }
  }

  private record CompiledTemplate(OpenApiRoute route, ImmutableList<PathSegment> segments) {
    boolean matches(List<String> concreteSegments) {
      if (segments.size() != concreteSegments.size()) {
        return false;
      }
      for (var index = 0; index < segments.size(); index++) {
        if (!segments.get(index).matches(concreteSegments.get(index))) {
          return false;
        }
      }
      return true;
    }
  }

  private record CompiledRoutes(
      ImmutableSet<OpenApiRoute> literalRoutes,
      ImmutableListMultimap<String, CompiledTemplate> templatesByMethod) {}
}
