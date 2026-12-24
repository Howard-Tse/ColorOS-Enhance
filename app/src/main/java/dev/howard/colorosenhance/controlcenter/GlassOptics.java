package dev.howard.colorosenhance.controlcenter;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

/** Each drawing thread owns its mutable shaders. The source is always the current native blur. */
final class GlassOptics {
    enum Shape { CIRCLE, PILL, CARD, MEDIA, SHEET, TRACK, MORPH }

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
            float radius=halfSize.y*.565685;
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
            float2 grad=pow(a,float2(power-1.0));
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
    private static final String LENS="""
        uniform shader source;
        uniform float4 toLocal;
        uniform float2 halfSize;
        GEOMETRY
        half4 main(float2 uv) {
            float3 edge=edgeAt(uv*toLocal.xy+toLocal.zw);

            float2 n=edge.xy;
            float u=clamp(1.0-edge.z/.445,0.0,1.0);
            float si=u*(1.98-0.98*u);
            float ci=sqrt(max(0.0,1.0-si*si));
            float sr=si*0.666667;
            float cr=sqrt(max(0.0,1.0-sr*sr));
            float slope=(si*cr-ci*sr)/max(0.666667,ci*cr+si*sr);
            float offset=1.24*slope*smoothstep(0.0,0.94,u);
            float2 hit=uv-n*(DEPTH)*(offset/toLocal.xy);
            return source.eval(hit);
        }
        """;
    // Native state, stroke, clip and blur are still combined by the OEM shader.
    // Add the two specular lobes after that combination, below the native glyph.
    // Convert normalized edge distance to design units for the highlight profile.
    private static final String RIM="""
        uniform shader nativeBase;
        uniform float2 halfSize;
        GEOMETRY
        half4 main(float2 xy) {
            half4 sampleColor=nativeBase.eval(xy);
            float3 edge=edgeAt(xy);
            if(edge.z>=.445)return sampleColor;
            float2 n=edge.xy;
            float z=clamp(edge.z*108.5,0.0,108.5);
            TANGENT
            float facing=dot(n,float2(-0.56468,-0.82532));
            float h=facing*facing;
            float h4=h*h;
            float lightSide=max(facing,0.0);
            float bounceSide=max(-facing,0.0);
            float mainArc=lightSide*h4;
            float returnArc=bounceSide*h4*h;
            float grazing=1.0-smoothstep(0.15,3.35+1.2*h4,z);
            float spec=1.0-smoothstep(0.32,1.60+0.5*h4,abs(z-1.56));
            float glow=1.0-smoothstep(0.4,12.0+5.0*h4,z);
            float shoulder=smoothstep(0.0,8.5,z)*(1.0-smoothstep(9.0,36.5,z));
            float core=smoothstep(0.0,4.0,z)*(1.0-smoothstep(4.0,19.0,z));
            float dim=(0.10+0.11*(1.0-h)+.055*lightSide)*shoulder+0.10*core;
            float4 base=float4(sampleColor);
            float edgeBend=1.0-smoothstep(12.0,48.0,z);
            float luminance=dot(base.rgb,float3(.2126,.7152,.0722));
            float3 body=base.rgb+0.36*(base.rgb-float3(luminance))*edgeBend;
            body*=1.0-dim;
            float diffuse=(.018+.082*mainArc+.066*returnArc)*glow;
            float hard=(.008+.34*mainArc+.245*returnArc)*spec;
            float soft=(.015+.21*mainArc+.134*returnArc+.038*h)*grazing;
            float beam=(diffuse+hard+soft)*(1.0-.40*smoothstep(.38,.92,luminance));
            float3 outColor=mix(body,float3(.965,.985,1.0)*base.a,beam);
            return half4(clamp(outColor,float3(0.0),float3(base.a)),base.a);
        }
        """;
    // The output control has a glyph and a translucent disk, no separate OEM blur.
    // Sample the same live media texture in a second, local lens under that disk.
    private static final String MEDIA=CARD.replace("edgeAt","outerEdge")+"""
        uniform float3 disk;
        bool inDisk(float2 xy){
            float2 delta=xy-disk.xy;
            return dot(delta,delta)<disk.z*disk.z;
        }
        float3 edgeAt(float2 xy){
            if(!inDisk(xy))return outerEdge(xy);
            float2 p=(xy-disk.xy)/max(1.,disk.z);
            float r=length(p);
            return float3(p/max(r,.001),1.-r);
        }
        """;
    private static final String BEND=LENS.replace("DEPTH",
            "inDisk(uv*toLocal.xy+toLocal.zw)?disk.z:halfSize.y*.449275");
    private static final String TILT="n=normalize(n+.32*(xy-halfSize)/halfSize+float2(.00001));";
    private static final String MEDIA_RIM=RIM.replace("TANGENT","if(!inDisk(xy)){"+TILT+"}");

    record Circle(float x,float y,float r) {
        static final Circle EMPTY=new Circle(0,0,0);
        void bind(RuntimeShader shader){shader.setFloatUniform("disk",x,y,r);}
    }

    final RuntimeShader lens, rim;
    final float[] values=new float[9];
    private final Shape shape;
    private int w,h;
    private float radius,weight,unit;
    private Circle disk;

    GlassOptics(Shape shape) {
        this.shape=shape;
        String curve=switch(shape) {
            case CIRCLE -> CIRCLE;
            case PILL -> PILL;
            case CARD -> CARD;
            case MEDIA -> MEDIA;
            case SHEET -> SHEET;
            case TRACK -> TRACK;
            case MORPH -> MORPH;
        };
        String depth=switch(shape) {
            case SHEET, TRACK, MORPH -> "unit";
            case CARD -> "min(halfSize.x,halfSize.y)*.449275";
            default -> "min(halfSize.x,halfSize.y)";
        };
        String ray=shape==Shape.MEDIA?BEND:LENS.replace("DEPTH",depth);
        String light=shape==Shape.MEDIA?MEDIA_RIM:RIM.replace("TANGENT",shape==Shape.CIRCLE?"":TILT);
        lens=new RuntimeShader(ray.replace("GEOMETRY",curve));
        rim=new RuntimeShader(light.replace("GEOMETRY",curve));
    }

    void size(Rect bounds,float base,Circle output) {
        if (w!=bounds.width() || h!=bounds.height()) {
            float x=bounds.width()*.5f,y=bounds.height()*.5f;
            lens.setFloatUniform("halfSize",x,y);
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
                    String ray=BEND.substring(BEND.indexOf("half4 main")).replace("half4 main","half4 bend")
                            .replace("uv*toLocal.xy+toLocal.zw","uv").replace("offset/toLocal.xy","offset")
                            .replace("source.eval","nativeBase.eval");
                    String program=MEDIA_RIM.replace("GEOMETRY",MEDIA+ray).replace("nativeBase.eval(xy)","bend(xy)");
                    var effect=new RuntimeShader(program);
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
