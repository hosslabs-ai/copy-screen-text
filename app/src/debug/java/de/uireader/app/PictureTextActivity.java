package de.uireader.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.View;
import android.widget.ScrollView;

/** Testbildschirm: lange Liste, nur gemalt, ohne einen Buchstaben echten Text. */
public class PictureTextActivity extends Activity {

    static final int ROWS = 40;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(new Painted(this));
        setContentView(scroll);
    }

    private static final class Painted extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float dp = getResources().getDisplayMetrics().density;

        Painted(Context context) {
            super(context);
            paint.setColor(Color.BLACK);
            paint.setTextSize(18 * dp);
        }

        @Override
        protected void onMeasure(int width, int height) {
            setMeasuredDimension(MeasureSpec.getSize(width),
                    Math.round((ROWS + 1) * 48 * dp));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawColor(Color.WHITE);
            for (int i = 1; i <= ROWS; i++) {
                canvas.drawText("Rechnung " + (100 + i) + " bezahlt", 24 * dp,
                        i * 48 * dp, paint);
            }
        }
    }
}
