package io.github.hyperpriv;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

final class ChargeGlyph {
    private ChargeGlyph() {}

    static void drawQuick(Canvas canvas, Path path, Paint paint, float x, float y, float h) {
        path.reset();
        path.moveTo(x + h * .11f, y - h * .50f);
        path.lineTo(x - h * .09f, y - h * .10f);
        path.lineTo(x + h * .08f, y - h * .10f);
        path.lineTo(x + h * .02f, y + h * .05f);
        path.lineTo(x + h * .32f, y - h * .08f);
        path.lineTo(x - h * .13f, y + h * .50f);
        path.lineTo(x - h * .07f, y + h * .15f);
        path.lineTo(x - h * .30f, y + h * .15f);
        path.lineTo(x - h * .19f, y - h * .03f);
        path.lineTo(x - h * .32f, y - h * .03f);
        path.close();
        canvas.drawPath(path, paint);
    }
}
