package dev.howard.colorosenhance.dock;

import dev.howard.colorosenhance.SettingsCatalog;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Shared wire units for the two settings surfaces, backup and the launcher. */
public enum DockOption {
    PRESET("外观预设","预设","iOS 27","iOS 27 通透","iOS 27 浓厚","使用原厂 Dock"),
    PROFILE("外观预设","参考屏宽","iOS 27 等边距","390 pt","393 pt","402 pt","430 pt","440 pt","按逻辑屏宽匹配"),
    FREE("底板布局","自由调整布局",true),
    CONCENTRIC("底板布局","圆角跟随屏幕",true),
    WIDTH_MODE("底板布局","宽度模式","iOS 27","跟随图标数量","按屏宽比例","按左右边距"),
    WIDTH("底板布局","宽度比例",92,10,120,"%"),
    SIDE("底板布局","左右边距",150,0,1400,"dp"),
    HEIGHT_CUSTOM("底板布局","自定义底板高度",false),
    HEIGHT("底板布局","高度",1033,200,2400,"dp"),
    BOTTOM_CUSTOM("底板布局","自定义底部留白",false),
    BOTTOM("底板布局","底部留白",150,0,2400,"dp"),
    X("底板布局","水平偏移",0,-1500,1500,"dp"),
    Y("底板布局","垂直偏移",0,-2400,1600,"dp"),
    SHAPE("底板布局","圆角类型","连续圆角","普通圆角","胶囊"),
    RADIUS_CUSTOM("底板布局","自定义圆角",false),
    RADIUS("底板布局","圆角半径",390,0,1200,"dp"),
    ICON_LAYOUT("图标与间距","图标布局","iOS 27 居中","保留原厂位置","左对齐","右对齐"),
    SIZE("图标与间距","图标大小",100,20,200,"%"),
    GAP_CUSTOM("图标与间距","自定义图标间距",false),
    GAP("图标与间距","图标间距",146,-300,1200,"dp"),
    PAD_CUSTOM("图标与间距","自定义水平内边距",false),
    PAD("图标与间距","水平内边距",143,0,1200,"dp"),
    ICON_Y("图标与间距","图标上下偏移",0,-1200,1200,"dp"),
    LABEL("图标与间距","图标名称","隐藏","跟随系统","显示"),
    ICON_SHADOW("图标与间距","图标阴影强度",0,0,100,"%"),
    ICON_CLIP("图标与间距","限制图标圆角",false),
    ICON_RADIUS("图标与间距","图标圆角半径",150,0,500,"dp"),

