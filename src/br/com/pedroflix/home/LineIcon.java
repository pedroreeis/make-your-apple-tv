package br.com.pedroflix.home;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

// Tiny outline glyphs on a 240-unit grid, so the app needs no image resources.
// Each icon is a list of ops: 0=moveTo x y, 1=lineTo x y, 2=close, 3=circle cx cy r.
final class LineIcon extends Drawable {
    static final int[] GRID = {0,35,35,1,95,35,1,95,95,1,35,95,2,0,145,35,1,205,35,1,205,95,1,145,95,2,0,35,145,1,95,145,1,95,205,1,35,205,2,0,145,145,1,205,145,1,205,205,1,145,205,2};
    static final int[] NETWORK = {0,30,95,1,75,62,1,165,62,1,210,95,0,62,132,1,95,110,1,145,110,1,178,132,0,95,168,1,120,155,1,145,168,3,120,198,6};
    static final int[] BLUETOOTH = {0,115,25,1,175,75,1,65,165,0,115,25,1,115,215,1,175,165,1,65,75};
    static final int[] SCENE = {0,25,190,1,75,105,1,115,150,1,155,85,1,215,190,2,3,75,55,20};
    static final int[] CHART = {0,40,195,1,40,125,0,95,195,1,95,75,0,150,195,1,150,105,0,205,195,1,205,35};
    static final int[] SHIELD = {0,120,25,1,195,55,1,185,145,1,120,210,1,55,145,1,45,55,2,0,80,110,1,110,140,1,160,85};
    static final int[] PLAY = {0,70,45,1,70,195,1,190,120,2};
    static final int[] HDMI = {0,30,90,1,210,90,1,210,130,1,185,160,1,55,160,1,30,130,2,0,80,120,1,160,120};
    static final int[] GEAR = {3,120,120,62,3,120,120,24,0,182,120,1,214,120,0,164,164,1,186,186,0,120,182,1,120,214,
            0,76,164,1,54,186,0,58,120,1,26,120,0,76,76,1,54,54,0,120,58,1,120,26,0,164,76,1,186,54};
    static final int[] REMOTE = {0,82,22,1,158,22,1,158,218,1,82,218,2,3,120,70,22,3,120,132,7,3,120,166,7,3,120,198,7};
    static final int[] HIDE = {0,22,120,1,68,78,1,172,78,1,218,120,1,172,162,1,68,162,2,3,120,120,28,0,42,212,1,198,28};
    static final int[] INFO = {3,120,120,92,0,120,108,1,120,172,3,120,74,5};
    static final int[] BACKUP = {0,120,28,1,120,150,0,76,106,1,120,150,1,164,106,0,40,150,1,40,206,1,200,206,1,200,150};
    static final int[] MOVE = {0,120,24,1,120,216,0,24,120,1,216,120,0,96,48,1,120,24,1,144,48,0,96,192,1,120,216,1,144,192,
            0,48,96,1,24,120,1,48,144,0,192,96,1,216,120,1,192,144};
    static final int[] SPARK = {0,120,20,1,140,100,1,220,120,1,140,140,1,120,220,1,100,140,1,20,120,1,100,100,2};
    static final int[] SOUND = {0,30,95,1,75,95,1,125,50,1,125,190,1,75,145,1,30,145,2,0,160,90,1,180,120,1,160,150,0,185,60,1,215,120,1,185,180};
    static final int[] PLUS = {0,120,40,1,120,200,0,40,120,1,200,120};
    static final int[] TOP = {0,120,215,1,120,70,0,70,120,1,120,70,1,170,120,0,40,30,1,200,30};
    static final int[] RESET = {0,60,60,1,60,120,1,120,120,0,65,115,1,90,80,1,135,55,1,185,75,1,212,125,1,195,180,1,145,210,1,90,200,1,62,165};
    static final int[] CHECK = {0,40,125,1,95,180,1,205,65};

    private final int[] ops;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float cachedScale = -1;

    LineIcon(int[] ops) { this(ops, 0xF2FFFFFF); }

    LineIcon(int[] ops, int color) {
        this.ops = ops;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
    }

    void color(int color) { paint.setColor(color); invalidateSelf(); }

    @Override public void draw(Canvas c) {
        if (ops == null) return;
        float s = Math.min(getBounds().width(), getBounds().height()) / 240f;
        if (s != cachedScale) { build(s); cachedScale = s; }   // path is built once per size, not per frame
        c.save();
        c.translate(getBounds().left + (getBounds().width() - 240 * s) / 2, getBounds().top + (getBounds().height() - 240 * s) / 2);
        c.drawPath(path, paint);
        c.restore();
    }

    private void build(float s) {
        paint.setStrokeWidth(15 * s);
        path.reset();
        for (int i = 0; i < ops.length; ) {
            switch (ops[i]) {
                case 0: path.moveTo(ops[i + 1] * s, ops[i + 2] * s); i += 3; break;
                case 1: path.lineTo(ops[i + 1] * s, ops[i + 2] * s); i += 3; break;
                case 2: path.close(); i += 1; break;
                default: path.addCircle(ops[i + 1] * s, ops[i + 2] * s, ops[i + 3] * s, Path.Direction.CW); i += 4;
            }
        }
    }

    @Override public void setAlpha(int a) { paint.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public int getIntrinsicWidth() { return 44; }
    @Override public int getIntrinsicHeight() { return 44; }
}
