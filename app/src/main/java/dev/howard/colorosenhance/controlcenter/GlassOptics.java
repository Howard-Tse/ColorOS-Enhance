package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

/** Each drawing thread owns its mutable shaders. The source is always the current native blur. */
final class GlassOptics {
    enum Shape { CIRCLE, PILL, CARD, MEDIA, SHEET, TRACK, MORPH, SLIDER_PILL }

    // xy = outward unit normal, z = normalized distance below the edge.
    private static final String CIRCLE="""
        float3 edgeAt(float2 xy) {
            float2 p=(xy-halfSize)/halfSize;
            float r=length(p);
            return float3(p/max(r,0.001),1.0-r);
        }
        """;
    private static final String PILL="""
        float3 edgeAt(float2 xy) {
            float2 p=xy-halfSize;
            float radius=min(halfSize.x,halfSize.y);
            float2 straight=halfSize-radius;
            p-=clamp(p,-straight,straight);
            p/=radius;
            float r=length(p);
            return float3(p/max(r,0.001),1.0-r);
        }
        """;
    private static final String CARD="""
        float3 edgeAt(float2 xy) {
            float2 p=xy-halfSize;
            float radius=halfSize.y*.569358;
            float2 q=abs(p)-halfSize+radius;
            float2 a=max(q,float2(0.0))/radius;
            float k=pow(max(.0000001,dot(a*a,a)),.33333333);
            float2 n=(a.x+a.y<.005)?(q.x>q.y?float2(1,0):float2(0,1)):normalize(a*a);
            float depth=radius*(1.0-k)-min(max(q.x,q.y),0.0);
            return float3(sign(p)*n,depth/(halfSize.y*.449275));
        }
        """;
    // The separate media panel uses CONIC rather than G2. Its blur is
    // independent of the moving media card underneath.
    private static final String SHEET="""
        uniform float unit;
        float3 edgeAt(float2 xy) {
            float2 p=xy-halfSize;
            float radius=min(1.640553*unit,min(halfSize.x,halfSize.y));
            float2 q=abs(p)-halfSize+radius;
            float2 a=max(q,float2(0.0))/max(1.0,radius);
            float2 grad=pow(a,float2(1.82));
            float k=pow(max(.0000001,dot(a,grad)),.35460993);
            float2 n=(a.x+a.y<.005)?(q.x>q.y?float2(1,0):float2(0,1)):normalize(grad);
            float depth=radius*(1.0-k)-min(max(q.x,q.y),0.0);
            return float3(sign(p)*n,depth/unit);
        }
        """;
    private static final String TRACK="uniform float unit;\n"+PILL.replace("1.0-r","(1.0-r)*radius/unit");
    // The native shared background remains live during a detail transition.
    // Its radius and exponent vary independently of its bounding box.
    private static final String MORPH="""
        uniform float unit;
        uniform float2 corner;
        float3 edgeAt(float2 xy) {
            float2 p=xy-halfSize;
            float r=corner.x;
            float power=max(2.0,corner.y);
            float2 q=abs(p)-halfSize+r;
            float2 a=max(q,float2(0.0))/r;
            // At the cubic endpoint use the same gradient as CARD in both passes.
            float2 grad=power==3.0?a*a:pow(a,float2(power-1.0));
            float2 n=(a.x+a.y<.005)?(q.x>q.y?float2(1,0):float2(0,1)):normalize(grad);
            n*=sign(p);
            float depth=max(q.x,q.y)<=0.0?r-max(q.x,q.y):r*(1.0-pow(max(.000000001,dot(a,grad)),1.0/power));
            if(corner.y<2.0) {
                float radius=min(halfSize.x,halfSize.y);
                float2 axis=halfSize-radius;
                float2 delta=p-clamp(p,-axis,axis);
                float len=length(delta);
                float t=smoothstep(1.0,2.0,corner.y);
                n=mix(delta/max(len,.001),n,t);
                depth=mix(radius-len,depth,t);
            }
            return float3(n,depth/unit);
        }
        """;
    // Native controls own their colour, content, outline, disabled colour and
    // slider level. Only bend their blur input, then light their existing paint.
    private static final String LENS="""
        uniform shader source;
        uniform float4 toLocal;
        uniform float2 halfSize;
        GEOMETRY
        half4 main(float2 uv) {
            float2 localPos=uv*toLocal.xy+toLocal.zw;
            float3 e=edgeAt(localPos);
            float d=-e.z*(DEPTH)/3.5;
            float D=SPAN/3.5;
            float height=.116667*D;
            if(d<=-min(height,20.0))return source.eval(uv);
            float t=clamp(-d/min(height,20.0),0.0,1.0);
            float bend=1.0-sqrt(t*(2.0-t));
            float2 axis=e.xy*(3.5/toLocal.xy);
            float2 hit=uv+axis*(max(-D,-60.0)*bend);
            half4 innerColor=source.eval(hit);
            float share=SHARE;
            if(d<=-1.0)return share>=1.0?innerColor:mix(source.eval(uv),innerColor,half(share));
            float outerT=clamp(-d/height,0.0,1.0);
            float outerBend=1.0-sqrt(outerT*(2.0-outerT));
            half4 outerColor=source.eval(uv+axis*(.173333*D*outerBend));
            half4 bent=mix(innerColor,outerColor,half(.30*clamp(1.0+d,0.0,1.0)));
            return share>=1.0?bent:mix(source.eval(uv),bent,half(share));
        }
        """;
    // Keep the same light direction on the native silhouette and nested disks.
    // The outer highlight has a separate tilted axis, in local coordinates.
    private static final String HOST_DIRECTION="""
            bool hostEdge=HOST_EDGE;
            float incidence=hostEdge?abs(dot(n,float2(.37,.92903175))):p;
        """;
    private static final String DISK_LIGHT="c+=(1.0-c)*sat((key+diffuse)*.72);";
    // Only the two compact horizontal sliders use this program. A normal
    // pointing up and right selects a smooth arc and excludes both tangents.
    // Match the narrow glint footprint so the wider wash and silhouette stay put.
    private static final String SLIDER_GLINT="""
            float upperRight=smoothstep(0.0,.35,n.x)*smoothstep(.18,.94,-n.y);
            glint+=lobe(z,w,.76,.75,upperRight*(.66-.34*adaptation));
        """;
    private static final String HOST_LIGHT="""
        if(hostEdge) {
            float y=dot(c,float3(.2126,.7152,.0722));
            float adaptation=smoothstep(.035,.72,y);
            float gain=.235+.33*adaptation;
            float2 s=(xy-halfSize)/halfSize;
            float falloff=.98+.50*clamp(s.x*n.y+s.y*n.x,-1.0,1.0);
            // Zero on straight runs. Boost only the narrow reflection on bends,
            // with less extra energy when the backdrop is already bright.
            float bendWeight=smoothstep(.0,.80,2.0*abs(n.x*n.y));
            float glint=key*(1.0+(.22-.10*adaptation)*bendWeight);
        EXTRA_GLINT
            c+=(1.0-c)*sat(gain*falloff*(glint+.82*diffuse));
        } else {
            DISK_LIGHT
        }
        """.replace("DISK_LIGHT",DISK_LIGHT).stripTrailing();

