package com.toggledoc;

/** One row of the "under the hood" panel: what a flag returned and why. */
public record Evaluation(String key, Object value, String reason, String sdk) {}