    RENDER("液态玻璃","渲染模式","液态玻璃（实验版）","原生模糊","轻量"),
    LIVE("液态玻璃","动态壁纸实时折射",true),
    COMPOSITOR("液态玻璃","系统合成实时折射",true),
    INDEPENDENT("液态玻璃","独立采样动态壁纸",false),
    SAMPLE_RATE("液态玻璃","独立采样帧率上限","自适应","30 FPS","60 FPS","90 FPS","120 FPS"),
    SAMPLE_SCALE("液态玻璃","独立采样分辨率","原尺寸的 25%","原尺寸的 50%"),
    LENS("液态玻璃","折射模型","曲面透镜","经典边缘"),
    // Retain retired transition keys for existing settings backups.
    FOLLOW_WALL("液态玻璃","跟随应用转场壁纸",true),
    WALL_CONTAINER("液态玻璃","优先采样壁纸容器",true),
    QUICK_SAMPLE("液态玻璃","转场低延迟采样",true),
    PHASED_LENS("液态玻璃","转场抑制双影",true),
    BEND_START("液态玻璃","开始恢复折射",45,0,90,"%"),
    ADAPTIVE("液态玻璃","自适应光影",true),
    MIRROR_GAIN("液态玻璃","壁纸缩放跟随强度",100,0,150,"%"),
    TRANSFER("液态玻璃","转场透出系统背景",95,0,100,"%"),
    CONTAINER_MS("液态玻璃","容器折射回稳过渡",180,0,1500,"ms"),
    SETTLE_MS("液态玻璃","壁纸回稳过渡",650,0,1500,"ms"),
    LENS_FILL("液态玻璃","透镜主体混合",100,0,100,"%"),
    MAGNIFY("液态玻璃","中心放大",25,0,150,"%",10),
    CURVE_DEPTH("液态玻璃","曲面陡峭程度",65,0,100,"%"),
    OUTER_BEND("液态玻璃","外沿回弯",65,0,100,"%"),
    MAX_BEND("液态玻璃","最大折射位移",400,0,400,"dp"),
    BODY_SCATTER("液态玻璃","主体散射",6,0,100,"%"),
    EDGE_SCATTER("液态玻璃","边缘散射",3,0,100,"%"),
    HOLD("液态玻璃","静止时保留折射",true),
    LOCAL_SAMPLE("液态玻璃","尝试仅取 Dock 区域",false),
    LIVE_CENTER("液态玻璃","中心纹理混合",0,0,100,"%"),
    LIVE_FADE("液态玻璃","折射恢复时长",260,0,800,"ms"),
    DENSITY("液态玻璃","玻璃浓度",50,0,100,"%"),
    BLUR("液态玻璃","背景模糊强度",28,0,100,"%"),
    SATURATION("液态玻璃","饱和度",115,0,200,"%"),
    BRIGHT("液态玻璃","亮度",100,50,150,"%"),
    REFRACT("液态玻璃","边缘折射强度",96,0,100,"%"),
    BAND("液态玻璃","折射区域宽度",145,0,400,"dp"),
    IOR("液态玻璃","折射率",150,100,200,"",100),
    THICKNESS("液态玻璃","玻璃厚度",240,0,500,"dp"),
    DISPERSION("液态玻璃","边缘色散",4,0,100,"%"),
    RESPONSE("边缘与阴影","明暗适应强度",75,0,100,"%"),
    REFLECTION("边缘与阴影","环境反射",22,0,100,"%"),
    ENV_RADIUS("边缘与阴影","环境取色距离",100,10,300,"dp"),
    CAUSTIC("边缘与阴影","边缘聚光",28,0,100,"%"),
    CREST("边缘与阴影","上下沿亮线",42,0,100,"%"),
    SOFT_REFLECTION("边缘与阴影","内侧柔光",35,0,100,"%"),
    SIDE_SHADE("边缘与阴影","两侧暗线",65,0,100,"%"),
    LIGHT_ANGLE("边缘与阴影","入射光方向",239,0,359,"°"),
    DETAIL_GUARD("边缘与阴影","复杂纹理柔化",35,0,100,"%"),
    LIGHT("边缘与阴影","高光强度",52,0,100,"%"),
    FRESNEL("边缘与阴影","菲涅耳反光",48,0,100,"%"),
    LINE("边缘与阴影","边线宽度",8,0,50,"dp"),
    STROKE("边缘与阴影","描边不透明度",0,0,100,"%"),
    INNER("边缘与阴影","内阴影强度",13,0,100,"%"),
    SHADOW("边缘与阴影","外阴影强度",9,0,100,"%"),
    SPREAD("边缘与阴影","阴影扩散",80,0,300,"dp"),
    SHADOW_Y("边缘与阴影","阴影垂直偏移",30,-200,200,"dp"),
    THEME("颜色与外观","外观","跟随系统","跟随壁纸","始终浅色","始终深色"),
    LIGHT_ALPHA("颜色与外观","浅色底板不透明度",5,0,100,"%"),
    DARK_ALPHA("颜色与外观","深色底板不透明度",7,0,100,"%"),
    WALL_TINT("颜色与外观","壁纸混色比例",0,0,100,"%"),

