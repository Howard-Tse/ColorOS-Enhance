package dev.howard.colorosenhance.controlcenter;

/** The ordinary 1x1 circle uses logical filter units, a local pixel SDF and
 * one existing live blur. No stored frame, RGB split or additional render pass. */
final class PanelOptics {
    private PanelOptics() {}
    static final float EDGE=.116667f, OUTER=.173333f;
    static float distance(float value){return value>0 && Float.isFinite(value)?value:48f;}
    static float height(float d){return Math.min(20f,EDGE*distance(d));}
    static float inner(float d){return Math.max(-60f,-distance(d));}
    static float spread(float d){return 80f+10f*Math.min(1f,Math.max(0f,(distance(d)-96f)/96f));}
    static float cosine(float degrees){return (float)Math.cos(Math.toRadians(degrees));}
    static float strength(float amount){return 1f/amount-2f;}

    // Integrate the linear light profile over the footprint of one pixel.
    // The old step at z == h discarded up to half a pixel of the inner highlight.
    static final String LIGHT="""
        float lobe(float z,float w,float h,float curvature,float arc) {
            float lo=max(0.0,z-.5*w);
            float hi=min(h,z+.5*w);
            float area=max(0.0,hi-lo)/w;
            return arc*area*(1.0-curvature*clamp((lo+hi)*.5/h,0.0,1.0));
        }
        """;

