package dev.howard.colorosenhance.icons;

import android.graphics.*;
import android.util.Xml;
import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGParseException;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;

/** A self-contained static SVG. Keep the source in settings and replay vector commands at the target scale. */
final class SvgIcon {
    static final String PREFIX = "svg:";
    private static final Set<String> TAGS = Set.of("svg","g","defs","title","desc","path","rect","circle",
            "ellipse","line","polyline","polygon","linearGradient","radialGradient","stop","clipPath","style");
    private SvgIcon() {}

    private static String source(String encoded) {
        byte[] bytes = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
        String xml = new String(bytes, StandardCharsets.UTF_8);
        if (xml.startsWith("\ufeff")) xml = xml.substring(1);
        if (xml.indexOf('\ufffd') >= 0 || xml.indexOf('\0') >= 0 || xml.contains("<!DOCTYPE")
                || xml.contains("<!ENTITY") || xml.contains("<?xml-stylesheet"))
            throw new IllegalArgumentException("Unsupported SVG document");
        return xml;
    }

    // Validate restored preferences too. No scripts, resolvers, embedded images,
    // recursive use trees, remote fonts, animation or external stylesheets.
    static void validate(String encoded) {
        String xml = source(encoded);
        try {
            var parser = Xml.newPullParser();
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
            parser.setInput(new StringReader(xml));
            int count = 0, clipDepth = 0;
            boolean shape = false, style = false;
            for (int token; (token = parser.next()) != XmlPullParser.END_DOCUMENT;) {
                if (token == XmlPullParser.START_TAG) {
                    String name = parser.getName();
                    if (++count > 512 || parser.getDepth() > 24 || !TAGS.contains(name)
                            || (parser.getDepth() == 1) != "svg".equals(name))
                        throw new IllegalArgumentException("Unsupported SVG element");
                    if (name.equals("clipPath")) clipDepth++;
                    style = name.equals("style");
                    if (name.equals("path") || name.equals("rect") || name.equals("circle") || name.equals("ellipse")
                            || name.equals("polygon") || name.equals("polyline") || name.equals("line")) shape = true;
                    for (int i=0; i<parser.getAttributeCount(); i++) {
                        String key = parser.getAttributeName(i).toLowerCase(Locale.ROOT);
                        String value = parser.getAttributeValue(i).toLowerCase(Locale.ROOT);
                        if (key.startsWith("on") || key.equals("href") || key.equals("src") || key.equals("base")
                                || value.contains("@import") || value.contains("url(")
                                && (clipDepth != 0 || value.replaceAll("url\\(#[a-z0-9_.:-]+\\)", "").contains("url(")))
                            throw new IllegalArgumentException("External SVG reference");
                    }
                } else if (token == XmlPullParser.END_TAG) {
                    if ("clipPath".equals(parser.getName())) clipDepth--;
                    style = false;
                } else if (style && token == XmlPullParser.TEXT) {
                    String css = parser.getText().toLowerCase(Locale.ROOT);
                    if (css.contains("@") || css.contains("url") || css.contains("\\") || css.length() > 4096)
                        throw new IllegalArgumentException("Unsupported SVG style");
                }
            }
            if (!shape) throw new IllegalArgumentException("Empty SVG");
        } catch (XmlPullParserException | IOException e) {
            throw new IllegalArgumentException("Invalid SVG", e);
        }
    }

    static IconArtwork.Mark compile(IconStyles.Image image) {
        try {
            SVG svg = SVG.getFromString(source(image.encoded()));
            RectF view = svg.getDocumentViewBox();
            float ratio = svg.getDocumentAspectRatio();
            if (view == null) {
                float w = svg.getDocumentWidth(), h = svg.getDocumentHeight();
                if (!(w > 0 && h > 0)) throw new IllegalArgumentException("Missing SVG viewport");
                svg.setDocumentViewBox(0, 0, w, h);
                ratio = w/h;
            } else if (view.isEmpty()) throw new IllegalArgumentException("Empty SVG viewport");
            if (!Float.isFinite(ratio) || ratio < .02f || ratio > 50)
                throw new IllegalArgumentException("Invalid SVG aspect");
            svg.setDocumentWidth("100%");
            svg.setDocumentHeight("100%");
            int width = Math.round(1024 * Math.min(ratio, 1));
            int height = Math.round(1024 / Math.max(ratio, 1));
            Picture picture = svg.renderToPicture(width, height);
            return new IconArtwork.Mark(Math.min(3, ratio), 12, new Vector(picture, image.tint()));
        } catch (SVGParseException error) {
            throw new IllegalArgumentException("Invalid SVG", error);
        }
    }

    private static final class Vector implements IconArtwork.Layer {
        private final Picture picture;
        private final boolean tint;
        private final Paint layer = new Paint();
        private int last;
        Vector(Picture picture, boolean tint) { this.picture = picture; this.tint = tint; }
        @Override public void draw(Canvas c, RectF box, int color) {
            if (box.isEmpty() || Color.alpha(color) == 0) return;
            if (tint && last != color) {
                last = color;
                layer.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            }
            if (!tint) layer.setAlpha(Color.alpha(color));
            float scale = Math.min(box.width()/picture.getWidth(), box.height()/picture.getHeight());
            int save = tint || layer.getAlpha() != 255 ? c.saveLayer(box, layer) : c.save();
            try {
                c.clipRect(box);
                c.translate(box.centerX() - picture.getWidth()*scale/2, box.centerY() - picture.getHeight()*scale/2);
                c.scale(scale, scale);
                c.drawPicture(picture);
            } finally { c.restoreToCount(save); }
        }
    }
}
