package dev.howard.colorosenhance.controlcenter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static dev.howard.colorosenhance.controlcenter.FreeTileSnapshot.*;

/** Both orientations share one revision, pending-write marker and backup entry.
 * A missing secondary profile inherits portrait. An explicitly empty one means stock positions. */
public final class FreeTileProfiles {
    private static final String WIDE="wide/";
    static final String BREAK="@split", HIDDEN="hidden_";
    private static final Pattern MASK=Pattern.compile("([0-9a-f]{1,16})=(11|21|22|41|42|1)");
    private FreeTileProfiles() {}

    static boolean extended(Map<String,?> all) {
        for (String key:all.keySet()) if (key!=null &&
                (key.equals(BREAK) || key.startsWith(WIDE) || key.startsWith(HIDDEN))) return true;
        return false;
    }

    static Map<String,Integer> select(Map<String,?> all,boolean independent) {
        boolean secondary=independent && all.containsKey(WIDE+BREAK);
        var profile=new HashMap<String,Integer>();
        all.forEach((k,v)->{
            if (v instanceof Integer n && k.startsWith(WIDE)==secondary)
                profile.put(secondary?k.substring(WIDE.length()):k,n);
        });
        return Map.copyOf(profile);
    }

    static Map<String,Integer> replace(Map<String,?> all,boolean independent,Map<String,Integer> profile) {
        var next=new HashMap<String,Integer>();
        all.forEach((k,v)->{
            if (v instanceof Integer n && k.startsWith(WIDE)!=independent) next.put(k,n);
        });
        if (independent) {
            next.put(WIDE+BREAK,0);
            profile.forEach((k,v)->next.put(WIDE+k,v));
        } else next.putAll(profile);
        return Map.copyOf(next);
    }

    public enum Action {
        COPY("从竖屏复制布局","用当前竖屏排列覆盖横屏独立布局。切换到独立布局时生效。"),
        PORTRAIT("重置竖屏布局","竖屏和跟随竖屏的横屏将恢复系统排列。保留横屏独立布局。"),
        LANDSCAPE("重置横屏独立布局","仅重置横屏独立布局，保留竖屏排列。"),
        ALL(RESET_TITLE,"将竖屏和横屏独立布局都对齐到原厂，重新显示隐藏的磁贴。"+RESET_MESSAGE);
        public final String title,message;
        Action(String title,String message) { this.title=title; this.message=message; }

        public String apply(String current) {
            if (this==ALL) return initialized(current)?FreeTileSnapshot.encode(replace(Map.of(),true,Map.of())):EMPTY;
            var all=decodeOrEmpty(current);
            if (all==null) return null;
            return FreeTileSnapshot.encode(replace(all,this!=PORTRAIT,this==COPY?select(all,false):Map.of()));
        }
    }

    private static Map<String,Integer> decodeOrEmpty(String current) {
        return FreeTileSnapshot.decode(current==null?EMPTY:current);
    }

    public static boolean initialized(String current) {
        var all=decodeOrEmpty(current);
        return all!=null && all.containsKey(WIDE+BREAK);
    }

    public static List<Action> actions(String current) {
        return initialized(current)?List.of(Action.COPY,Action.PORTRAIT,Action.LANDSCAPE,Action.ALL):List.of(Action.ALL);
    }

    // v4|split:visibility:legacy[;split:visibility:legacy]. Inner records retain all v1-v3 checks.
    static String encode(Map<String,?> all) {
        for (var entry:all.entrySet())
            if (entry.getKey()==null || !(entry.getValue() instanceof Integer)
                    || entry.getKey().startsWith(WIDE) && !all.containsKey(WIDE+BREAK)) return null;
        String primary=pack(select(all,false));
        if (primary==null) return null;
        if (!all.containsKey(WIDE+BREAK)) return "v4|"+primary;
        String other=pack(select(all,true));
        return other==null?null:"v4|"+primary+";"+other;
    }

    private static String pack(Map<String,Integer> profile) {
        var data=new HashMap<>(profile);
        int split=data.getOrDefault(BREAK,0);
        data.remove(BREAK);
        var hidden=new TreeMap<String,Integer>();
        data.entrySet().removeIf(entry->{
            if (!entry.getKey().startsWith(HIDDEN)) return false;
            hidden.put(entry.getKey().substring(HIDDEN.length()),entry.getValue());
            return true;
        });
        String text=encodeSingle(data);
        if (text==null) return null;
        var mask=new java.util.StringJoiner(",");
        hidden.forEach((id,span)->mask.add(id+"="+span));
        String result=split+":"+mask+":"+text;
        return unpack(result)==null?null:result;
    }

    static Map<String,Integer> decode(String text) {
        if (text.length()>80000) return null;
        var parts=text.substring(3).split(";",-1);
        if (parts.length>2) return null;
        var primary=unpack(parts[0]);
        if (primary==null || parts.length==1) return primary;
        var secondary=unpack(parts[1]);
        return secondary==null?null:replace(primary,true,secondary);
    }

    private static Map<String,Integer> unpack(String part) {
        var fields=part.split(":",3);
        if (fields.length!=3 || !fields[0].matches("0|[1-9][0-9]{0,2}")) return null;
        int split=Integer.parseInt(fields[0]);
        if (split>=FreeTileLayout.MAX_ROWS) return null;
        var body=decodeSingle(fields[2]);
        if (body==null) return null;
        var result=new HashMap<>(body);
        if (split!=0) result.put(BREAK,split);
        if (!fields[1].isEmpty()) {
            int count=0;
            for (String value:fields[1].split(",",-1)) {
                var match=MASK.matcher(value);
                if (!match.matches() || ++count>576) return null;
                String id=match.group(1);
                if (body.containsKey(id) || body.containsKey(SLOT+id)
                        || result.put(HIDDEN+id,Integer.parseInt(match.group(2)))!=null) return null;
            }
        }
        return Map.copyOf(result);
    }
}