    static final String PROGRAM="""
        uniform shader source;
        uniform float4 toLocal;
        uniform float2 halfSize;
        uniform float2 motion;
        uniform float logical;
        uniform float4 rays;
        uniform float4 lobes;
        float sat(float x) { return clamp(x,0.0,1.0); }
        float3 straight(float4 p) { return p.rgb/max(p.a,0.000001); }
        float3 ycc(float3 c,float black,float white,float chroma) {
            float y=dot(c,float3(.2126,.7152,.0722));
            // The control-center recipe maps its endpoints to output luminance.
            // Keep the calibrated bright and selected response on the OEM blur.
            float base=(y-black)/(white-black);
            float shadow=black+(white-black)*y;
            float weight=(1.0-motion.x)*(1.0-smoothstep(0.0,.64,y));
            float mapped=base+(shadow-base)*weight;
            // A lifted saturated channel can clip while the other two fall,
            // reversing the brightness of a dark colour ramp. Fit its chroma
            // into the remaining headroom before the per-channel clamp.
            float3 delta=chroma*(c-float3(y));
            float peak=max(delta.r,max(delta.g,delta.b));
            if (weight>0.0 && mapped+peak>1.0) {
                float gain=(1.0-mapped)/max(peak,.000001);
                delta*=mix(1.0,gain,smoothstep(0.0,.40,weight));
            }
            return clamp(float3(mapped)+delta,0.0,1.0);
        }
        float3 face(float3 c) {
            float3 f=ycc(c,.20,1.10,1.60);
            return clamp(.976*f-float3(.061+dot(f,float3(.052,.175,.018))),0.0,1.0);
        }
        float3 selection(float3 c) {
            // Android fit for the off face. Native blur can contain vivid launcher
            // colours. Compress contrast by 10% and chroma by 20% without a
            // second backdrop matrix or a position/theme-dependent switch.
            float y=dot(c,float3(.2126,.7152,.0722));
            float3 off=.80*c+float3(.10*y+.032);
            if (motion.x==0.0) return off;
            float3 fill=clamp(.33*c+float3(.97-dot(c,float3(.064,.215,.022))),0.0,1.0);
            return mix(off,fill,motion.x);
        }
        float curve(float t) { return 1.0-sqrt(t*(2.0-t)); }
        float tone(float q,float k) { return q/max(0.000001,1.0+k*(1.0-q)); }
        float angular(float incidence,float s) { return sat((incidence-s)/(1.0-s)); }
        """+LIGHT+"""
        half4 border(float2 uv,float2 g,float px,float d) {
            // Analytic fwidth for a circle under unit local pixel scaling.
            float w=max(.0001,px*(abs(g.x)+abs(g.y)));
            float strokeH=px<.5?1.6*px:px;
            if (d>=strokeH+.5*w) return half4(0.0);
            float cover=sat(.5-d/w);
            float2 v=g/(px*toLocal.xy);
            float f=curve(sat(-d/rays.x));
            float3 innerRGB=straight(float4(source.eval(uv+v*(rays.y*f))));
            float4 glass=float4(innerRGB,1.0);
            // V2 thresholds -1 and 0. Use the signed distance before bending.
            float outerWeight=.30*sat(d+1.0);
            if (outerWeight>0.0) {
                float fo=rays.z==rays.x?f:curve(sat(-d/rays.z));
                float4 outerRGBA=float4(source.eval(uv+v*(rays.w*fo)));
                glass=mix(glass,outerRGBA,outerWeight);
            }
            float3 bg=straight(glass);
            float alpha=cover*glass.a;
            float3 premul=face(bg)*alpha;
            // Opposite key and fill directions, identical parameters and positive
            // spread cosines: at most one direction contributes at a time.
            float light=abs(dot(g,normalize(float2(-.105-.19*motion.y,-1.0))));
            if (cover<1.0) {
                float q=(1.0-cover)*sat(.5+(strokeH-d)/w)*angular(light,.2588190451);
                float h=tone(q,.5);
                if (h>0.0) {
                    float3 b=straight(float4(source.eval(uv)));
                    float3 back=mix(b,min(face(b),b),h);
                    float3 c=premul+(1.0-alpha)*back;
                    alpha+=(1.0-alpha)*h;
                    premul=c*(1.0-.35*h*(3.0-2.0*c))-(1.0-alpha)*b;
                }
            }
            if (alpha<=.000001) return half4(0.0);
            float3 rgb=selection(clamp(premul/alpha,0.0,1.0));
            // amount .5 packs to k=0. Wide light uses amount .075, not .075 output.
            float arc=angular(light,lobes.x);
            float beam=lobe(-d,w,.76,.75,arc);
            float wide=lobe(-d,w,5.0,1.0,angular(light,lobes.y));
            float i=tone(beam,lobes.z)+tone(wide,lobes.w);
            // Cross-layer order and SDR blend are Android approximations.
            if (motion.x>0.0 && d<0.0) {
                // Android layer fit, not a firmware constant: let a small amount
                // of this very same refracted backdrop through the gaps between
                // the two glints. Zero on-axis, at the silhouette and on the face.
                float flank=1.0-arc;
                float taper=sat(1.0+d/5.0);
                float share=.092*motion.x*flank*flank*flank*sat(-d)*taper*taper;
                rgb=mix(rgb,bg,share);
            }
            float3 shine=ycc(bg,.15,1.10,1.0);
            rgb+=(1.0-rgb)*clamp(shine*i,0.0,1.0);
            return half4(clamp(rgb,0.0,1.0)*alpha,alpha);
        }
        half4 main(float2 xy) {
            float2 p=xy-halfSize;
            float2 uv=(xy-toLocal.zw)/toLocal.xy;
            float px=logical/(2.0*halfSize.x);
            // The OEM's measured half-coverage is 0.75 local pixels inside its bounds.
            float radius=halfSize.x-.75;
            float r2=dot(p,p);
            float centre=max(0.0,radius-max(8.0,rays.z)/px);
            if (r2<centre*centre)
                return half4(selection(face(straight(float4(source.eval(uv))))),1.0);

            float r=sqrt(r2);
            float2 g=p/max(r,.001);
            float d=(r-radius)*px;
            // Integrate across the silhouette in premultiplied space. The signed
            // distance and the source position must describe the same subpixel.
            half4 center=border(uv,g,px,d);
            float u=d/px;
            if (u<=-1.5 || u>=3.25) return center;
            float shift=.68;
            float2 stepUv=g*(shift/toLocal.xy);
            half4 inside=border(uv-stepUv,g,px,d-shift*px);
            half4 outside=border(uv+stepUv,g,px,d+shift*px);
            float amount=.25*smoothstep(-1.5,-.55,u);
            return center+half(amount)*(inside+outside-2.0*center);
        }
        """;
}