    private static final String RIM="""
        uniform shader nativeBase;
        uniform float2 halfSize;
        GEOMETRY
        float sat(float x){return clamp(x,0.0,1.0);}
        float direct(float t,float s){return sat((t-s)/(1.0-s));}
        """+PanelOptics.LIGHT+"""
        half4 main(float2 xy) {
            half4 base=nativeBase.eval(xy);
            if(base.a<=.001)return base;
            float2 localPos=xy;
            float3 e=edgeAt(xy);
            float z=e.z*(DEPTH)/3.5;
            if(z>=8.0 || z<-.6)return base;
            float2 n=e.xy/max(length(e.xy),.001);
            float w=max(.0001,(abs(n.x)+abs(n.y))/3.5);
            float p=abs(dot(n,float2(-.104426,-.994532)));
            float spread=1.3962634+.17453293*sat(((SPAN)/3.5-96.0)/96.0);
        DIRECTION
            float key=lobe(z,w,.76,.75,direct(INCIDENCE,cos(spread)));
            float q=lobe(z,w,5.0,1.0,direct(INCIDENCE,cos(.65*spread)));
            float diffuse=q/(1.0+11.333333*(1.0-q));
            float cover=sat(.5+z/w);
            float stroke=(1.0-cover)*sat(.5+(z+.457143)/w)*direct(p,.258819045);
            float h=stroke/(1.0+.5*(1.0-stroke));
            float a=float(base.a);
            float3 c=clamp(float3(base.rgb)/a,0.0,1.0);
            c*=1.0-.35*h*(3.0-2.0*c);
            APPLY_LIGHT
            return mix(base,half4(clamp(c,0.0,1.0)*a,a),half(SHARE));
        }
        """;

