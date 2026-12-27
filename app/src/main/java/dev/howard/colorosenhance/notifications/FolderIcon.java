package dev.howard.colorosenhance.notifications;

import androidx.annotation.StringRes;
import dev.howard.colorosenhance.R;
import dev.howard.colorosenhance.icons.IconStyles;
import org.json.JSONException;
import org.json.JSONObject;

/** Optional artwork. The legacy glyph remains the fallback for older modules. */
public sealed interface FolderIcon {
    enum Symbol implements FolderIcon {
        WORK(R.string.folder_icon_work,
                "M6 7H18Q21 7 21 10V17Q21 20 18 20H6Q3 20 3 17V10Q3 7 6 7ZM8.5 7L9 4H15L15.5 7M3 12Q12 15 21 12M12 13.5V15.5"),
        PACKAGE(R.string.folder_icon_package,
                "M12 2.5L21 7V17L12 21.5L3 17V7ZM3 7L12 11.5L21 7M12 11.5V21M7.5 4.75L16.5 9.25"),
        CHAT(R.string.folder_icon_chat,
                "M7 4H17Q21 4 21 8V14Q21 18 17 18H11L6 21V18Q3 18 3 14V8Q3 4 7 4ZM8 10H16M8 13.5H13"),
        MAIL(R.string.folder_icon_mail,
                "M6 5H18Q21 5 21 8V16Q21 19 18 19H6Q3 19 3 16V8Q3 5 6 5ZM3.5 7L10.5 12.4Q12 13.5 13.5 12.4L20.5 7"),
        CALENDAR(R.string.folder_icon_calendar,
                "M6 5H18Q21 5 21 8V17Q21 20 18 20H6Q3 20 3 17V8Q3 5 6 5ZM3 10H21M8 3V7M16 3V7M8 15H10"),
        BELL(R.string.folder_icon_bell,
                "M5.5 10A6.5 6.5 0 0 1 18.5 10Q18.5 13 20.5 16Q21 17.5 19 17.5H5Q3 17.5 3.5 16Q5.5 13 5.5 10ZM10 20Q12 22.5 14 20"),
        SHOP(R.string.folder_icon_shop,
                "M5 8H19L20.5 18Q21 21 18 21H6Q3 21 3.5 18ZM8.5 10V7A3.5 3.5 0 0 1 15.5 7V10"),
        WALLET(R.string.folder_icon_wallet,
                "M19 8V6Q19 3 16 3L6 5Q3 5.5 3 9V17Q3 20 6 20H18Q21 20 21 17V10Q21 8 18 8H4M21 12H16A2 2 0 0 0 16 16H21"),
        TRAVEL(R.string.folder_icon_travel,
                "M3 11L10 9L10.5 5Q12 0 13.5 5L14 9L21 11V14L14 13V17L16 19V21L12 20L8 21V19L10 17V13L3 14Z"),
        MAP(R.string.folder_icon_map,
                "M12 21Q4.5 14 4.5 10A7.5 7.5 0 1 1 19.5 10Q19.5 14 12 21ZM9.5 10A2.5 2.5 0 1 0 14.5 10A2.5 2.5 0 1 0 9.5 10Z"),
        MUSIC(R.string.folder_icon_music,
                "M9 17V6L20 3.5V15M9 10L20 7.5M9 17A3 2.6 0 1 1 3 17A3 2.6 0 1 1 9 17ZM20 15A3 2.6 0 1 1 14 15A3 2.6 0 1 1 20 15Z"),
        VIDEO(R.string.folder_icon_video,
                "M6 5H18Q21 5 21 8V16Q21 19 18 19H6Q3 19 3 16V8Q3 5 6 5ZM10 9L15 12L10 15Z"),
        GAME(R.string.folder_icon_game,
                "M8 6H16Q20 6 21.5 16Q22 21 18 18L15 15H9L6 18Q2 21 2.5 16Q4 6 8 6ZM6 10.5H10M8 8.5V12.5M15 11.5H15.2M17.5 9.5H17.7"),
        BOOK(R.string.folder_icon_book,
                "M12 6Q8 3 3 5V19Q8 17 12 20Q16 17 21 19V5Q16 3 12 6V20"),
        NEWS(R.string.folder_icon_news,
                "M4 4H17V18Q17 20 19 20H6Q4 20 4 18ZM19 20Q21 20 21 18V8H17M8 8H13M8 12H13M8 16H11"),
        HEART(R.string.folder_icon_heart,
                "M12 20C9 17 3 13 3 8.8C3 3.5 9 2.2 12 7C15 2.2 21 3.5 21 8.8C21 13 15 17 12 20Z"),
        SHIELD(R.string.folder_icon_shield,
                "M12 3L20 6V11Q20 17 12 21Q4 17 4 11V6ZM8.5 11.5L11 14L16 9"),
        STAR(R.string.folder_icon_star,
                "M12 2.8L15 9L21.5 10L16.7 14.5L17.9 21L12 17.9L6.1 21L7.3 14.5L2.5 10L9 9Z"),
        CLOUD(R.string.folder_icon_cloud,
                "M7 18.5C1 18.5 0 10 6 9C8 1 19 3 18.5 10C24 11 23 18.5 17 18.5Z"),
        FOLDER(R.string.folder_icon_folder,
                "M3 7Q3 4 6 4H10L13 7H18Q21 7 21 10V17Q21 20 18 20H6Q3 20 3 17Z");

        @StringRes public final int title;
        final String path;

        Symbol(@StringRes int title, String path) {
            this.title = title;
            this.path = path;
        }
    }

    record Picture(IconStyles.Image image) implements FolderIcon {
        public static final int MAX_CHARS = 12 * 1024;

        public Picture {
            if (image.svg() || image.encoded().length() > MAX_CHARS)
                throw new IllegalArgumentException("Expected a folder PNG thumbnail");
        }
    }

    static void write(JSONObject row, FolderIcon icon) throws JSONException {
        if (icon instanceof Symbol symbol) row.put("icon", symbol.name());
        if (icon instanceof Picture picture) {
            row.put("icon", new JSONObject().put("png", picture.image().encoded()).put("tint", picture.image().tint()));
        }
    }

    static FolderIcon read(JSONObject row) throws JSONException {
        if (!row.has("icon")) return null;
        Object raw = row.get("icon");
        if (raw instanceof String name) return Symbol.valueOf(name);
        if (raw instanceof JSONObject obj && obj.get("png") instanceof String png && png.length() <= Picture.MAX_CHARS
                && png.startsWith("iVBORw0KGgo") && obj.get("tint") instanceof Boolean tint)
            return new Picture(new IconStyles.Image(png, tint));
        throw new JSONException("Invalid folder artwork");
    }
}
