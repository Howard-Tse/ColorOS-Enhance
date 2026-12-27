package dev.howard.colorosenhance;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import dev.howard.colorosenhance.controlcenter.*;
import dev.howard.colorosenhance.icons.IconImport;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TileIconBackupTest {
    @Test public void backupKeepsBothArtworkAndRulesWithoutInventory() throws Exception {
        var bitmap=Bitmap.createBitmap(24,24,Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        var output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG,100,output);
        String image = "@" + IconImport.read(new ByteArrayInputStream(output.toByteArray()),false).encoded();
        var style = new TileStyles.Style(image,"Bluetooth","original","ios",100,true);
        var choices = TileStyles.EMPTY.edit(new TileStyles.Key("custom(app.test/.Toggle)",0),style);
        var snapshot = Map.of("control_center",Map.of(TileStyles.KEY,choices.encode(),TileStyles.ENABLED,true,
                TileInventory.LIST,"private.service"));
        String file = SettingsBackup.encode(snapshot,Set.of("control_center"),List.of());
        assertFalse(file.contains("private.service"));
        var plan = SettingsBackup.decode(file);
        assertTrue(plan.issues().toString(),plan.issues().isEmpty());
        assertEquals(choices,TileStyles.from(plan.groups().get("control_center")));
        var face = TileArtwork.load("",image).face("test",style,false,true);
        var icon = face.drawable(null);
        icon.setTint(Color.GREEN);
        icon.setBounds(0,0,24,24);
        bitmap.eraseColor(0);
        icon.draw(new Canvas(bitmap));
        assertEquals(Color.RED,bitmap.getPixel(12,12));
    }

    @Test public void allGlyphsHaveDrawableEndpointsAndCloneableState() throws Exception {
        Path apk = Files.createTempFile(Path.of("build"),"tile-art",".zip");
        try {
            try (var zip=new ZipOutputStream(Files.newOutputStream(apk))) {
                for (TileGlyph glyph : TileGlyph.values()) {
                    String path = "assets/tiles/"+glyph.name()+".png";
                    zip.putNextEntry(new ZipEntry(path));
                    Files.copy(Path.of("src/main",path),zip);
                    zip.closeEntry();
                }
            }
            var image=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
            var canvas=new Canvas(image);
            int[] pixels=new int[96*96];
            for (var glyph : TileGlyph.values()) {
                var art=TileArtwork.load(apk.toString(),glyph.name());
                for (boolean on : new boolean[]{true,false}) {
                    var icon=art.face("test",TileStyles.Style.preset(glyph),on,false)
                            .drawable(null).getConstantState().newDrawable();
                    image.eraseColor(0);
                    icon.setBounds(0,0,96,96);
                    icon.setTintList(android.content.res.ColorStateList.valueOf(Color.GREEN));
                    icon.draw(canvas);
                    image.getPixels(pixels,0,96,0,0,96,96);
                    assertTrue(glyph.name(),Arrays.stream(pixels).filter(p -> Color.green(p)>150 && Color.alpha(p)>80
                            && Color.red(p)<30).count()>30);
                }
            }
        } finally { Files.deleteIfExists(apk); }
    }
}
