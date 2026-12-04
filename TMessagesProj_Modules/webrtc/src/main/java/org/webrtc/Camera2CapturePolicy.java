/* Modifications Copyright (C) 2026 Ettacent */

package org.webrtc;

public final class Camera2CapturePolicy {
  public interface Provider {
    boolean stabilizationEnabled();
    boolean continuousFocusEnabled();
  }

  private static volatile Provider provider;

  public static void setProvider(Provider value) {
    provider = value;
  }

  static boolean stabilizationEnabled() {
    Provider current = provider;
    return current == null || current.stabilizationEnabled();
  }

  static boolean continuousFocusEnabled() {
    Provider current = provider;
    return current == null || current.continuousFocusEnabled();
  }

  private Camera2CapturePolicy() {}
}
