package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.widget.LinearLayout;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import dev.howard.colorosenhance.notifications.NotificationFolderSamples;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,qualifiers="560dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NotificationFolderIconTest {
    @Test public void everySlotPaintsVisibleCenteredContentAfterRebinding() {
        var app=RuntimeEnvironment.getApplication();
        var samples=NotificationFolderSamples.overlay(NotificationFolders.DEFAULT,NotificationFolderSamples.Mode.RAIL);
        var custom=new NotificationFolders.Folder("number","Number","18",true,NotificationFolders.Summary.COUNT,NotificationFolders.NONE);
        var destinations=new NotificationFolders.Folder[]{null,samples.get(NotificationFolderSamples.WORK),
                samples.get(NotificationFolderSamples.DELIVERY),NotificationFolders.BUILTIN,custom};
        var buttons=new LinearLayout(app);
        buttons.setOrientation(LinearLayout.VERTICAL);
        int width=189,row=161,total=row*destinations.length;
        var image=Bitmap.createBitmap(width,total,Bitmap.Config.ARGB_8888);
        for (var ignored:destinations) buttons.addView(new NotificationFolderIcon(app),new LinearLayout.LayoutParams(-1,row));
        for (int offset=0;offset<2;offset++) {
            for (int i=0;i<destinations.length;i++) {
                var button=(NotificationFolderIcon)buttons.getChildAt(i);
                button.bind(destinations[(i+offset)%destinations.length]);
                button.setSelected(i==1);
            }
            buttons.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(total,View.MeasureSpec.EXACTLY));
            buttons.layout(0,0,width,total);
            image.eraseColor(Color.TRANSPARENT);
            buttons.draw(new Canvas(image));
            for (int i=0;i<destinations.length;i++) {
                int visible=0;
                var bounds=new Rect();
                for (int y=0;y<row;y++) for (int x=0;x<width;x++) {
                    if (Color.alpha(image.getPixel(x,i*row+y))>100) {
                        visible++;
                        bounds.union(x,y,x+1,y+1);
                    }
                }
                assertTrue("empty slot "+i+" offset="+offset,visible>120);
                assertEquals(width*.5f,bounds.exactCenterX(),6f);
                assertEquals(row*.5f,bounds.exactCenterY(),12f);
            }
        }
    }
}
