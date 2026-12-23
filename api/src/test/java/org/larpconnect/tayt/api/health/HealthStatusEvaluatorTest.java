package org.larpconnect.tayt.api.health;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthContributors;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;

final class HealthStatusEvaluatorTest {
  @Test
  void evaluateStatus_upAndAcceptingTraffic_returnsUp() {
    var evaluator =
        DefaultHealthStatusEvaluator.create(
            new DefaultHealthContributorRegistry(), acceptingTrafficAvailability());

    assertThat(evaluator.evaluateStatus(Status.UP, ReadinessState.ACCEPTING_TRAFFIC))
        .isEqualTo(HealthStatus.UP);
  }

  @Test
  void evaluateStatus_upAndRefusingTraffic_returnsDown() {
    var evaluator =
        DefaultHealthStatusEvaluator.create(
            new DefaultHealthContributorRegistry(), acceptingTrafficAvailability());

    assertThat(evaluator.evaluateStatus(Status.UP, ReadinessState.REFUSING_TRAFFIC))
        .isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluateStatus_downAndAcceptingTraffic_returnsDown() {
    var evaluator =
        DefaultHealthStatusEvaluator.create(
            new DefaultHealthContributorRegistry(), acceptingTrafficAvailability());

    assertThat(evaluator.evaluateStatus(Status.DOWN, ReadinessState.ACCEPTING_TRAFFIC))
        .isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void aggregateStatuses_onlyUp_returnsUp() {
    var evaluator =
        DefaultHealthStatusEvaluator.create(
            new DefaultHealthContributorRegistry(), acceptingTrafficAvailability());

    assertThat(evaluator.aggregateStatuses(ImmutableSet.of(Status.UP))).isEqualTo(Status.UP);
  }

  @Test
  void aggregateStatuses_emptyOrContainsDown_returnsDown() {
    var evaluator =
        DefaultHealthStatusEvaluator.create(
            new DefaultHealthContributorRegistry(), acceptingTrafficAvailability());

    assertThat(evaluator.aggregateStatuses(ImmutableSet.of())).isEqualTo(Status.DOWN);
    assertThat(evaluator.aggregateStatuses(ImmutableSet.of(Status.UP, Status.DOWN)))
        .isEqualTo(Status.DOWN);
  }

  @Test
  void evaluate_allIndicatorsUpAndAcceptingTraffic_returnsUp() {
    var registry = registryWith("ping", upIndicator());
    registry.registerContributor("cache", upIndicator());
    var evaluator = HealthStatusEvaluator.create(registry, acceptingTrafficAvailability());

    assertThat(evaluator.evaluate()).isEqualTo(HealthStatus.UP);
  }

  @Test
  void evaluate_indicatorDown_returnsDown() {
    var registry = registryWith("ping", upIndicator());
    registry.registerContributor("db", (HealthIndicator) () -> Health.down().build());

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_indicatorOutOfService_returnsDown() {
    var registry = registryWith("ping", upIndicator());
    registry.registerContributor("drain", (HealthIndicator) () -> Health.outOfService().build());

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_indicatorUnknown_returnsDown() {
    var registry = registryWith("ping", upIndicator());
    registry.registerContributor("probe", (HealthIndicator) () -> Health.unknown().build());

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_indicatorCustomNonUpStatus_returnsDown() {
    var registry = registryWith("ping", upIndicator());
    registry.registerContributor(
        "degraded", (HealthIndicator) () -> Health.status(new Status("DEGRADED")).build());

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_indicatorReturnsNull_returnsDown() {
    var registry = registryWith("ping", upIndicator());
    registry.registerContributor("nullIndicator", (HealthIndicator) () -> null);

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_indicatorThrowsRuntimeException_returnsDown() {
    var registry =
        registryWith(
            "explodingIndicator",
            (HealthIndicator)
                () -> {
                  throw new IllegalStateException("internal failure");
                });

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_nestedCompositeAllUp_returnsUp() {
    var composite =
        CompositeHealthContributor.fromMap(
            ImmutableMap.<String, HealthContributor>of("leaf", upIndicator()));

    assertThat(evaluate(registryWith("nested", composite))).isEqualTo(HealthStatus.UP);
  }

  @Test
  void evaluate_nestedCompositeWithDownLeaf_returnsDown() {
    var composite =
        CompositeHealthContributor.fromMap(
            ImmutableMap.<String, HealthContributor>of(
                "okLeaf", upIndicator(), "badLeaf", (HealthIndicator) () -> Health.down().build()));

    assertThat(evaluate(registryWith("nested", composite))).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_nestedCompositeWithUnknownLeaf_returnsDown() {
    var composite =
        CompositeHealthContributor.fromMap(
            ImmutableMap.<String, HealthContributor>of(
                "okLeaf",
                upIndicator(),
                "unknownLeaf",
                (HealthIndicator) () -> Health.unknown().build()));

    assertThat(evaluate(registryWith("nested", composite))).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_nestedCompositeWithNullLeaf_returnsDown() {
    var composite =
        CompositeHealthContributor.fromMap(
            ImmutableMap.<String, HealthContributor>of(
                "okLeaf", upIndicator(), "nullLeaf", (HealthIndicator) () -> null));

    assertThat(evaluate(registryWith("nested", composite))).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_nestedCompositeWithCustomStatusLeaf_returnsDown() {
    var composite =
        CompositeHealthContributor.fromMap(
            ImmutableMap.<String, HealthContributor>of(
                "okLeaf",
                upIndicator(),
                "customLeaf",
                (HealthIndicator) () -> Health.status(new Status("DEGRADED")).build()));

    assertThat(evaluate(registryWith("nested", composite))).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_emptyRegistry_returnsDown() {
    assertThat(evaluate(new DefaultHealthContributorRegistry())).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_emptyComposite_returnsDown() {
    var registry =
        registryWith("emptyGroup", CompositeHealthContributor.fromMap(ImmutableMap.of()));

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_refusingTrafficWithUpIndicators_returnsDown() {
    var registry = registryWith("ping", upIndicator());
    var refusingAvailability = new ApplicationAvailabilityBean();
    refusingAvailability.onApplicationEvent(
        new AvailabilityChangeEvent<>(this, ReadinessState.REFUSING_TRAFFIC));
    var evaluator = HealthStatusEvaluator.create(registry, refusingAvailability);

    assertThat(evaluator.evaluate()).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void evaluate_throwingCompositeWithUpPeer_returnsDown() {
    var registry = registryWith("ping", upIndicator());
    registry.registerContributor("brokenComposite", new ThrowingCompositeHealthContributor());

    assertThat(evaluate(registry)).isEqualTo(HealthStatus.DOWN);
  }

  private HealthStatus evaluate(DefaultHealthContributorRegistry registry) {
    return HealthStatusEvaluator.create(registry, acceptingTrafficAvailability()).evaluate();
  }

  private DefaultHealthContributorRegistry registryWith(
      String name, HealthContributor contributor) {
    var registry = new DefaultHealthContributorRegistry();
    registry.registerContributor(name, contributor);
    return registry;
  }

  private static HealthIndicator upIndicator() {
    return () -> Health.up().build();
  }

  private ApplicationAvailabilityBean acceptingTrafficAvailability() {
    var availability = new ApplicationAvailabilityBean();
    availability.onApplicationEvent(
        new AvailabilityChangeEvent<>(this, ReadinessState.ACCEPTING_TRAFFIC));
    return availability;
  }

  private static final class ThrowingCompositeHealthContributor
      implements CompositeHealthContributor {
    @Override
    public @Nullable HealthContributor getContributor(String name) {
      return null;
    }

    @Override
    public Stream<HealthContributors.Entry> stream() {
      throw new IllegalStateException("composite enumeration failed");
    }
  }
}
