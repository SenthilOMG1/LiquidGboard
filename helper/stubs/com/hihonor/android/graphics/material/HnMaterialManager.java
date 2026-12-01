package com.hihonor.android.graphics.material;
public class HnMaterialManager {
  public static class ColorPickParams { public static final int COLOR_PICK_MODE_DOMAIN = 2; public static final int COLOR_PICK_MODE_LUMI = 1; public static final int COLOR_PICK_MODE_VALUE = 0; public int frameInterval = 30; public boolean crossLayer = false; public int mode = 0; public boolean needCallback = false; }
  public static class ColorPickResult { public int avgLuminance; public int avgValue; public int domainColor; }
  public interface IColorPickListenerEx { void colorChangedEx(long frame, ColorPickResult r); }
  public static void setColorPickListener(android.view.View v, IColorPickListenerEx l, ColorPickParams p) {}
  public static void removeColorPickListener(android.view.View v) {}
  public static void setHnMaterial(android.view.View v, HnMaterial m, HnMaterialOpt o) {}
  public static void setHnMaterial(android.view.SurfaceControl s, HnMaterial m, HnMaterialOpt o) {}
  public static void setHnMaterials(android.view.View v, HnMaterial[] m, HnMaterialOpt o) {}
  public static android.view.SurfaceControl getSurfaceControl(android.view.View v) { return null; }
  public static void setWindowLiquidGlassEnable(android.view.SurfaceControl s, boolean enable, HnLiquidGlassMaterial m) {}
}
