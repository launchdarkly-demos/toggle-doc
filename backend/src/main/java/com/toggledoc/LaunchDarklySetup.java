package com.toggledoc;

import com.launchdarkly.observability.LDObserve;
import com.launchdarkly.observability.ObservabilityOptions;
import com.launchdarkly.observability.ObservabilityPlugin;
import com.launchdarkly.sdk.server.Components;
import com.launchdarkly.sdk.server.LDClient;
import com.launchdarkly.sdk.server.LDConfig;
import com.launchdarkly.sdk.server.ai.LDAIClient;
import com.launchdarkly.sdk.server.ai.LDAIClientImpl;
import io.opentelemetry.api.OpenTelemetry;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class LaunchDarklySetup {
  private static final Logger log = LoggerFactory.getLogger(LaunchDarklySetup.class);

  // region client
  // One LDClient for the life of the app: it holds the streaming connection and the flag cache.
  // With no SDK key it runs offline, and every evaluation returns the fallback passed in code.
  @Bean(destroyMethod = "close")
  public LDClient ldClient(@Value("${launchdarkly.sdk-key:}") String sdkKey,
                           @Value("${launchdarkly.observability.enabled:true}") boolean observability) {
    if (sdkKey == null || sdkKey.isBlank()) {
      log.warn("LAUNCHDARKLY_SDK_KEY is not set: running OFFLINE, every flag serves its in-code fallback.");
      return new LDClient("offline", new LDConfig.Builder().offline(true).build());
    }
    LDConfig.Builder config = new LDConfig.Builder().startWait(Duration.ofSeconds(5));
    if (observability) {
      // The observability plugin sets up OpenTelemetry providers that export to LaunchDarkly, and adds
      // a hook that records every flag evaluation on the current span. Spring closes the client and
      // shuts the plugin down (below), so the plugin's own JVM shutdown hook is turned off.
      config.plugins(Components.plugins().setPlugins(List.of(new ObservabilityPlugin(
          new ObservabilityOptions.Builder()
              .serviceName("toggle-doc-api")
              .serviceVersion("1.0.0")
              .environment("demo")
              .shutdownHook(false)
              .build()))));
    }
    LDClient client = new LDClient(sdkKey, config.build());
    if (client.isInitialized()) {
      log.info("LaunchDarkly SDK initialized; streaming flag updates.");
    } else {
      log.warn("LaunchDarkly SDK did not initialize within 5s; serving fallbacks until it connects.");
    }
    return client;
  }
  // endregion

  // region observability
  /**
   * Spring's Micrometer tracing uses this OpenTelemetry instance, so every HTTP request becomes a span
   * exported to LaunchDarkly, with that request's flag evaluations as children. Taking LDClient as a
   * parameter makes Spring start the plugin first. Offline, there is nothing to export to.
   */
  @Bean
  public OpenTelemetry openTelemetry(LDClient ldClient) {
    return ldClient.isOffline() ? OpenTelemetry.noop() : LDObserve.getOpenTelemetry();
  }

  /** Flushes and stops the plugin when the application context closes. */
  @Bean(destroyMethod = "shutdown")
  public ObservabilityShutdown observabilityShutdown() {
    return new ObservabilityShutdown();
  }

  public static class ObservabilityShutdown {
    public void shutdown() {
      LDObserve.shutdown();
    }
  }
  // endregion

  // The AI SDK wraps the same client: AI Configs are evaluated and tracked through it.
  @Bean
  public LDAIClient aiClient(LDClient ldClient) {
    return new LDAIClientImpl(ldClient);
  }
}
