package android.graphics.drawable;
public class Drawable { public final int id; public Drawable() { this(0); } public Drawable(int id) { this.id=id; } public void setBounds(int left,int top,int right,int bottom){} public void draw(android.graphics.Canvas canvas){android.graphics.Canvas.drawables++;} }
