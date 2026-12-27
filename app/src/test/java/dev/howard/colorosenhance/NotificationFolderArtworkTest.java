package dev.howard.colorosenhance;

import static dev.howard.colorosenhance.notifications.NotificationFolders.*;
import static org.junit.Assert.*;

import android.app.Application;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import dev.howard.colorosenhance.icons.IconImport;
import dev.howard.colorosenhance.icons.IconStyles;
import dev.howard.colorosenhance.notifications.FolderIcon;
import dev.howard.colorosenhance.notifications.FolderIconPainter;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NotificationFolderArtworkTest {
    private final Application context = RuntimeEnvironment.getApplication();
    private final FolderIconPainter painter = new FolderIconPainter(context, Color.CYAN);
    private final Bitmap frame = Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888);

    private Folder folder(String id, FolderIcon icon) {
        return new Folder(id,"Test","T",true,Summary.COUNT,NONE,false,icon);
    }

    private Rect draw(FolderIcon icon) {
        frame.eraseColor(0);
        painter.bind(context,folder("a",icon));
        painter.draw(new Canvas(frame),100,100,80,false);
        Rect bounds = new Rect();
        for (int y=0;y<100;y++) for (int x=0;x<100;x++)
            if (Color.alpha(frame.getPixel(x,y))>100) bounds.union(x,y,x+1,y+1);
        return bounds;
    }

    @Test public void eachSymbolHasCenteredInkAndALocalizedName() {
        var zh = new Configuration(context.getResources().getConfiguration());
        zh.setLocale(Locale.SIMPLIFIED_CHINESE);
        var en = new Configuration(zh);
        en.setLocale(Locale.ENGLISH);
        for (var symbol : FolderIcon.Symbol.values()) {
            Rect bounds = draw(symbol);
            assertTrue(symbol.name(),bounds.width()>36 && bounds.height()>30);
            assertEquals(symbol.name(),50,bounds.exactCenterX(),5f);
            assertEquals(symbol.name(),50,bounds.exactCenterY(),5f);
            assertNotEquals(context.createConfigurationContext(zh).getString(symbol.title),
                    context.createConfigurationContext(en).getString(symbol.title));
        }
    }

    private static IconStyles.Image png(int color) throws IOException {
        Bitmap src = Bitmap.createBitmap(192,96,Bitmap.Config.ARGB_8888);
        src.eraseColor(color);
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        assertTrue(src.compress(Bitmap.CompressFormat.PNG,100,stream));
        return IconImport.thumbnail(new ByteArrayInputStream(stream.toByteArray()),FolderIcon.Picture.MAX_CHARS);
    }

    @Test public void importsKeepAspectAndColorAndCanUseTheSystemTint() throws Exception {
        var image = png(Color.RED);
        Rect bounds = draw(new FolderIcon.Picture(image));
        assertEquals(80,bounds.width(),1);
        assertEquals(40,bounds.height(),1);
        assertEquals(Color.RED,frame.getPixel(50,50));
        draw(new FolderIcon.Picture(image.withTint(true)));
        assertEquals(Color.CYAN,frame.getPixel(50,50));
        draw(new FolderIcon.Picture(image));
        assertEquals(Color.RED,frame.getPixel(50,50));
        assertTrue(draw(FolderIcon.Symbol.WORK).height()>30);
        assertTrue(draw(null).height()>0);
    }

    @Test public void vectorSourceNeverReachesSystemUi() throws Exception {
        var svg = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 32 32'><circle cx='16' cy='16' r='14' fill='#ff0000'/></svg>";
        var image = IconImport.thumbnail(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)),FolderIcon.Picture.MAX_CHARS);
        assertFalse(image.svg());
        draw(new FolderIcon.Picture(image));
        assertEquals(Color.RED,frame.getPixel(50,50));
        assertEquals(0,frame.getPixel(11,11));
        assertThrows(IOException.class, () -> png(Color.TRANSPARENT));
        assertThrows(IOException.class, () -> IconImport.thumbnail(new ByteArrayInputStream(new byte[0]),1024));
    }

    @Test public void imagesAndSymbolsRoundTripThroughCloudBackupWithoutChangingOldData() throws Exception {
        var legacy = DEFAULT.encode();
        assertFalse(legacy.contains("\"icon\""));
        assertEquals(DEFAULT,parse(legacy));
        var picture = new FolderIcon.Picture(png(Color.RED).withTint(true));
        var data = new NotificationFolders(true,List.of(folder("custom",picture),folder("day",FolderIcon.Symbol.CALENDAR),
                BUILTIN),NONE);
        String encoded = data.encode();
        assertEquals(data,parse(encoded));
        assertTrue(SettingsCoordinator.validValue("cloud",KEY,encoded));
        var backup = SettingsBackup.encode(Map.of("cloud",Map.of(KEY,encoded)),Set.of("cloud"),List.of());
        var restored = SettingsBackup.decode(backup);
        assertTrue(restored.issues().toString(),restored.issues().isEmpty());
        assertEquals(data,from(restored.groups().get("cloud")));
        var raw = new JSONObject(encoded);
        var row = raw.getJSONArray("folders").getJSONObject(0);
        row.getJSONObject("icon").put("tint","true");
        assertNull(parse(raw.toString()));
        row.put("icon","NO_SUCH_SYMBOL");
        assertNull(parse(raw.toString()));
        row.put("icon",new JSONObject().put("png","content://not-a-thumbnail").put("tint",true));
        assertNull(parse(raw.toString()));
    }

    @Test public void imageBudgetIsIndependentOfRulesAndRejectsCorruptBackups() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888);
        var noise = new Random(12);
        for (int y=0;y<128;y++) for (int x=0;x<128;x++) bitmap.setPixel(x,y,noise.nextInt());
        var stream = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,stream));
        var icon = IconImport.thumbnail(new ByteArrayInputStream(stream.toByteArray()),FolderIcon.Picture.MAX_CHARS);
        assertTrue(icon.encoded().length()<=FolderIcon.Picture.MAX_CHARS);
        var folders = new java.util.ArrayList<Folder>();
        folders.add(BUILTIN);
        for(int i=0;i<31;i++) folders.add(folder("f"+i,new FolderIcon.Picture(icon)));
        var large = new NotificationFolders(true,folders,NONE);
        assertFalse(large.fits(large.encode().length()));
        assertNull(parse(large.encode()));
        assertNull(parse(DEFAULT.encode()+" ".repeat(49152)));
        byte[] bytes = Base64.getDecoder().decode(icon.encoded());
        bytes[bytes.length-1] ^= 1;
        var corrupt = new IconStyles.Image(Base64.getEncoder().encodeToString(bytes),false);
        var unsafe = new NotificationFolders(true,List.of(BUILTIN,folder("bad",new FolderIcon.Picture(corrupt))),NONE);
        var backup = SettingsBackup.encode(Map.of("cloud",Map.of(KEY,unsafe.encode())),Set.of("cloud"),List.of());
        var plan = SettingsBackup.decode(backup);
        assertFalse(plan.groups().getOrDefault("cloud",Map.of()).containsKey(KEY));
    }
}
