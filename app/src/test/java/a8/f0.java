package a8;

import android.graphics.drawable.ColorDrawable;
import ga.l;

/** ULE glass drawable contract from the newer Seedling SDK. */
public final class f0 extends ColorDrawable {
    private l c = new l(1159f, 307f);

    public void d(float width, float height, float x, float y) {
        c = new l(width, height);
    }
}
