package dev.howard.colorosenhance.notifications;

import android.content.Context;
import dev.howard.colorosenhance.LocalizedText;
import dev.howard.colorosenhance.R;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Ordered, exclusive destinations. Only user configuration is persisted. */
public record NotificationFolders(boolean rail, List<Folder> folders, Rule keep, Sidebar sidebar) {
    public record Placement(int x, int y) {
        public static final int MAX_X = 120, MAX_Y = 320;
        public static final Placement ZERO = new Placement(0,0);
        public Placement {
            if (x < -MAX_X || x > MAX_X || y < -MAX_Y || y > MAX_Y)
                throw new IllegalArgumentException("Sidebar placement");
        }
        private JSONObject json() throws JSONException { return new JSONObject().put("x",x).put("y",y); }
        private static Placement read(JSONObject object,String key) throws JSONException {
            if (!object.has(key)) return ZERO;
            var value=object.getJSONObject(key);
            if (!(value.get("x") instanceof Integer x) || !(value.get("y") instanceof Integer y))
                throw new JSONException("Invalid sidebar placement");
            return new Placement(x,y);
        }
    }
    public enum Style { CLASSIC, LIQUID }
    public record Sidebar(boolean protectBack, boolean live, boolean edge, int widthDp, boolean pull,
                          Placement portrait, Placement landscape, Style style, int portraitRows) {
        public static final int MIN_WIDTH = 12, MAX_WIDTH = 48;
        public static final int MIN_ROWS = 3, MAX_ROWS = MAX_FOLDERS+1, DEFAULT_ROWS = 7;
        public static final Sidebar DEFAULT = new Sidebar(true,false,false,24,false);
        public Sidebar(boolean protectBack, boolean live, boolean edge, int widthDp, boolean pull) {
            this(protectBack,live,edge,widthDp,pull,Placement.ZERO,Placement.ZERO);
        }
        public Sidebar(boolean protectBack,boolean live,boolean edge,int widthDp,boolean pull,
                       Placement portrait,Placement landscape) {
            this(protectBack,live,edge,widthDp,pull,portrait,landscape,Style.CLASSIC,DEFAULT_ROWS);
        }
        public boolean liquid() { return style==Style.LIQUID; }
        public Sidebar {
            if (style==null) throw new IllegalArgumentException("Missing sidebar style");
            if (portraitRows<MIN_ROWS || portraitRows>MAX_ROWS) throw new IllegalArgumentException("Sidebar height");
            if (portrait==null || landscape==null) throw new IllegalArgumentException("Missing sidebar placement");
            if (widthDp<MIN_WIDTH || widthDp>MAX_WIDTH) throw new IllegalArgumentException("Sidebar width");
        }
        private JSONObject json() throws JSONException {
            return new JSONObject().put("protectBack",protectBack).put("live",live)
                    .put("edge",edge).put("widthDp",widthDp).put("pull",pull)
                    .put("style",style.name()).put("portraitRows",portraitRows)
                    .put("portrait",portrait.json()).put("landscape",landscape.json());
        }
        private static Sidebar read(JSONObject data) throws JSONException {
            if (!data.has("sidebar")) return DEFAULT;
            JSONObject o=data.getJSONObject("sidebar");
            if (!(o.get("protectBack") instanceof Boolean protect) || !(o.get("live") instanceof Boolean live)
                    || !(o.get("edge") instanceof Boolean edge) || !(o.get("widthDp") instanceof Integer width)
                    || !(o.get("pull") instanceof Boolean pull)) throw new JSONException("Invalid sidebar");
            Object rows=o.has("portraitRows") ? o.get("portraitRows") : DEFAULT_ROWS;
            if (!(rows instanceof Integer limit)) throw new JSONException("Invalid sidebar height");
            return new Sidebar(protect,live,edge,width,pull,Placement.read(o,"portrait"),Placement.read(o,"landscape"),
                    o.has("style") ? Style.valueOf(o.getString("style")) : Style.CLASSIC,limit);
        }
    }
    public NotificationFolders(boolean rail,List<Folder> folders,Rule keep) {
        this(rail,folders,keep,Sidebar.DEFAULT);
    }
    public static final String KEY = "notification_folders";
    public static final String CLOUD = "converted";
    public static final String TITLE = "已转为流体云";
    public static final int MAX_FOLDERS = 32, MAX_DEPTH = 4, MAX_RULES = 256;
    private static final int MAX_CONFIG = 49152, MAX_ARTWORK = 96 * 1024;
    public static final int MAX_LENGTH = MAX_CONFIG + MAX_ARTWORK;
    public enum Summary { ICONS, APPS, COUNT, APP_COUNT }
    public enum Field {
        ALL, ANY, ALWAYS, APP, INSTANCE, CHANNEL, TITLE, TEXT, SUBTEXT, CATEGORY, SILENT, ONGOING,
        PROGRESS, ACTIONS, CONVERTED, CLONE, DAY, TIME
    }
    public enum Op { EQUALS, CONTAINS, STARTS, ENDS, PRESENT }
    public enum Match { YES, NO, UNKNOWN }
    public record Rule(Field field, Op op, boolean negative, List<String> values, List<Rule> children) {
        public Rule {
            values = List.copyOf(values);
            children = List.copyOf(children);
        }
        public boolean group() { return field == Field.ALL || field == Field.ANY; }
        public boolean flag() {
            return switch (field) {
                case SILENT, ONGOING, PROGRESS, ACTIONS, CONVERTED, CLONE, ALWAYS -> true;
                default -> false;
            };
        }
        public Match evaluate(Facts facts) {
            if (group() && children.isEmpty()) return Match.NO;
            Match m = test(facts);
            if (!negative || m == Match.UNKNOWN) return m;
            return m == Match.YES ? Match.NO : Match.YES;
        }
        private Match test(Facts facts) {
            if (group()) {
                boolean all = field == Field.ALL;
                boolean unknown = false;
                for (Rule child : children) {
                    Match result = child.evaluate(facts);
                    if (result == (all ? Match.NO : Match.YES)) return result;
                    unknown |= result == Match.UNKNOWN;
                }
                return unknown ? Match.UNKNOWN : all ? Match.YES : Match.NO;
            }
            if (field == Field.ALWAYS) return Match.YES;
            String actual = facts.value(field);
            if (actual == null) return Match.UNKNOWN;
            if (flag()) return "true".equals(actual) ? Match.YES : Match.NO;
            if (op == Op.PRESENT) return actual.isBlank() ? Match.NO : Match.YES;
            for (String expected : values) {
                if (field == Field.TIME) {
                    int from = minutes(expected.substring(0,5)), to = minutes(expected.substring(6));
                    int now = minutes(actual);
                    if (from <= to ? now >= from && now < to : now >= from || now < to) return Match.YES;
                } else if (field == Field.CHANNEL && !expected.contains("/")) {
                    if (actual.substring(actual.indexOf('/')+1).equals(expected)) return Match.YES;
                } else if (switch (op) {
                    case EQUALS -> actual.equals(expected);
                    case CONTAINS -> actual.contains(expected);
                    case STARTS -> actual.startsWith(expected);
                    case ENDS -> actual.endsWith(expected);
                    case PRESENT -> false;
                }) return Match.YES;
            }
            return Match.NO;
        }
        private static int minutes(String text) {
            return Integer.parseInt(text.substring(0,2)) * 60 + Integer.parseInt(text.substring(3,5));
        }
        private JSONObject json() throws JSONException {
            var nodes = new JSONArray();
            for (Rule child : children) nodes.put(child.json());
            return new JSONObject().put("field",field.name()).put("op",op.name()).put("not",negative)
                    .put("values",new JSONArray(values)).put("children",nodes);
        }
        private static Rule read(JSONObject o, int depth, int[] count) throws JSONException {
            if (depth > MAX_DEPTH || ++count[0] > MAX_RULES) throw new IllegalArgumentException();
            var field = Field.valueOf(o.getString("field"));
            var op = Op.valueOf(o.getString("op"));
            var values = new ArrayList<String>();
            var nodes = new ArrayList<Rule>();
            var array = o.getJSONArray("values");
            for (int i=0; i<array.length(); i++) {
                if (!(array.get(i) instanceof String v) || v.isBlank() || v.length()>256)
                    throw new IllegalArgumentException();
                if (field == Field.DAY && !v.matches("[1-7]")) throw new IllegalArgumentException();
                if (field == Field.TIME && !v.matches("([01][0-9]|2[0-3]):[0-5][0-9]-([01][0-9]|2[0-3]):[0-5][0-9]"))
                    throw new IllegalArgumentException();
                values.add(v);
            }
            var children = o.getJSONArray("children");
            for (int i=0; i<children.length(); i++) nodes.add(read(children.getJSONObject(i),depth+1,count));
            if (!(o.get("not") instanceof Boolean neg)) throw new IllegalArgumentException();
            Rule rule = new Rule(field,op,neg,values,nodes);
            boolean text = field == Field.TITLE || field == Field.TEXT || field == Field.SUBTEXT;
            if (!text && op != Op.EQUALS || !rule.group() && !nodes.isEmpty()
                    || rule.group() && depth > 0 && nodes.isEmpty()
                    || values.isEmpty() != (rule.group() || rule.flag() || op == Op.PRESENT))
                throw new IllegalArgumentException();
            return rule;
        }
    }
    public interface Facts { String value(Field field); }
    public record Folder(String id, String name, String glyph, boolean enabled, Summary summary, Rule rule,
                         boolean includeNonClearable, FolderIcon icon, boolean showWhenEmpty) {
        public Folder(String id, String name, String glyph, boolean enabled, Summary summary, Rule rule,
                      boolean includeNonClearable, FolderIcon icon) {
            this(id,name,glyph,enabled,summary,rule,includeNonClearable,icon,false);
        }
        public Folder(String id, String name, String glyph, boolean enabled, Summary summary, Rule rule,
                      boolean includeNonClearable) {
            this(id,name,glyph,enabled,summary,rule,includeNonClearable,null);
        }
        public Folder(String id, String name, String glyph, boolean enabled, Summary summary, Rule rule) {
            this(id,name,glyph,enabled,summary,rule,false);
        }
        public String displayName(Context context) {
            if (builtin() && TITLE.equals(name))
                return LocalizedText.fromModule(context, R.string.navigation_text_converted_to_fluid_cloud, TITLE);
            return id.startsWith("preview.") ? NotificationFolderSamples.displayName(context, this) : name;
        }
        public String displayGlyph(Context context) {
            return switch (id) {
                case NotificationFolderSamples.WORK -> LocalizedText.fromModule(context, R.string.sample_work_icon, glyph);
                case NotificationFolderSamples.DELIVERY -> LocalizedText.fromModule(context, R.string.sample_delivery_icon, glyph);
                default -> glyph;
            };
        }
        public FolderIcon displayIcon() {
            if (icon != null) return icon;
            if (builtin() && ("☁".equals(glyph) || glyph.isBlank())) return FolderIcon.Symbol.CLOUD;
            if (NotificationFolderSamples.WORK.equals(id)) return FolderIcon.Symbol.WORK;
            if (NotificationFolderSamples.DELIVERY.equals(id)) return FolderIcon.Symbol.PACKAGE;
            return null;
        }
        public boolean builtin() { return CLOUD.equals(id); }
    }
    public static final Rule NONE = new Rule(Field.ALL, Op.EQUALS,false,List.of(),List.of());
    public static final Folder BUILTIN = new Folder(CLOUD,TITLE,"☁",true,Summary.APPS,NONE);
    public static final NotificationFolders DEFAULT = new NotificationFolders(false,List.of(BUILTIN),NONE);

