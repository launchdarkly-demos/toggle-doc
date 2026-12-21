package com.toggledoc;

import com.launchdarkly.sdk.server.LDClient;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Pushes flag changes to every open browser over Server-Sent Events, so the page re-renders
 * about a second after someone changes a flag in LaunchDarkly. No refresh, no polling.
 */
@Component
public class FlagEventHub {
  private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

  // region stream
  public FlagEventHub(LDClient ld) {
    ld.getFlagTracker().addFlagChangeListener(event -> broadcast(event.getKey()));
  }
  // endregion

  public SseEmitter subscribe() {
    SseEmitter emitter = new SseEmitter(0L);
    emitters.add(emitter);
    emitter.onCompletion(() -> emitters.remove(emitter));
    emitter.onTimeout(() -> emitters.remove(emitter));
    emitter.onError(e -> emitters.remove(emitter));
    try {
      emitter.send(SseEmitter.event().name("hello").data("connected"));
    } catch (IOException e) {
      emitters.remove(emitter);
    }
    return emitter;
  }

  private void broadcast(String flagKey) {
    for (SseEmitter emitter : emitters) {
      try {
        emitter.send(SseEmitter.event().name("flag-change").data(flagKey));
      } catch (IOException | IllegalStateException e) {
        emitters.remove(emitter);
      }
    }
  }
}