    LOCK("锁屏退场","锁屏效果","跟随系统","淡出","下沉","缩小"),
    LOCK_MS("锁屏退场","退场时长",240,0,1000,"ms"),
    LOCK_Y("锁屏退场","下沉距离",55,0,200,"%"),
    LOCK_SCALE("锁屏退场","结束缩放",90,50,100,"%"),
    UNLOCK("解锁入场","解锁效果","iOS 27","跟随系统","上滑","缩放","淡入"),
    GESTURE("解锁入场","跟随原生解锁进度",true),
    UNLOCK_MS("解锁入场","入场时长",520,0,1500,"ms"),
    DELAY("解锁入场","入场延迟",0,0,500,"ms"),
    TRAVEL("解锁入场","起始位移",100,0,200,"%"),
    SCALE("解锁入场","起始缩放",100,50,150,"%"),
    SCALE_ONLY("解锁入场","缩放入场起始比例",85,50,150,"%"),
    ALPHA("解锁入场","起始不透明度",0,0,100,"%"),
    SYNC("解锁入场","图标和底板同步",true),
    GLASS_FADE("解锁入场","玻璃模糊渐变",true),
    LIGHT_FADE("解锁入场","高光渐变",true),
    MASS("弹簧与曲线","弹簧质量",50,1,200,"",10),
    STIFFNESS("弹簧与曲线","刚度",600,50,3000,""),
    DAMPING("弹簧与曲线","阻尼",700,10,1500,""),
    BOUNCE("弹簧与曲线","额外回弹强度",0,0,100,"%"),
    CURVE("弹簧与曲线","过渡曲线","弹簧","减速","平滑","线性"),
    LAUNCH("桌面转场","打开应用时底板淡出",true),
    RETURN("桌面转场","返回桌面时底板淡入",true),
    RESIZE("桌面转场","增减图标时平滑伸缩",true),
    EDIT_ANIM("桌面转场","编辑桌面时平滑过渡",true),
    ANIM_MS("桌面转场","过渡时长",280,0,1000,"ms"),
    RECENTS_IN("最近任务转场","进入最近任务时长",200,0,1000,"ms"),
    RECENTS_OUT("最近任务转场","返回桌面时长",340,0,1000,"ms"),
    RECENTS_Y("最近任务转场","下沉距离",28,0,100,"%"),
    RECENTS_SCALE("最近任务转场","退场缩放",94,70,100,"%"),
    HOME("底板显示范围","桌面",true),
    INNER_LAND("底板显示范围","内屏横屏",true),
    LAND("底板显示范围",DockDevice.CURRENT==DockDevice.FOLD?"外屏横屏":"横屏",DockDevice.CURRENT==DockDevice.TABLET),
    RECENTS("底板显示范围","最近任务中保留 Dock",false),
    FOLDER("底板显示范围","打开文件夹",true),
    EDIT("底板显示范围","编辑桌面",true),
    DRAWER("底板显示范围","应用抽屉",false),
    EMPTY("底板显示范围","没有图标时显示",false),
    HIDE_SEARCH("桌面元素","隐藏底部搜索框",false),
    HIDE_DOTS("桌面元素","隐藏分页指示器",false);

    public static final String GROUP = "dock";
    public final String key = "dock_" + name().toLowerCase(Locale.ROOT);
    public final String section, title, unit;
    public final int initial, min, max, divisor;
    public final boolean flag;
    public final List<String> choices;
    private static final Map<String,DockOption> INDEX = Arrays.stream(values()).collect(
            java.util.stream.Collectors.toUnmodifiableMap(option -> option.key, option -> option));

    DockOption(String section, String title, boolean value) {
        this(section,title,value ? 1 : 0,0,1,"",1,true,List.of());
    }
    DockOption(String section, String title, String... labels) {
        this(section,title,0,0,labels.length-1,"",1,false,List.of(labels));
    }
    DockOption(String section, String title, int value, int min, int max, String unit) {
        this(section,title,value,min,max,unit,unit.equals("dp") ? 10 : 1);
    }
    DockOption(String section, String title, int value, int min, int max, String unit, int divisor) {
        this(section,title,value,min,max,unit,divisor,false,List.of());
    }
    DockOption(String section, String title, int value, int min, int max, String unit,
               int divisor, boolean flag, List<String> choices) {
        this.section=section; this.title=title; this.initial=value; this.min=min; this.max=max;
        this.unit=unit; this.divisor=divisor; this.flag=flag; this.choices=choices;
    }
    public static DockOption find(String key) { return INDEX.get(key); }

    // Keep dependent values next to their switches on the main page.
    public String commonSection() {
        return switch (this) {
            case PRESET, RENDER -> "外观与渲染";
            case WIDTH_MODE, WIDTH, SIDE, Y, SIZE, GAP_CUSTOM, GAP -> "布局与图标";
            case DENSITY, BLUR, REFRACT, LIGHT -> "玻璃质感";
            default -> null;
        };
    }

    public boolean retired() {
        return switch (this) {
            case FOLLOW_WALL, QUICK_SAMPLE, PHASED_LENS, BEND_START, MIRROR_GAIN, TRANSFER, CONTAINER_MS, SETTLE_MS -> true;
            default -> false;
        };
    }

