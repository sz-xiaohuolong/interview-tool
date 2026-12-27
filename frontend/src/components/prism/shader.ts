export const VERT = `#version 300 es
in vec2 a; void main(){ gl_Position = vec4(a,0.,1.); }`

export const FRAG = `#version 300 es
precision highp float;
out vec4 frag;
uniform vec2 uRes;
uniform vec2 uCenter;   // 晶体中心（0..1，左下原点）
uniform float uScale;   // 晶体半径占画布高度的比例
uniform float uTime;
uniform float uDark;
uniform float uEnergy;
uniform float uBeam;
uniform mat3 uRot;
uniform vec4 uP[47];
uniform vec3 uCol[5];
uniform float uGlow[5];

const float CAM = 5.2;

float box(vec3 d, vec3 c, vec3 up, vec2 size, float soft){
  float k = dot(d,c); if(k<=0.02) return 0.;
  vec3 r = normalize(cross(up,c)); vec3 u = cross(c,r);
  vec2 q = abs(vec2(dot(d,r),dot(d,u))/k) - size;
  return smoothstep(soft,-soft,max(q.x,q.y));
}

vec3 envLight(vec3 d){
  vec3 col = mix(vec3(.60,.66,.71), vec3(.90,.925,.94), smoothstep(-.8,.55,d.y));
  col = mix(col, vec3(.925,.94,.95), smoothstep(-.2,-.95,d.z)*.75);
  // 黑旗：给透明玻璃勾出墨线
  col = mix(col, vec3(.055,.085,.115), .93*box(d,normalize(vec3(1.,.12,.12)),vec3(0,1,0),vec2(.20,1.3),.07));
  col = mix(col, vec3(.09,.13,.17), .85*box(d,normalize(vec3(-1.,-.35,-.25)),vec3(0,1,0),vec2(.16,1.1),.08));
  col = mix(col, vec3(.12,.17,.21), .75*box(d,normalize(vec3(.1,-1.,.25)),vec3(0,0,1),vec2(1.0,.22),.10));
  col = mix(col, vec3(.16,.21,.26), .60*box(d,normalize(vec3(.35,.5,-1.)),vec3(0,1,0),vec2(.10,.9),.06));
  // 柔光箱
  col += 1.25*box(d,normalize(vec3(-.55,.9,.65)),vec3(0,1,0),vec2(.55,.34),.05);
  col += .70*box(d,normalize(vec3(.75,.55,.75)),vec3(0,1,0),vec2(.12,.6),.05);
  col += vec3(.55,.42,.28)*box(d,normalize(vec3(-.8,-.5,.5)),vec3(0,1,0),vec2(.4,.14),.14);
  return col;
}
vec3 envDark(vec3 d){
  vec3 col = mix(vec3(.020,.028,.037), vec3(.085,.112,.138), smoothstep(-.7,.9,d.y));
  // 背光：让玻璃透出一层冷灰，而不是死黑
  col += vec3(.20,.255,.31)*smoothstep(.15,1.,-d.z)*(.55+.45*smoothstep(-.6,.6,d.y+d.x*.4));
  col += vec3(1.45,1.52,1.6)*box(d,normalize(vec3(-.6,.85,.55)),vec3(0,1,0),vec2(.55,.22),.06);
  col += vec3(1.05,1.18,1.3)*box(d,normalize(vec3(.95,.25,.35)),vec3(0,1,0),vec2(.09,1.0),.04);
  col += vec3(.70,.80,.90)*box(d,normalize(vec3(-.95,-.15,-.25)),vec3(0,1,0),vec2(.12,.9),.06);
  col += vec3(.95,1.05,1.15)*box(d,normalize(vec3(.25,.5,-1.)),vec3(0,1,0),vec2(.55,.09),.05);
  col += vec3(.55,.64,.74)*box(d,normalize(vec3(-.45,-.35,-1.)),vec3(0,1,0),vec2(.07,.7),.05);
  col += vec3(.42,.50,.58)*box(d,normalize(vec3(.1,-1.,.1)),vec3(0,0,1),vec2(.7,.16),.12);
  return col*(1.+uEnergy*.45);
}
vec3 env(vec3 d){ return uDark<.01 ? envLight(d) : uDark>.99 ? envDark(d) : mix(envLight(d),envDark(d),uDark); }

vec3 spectral(float t){ // 0 红 → 1 紫
  return clamp(vec3(1.-abs(t-.12)*2.3, 1.-abs(t-.47)*2.5, 1.-abs(t-.84)*2.4),0.,1.);
}

vec3 trace(vec3 p, vec3 d, float ior){
  vec3 col=vec3(0.), thr=vec3(1.);
  for(int b=0;b<6;b++){
    float t=1e5; int id=0;
    for(int i=0;i<17;i++){
      float den=dot(uP[i].xyz,d);
      if(den>1e-5){ float q=(uP[i].w-dot(uP[i].xyz,p))/den; if(q<t){t=q;id=i;} }
    }
    t=max(t,0.); p+=d*t;
    thr*=mix(exp(-t*vec3(.105,.050,.036)), exp(-t*vec3(.13,.07,.05)), uDark);
    vec3 n=uP[id].xyz;
    if(id<15){
      int f=id%5; float g=uGlow[f];
      col+=thr*uCol[f]*g*mix(.10,.34,uDark);
      thr*=mix(vec3(1.),uCol[f]*1.35+.12,clamp(g*.62,0.,.9));
    }
    vec3 o=refract(d,-n,ior);
    if(dot(o,o)>0.){
      float c=1.-abs(dot(o,n)); float F=.04+.96*c*c*c*c*c;
      col+=thr*(1.-F)*env(uRot*o); thr*=F;
      if(thr.g<.03) return col;
    }
    d=reflect(d,n);
  }
  return col+thr*env(uRot*d)*.7;
}

float hash(vec2 p){ return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453); }

// 折射到桌面上的光谱
vec4 caustic(vec2 q){
  vec2 L=normalize(vec2(.80,-.60)); vec2 M=vec2(-L.y,L.x);
  vec2 o=q-L*.35;
  float u=dot(o,L), v=dot(o,M);
  if(u<.02) return vec4(0.);
  float a=v/(u+.55);
  float w=(a+.36)/.72;
  float inside=smoothstep(0.,.14,w)*smoothstep(1.,.86,w);
  float lines=.62+.38*sin(a*34.+uTime*.10+sin(u*2.1+uTime*.07)*.9);
  lines*=.70+.30*sin(a*71.-uTime*.13+u*1.3);
  float fall=smoothstep(.25,.95,u)*exp(-max(u-.8,0.)*mix(.95,.62,uDark));
  vec3 c=vec3(0.);
  float x=clamp(1.-w,0.,1.)*4.; int k=int(floor(x)); float f=smoothstep(0.,1.,fract(x));
  int k2=min(k+1,4); c=mix(uCol[k],uCol[k2],f);
  float g=mix(uGlow[k],uGlow[k2],f);
  float I=inside*lines*fall*uBeam*(1.+g*.9+uEnergy*.8);
  return vec4(c,I);
}

void main(){
  vec2 px=(gl_FragCoord.xy-uCenter*uRes)/(uScale*uRes.y);
  vec3 ro=vec3(0,0,CAM), rd=normalize(vec3(px,-CAM));
  mat3 Rt=transpose(uRot);
  vec3 p0=Rt*ro, d=Rt*rd;
  float t0=-1e5,t1=1e5; int id=0;
  for(int i=0;i<47;i++){
    float den=dot(uP[i].xyz,d), dist=uP[i].w-dot(uP[i].xyz,p0);
    float t=dist/den;
    if(den<0.){ if(t>t0){t0=t;id=i;} } else t1=min(t1,t);
  }
  // 背景：投影 + 光谱
  vec4 bg=vec4(0.);
  {
    vec2 s=px-vec2(.20,-.34);
    float sh=exp(-dot(s*vec2(.85,1.25),s*vec2(.85,1.25))*1.7)*.30*(1.-uDark);
    bg=vec4(vec3(.16,.23,.30)*sh,sh);
    vec4 ca=caustic(px);
    float a=min(ca.a*mix(.92,.0,uDark),.85);
    vec3 lit=mix(ca.rgb,vec3(1.),.24);
    bg=vec4(bg.rgb*(1.-a)+lit*a, bg.a*(1.-a)+a);
    bg.rgb+=ca.rgb*ca.a*.62*uDark;
    float halo=exp(-dot(px,px)*.85)*uDark;
    vec3 hc=vec3(0.); for(int i=0;i<5;i++) hc+=uCol[i]*uGlow[i];
    bg.rgb+=halo*(vec3(.030,.042,.055)+hc*.10)*(1.+uEnergy);
  }
  vec4 outc=bg;
  float cover=smoothstep(0.,.03,t1-t0);
  if(cover>0.){
    vec3 p=p0+d*t0, n=uP[id].xyz;
    float c=1.-abs(dot(d,n)); float F=.045+.955*c*c*c*c*c;
    vec3 col=vec3(0.), ws=vec3(0.);
    float j=(hash(gl_FragCoord.xy)-.5)*.14;
    for(int k=0;k<7;k++){
      float t=(float(k)+.5)/7.+j; float ior=1.47+.115*t;
      vec3 w=spectral(clamp(t,0.,1.));
      col+=w*trace(p+d*1e-4,refract(d,n,1./ior),ior); ws+=w;
    }
    col/=ws;
    vec3 rf=env(uRot*reflect(d,n));
    col=col*(1.-F)+rf*F*1.15;
    if(id>=17) col=mix(col, rf*1.05+mix(.10,.16,uDark), .52);          // 倒角高光
    if(id<15){ int f=id%5; col+=uCol[f]*uGlow[f]*mix(.05,.10,uDark); }
    col=mix(col, col*col*(3.-2.*min(col,vec3(1.))), .28);
    col=col/(1.+max(col-.92,0.)*.55);
    outc=mix(bg,vec4(col,1.),cover);
  }
  outc.rgb+=(hash(gl_FragCoord.xy+7.)-.5)/255.*outc.a;
  frag=outc;
}`
