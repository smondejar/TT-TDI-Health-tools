package uk.ttdiag;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.service.media.MediaBrowserService;

import java.util.ArrayList;
import java.util.List;

/**
 * What Android Auto sees: a "media" app showing a grid whose pictures are the
 * readings. It never plays music; only a regeneration alert (see Alert) turns
 * other sound down for a moment.
 */
public final class DiagService extends MediaBrowserService implements Reader.Listener {
    // two tabs under the root
    private static final String ROOT = "root", READINGS = "readings", ENGINE = "engine";
    private static final int SIZE = 256;
    private static final String[] TITLES = { "DPF · Ash", "EGR · Intake", "Soot · Regen", "EGR valves" };
    private MediaSession session;
    private String shown = "", shownEngine = "";
    private boolean asked, refused;     // recording is started once per visit

    @Override
    public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "TTDiagnostics");
        session.setCallback(new MediaSession.Callback() { });
        session.setPlaybackState(new PlaybackState.Builder()
                .setState(PlaybackState.STATE_NONE, 0, 0).build());
        setSessionToken(session.getSessionToken());
    }

    @Override
    public void onDestroy() {
        Reader.get().remove(this);
        session.release();
        super.onDestroy();
    }

    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        // Android Auto, and the phone itself, only: the readings are not for other apps.
        if (!"com.google.android.projection.gearhead".equals(clientPackageName)
                && !getPackageName().equals(clientPackageName)) {
            return null;
        }
        Bundle style = new Bundle();
        style.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        style.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 2);    // 2 = grid
        return new BrowserRoot(ROOT, style);
    }

    @Override
    public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        Reader.get().add(this, this);       // polling starts when the screen is shown
        if (!asked) {
            asked = true;
            refused = !RecordService.start(this);
        }
        List<MediaBrowser.MediaItem> items = new ArrayList<>();
        if (ROOT.equals(parentId)) {
            items.add(tab(READINGS, "Filter and EGR"));
            items.add(tab(ENGINE, "Engine"));
            result.sendResult(items);
            return;
        }
        if (ENGINE.equals(parentId)) {
            boolean live = "Live".equals(Reader.get().status());
            for (Tiles.Tile t : Reader.get().engine()) {
                Tiles.Tile shownTile = live ? t : new Tiles.Tile(t.label, "--", "", "", Tiles.MUTE);
                items.add(item("engine-" + t.label, t.label, picture(shownTile, null, true)));
            }
            result.sendResult(items);
            return;
        }
        List<Tiles.Tile> tiles = Tiles.of(Reader.get().rows(), Store.overview(this));
        // Old numbers are never shown as if they were live.
        if (!"Live".equals(Reader.get().status()) || tiles.isEmpty()) {
            items.add(item("status", Reader.get().status(),
                    picture(new Tiles.Tile("", "...", "", "", Tiles.MUTE), null)));
        } else {
            // Android Auto fixes the tile size and only one row of four fits,
            // so each tile carries two readings, one above the other.
            for (int i = 0; i < TITLES.length; i++) {
                items.add(item("tile" + i, TITLES[i], picture(tiles.get(i), tiles.get(i + TITLES.length))));
            }
            // warnings take a tile's place, so that nothing moves off screen
            if (RecordService.regenerating()) {
                items.set(0, item("regen", "REGEN (possible)",
                        picture(new Tiles.Tile("", "REGEN", "", "keep driving", Tiles.AMBER), null)));
            }
            if (refused && !RecordService.running()) {
                items.set(1, item("norecord", "Open on phone",
                        picture(new Tiles.Tile("", "!", "", "not recording", Tiles.AMBER), null)));
            }
        }
        result.sendResult(items);
    }

    private MediaBrowser.MediaItem tab(String id, String title) {
        MediaDescription d = new MediaDescription.Builder()
                .setMediaId(id)
                .setTitle(title)
                .setIconUri(android.net.Uri.parse("android.resource://" + getPackageName() + "/drawable/icon"))
                .build();
        return new MediaBrowser.MediaItem(d, MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    private static MediaBrowser.MediaItem item(String id, String title, Bitmap picture) {
        MediaDescription d = new MediaDescription.Builder()
                .setMediaId(id)
                .setTitle(title)
                .setIconBitmap(picture)
                .build();
        return new MediaBrowser.MediaItem(d, MediaBrowser.MediaItem.FLAG_PLAYABLE);
    }

    /** One reading filling the square, or two sharing it. */
    private Bitmap picture(Tiles.Tile top, Tiles.Tile bottom) {
        return picture(top, bottom, false);
    }

    private Bitmap picture(Tiles.Tile top, Tiles.Tile bottom, boolean withUnit) {
        Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bitmap);
        c.drawColor(Look.tile(this));
        if (bottom == null) {
            text(c, top.value, withUnit ? 128 : 144, 104, top.colour, true);
            if (withUnit) text(c, top.unit, 168, 36, Tiles.MUTE, false);
            text(c, top.note, 214, 32, Tiles.MUTE, false);
        } else {
            half(c, top, 0);
            half(c, bottom, SIZE / 2f);
            Paint line = new Paint();
            line.setColor(0xFF3A4757);
            c.drawRect(24, SIZE / 2f - 1, SIZE - 24, SIZE / 2f + 1, line);
        }
        return bitmap;
    }

    /** Name, value with its unit, and a note, in half the square. */
    private static void half(Canvas c, Tiles.Tile t, float y) {
        text(c, t.label, y + 28, 24, Tiles.MUTE, false);
        String value = t.unit.isEmpty() || "--".equals(t.value) ? t.value : t.value + " " + t.unit;
        text(c, value, y + 87, 60, t.colour, true);
        text(c, t.note, y + 116, 22, Tiles.MUTE, false);
    }

    /** Centred, shrunk if it would not fit the tile. */
    private static void text(Canvas c, String s, float baseline, float size, int colour, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, bold ? Typeface.BOLD : Typeface.NORMAL));
        p.setTextSize(size);
        float width = p.measureText(s);
        if (width > SIZE - 24) p.setTextSize(size * (SIZE - 24) / width);
        c.drawText(s, SIZE / 2f, baseline, p);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        Reader.get().remove(this);
        shown = shownEngine = "";
        asked = false;
        return super.onUnbind(intent);
    }

    @Override
    public void changed() {
        // Redraw only when something on screen differs, to limit flicker.
        String now = Look.chosen(this) + Reader.get().status() + RecordService.regenerating() + Tiles.of(Reader.get().rows(), Store.overview(this));
        if (!now.equals(shown)) {
            shown = now;
            notifyChildrenChanged(READINGS);
        }
        StringBuilder engine = new StringBuilder(Look.chosen(this) + Reader.get().status());
        for (Tiles.Tile t : Reader.get().engine()) engine.append(t);
        if (!engine.toString().equals(shownEngine)) {
            shownEngine = engine.toString();
            notifyChildrenChanged(ENGINE);
        }
    }
}
