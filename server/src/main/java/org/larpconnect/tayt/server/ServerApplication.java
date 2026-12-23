package org.larpconnect.tayt.server;

import java.nio.file.Path;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.database.DatabaseModuleConfiguration;
import org.larpconnect.tayt.server.health.DrainFileHealthIndicator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/** Spring Boot module composition root and application entry point for the Tayt server. */
@SpringBootApplication(proxyBeanMethods = false)
@Import({ApiModuleConfiguration.class, DatabaseModuleConfiguration.class})
public final class ServerApplication {
  /**
   * Launches the Tayt server application.
   *
   * @param args command-line arguments forwarded to Spring Boot
   */
  public static void main(String[] args) {
    SpringApplication.run(ServerApplication.class, args);
  }

  /**
   * Registers the {@link DrainFileHealthIndicator} watching the configured drain sentinel file.
   *
   * @param drainFilePath filesystem path of the drain sentinel file
   * @return configured {@link DrainFileHealthIndicator} bean
   */
  @Bean
  public DrainFileHealthIndicator drainFileHealthIndicator(
      @Value("${tayt.health.drain-file:/tmp/tayt-drain}") String drainFilePath) {
    return DrainFileHealthIndicator.create(Path.of(drainFilePath));
  }
}