    public int read(Map<String,?> values) {
        Object value = values.get(key);
        if (flag) return value instanceof Boolean b ? b ? 1 : 0 : initial;
        return value instanceof Integer i && i >= min && i <= max ? i : initial;
    }

    public boolean available() {
        return !retired() && (this!=INNER_LAND || DockDevice.CURRENT==DockDevice.FOLD);
    }

    public boolean visible(Map<String,?> v) {
        if (!available()) return false;
        return switch (this) {
            case WIDTH -> WIDTH_MODE.read(v)==2;
            case SIDE -> WIDTH_MODE.read(v)==3;
            case HEIGHT -> HEIGHT_CUSTOM.read(v)!=0;
            case BOTTOM -> BOTTOM_CUSTOM.read(v)!=0;
            case RADIUS_CUSTOM -> SHAPE.read(v)!=2;
            case CONCENTRIC -> PROFILE.read(v)==0 && RADIUS_CUSTOM.read(v)==0 && SHAPE.read(v)!=2;
            case RADIUS -> SHAPE.read(v)!=2 && RADIUS_CUSTOM.read(v)!=0;
            case ICON_RADIUS -> ICON_CLIP.read(v)!=0;
            case GAP -> GAP_CUSTOM.read(v)!=0 && ICON_LAYOUT.read(v)!=1;
            case PAD -> PAD_CUSTOM.read(v)!=0 && PAD_CUSTOM.visible(v);
            case GAP_CUSTOM -> ICON_LAYOUT.read(v)!=1;
            case PAD_CUSTOM -> ICON_LAYOUT.read(v)!=1 &&
                    (WIDTH_MODE.read(v)==1 || ICON_LAYOUT.read(v)!=0 || GAP_CUSTOM.read(v)==0);
            case SATURATION, BRIGHT, REFRACT, BAND, LIGHT, INNER, LIVE, FRESNEL,
                    IOR, THICKNESS, DISPERSION -> RENDER.read(v)==0;
            case COMPOSITOR -> android.os.Build.VERSION.SDK_INT>=37 && LENS_FILL.visible(v);
            case INDEPENDENT, HOLD, LOCAL_SAMPLE, LIVE_FADE -> RENDER.read(v)==0 && LIVE.read(v)!=0 &&
                    !(COMPOSITOR.visible(v) && COMPOSITOR.read(v)!=0);
            case LENS -> RENDER.read(v)==0;
            case LIVE_CENTER -> LENS.visible(v) && LENS.read(v)==1 && LIVE.read(v)!=0;
            case LENS_FILL -> LENS.visible(v) && LENS.read(v)==0 && LIVE.read(v)!=0;
            case WALL_CONTAINER -> INDEPENDENT.visible(v) && INDEPENDENT.read(v)!=0;
            case MAGNIFY, CURVE_DEPTH, OUTER_BEND, MAX_BEND, BODY_SCATTER, EDGE_SCATTER, ADAPTIVE ->
                    LENS.visible(v) && LENS.read(v)==0;
            case RESPONSE, REFLECTION, ENV_RADIUS, CAUSTIC, CREST, SOFT_REFLECTION, SIDE_SHADE, LIGHT_ANGLE, DETAIL_GUARD ->
                    ADAPTIVE.visible(v) && ADAPTIVE.read(v)!=0;
            case SAMPLE_RATE, SAMPLE_SCALE -> INDEPENDENT.visible(v) && INDEPENDENT.read(v)!=0;
            case RECENTS_IN, RECENTS_OUT, RECENTS_Y, RECENTS_SCALE -> RECENTS.read(v)==0;
            case BLUR -> RENDER.read(v)!=2;
            case LOCK_MS -> LOCK.read(v)>0;
            case LOCK_Y -> LOCK.read(v)==2;
            case LOCK_SCALE -> LOCK.read(v)==3;
            case UNLOCK_MS, DELAY -> UNLOCK.read(v)!=1 && GESTURE.read(v)==0;
            case TRAVEL -> UNLOCK.read(v)==0 || UNLOCK.read(v)==2;
            case SCALE -> UNLOCK.read(v)==0;
            case SCALE_ONLY -> UNLOCK.read(v)==3;
            case GESTURE, ALPHA, GLASS_FADE, LIGHT_FADE -> UNLOCK.read(v)!=1;
            case SYNC -> UNLOCK.read(v)!=1 || LOCK.read(v)!=0;
            case MASS, STIFFNESS, DAMPING -> CURVE.read(v)==0;
            default -> true;
        };
    }
    private String help() {
        return switch (this) {
            case PRESET -> "切回原厂时保留微调，可在「设置备份与恢复」中单独导出、导入。";
            case PROFILE -> "等边距按屏宽确定左右和底部留白。隐藏名称时，自动高度会适应较小的图标。也可指定固件尺寸或按逻辑屏宽匹配。";
            case FREE -> "按屏幕底边定位，允许超出原厂栏。手动尺寸和间距可使图标重叠或超出屏幕。关闭后限制在原厂区域内。";
            case CONCENTRIC -> "读取屏幕下方圆角，按边距向内收。等边距时效果最佳。系统未提供圆角时采用参考截图的曲线。";
            case BOTTOM -> "自由调整时从屏幕底边计算。垂直偏移会再叠加到这个位置。";
            case SIZE -> "100% 跟随系统 Dock 图标大小。其他比例以系统尺寸为基准，只影响 Dock。预览按参考尺寸示意。";
            case GAP_CUSTOM -> "关闭后自动排布。默认等边距布局会根据屏宽确定四枚居中图标的中心距。";
            case GAP -> "图标边缘之间的距离。固定宽度且居中时，指定间距后两侧留白自动计算。";
            case PAD -> "居中时按左右内边距分布图标。左对齐或右对齐时从对应一侧起排。";
            case RADIUS -> "实际圆角不超过底板短边的一半。";
            case RENDER -> "液态玻璃可折射壁纸。原生模糊仅柔化背景，轻量只绘制底色、描边和外阴影。";
            case LIVE -> "竖屏和已开启横屏的平板桌面使用当前背景折射。壁纸不可用时保留系统背景。";
            case COMPOSITOR -> "在桌面图标下直接折射系统合成的画面，打开与退出应用时保持折射。关闭或接口不可用时沿用兼容采样。";
            case HOLD -> "壁纸暂停时沿用当前有效帧。离开桌面就释放。";
            case INDEPENDENT -> "实验功能。仅在已解锁的竖屏或平板横屏桌面读取 Dock 附近的动态壁纸，不修改桌面共享频率。系统不支持时自动回退，可能增加耗电。";
            case SAMPLE_RATE -> "自适应从 60 FPS 起步，负载较低时最高请求 120 FPS。静止时降频。实际画面受屏幕刷新率和壁纸更新速度限制。";
            case SAMPLE_SCALE -> "按宽高分别缩放。50% 的边缘细节更清晰，每次处理的像素数是 25% 的四倍。";
            case LENS -> "曲面透镜用同一帧壁纸处理中心和边缘。经典边缘保留旧版折射曲线和独立的中心混合值。";
            case WALL_CONTAINER -> "优先从系统壁纸容器读取已缩放的画面，只取 Dock 附近。不可用时回退到原有采样方式。关闭可直接使用旧版窗口采样。";
            case ADAPTIVE -> "根据壁纸局部亮度、色彩和纹理调整明暗边界。可在「边缘与阴影」微调。";
            case RESPONSE -> "浅色背景减少亮边，深色背景保留反光。调到 0 时关闭上下沿亮线和两侧暗线的增强。";
            case REFLECTION -> "让附近的壁纸颜色映入玻璃边缘，受高光强度影响。";
            case ENV_RADIUS -> "沿曲面法线和切线在同一张壁纸纹理中取色。";
            case CAUSTIC -> "靠近轮廓时集中光线，受折射率与高光强度影响。";
            case CREST -> "增强上下沿最细的亮线，随环境色和高光强度变化，在圆角处渐隐。";
            case SOFT_REFLECTION -> "在亮线内侧铺开柔和的反光，随环境色变化。下沿略宽，两侧渐隐。";
            case SIDE_SHADE -> "压暗左右两端的窄边，受内阴影强度影响，在圆角处渐隐。";
            case LIGHT_ANGLE -> "向右为 0°，向下为 90°，向左为 180°，向上为 270°。";
            case DETAIL_GUARD -> "在纹理密集处增强主体柔化。背景模糊或主体散射为 0 时不叠加。";
            case LENS_FILL -> "100% 使用当前壁纸纹理覆盖整个透镜。降低可让系统合成背景从中心透出。";
            case MAGNIFY -> "以底板中心为基准放大壁纸，不改变图标大小。设为 0 可单独观察边缘折射。";
            case CURVE_DEPTH -> "调节边缘曲面斜率，数值越高，弯折越集中在外沿。";
            case OUTER_BEND -> "增强外沿回弯，下沿会更早过渡到原曲线。保留中段和最大位移，设为 0 恢复原曲线。";
            case MAX_BEND -> "限制折射强度为 100% 时最外侧光线的偏移。实际位移还取决于折射率、厚度和强度。";
            case BODY_SCATTER -> "柔化中心纹理。主体与边缘散射均受背景模糊强度影响。";
            case EDGE_SCATTER -> "单独柔化曲面边缘。较低的值能保留弯曲的壁纸线条。";
            case LOCAL_SAMPLE -> "使用原厂接口或独立采样回退时，尝试仅请求底部壁纸。区域不可用时回退到常规请求。";
            case LIVE_CENTER -> "设为 0 时中心直接透出系统合成的实时背景，只有边缘使用壁纸纹理。调高可让亮度和饱和度同时影响中心。";
            case LIVE_FADE -> "桌面稳定并收到新画面后，逐渐恢复折射。设为 0 时立即显示。";
            case IOR -> "折射率为 1 时关闭边缘折射。中心放大可以单独调整。";
            case THICKNESS -> "调大可增强边缘折射。曲面透镜达到最大位移后，会继续加深内侧折射。折射范围由区域宽度决定。";
            case DISPERSION -> "让折射边缘的红蓝光轻微分离，中心保持清晰。";
            case FRESNEL -> "调节靠近轮廓时增强的反光，受高光强度影响。";
            case REFRACT -> "调整玻璃边缘的画面偏移。收到壁纸画面时，亮度、饱和度和折射才会作用于背景。";
            case BLUR -> "调节背景柔化程度。液态玻璃设为 0 时仍可折射，系统提供的壁纸画面可能已有少量模糊。";
            case RECENTS -> "默认让图标和底板一起退场。开启后保留系统桌面原有的显示行为。";
            case RECENTS_IN -> "图标和底板同步淡出、缩小并下沉。进入和返回时长均可设为 0，关闭对应动画。";
            case ICON_LAYOUT -> "保留原应用、文件夹与角标。原厂位置模式只调整底板，图标可单独调节大小和上下偏移。";
            case GESTURE -> "沿用桌面提供的解锁位移进度。关闭后可单独调节时长和延迟。";
            case LOCK -> "仅在系统仍绘制桌面时生效，不延迟熄屏。";
            case HOME -> "仅改变桌面原本可见时的底板，不强制显示被系统隐藏的 Dock。";
            case INNER_LAND -> "展开内屏时，底部横向 Dock 沿用竖屏玻璃设置。合上后按外屏设置显示。";
            case LAND -> DockDevice.CURRENT==DockDevice.FOLD ? "沿用外屏原有横屏设置，侧边栏保持系统样式。" :
                    "平板默认开启，底部横向 Dock 沿用竖屏玻璃设置。手机默认关闭，侧边栏保持系统样式。";
            case Y -> "正值向下，负值向上。自由调整时允许移出屏幕。";
            case LABEL -> "仅适用于桌面已提供文字图层的图标。";
            default -> null;
        };
    }
    public static List<SettingsCatalog.Item> items() {
        return Arrays.stream(values()).map(o -> new SettingsCatalog.Item(
                o.commonSection() == null ? o.section : o.commonSection(),o.key,o.title,o.help(),
                o.flag && o.initial!=0,o.flag ? null : o.key,o.initial,o.min,o.max,1,o.divisor,o.unit,null,null)).toList();
    }
    public int tab() {
        if (commonSection()!=null) return 0;
        return switch (section) {
            case "液态玻璃","边缘与阴影","颜色与外观" -> 1;
            case "锁屏退场","解锁入场","弹簧与曲线","桌面转场","最近任务转场" -> 2;
            case "底板显示范围","桌面元素" -> 3;
            default -> 0;
        };
    }
}
