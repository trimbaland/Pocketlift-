package app.pocketlift.motion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;

/** Exercise pictures with set progress drawn as a segmented bar and a tick when finished. */
final class Icons {
    private Icons() {}

    static final int TEAL = 0xFF74F4B7;
    static final int NAVY = 0xFF0C1D28;

    private static Bitmap photo(Context context, String key) {
        int id = context.getResources().getIdentifier("ex_" + key, "drawable", context.getPackageName());
        return id == 0 ? null : BitmapFactory.decodeResource(context.getResources(), id);
    }

    static Bitmap draw(Context context, String key, int size, int done, int total, boolean current, boolean round) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float edge = size * 0.04f;
        float radius = round ? size / 2f : size * 0.22f;
        RectF box = new RectF(edge, edge, size - edge, size - edge);
        Path clip = new Path();
        clip.addRoundRect(box, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawColor(0xFF173446);
        Bitmap photo = photo(context, key);
        if (photo != null) canvas.drawBitmap(photo, new Rect(0, 0, photo.getWidth(), photo.getHeight()), box, paint);
        boolean finished = total > 0 && done >= total;
        if (finished) canvas.drawColor(0xB3067451);
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (finished) {
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(size * 0.08f);
            Path tick = new Path();
            tick.moveTo(size * 0.32f, size * 0.52f);
            tick.lineTo(size * 0.45f, size * 0.65f);
            tick.lineTo(size * 0.69f, size * 0.37f);
            canvas.drawPath(tick, paint);
        } else if (done > 0 && !round) {
            paint.setStrokeWidth(size * 0.07f);
            float left = size * 0.16f, width = size * 0.68f / total, y = size * 0.86f;
            for (int i = 0; i < total; i++) {
                paint.setColor(i < done ? TEAL : 0xCC0C1D28);
                canvas.drawLine(left + i * width + size * 0.04f, y, left + (i + 1) * width - size * 0.04f, y, paint);
            }
        }
        if (current) {
            paint.setColor(TEAL);
            paint.setStrokeWidth(size * 0.05f);
            canvas.drawRoundRect(box, radius, radius, paint);
        }
        return out;
    }
}