    public NotificationFolders { folders = List.copyOf(folders); }
    public Folder get(String id) {
        for (Folder folder : folders) if (folder.id.equals(id)) return folder;
        return null;
    }
    public boolean custom() { return folders.stream().anyMatch(f -> f.enabled && !f.builtin()); }
    public boolean keepsEmptyFolders() {
        return rail && folders.stream().anyMatch(f -> f.enabled && f.showWhenEmpty);
    }
    /** A visible destination can exist without enabling notification conversion. */
    public boolean standalone() { return custom() || keepsEmptyFolders(); }
    public String hint(Context context) {
        Folder cloud = get(CLOUD);
        if (!cloud.enabled) return LocalizedText.fromModule(context, R.string.folder_disabled,
                "「%1$s」已停用。将尝试其他收纳夹，未匹配时留在通知中心。", cloud.displayName(context));
        if (keep.equals(NONE) && folders.stream().filter(Folder::enabled).findFirst().orElseThrow().builtin())
            return LocalizedText.fromModule(context, R.string.folder_converted,
                    "转换成功后，原通知进入「%1$s」。", cloud.displayName(context));
        return LocalizedText.fromModule(context, R.string.folder_priority,
                "按收纳顺序分配，优先保留指定通知。排在内置夹前面的规则可先接收。");
    }
    public String route(Facts facts, boolean converted, NotificationCloudRules.Original original) {
        return route(facts,converted,original,true);
    }
    public String route(Facts facts, boolean converted, NotificationCloudRules.Original original, boolean clearable) {
        if (converted && original != NotificationCloudRules.Original.COLLECT) return null;
        if (keep.evaluate(facts) == Match.YES) return null;
        for (Folder folder : folders) {
            if (!folder.enabled || !converted && !clearable && !folder.includeNonClearable) continue;
            if (folder.builtin() ? converted : folder.rule.evaluate(facts) == Match.YES)
                return folder.id;
        }
        return null;
    }
    public String encode() {
        try {
            var list = new JSONArray();
            for (Folder f : folders) {
                var row = new JSONObject().put("id",f.id).put("name",f.name)
                        .put("glyph",f.glyph).put("enabled",f.enabled).put("summary",f.summary.name())
                        .put("includeNonClearable",f.includeNonClearable).put("rule",f.rule.json());
                FolderIcon.write(row, f.icon);
                if (f.showWhenEmpty) row.put("showWhenEmpty",true);
                list.put(row);
            }
            return new JSONObject().put("version",1).put("rail",rail).put("folders",list)
                    .put("keep",keep.json()).put("sidebar",sidebar.json()).toString();
        } catch (JSONException invalid) { throw new IllegalArgumentException(invalid); }
    }
    public boolean fits(int encodedLength) {
        int artwork = 0;
        for (Folder folder : folders)
            if (folder.icon instanceof FolderIcon.Picture p) artwork += p.image().encoded().length();
        return artwork <= MAX_ARTWORK && encodedLength - artwork <= MAX_CONFIG;
    }
    public static NotificationFolders from(Map<String,?> values) {
        Object raw = values.get(KEY);
        if (raw == null) return DEFAULT;
        var parsed = raw instanceof String text ? parse(text) : null;
        return parsed == null ? new NotificationFolders(false,List.of(
                new Folder(CLOUD,TITLE,"☁",false,Summary.APPS,NONE)),NONE) : parsed;
    }
    public static NotificationFolders parse(String text) {
        if (text == null || text.length() > MAX_LENGTH) return null;
        try {
            // Reject deeply nested untrusted backups before the recursive platform parser.
            int depth=0;
            boolean quoted=false, escaped=false;
            for (int i=0;i<text.length();i++) {
                char c=text.charAt(i);
                if (escaped) { escaped=false; continue; }
                if (c=='\\' && quoted) { escaped=true; continue; }
                if (c=='"') quoted=!quoted;
                if (quoted) continue;
                if (c=='{' || c=='[') { if (++depth>20) return null; }
                if (c=='}' || c==']') depth--;
            }
            JSONObject o = new JSONObject(text);
            if (o.getInt("version") != 1 || !(o.get("rail") instanceof Boolean rail)) return null;
            JSONArray array = o.getJSONArray("folders");
            if (array.length() > MAX_FOLDERS) return null;
            Set<String> ids = new HashSet<>();
            List<Folder> list = new ArrayList<>();
            int[] count={0};
            for (int i=0;i<array.length();i++) {
                JSONObject row = array.getJSONObject(i);
                String id=row.getString("id"), name=row.getString("name"), glyph=row.getString("glyph");
                if (!id.matches("[a-zA-Z0-9_-]{1,48}") || !ids.add(id) || name.isBlank() || name.length()>40
                        || glyph.length()>8 || !(row.get("enabled") instanceof Boolean enabled)) return null;
                Rule rule = Rule.read(row.getJSONObject("rule"),0,count);
                if (row.has("includeNonClearable") && !(row.get("includeNonClearable") instanceof Boolean)) return null;
                boolean include = row.optBoolean("includeNonClearable",false);
                if (row.has("showWhenEmpty") && !(row.get("showWhenEmpty") instanceof Boolean)) return null;
                if (id.equals(CLOUD) && (!NONE.equals(rule) || include)) return null;
                list.add(new Folder(id,name,glyph,enabled,Summary.valueOf(row.getString("summary")),rule,include,
                        FolderIcon.read(row),row.optBoolean("showWhenEmpty",false)));
            }
            if (!ids.contains(CLOUD)) return null;
            var config = new NotificationFolders(rail,list,Rule.read(o.getJSONObject("keep"),0,count),Sidebar.read(o));
            return config.fits(text.length()) ? config : null;
        } catch (JSONException | RuntimeException invalid) { return null; }
    }
}
