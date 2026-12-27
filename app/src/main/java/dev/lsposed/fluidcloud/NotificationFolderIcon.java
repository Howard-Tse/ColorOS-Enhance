package dev.lsposed.fluidcloud;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import dev.howard.colorosenhance.notifications.FolderIconPainter;
import dev.howard.colorosenhance.notifications.NotificationFolders.Folder;

@android.annotation.SuppressLint("ViewConstructor")
final class NotificationFolderIcon extends View {
    private final FolderIconPainter painter;
    private final float size;

    NotificationFolderIcon(Context context) {
        super(context);
        painter = new FolderIconPainter(context, NativeNotificationCollectionEntry.primaryText(context));
        size = getResources().getDisplayMetrics().density * 21.6f;
    }

    void bind(Folder folder) {
        painter.bind(getContext(),folder);
        invalidate();
    }

    @Override public void setSelected(boolean selected) {
        if (selected==isSelected()) return;
        super.setSelected(selected);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        painter.draw(canvas,getWidth(),getHeight(),size,isSelected());
    }
}
