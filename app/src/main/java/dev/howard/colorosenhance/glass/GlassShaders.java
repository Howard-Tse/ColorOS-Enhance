package dev.howard.colorosenhance.glass;

/** Shared optics. BEHIND consumes the compositor's scene. The other programs take
 * local inputs supplied by a view renderer and do not fetch any window pixels. */
public final class GlassShaders {
    private GlassShaders() {}

    // Both shaders measure distance from the same round-rect / continuous corner.
    private static final String SURFACE = """
            uniform float2 extent;
            uniform float2 center;
            uniform float corner;
            uniform float power;
            uniform float band;
            uniform float steepness;
            // Sine of the incidence angle, shared by transmission and reflection.
            // Smoothly join the bevel to the flat center. Negative selects the old profile.
            float incidenceSine(float depth) {
                float u=clamp(1.-depth,0.,1.);
                if (steepness<0.) return u*u*(3.-2.*u);
                // A finite slope of the ray at the lip needs a zero slope of
                // sin(i) there. Warp depth before easing both endpoints.
                float t=(1.-u)*(1.-(.84-.40*steepness)*u);
                return (1.-t)*(1.-t)*(1.+2.*t);
            }
            float3 boundary(float2 coord) {
                float2 p = coord - center;
                float2 q = abs(p) - extent + corner;
                float2 a = max(q, 0.);
                float s = max(a.x,a.y);
                float2 n = q.x>q.y ? float2(1.,0.) : float2(0.,1.);
                float distance = corner - min(max(q.x,q.y),0.);
                if (s>.001) {
                    float2 v = a/s;
                    float2 w = pow(v,float2(power-1.));
                    n = normalize(w);
                    distance -= s * pow(dot(w,v),1./power);
                }
                return float3(sign(p)*n,distance);
            }
            float3 surface(float2 coord) {
                float3 b=boundary(coord);
                return float3(b.xy,max(0.,b.z));
            }
            """;
    private static final String LENS_SHADER = """
            uniform shader paper;
            uniform float2 origin;
            uniform float2 texelScale;
            uniform float2 pivot;
            uniform float zoom;
            uniform float bend;
            uniform float eta;
            uniform float magnification;
            uniform float2 scatter;
            uniform float detail;
            uniform float body;
            uniform float dispersion;
            uniform float softness;
            uniform float brightness;
            uniform float saturation;
            uniform float outerBend;
            uniform float bendOverflow;
            half4 transmitAt(float2 coord,float3 face,float clearance,float rowClear,float2 basePoint) {
                float depth = face.z/max(.01,band);
                bool curved=steepness>=0.;
                if (body==0. && (depth>=1. || (bend<=0. && magnification==1.))) return half4(0.);
                // The lower return rejoins the unmodified ray sooner. Blend by
                // the surface normal so there is no seam through either corner.
                float lower=max(0.,face.y);
                float span=mix(.35,.24,lower*lower);
                float lipWeight=curved ? outerBend*(1.-smoothstep(0.,span,depth)) : 0.;
                float edge=incidenceSine(depth*(1.-.65*lipWeight));
                float offset=bend*edge;
                if (curved) {
                    // Project by tan(i-r), where sin(r)=eta*sin(i). The
                    // denominator is at least eta for the supported indices.
                    float refracted=eta*edge;
                    float cosI=sqrt(max(0.,1.-edge*edge));
                    float cosR=sqrt(max(0.,1.-refracted*refracted));
                    float sine=edge*cosR-refracted*cosI;
                    float cosine=cosI*cosR+edge*refracted;
                    float slope=sine/max(eta,cosine);
                    // For 0 <= k <= 1, q + k*q*(1-q) is monotone and
                    // preserves both the centre and the grazing-ray limit.
                    if (bendOverflow>0. && depth<1.) {
                        float q=clamp(slope*eta/max(.001,sqrt(max(0.,1.-eta*eta))),0.,1.);
                        slope*=1.+bendOverflow*(1.-q);
                    }
                    offset=bend*slope*(zoom/magnification);
                    if (rowClear>=0.) {
                        // In an unsplit window, a hard clamp alone stretches
                        // the last safe texel across the bevel. Ease the ray
                        // back to the flat center within the available gap.
                        float lip=max(0.,1.-depth);
                        offset=min(offset,rowClear*lip*lip);
                    }
                }
                float2 screen = coord + origin + (coord-pivot)*(zoom/magnification-1.);
                float2 hit=screen-face.xy*offset;
                float radius = softness * mix(scatter.x,scatter.y,edge);
                float fringe=min(dispersion*edge,offset*.10);
                if (clearance>=0.) {
                    // Keep the whole footprint, including scattered rays, outside foreground content.
                    float2 travel=abs(hit-coord);
                    float reach=max(travel.x,travel.y)+max(radius,fringe);
                    float gain=min(1.,clearance/max(.001,reach));
                    hit=mix(coord,hit,gain);
                    radius*=gain;
                    fringe*=gain;
                }
                float2 uv=(hit+basePoint)*texelScale;
                half3 centerRay = paper.eval(uv).rgb;
                half3 v = centerRay;
                if (radius>0.) {
                    float2 delta = texelScale * radius;
                    float2 dx = float2(delta.x,0.);
                    float2 dy = float2(0.,delta.y);
                    v *= .25;
                    v += (paper.eval(uv+dx).rgb + paper.eval(uv-dx).rgb +
                          paper.eval(uv+dy).rgb + paper.eval(uv-dy).rgb) * .125;
                    v += (paper.eval(uv+delta).rgb + paper.eval(uv-delta).rgb +
                          paper.eval(uv+dx-dy).rgb + paper.eval(uv-dx+dy).rgb) * .0625;
                    // Reweight the existing taps only in busy areas. Keep their sum one.
                    float3 residual=float3(v-centerRay);
                    float busy=smoothstep(.001,.045,dot(residual,residual));
                    v += half3(residual * (detail*busy*(1.-edge)*.30));
                }
                if (dispersion>0. && offset>.01) {
                    float2 spread = face.xy * fringe * texelScale;
                    half3 base=curved?v:centerRay;
                    v.r = base.r+(paper.eval(uv+spread).r-centerRay.r);
                    v.b = base.b+(paper.eval(uv-spread).b-centerRay.b);
                }
                float l = dot(float3(v),float3(.2126,.7152,.0722));
                float grazing = curved ? edge : edge / (1. + 24.*depth*depth);
                half coverage = half(mix(body,1.,bend>0. || magnification>1. ? grazing : 0.));
                half3 color = half3(clamp(mix(float3(l),float3(v),saturation)*brightness,0.,1.));
                return half4(color*coverage,coverage);
            }
            half4 transmit(float2 coord,float3 face,float clearance,float rowClear) {
                return transmitAt(coord,face,clearance,rowClear,float2(0.));
            }
            """;
    public static final String TRANSMISSION = SURFACE + LENS_SHADER + """
            half4 main(float2 coord) { return transmit(coord,surface(coord),-1.,-1.); }
            """;
    private static final String EDGE = """
            layout(color) uniform half4 glint;
            layout(color) uniform half4 ink;
            uniform float beam;
            uniform float strength;
            uniform float shade;
            uniform float fresnel;
            uniform float reflectance;
            half4 fixedEdge(float2 coord,float3 face) {
                float d = face.z;
                float2 p = (coord-center)/max(extent,float2(1.));
                float2 light = normalize(float2(-.52,-.85)-p*.28);
                float incidence = dot(face.xy,light);
                float lit = clamp(.5+.5*incidence,0.,1.);
                // The upper light and its weaker reflection move around the continuous corners.
                float primary = pow(max(incidence,0.),5.);
                float bounce = pow(max(-incidence,0.),7.);
                float vertical = face.y*face.y;
                float glancing = .035 + .29*vertical + .40*primary + .28*bounce;
                float line = 1.-smoothstep(0.,max(.01,beam*(1.32+.44*glancing)),d);
                float t = clamp(d/max(.01,band),0.,1.);
                float edge = (1.-t)*(1.-t);
                float slope = incidenceSine(t);
                float grazing = 1.-sqrt(max(0.,1.-slope*slope));
                float reflection = reflectance+(1.-reflectance)*pow(grazing,5.);
                float highlight = strength*(line*glancing + fresnel*edge*reflection*(.08+.49*glancing));
                float shadow = shade*(line*(1.-vertical)*.86 + edge*edge*(.34-.28*lit));
                highlight = clamp(highlight,0.,1.);
                shadow = clamp(shadow,0.,1.)*(1.-highlight);
                return half4(glint.rgb*half(highlight)+ink.rgb*half(shadow),half(highlight+shadow));
            }
            """;
    public static final String RIM = SURFACE + EDGE + """
            half4 main(float2 coord) { return fixedEdge(coord,surface(coord)); }
            """;
    // Use the same wallpaper input as the lens. No readback, extra surface or previous frame.
    private static final String REFLECT = """
            uniform float2 uvOrigin;
            uniform float2 uvScale;
            uniform float2 direction;
            uniform float radius;
            uniform float response;
            uniform float spill;
            uniform float focusLight;
            uniform float amount;
            uniform float crest;
            uniform float sideShade;
            uniform float softReflection;
            half4 reflectEdgeAt(float2 coord,float3 face,float2 basePoint) {
                float d=face.z;
                // The broad lobe can outlive a very narrow or disabled lens.
                if (d>=max(band,3.*beam)) return half4(0.);
                float2 n=face.xy;
                float2 tangent=float2(-n.y,n.x);
                float2 outside=coord+n*(radius+d);
                float2 uv=(outside+basePoint+uvOrigin)*uvScale;
                float2 stepUV=tangent*uvScale*radius*.7;
                float3 env=float3(paper.eval(uv).rgb)*.5+
                        float3(paper.eval(uv+stepUV).rgb+paper.eval(uv-stepUV).rgb)*.25;
                float3 inside=float3(paper.eval((coord+basePoint+uvOrigin-n*radius)*uvScale).rgb);
                float3 weights=float3(.2126,.7152,.0722);
                float lum=dot(mix(env,inside,.35),weights);
                float bright=smoothstep(.16,.88,lum);
                float3 delta=env-inside;
                float contrast=abs(dot(delta,weights));
                // Equal-luminance colours can still differ strongly. A neutral
                // brightness change belongs to the existing luminance response.
                float chroma=max(max(delta.r,delta.g),delta.b)-min(min(delta.r,delta.g),delta.b);
                float2 p=(coord-center)/max(extent,float2(1.));
                float alignment=dot(n,normalize(direction-p*.30));
                float primary=pow(max(0.,alignment),5.);
                float reflected=pow(max(0.,-alignment),7.);
                float horizontal=n.y*n.y;
                float glancing=.04+.36*horizontal+.53*primary+.42*reflected;
                // Spread the directional peak over the turning normal. Leave
                // the calibrated straight top and bottom of the lens alone.
                float side=smoothstep(0.,.54,abs(n.x));
                float wrap=.14+.20*horizontal+.10*primary+.06*reflected;
                glancing=mix(glancing,wrap,side);
                // A sharp reflection and a broader lobe share one peak. The
                // lower edge carries more of the broad reflected light.
                float width=max(.01,beam*(1.30+.60*glancing));
                float lower=max(0.,n.y);
                float core=1.-smoothstep(0.,.89*width,d);
                float shoulder=1.-smoothstep(0.,1.48*width,d);
                float line=mix(core,shoulder,.22+.20*lower);
                float depth=d/max(.01,band);
                float s=incidenceSine(depth);
                float grazing=1.-sqrt(max(0.,1.-s*s));
                float spec=reflectance+(1.-reflectance)*pow(grazing,5.);
                // Keep the light concentrated at the lip even when a wide
                // bevel brings the turning point further into the plate.
                float falloff=max(0.,1.-depth);
                float lip=s*falloff*falloff;
                float caustic=focusLight*sqrt(reflectance)*lip*lip*(.35+.27*horizontal+glancing+contrast);
                float gain=.89-.11*lower+.19*bright*response;
                float shine=glancing*line*gain+caustic+fresnel*s*spec*(.055+.34*glancing);
                // Retain a narrow glint over pale paper. The wider falloff can
                // still darken there without cutting a second line into the rim.
                float light=strength*shine*mix(1.,1.04-(.84-.44*horizontal*line)*bright,response);
                float dark=shade*(line*(.12+.68*n.x*n.x+(.25+.97*n.x*n.x)*bright*response)
                                  +lip*lip*(.042-.028*alignment+.13*bright*response));
                // On midtones the glint and shadow cancel at the ends. Steer
                // their shared crest towards the more legible polarity there.
                float rim=side*line*response*(4.*bright*(1.-bright));
                float pale=smoothstep(.49,.68,lum);
                light+=strength*rim*.22*(1.-pale);
                dark+=shade*rim*(.66+.80*horizontal)*pale;
                float colourReturn=smoothstep(.04,.64,chroma)*falloff;
                float reflectedLight=strength*spill*s*s*(.27+glancing+contrast+.64*colourReturn);
                // Split the lip by the continuous surface normal. Both terms
                // taper to zero at 45 degrees, leaving the turning glint intact.
                float axial=smoothstep(.50,.96,horizontal);
                float lateral=smoothstep(.50,.96,1.-horizontal);
                float inset=d/max(.01,beam);
                float ridge=crest*response*axial*(1.-smoothstep(0.,1.38,inset));
                // A saturated wall can have no contrast between the two taps.
                // Use its actual colour for the narrow return, not just delta.
                float peak=max(max(env.r,env.g),env.b);
                float range=peak-min(min(env.r,env.g),env.b);
                float colour=smoothstep(.04,.48,range)*smoothstep(0.,.36,spill);
                light+=strength*ridge*(.24+6.*colour);
                // Reuse the broad lobe. Keep its extra light off the specular
                // peak, the dark ends and the flat center of the plate.
                float halo=softReflection*response*axial*shoulder*(1.-core)*(1.-core);
                light+=strength*halo*(.22+.06*lower)*(1.-.65*bright);
                reflectedLight+=strength*spill*halo*(.60+colourReturn);
                float3 hue=mix(float3(glint.rgb),env,spill*(.55+.38*ridge*colour));
                // Lift the strongest channel to white while preserving the
                // colour differences of the scene. Keep the user's glint tint.
                float3 sheen=float3(glint.rgb)*(env+(1.-peak));
                hue=mix(hue,sheen,colour*response*axial*shoulder);
                float3 shadowColor=mix(float3(ink.rgb),inside*.26,spill);
                light=clamp(light,0.,1.);
                reflectedLight=clamp(reflectedLight,0.,1.-light);
                dark=clamp(dark,0.,1.-light-reflectedLight);
                half4 optical=half4(hue*light+env*reflectedLight+shadowColor*dark,
                                    light+reflectedLight+dark);
                // Attenuate the whole reflection at the ends so a white line
                // cannot shine through the dark lip over low-luminance paper.
                float cut=sideShade*response*lateral*(1.-smoothstep(.73,1.40,inset));
                float absorption=shade*(5.6+(1.-bright)*(4.+10.*colour));
                optical=mix(optical,half4(shadowColor*.25,1.),half(min(.90,cut*absorption)));
                return mix(fixedEdge(coord,face),optical,half(amount));
            }
            half4 reflectEdge(float2 coord,float3 face) {
                return reflectEdgeAt(coord,face,float2(0.));
            }
            """;
    public static final String AMBIENT = SURFACE + EDGE + "uniform shader paper;\n" + REFLECT + """
            half4 main(float2 coord) { return reflectEdge(coord,surface(coord)); }
            """;
    // In a window the blur is already on the canvas. Return only the premultiplied
    // contribution of the plate, so its exterior and the content above it stay intact.
    public static final String OVER_BLUR = SURFACE + LENS_SHADER + EDGE + REFLECT + """
            layout(color) uniform half4 veil;
            uniform float paperMix;
            half4 main(float2 coord) {
                float3 face=boundary(coord);
                if (face.z<=0.) return half4(0.);
                half4 ray=transmit(coord,face,-1.,-1.);
                ray.rgb=mix(ray.rgb,veil.rgb*ray.a,veil.a);
                ray*=half(paperMix);
                half4 rim=amount>0. ? reflectEdge(coord,face) : fixedEdge(coord,face);
                return (rim+ray*(1.-rim.a))*half(min(1.,face.z));
            }
            """;
    // Window-level system blur exposes no texture. Preserve its pixels under
    // the same bevel instead of borrowing a stale wallpaper or sampling the UI.
    public static final String OVER_SYSTEM_BLUR = SURFACE + EDGE + """
            half4 main(float2 coord) {
                float3 face=boundary(coord);
                if (face.z<=0.) return half4(0.);
                half4 rim=fixedEdge(coord,face);
                half4 tint=half4(glint.rgb*.045,.045);
                return (rim+tint*(1.-rim.a))*half(min(1.,face.z));
            }
            """;
    // One page marker and one scene sample for a compact set of equal lenses.
    // Local coordinates drive all optics, only the texture reads move into
    // page coordinates. A gap or an inactive cell passes the scene through.
    public static final String FOLDERS = SURFACE + LENS_SHADER + EDGE + REFLECT + """
            uniform float4 cells[8];
            half4 main(float2 coord) {
                half4 original=paper.eval(coord);
                float3 cell=float3(0.);
                for (int i=0; i<8; ++i) {
                    float3 item=cells[i].xyz;
                    float2 p=abs(coord-item.xy-center);
                    if (item.z>0. && p.x<extent.x && p.y<extent.y) cell=item;
                }
                if (cell.z<=0.) return original;
                float2 local=coord-cell.xy;
                float3 face=boundary(local);
                if (face.z<=0.) return original;
                half4 ray=transmitAt(local,face,-1.,-1.,cell.xy);
                half4 rim=reflectEdgeAt(local,face,cell.xy);
                half3 color=rim.rgb+(ray.rgb+original.rgb*(1.-ray.a))*(1.-rim.a);
                return half4(mix(original.rgb,color,half(min(1.,face.z)*cell.z)),original.a);
            }
            """;
    // SurfaceFlinger supplies one shader in local layer coordinates. Behind replaces
    // its entire crop, so corners outside the lens must return the input unchanged.
    public static final String BEHIND = SURFACE + LENS_SHADER + EDGE + REFLECT + """
            uniform float2 firstCell;
            uniform float rowSpan;
            uniform float cellStep;
            uniform float halfSize;
            uniform float sidePadding;
            uniform float2 dividerGaps;
            uniform float2 frontMin;
            uniform float2 frontMax;
            uniform float visibility;
            uniform float frontFeather;
            half4 main(float2 coord) {
                float3 face=boundary(coord);
                half4 original=paper.eval(coord);
                if (face.z<=0. || visibility<=0.) return original;
                float clearance=-1.,rowClear=-1.;
                float strength=min(1.,face.z);
                float transmission=1.;
                float reflection=1.;
                // A floating app icon can cross the rim from either direction.
                // Exclude it both as a destination and as a source for displaced taps.
                if (frontMax.x>frontMin.x) {
                    float2 gap=max(frontMin-coord,coord-frontMax);
                    clearance=max(gap.x,gap.y);
                    if (clearance<=0.) return original;
                    float fade=smoothstep(0.,max(max(1.,beam*2.),frontFeather),clearance);
                    // A returning icon has a long ramp for specular light. Its
                    // ray is already limited by the nearest obstruction below.
                    // Fading both would make a stationary ray jump on release.
                    if (frontFeather>0. && rowSpan>=0.) reflection=fade;
                    else strength*=fade;
                }
                if (rowSpan>=0.) {
                    float2 p=coord-firstCell;
                    float along=clamp(p.x,0.,rowSpan);
                    p.x-=along;
                    // The full square still bounds the texture taps, even for an
                    // unmasked icon. It must never cut a square notch in the rim.
                    float2 q=abs(p)-halfSize;
                    // Only displaced taps need to avoid the blurred ends of the row.
                    // Keep the original contour for reflections and the top and bottom bevels.
                    rowClear=max(0.,max(q.x-sidePadding,q.y));
                    // Open only the part of a gap that can transmit without
                    // sampling either glyph. Keep the top of the row for badges.
                    // The reflection mask stays continuous across the whole row.
                    float guard=halfSize+sidePadding;
                    if (cellStep>2.*guard && along>0. && along<rowSpan) {
                        // A native separator is already in the input on the foreground fallback.
                        float cell=along/cellStep;
                        float slot=floor(cell)+1.;
                        if (slot!=dividerGaps.x && slot!=dividerGaps.y) {
                            float phase=fract(cell);
                            float gap=min(phase,1.-phase)*cellStep-guard;
                            rowClear=max(rowClear,min(gap,p.y+.5*halfSize));
                        }
                    }
                    clearance=clearance<0.?rowClear:min(clearance,rowClear);
                    float feather=max(1.,min(halfSize*.15,extent.y*.12));
                    transmission=smoothstep(0.,feather,clearance);
                    float r=min(halfSize*.40,corner);
                    float roundGap=length(max(q+r,0.))-r;
                    // A highlight follows the outer contour through both ends.
                    // Fade it towards the row only on the inside of the bevel.
                    float interior=smoothstep(feather*.5,feather,face.z);
                    reflection*=mix(1.,smoothstep(0.,feather,roundGap),interior);
                    if (reflection<=0. && transmission<=0.) return original;
                }
                half4 ray=transmission>0. ? transmit(coord,face,clearance,rowClear)*half(transmission) : half4(0.);
                half4 rim=amount>0. ? reflectEdge(coord,face) : fixedEdge(coord,face);
                rim*=half(reflection);
                half3 color=rim.rgb+(ray.rgb+original.rgb*(1.-ray.a))*(1.-rim.a);
                return half4(mix(original.rgb,color,half(strength*visibility)),original.a);
            }
            """;
}