    // One shape for the host, an optional child lighting mask in the same local
    // coordinates. The host G2 curve and native clipping stay live throughout.
    private static String nested(String outer,String unit,boolean media,boolean moving) {
        String disks=media ? """
            uniform float3 disk;
            float3 memberAt(float2 xy){return insideDisk(xy,disk)?disk:float3(0.0);}
            """ : """
            uniform float3 ca;
            uniform float3 cb;
            uniform float3 cc;
            float3 memberAt(float2 xy){
                if(insideDisk(xy,ca))return ca;
                if(insideDisk(xy,cb))return cb;
                if(insideDisk(xy,cc))return cc;
                return float3(0.0);
            }
            """;
        String face=outer.replace("edgeAt","outerEdge");
        return face+(moving?"uniform float childWeight;\n":"")+"""
            bool insideDisk(float2 xy,float3 disk){
                float2 v=xy-disk.xy;
                return disk.z>0.0 && dot(v,v)<(disk.z+.75)*(disk.z+.75);
            }
            """+disks+"""
            float memberSpan(float2 xy){
                float r=memberAt(xy).z;
                return r>0.0?2.0*r:min(halfSize.x,halfSize.y)*2.0;
            }
            float memberShare(float2 xy){
                float3 disk=memberAt(xy);
                if(disk.z<=0.0)return 1.0;
                float2 p=xy-disk.xy;
                float len=length(p);
                float width=max(1.0,(abs(p.x)+abs(p.y))/max(.001,len));
                return FADE*clamp(.5+(disk.z-len)/width,0.0,1.0);
            }
            float3 edgeAt(float2 xy){
                float3 disk=memberAt(xy);
                if(disk.z<=0.0)return outerEdge(xy);
                float2 p=xy-disk.xy;
                float r=length(p);
                return float3(p/max(r,.001),(disk.z-r)/(UNIT));
            }
            """.replace("UNIT",unit).replace("FADE",moving?"childWeight":"1.0");
    }

    // Fold the embedded circle into the expanding parent; a reversal of the
    // gesture uses exactly the same geometry. No timer or stored image.
    static float childWeight(int side,int height) {
        if(side<=0 || height<=0)return 0f;
        float t=Math.min(1f,Math.abs(height-side)/(.64f*side));
        return 1f-t*t*(3f-2f*t);
    }

    record Circle(float x,float y,float r) {
        static final Circle EMPTY=new Circle(0,0,0);
        void bind(RuntimeShader shader){shader.setFloatUniform("disk",x,y,r);}
    }

    final RuntimeShader lens, rim;
    final float[] values=new float[9];
    private final Shape shape;
    private final RuntimeShader blank;
    private float sx=Float.NaN,sy,tx,ty;
    void detachSource() {
        if(lens==null)rim.setInputShader("source",blank);
        else {
            lens.setInputShader("source",blank);
            rim.setInputShader("nativeBase",blank);
        }
    }
    private int w,h;
    private float radius,weight,unit;
    private Circle disk;
    private PanelState.Disks last;
    private float childWeight=-1;
    void transition(PanelState.Disks next,float value) {
        members(value==0 ? PanelState.Disks.EMPTY : next);
        if(childWeight==value)return;
        lens.setFloatUniform("childWeight",value);
        rim.setFloatUniform("childWeight",value);
        childWeight=value;
    }
    void members(PanelState.Disks next) {
        if(last==next)return;
        member("ca",next.a());member("cb",next.b());member("cc",next.c());
        last=next;
    }
    private void member(String name,Circle c) {
        lens.setFloatUniform(name,c.x(),c.y(),c.r());
        rim.setFloatUniform(name,c.x(),c.y(),c.r());
    }

    GlassOptics(Shape shape) { this(shape,false); }

    GlassOptics(Shape shape,boolean smallTile) {
        this.shape=shape;
        blank=new RuntimeShader("half4 main(float2 xy) { return half4(0.0); }");
        if (smallTile && shape!=Shape.CIRCLE) throw new IllegalArgumentException();
        if (smallTile) {
            lens=null;
            rim=new RuntimeShader(PanelOptics.PROGRAM);
            return;
        }
        lens=new RuntimeShader(program(shape,false));
        rim=new RuntimeShader(program(shape,true));
    }

    static String program(Shape shape,boolean light) {
        String depth=switch(shape) {
            case SHEET, TRACK, MORPH -> "unit";
            case CARD, MEDIA -> "(halfSize.y*.449275)";
            default -> "min(halfSize.x,halfSize.y)";
        };
        String geometry=switch(shape) {
            case CIRCLE -> CIRCLE;
            case PILL, SLIDER_PILL -> PILL;
            case CARD, MEDIA -> nested(CARD,depth,shape==Shape.MEDIA,false);
            case SHEET -> SHEET;
            case TRACK -> TRACK;
            case MORPH -> nested(MORPH,depth,false,true);
        };
        boolean members=shape==Shape.CARD || shape==Shape.MEDIA || shape==Shape.MORPH;
        String span=members?"memberSpan(localPos)":"(2.0*min(halfSize.x,halfSize.y))";
        String share=members?"memberShare(localPos)":"1.0";
        String program=LENS;
        if(light) {
            // Track and morph follow their card throughout native resizing.
            // The standalone sheet and circular controls keep the old program.
            boolean card=shape!=Shape.CIRCLE && shape!=Shape.SHEET;
            String direction=card?HOST_DIRECTION.replace("HOST_EDGE",
                    members?"memberAt(localPos).z<=0.0":"true"):"";
            String extra=shape==Shape.SLIDER_PILL?SLIDER_GLINT:"";
            program=RIM.replace("DIRECTION\n",direction)
                    .replace("INCIDENCE",card?"incidence":"p")
                    .replace("APPLY_LIGHT",card?HOST_LIGHT.replace("EXTRA_GLINT\n",extra):DISK_LIGHT);
        }
        return program.replace("DEPTH",depth).replace("SPAN",span)
                .replace("SHARE",share).replace("GEOMETRY",geometry);
    }

