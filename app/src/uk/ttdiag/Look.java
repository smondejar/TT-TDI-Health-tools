package uk.ttdiag;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * The chosen background. All colours are dark so that the light text stays
 * readable. A photo goes behind the phone screens only: Android Auto draws the
 * car screen's own background, so there only the tile colour follows.
 */
final class Look {
    static final String[] NAMES = { "Navy", "Black", "Graphite", "Dark red", "Dark green" };
    private static final int[] BACK = { 0xFF0F141A, 0xFF000000, 0xFF1C1C1E, 0xFF1C0A0C, 0xFF08170F };
    private static final int[] TILE = { 0xFF1A222C, 0xFF16181B, 0xFF2C2C2E, 0xFF331418, 0xFF12291C };
    private static final int PHOTO_MAX = 1600;

    private Look() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("look", Context.MODE_PRIVATE);
    }

    static int chosen(Context c) {
        return Math.max(0, Math.min(NAMES.length - 1, prefs(c).getInt("colour", 0)));
    }

    /** Picking a colour removes the photo. */
    static void choose(Context c, int colour) {
        prefs(c).edit().putInt("colour", colour).apply();
        file(c).delete();
    }

    static int back(Context c) {
        return BACK[chosen(c)];
    }

    static int tile(Context c) {
        return TILE[chosen(c)];
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "background.jpg");
    }

    /** The photo, or null if none was chosen. */
    static Bitmap photo(Context c) {
        return file(c).exists() ? BitmapFactory.decodeFile(file(c).getPath()) : null;
    }

    /** Keeps a smaller copy, so the original may be moved or deleted. */
    static void setPhoto(Context c, Uri uri) throws IOException {
        Bitmap picture = ImageDecoder.decodeBitmap(
                ImageDecoder.createSource(c.getContentResolver(), uri), (decoder, info, source) -> {
                    int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    decoder.setTargetSampleSize(Math.max(1, longest / PHOTO_MAX));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
        try (OutputStream out = new FileOutputStream(file(c))) {
            picture.compress(Bitmap.CompressFormat.JPEG, 85, out);
        }
    }
}
