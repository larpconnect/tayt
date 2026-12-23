package org.larpconnect.tayt.api.health;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Queues;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.HealthContributors;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.HealthContributorRegistry;

/**
 * Default {@link HealthStatusEvaluator} combining Spring health contributors and readiness state.
 */
final class DefaultHealthStatusEvaluator implements HealthStatusEvaluator {
  private final Logger logger = LoggerFactory.getLogger(DefaultHealthStatusEvaluator.class);
  private final HealthContributors healthContributors;
  private final ApplicationAvailability applicationAvailability;

  private DefaultHealthStatusEvaluator(
      HealthContributors healthContributors, ApplicationAvailability applicationAvailability) {
    this.healthContributors = healthContributors;
    this.applicationAvailability = applicationAvailability;
  }

  static DefaultHealthStatusEvaluator create(
      HealthContributorRegistry healthContributorRegistry,
      ApplicationAvailability applicationAvailability) {
    return new DefaultHealthStatusEvaluator(healthContributorRegistry, applicationAvailability);
  }

  @Override
  public HealthStatus evaluate() {
    var statuses = readContributorStatuses();
    var compositeStatus = aggregateStatuses(statuses);
    var readinessState = readReadinessState();
    return evaluateStatus(compositeStatus, readinessState);
  }

  private ImmutableSet<Status> readContributorStatuses() {
    var statuses = ImmutableSet.<Status>builder();
    var pending = Queues.<HealthContributors>newArrayDeque();
    pending.add(healthContributors);
    while (!pending.isEmpty()) {
      try {
        for (var entry : pending.removeFirst()) {
          switch (entry.contributor()) {
            case HealthIndicator indicator -> {
              var health = indicator.health(false);
              statuses.add(
                  health != null && Status.UP.equals(health.getStatus()) ? Status.UP : Status.DOWN);
            }
            case CompositeHealthContributor composite -> pending.addLast(composite);
          }
        }
      } catch (RuntimeException ex) {
        logger.warn("Health contributor evaluation failed", ex);
        statuses.add(Status.DOWN);
      }
    }
    return statuses.build();
  }

  Status aggregateStatuses(ImmutableSet<Status> statuses) {
    return !statuses.isEmpty() && !statuses.contains(Status.DOWN) ? Status.UP : Status.DOWN;
  }

  private ReadinessState readReadinessState() {
    return applicationAvailability.getReadinessState();
  }

  HealthStatus evaluateStatus(Status compositeStatus, ReadinessState readinessState) {
    var healthy =
        Status.UP.equals(compositeStatus) && readinessState == ReadinessState.ACCEPTING_TRAFFIC;
    return healthy ? HealthStatus.UP : HealthStatus.DOWN;
  }
}