    static String artProgram() {
        String bend=program(Shape.MEDIA,false);
        String ray=bend.substring(bend.indexOf("half4 main")).replace("half4 main","half4 bend")
                .replace("uv*toLocal.xy+toLocal.zw","uv").replace("3.5/toLocal.xy","float2(3.5)")
                .replace("source.eval","nativeBase.eval");
        String light=program(Shape.MEDIA,true);
        int entry=light.indexOf("half4 main");
        return light.substring(0,entry)+ray+light.substring(entry).replace("nativeBase.eval(xy)","bend(xy)");
    }

    void size(Rect bounds,float base,Circle output) {
        if (w!=bounds.width() || h!=bounds.height()) {
            float x=bounds.width()*.5f,y=bounds.height()*.5f;
            if (lens!=null) lens.setFloatUniform("halfSize",x,y);
            rim.setFloatUniform("halfSize",x,y);
            w=bounds.width();
            h=bounds.height();
        }
        if (shape==Shape.MEDIA && disk!=output) {
            output.bind(lens);
            output.bind(rim);
            disk=output;
        }
        if ((shape==Shape.MORPH || shape==Shape.SHEET || shape==Shape.TRACK) && unit!=base) {
            lens.setFloatUniform("unit",base);
            rim.setFloatUniform("unit",base);
            unit=base;
        }
    }

    private float distance=-1,active=-1,pressed=-1;
    void small(PanelState.Frame frame,int diameter,float[] scale) {
        float d=PanelOptics.distance(diameter/frame.density());
        if (distance!=d) {
            // A single isolated disk is also its largest connected area.
            float l=d;
            rim.setFloatUniform("logical",d);
            rim.setFloatUniform("rays",PanelOptics.height(d),PanelOptics.inner(d),
                    PanelOptics.EDGE*l,PanelOptics.OUTER*l);
            float spread=PanelOptics.spread(d);
            rim.setFloatUniform("lobes",PanelOptics.cosine(spread),PanelOptics.cosine(.65f*spread),
                    PanelOptics.strength(.5f),PanelOptics.strength(.075f));
            distance=d;
        }
        if (sx!=scale[0] || sy!=scale[4] || tx!=scale[2] || ty!=scale[5]) {
            sx=scale[0];sy=scale[4];tx=scale[2];ty=scale[5];
            rim.setFloatUniform("toLocal",sx,sy,tx,ty);
        }
        if (active!=frame.active() || pressed!=frame.push()) {
            rim.setFloatUniform("motion",frame.active(),frame.push());
            active=frame.active();
            pressed=frame.push();
        }
    }

    void corner(float r,float n) {
        if (radius==r && weight==n) return;
        lens.setFloatUniform("corner",r,n);
        rim.setFloatUniform("corner",r,n);
        radius=r;
        weight=n;
    }

    // Cover art can hide the system material. Apply the lens to the backdrop alone.
    static final class Art {
        private RenderNode node;
        private boolean failed;
        private Circle disk;

        void clear() {
            if (node!=null) node.discardDisplayList();
            node=null;
        }

        boolean draw(Canvas canvas,MediaBackdrop art,Circle output) {
            if (failed || !canvas.isHardwareAccelerated()) return false;
            Rect bounds=art.getBounds();
            int w=bounds.width(),h=bounds.height();
            if (w<h || h<64 || bounds.left!=0 || bounds.top!=0) return false;
            try {
                if (node==null || node.getWidth()!=w || node.getHeight()!=h || disk!=output) {
                    disk=output;
                    var effect=new RuntimeShader(artProgram());
                    disk.bind(effect);
                    effect.setFloatUniform("halfSize",w*.5f,h*.5f);
                    node=new RenderNode("Media material");
                    node.setPosition(0,0,w,h);
                    node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(effect,"nativeBase"));
                }
                Canvas layer=node.beginRecording();
                try { art.drawPlain(layer); }
                finally { node.endRecording(); }
                canvas.drawRenderNode(node);
                return true;
            } catch (RuntimeException | LinkageError error) {
                failed=true;
                clear();
                ControlCenterGlass.partial();
                return false;
            }
        }
    }
}
