package com.hihonor.android.graphics.material.atomiceffect;
public class ShapeParamEx { public enum Shape { Rect, RRect, G2Rect, Path, Circle, Container, Text, MultiShape, INVALID }
  public ShapeParamEx() {} public ShapeParamEx(Shape s, float r) {} public ShapeParamEx(Shape s, android.graphics.Path p) {} public ShapeParamEx(Shape s, float r, android.graphics.RectF rect) {}
  public void setShapeType(Shape s) {} public void setRadius(float r) {} public void setRect(android.graphics.RectF r) {} public void setEnableAA(boolean b) {} public void setHighQualitySdfEnabled(boolean b) {} public void setClipEnabled(boolean b) {} public void setRadiusList(float[] r) {} public void setScale(float x, float y) {} }
