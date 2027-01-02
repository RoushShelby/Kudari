// Renders the toy cars of the map marker. Usage: node render.js <output folder>. See README.md.
const {chromium}=require('playwright'),fs=require('fs');
const SHADER=`#version 300 es
precision highp float; out vec4 o; uniform vec2 R; uniform float H,T; uniform vec3 P; uniform float K,L_,C,S_,V_;
float rb(vec3 p,vec3 b,float r){vec3 q=abs(p)-b+r;return length(max(q,0.))+min(max(q.x,max(q.y,q.z)),0.)-r;}
float smin(float a,float b,float k){float h=max(k-abs(a-b),0.)/k;return min(a,b)-h*h*k*.25;}
float smax(float a,float b,float k){return -smin(-a,-b,k);}
float cy(vec3 p,float r,float h,float e){vec2 d=vec2(length(p.yz)-r+e,abs(p.x)-h+e);return min(max(d.x,d.y),0.)+length(max(d,0.))-e;}
float cabin(vec3 p){float y=p.y-.82;vec3 q=p;q.x*=1.+.32*y;float zc=K>1.5?-.16:-.12;float f=q.z-zc;q.z=f>0.?f*(1.+.75*max(y,0.)):f*(1.+(K>1.5?.42:K>.5?.22:.75)*max(y,0.));return rb(q-vec3(0,K<.5?1.0:1.05,0),vec3(.8,K<.5?.38:.42,.86),.2)*.72;}
vec3 W(vec3 p){return vec3(abs(p.x)-.78,p.y-.36,abs(p.z)-.88);}
float body(vec3 p){vec3 q=p;q.x*=1.+.06*q.z*q.z;float top=.08*smoothstep(.2,1.4,q.z);
 float d=rb(q-vec3(0,.56-top*.5,0),vec3(.88,.32-top*.5,1.42),.2);
 vec3 w=W(p);d=smin(d,length((w-vec3(.0,.1,0))/vec3(1.,1.05,1.2))-.44,.22);
 d=smax(d,-(cy(w-vec3(.12,0,0),.43,.3,.03)),.05);
 if(S_>.5){d=min(d,rb(p-vec3(0,K>.5&&K<1.5?.98:.93,.72),vec3(.2,.07,.2),.05));}
 return d*.85;}
float wing(vec3 p){if(V_<.5)return 9.;bool hi=K>.5&&K<1.5;float y=hi?1.5:1.12;float z=hi?-1.18:-1.36;vec3 q=p-vec3(0,y,z);float d=rb(q,vec3(.74,.035,.17),.03);d=min(d,rb(vec3(abs(q.x)-.6,q.y+.13,q.z),vec3(.03,.15,.1),.02));return d;}
float b3(vec2 p){const int N_=12;vec2 v[N_]=vec2[N_](vec2(1.340,0.330),vec2(1.330,0.660),vec2(1.312,0.718),vec2(1.281,0.754),vec2(1.200,0.790),vec2(1.082,0.836),vec2(0.914,0.882),vec2(0.620,0.920),vec2(-1.100,0.980),vec2(-1.310,0.970),vec2(-1.350,0.700),vec2(-1.320,0.350));float d=dot(p-v[0],p-v[0]);float s=1.;for(int i=0,j=N_-1;i<N_;j=i,i++){vec2 e=v[j]-v[i],w=p-v[i];vec2 b=w-e*clamp(dot(w,e)/dot(e,e),0.,1.);d=min(d,dot(b,b));bvec3 c=bvec3(p.y>=v[i].y,p.y<v[j].y,e.x*w.y>e.y*w.x);if(all(c)||all(not(c)))s*=-1.;}return s*sqrt(d);}
float b4(vec2 p){const int N_=7;vec2 v[N_]=vec2[N_](vec2(1.330,0.420),vec2(1.320,0.840),vec2(1.200,0.950),vec2(0.660,1.030),vec2(-1.300,1.080),vec2(-1.360,0.800),vec2(-1.330,0.420));float d=dot(p-v[0],p-v[0]);float s=1.;for(int i=0,j=N_-1;i<N_;j=i,i++){vec2 e=v[j]-v[i],w=p-v[i];vec2 b=w-e*clamp(dot(w,e)/dot(e,e),0.,1.);d=min(d,dot(b,b));bvec3 c=bvec3(p.y>=v[i].y,p.y<v[j].y,e.x*w.y>e.y*w.x);if(all(c)||all(not(c)))s*=-1.;}return s*sqrt(d);}
float c3(vec2 p){const int N_=12;vec2 v[N_]=vec2[N_](vec2(0.660,0.840),vec2(0.080,1.300),vec2(-0.033,1.349),vec2(-0.112,1.353),vec2(-0.200,1.345),vec2(-0.306,1.344),vec2(-0.421,1.332),vec2(-0.560,1.290),vec2(-0.756,1.196),vec2(-0.974,1.072),vec2(-1.130,0.970),vec2(-1.130,0.840));float d=dot(p-v[0],p-v[0]);float s=1.;for(int i=0,j=N_-1;i<N_;j=i,i++){vec2 e=v[j]-v[i],w=p-v[i];vec2 b=w-e*clamp(dot(w,e)/dot(e,e),0.,1.);d=min(d,dot(b,b));bvec3 c=bvec3(p.y>=v[i].y,p.y<v[j].y,e.x*w.y>e.y*w.x);if(all(c)||all(not(c)))s*=-1.;}return s*sqrt(d);}
float c4(vec2 p){const int N_=10;vec2 v[N_]=vec2[N_](vec2(0.700,0.950),vec2(0.220,1.480),vec2(0.117,1.536),vec2(0.033,1.539),vec2(-0.100,1.530),vec2(-0.331,1.534),vec2(-0.609,1.528),vec2(-0.850,1.480),vec2(-1.260,1.060),vec2(-1.260,0.950));float d=dot(p-v[0],p-v[0]);float s=1.;for(int i=0,j=N_-1;i<N_;j=i,i++){vec2 e=v[j]-v[i],w=p-v[i];vec2 b=w-e*clamp(dot(w,e)/dot(e,e),0.,1.);d=min(d,dot(b,b));bvec3 c=bvec3(p.y>=v[i].y,p.y<v[j].y,e.x*w.y>e.y*w.x);if(all(c)||all(not(c)))s*=-1.;}return s*sqrt(d);}

float ex(float d,float x,float w,float r){vec2 q=vec2(d,abs(x)-w);return length(max(q+vec2(0,r),0.))+min(max(q.x,q.y+r),0.)-r;}
float body2(vec3 p){float w=.86-.07*smoothstep(.7,1.5,abs(p.z))-.05*smoothstep(.6,1.,p.y)*1.; float d=ex(K>3.5?b4(p.zy):b3(p.zy),p.x,w,.1)-.0;
 vec3 q=W(p);d=smin(d,length((q-vec3(-.02,.14,0))/vec3(1.,1.,1.25))-.42,.16);
 d=smax(d,-(cy(q-vec3(.12,0,0),.445,.3,.03)),.04);
 if(S_>.5){vec3 h=p-vec3(0,K>3.5?1.035:.925,.80);h.yz=mat2(.975,.22,-.22,.975)*h.yz;float sc=rb(h,vec3(.27,.095,.21),.05);d=smin(d,sc,.03);}
 return d*.85;}
float cab2(vec3 p){float y=p.y-.9;float w=.79-.34*max(y,0.);return ex(K>3.5?c4(p.zy):c3(p.zy),p.x,w,.09)*.8-.03;}
float wing2(vec3 p){if(V_<.5)return 9.;if(K>3.5){return rb(p-vec3(0,1.5,-1.0),vec3(.56,.03,.14),.03);}vec3 q=p-vec3(0,1.15,-1.27);q.y+=.12*q.x*q.x;q.yz=mat2(.97,-.2,.2,.97)*q.yz;float d=rb(q,vec3(.72,.03,.13),.03);d=min(d,rb(vec3(abs(q.x)-.58,q.y+.09,q.z),vec3(.035,.1,.07),.02));return d;}
float M;float map(vec3 p){bool nw=K>2.5;float b=nw?body2(p):body(p),c=nw?cab2(p):cabin(p),d=smin(b,c,.06);M=1.;if(c<b)M=2.;float w=nw?wing2(p):wing(p);if(w<d){d=w;M=1.;}
 vec3 q=W(p);float t=cy(q,.37,.17,.07);if(t<d){d=t;M=3.;}
 float s=(nw?rb(p-vec3(0,.3,0),vec3(.84,.08,1.36),.05):rb(p-vec3(0,.27,0),vec3(.84,.09,1.46),.06));if(s<d){d=s;M=4.;}
 float e=nw?length(vec2(abs(abs(p.x)-.5)-.085,p.y-.32))-.06:length(vec2(abs(p.x)-.5,p.y-.27))-.075;e=max(e,abs(p.z+(nw?1.36:1.44))-.08);if(e<d){d=e;M=5.;}
 float m=rb(vec3(abs(p.x)-(nw?.87:.93),p.y-(nw?(K>3.5?1.13:1.02):.98),p.z-.42),vec3(.1,.075,.06),.05);if(m<d){d=m;M=1.;}
 return d;}
vec3 N(vec3 p){vec2 e=vec2(.0015,0);return normalize(vec3(map(p+e.xyy)-map(p-e.xyy),map(p+e.yxy)-map(p-e.yxy),map(p+e.yyx)-map(p-e.yyx)));}
vec3 env(vec3 d){float h=d.y;vec3 c=mix(vec3(.10,.10,.12),vec3(.45,.5,.58),smoothstep(-.1,.7,h));c+=vec3(1.5)*smoothstep(.72,.9,h)*smoothstep(.75,.3,abs(d.x));c+=vec3(.5,.48,.45)*smoothstep(.03,.0,abs(h-.12));return c;}
void main(){vec4 acc=vec4(0);for(int k=0;k<4;k++){vec2 uv=(gl_FragCoord.xy+vec2(k&1,k>>1)*.5-R*.5)/R.y*3.9;uv.y+=C;
 float el=radians(90.-T);vec3 f=-vec3(0,sin(el),-cos(el));f=vec3(0,-sin(el),cos(el));vec3 r=vec3(1,0,0),u=vec3(0,cos(el),sin(el));
 vec3 ro=vec3(0,.0,0)-f*9.+r*uv.x+u*uv.y,rd=f;float c=cos(H),s=sin(H);mat3 m=mat3(c,0,s,0,1,0,-s,0,c);mat3 mi=transpose(m);ro=m*ro;rd=m*rd;
 float t=4.;float d;bool hit=false;for(int i=0;i<160;i++){vec3 p=ro+rd*t;d=map(p);if(d<.0015){hit=true;break;}t+=d*.8;if(t>16.)break;}
 if(!hit){float tg=-ro.y/rd.y;vec3 g=ro+rd*tg;float q=rb(vec3(g.x,0,g.z),vec3(.86,.1,1.36),.1);float a=.62*exp(-max(q,0.)*max(q,0.)*14.)*step(0.,1.);acc+=vec4(0,0,0,a);continue;}
 vec3 p=ro+rd*t;map(p);float id=M;vec3 n=N(p);vec3 L=normalize(mi*vec3(0));L=m*normalize(vec3(0.,.9,-.42));
 float ao=clamp(map(p+n*.12)/.12,0.,1.)*.5+.5;ao*=clamp(map(p+n*.35)/.35,0.,1.)*.4+.6;
 float sh=1.;{float tt=.03;for(int i=0;i<24;i++){float h=map(p+L*tt);sh=min(sh,8.*h/tt);tt+=clamp(h,.02,.2);if(sh<.01)break;}sh=clamp(sh,0.,1.);}
 float df=max(dot(n,L),0.)*sh;vec3 rf=reflect(rd,n);vec3 wr=mi*rf;float fr=pow(1.-max(dot(n,-rd),0.),4.);
 vec3 al=vec3(L_==1.?.62:0.);bool pt=true;float gl=K>2.5?.03+.3*fr:.05+.45*fr,sp=60.;vec3 em=vec3(0);
 if(id==2.&&K>2.5){float e=K>3.5?c4(p.zy):c3(p.zy);float bl=K>3.5?1.1:.985;bool g=false;
  if(abs(n.x)>.55)g=e<-.045&&p.y>bl&&abs(p.z+.22)>.03&&(K<3.5?abs(p.z+.78+.5*(p.y-1.))>.012:abs(p.z+.84)>.03);
  else if(abs(n.z)>.3)g=p.y>bl&&abs(p.x)<.69-.34*(p.y-.9);
  if(g){pt=false;al=vec3(.012,.016,.022);gl=.07+.25*fr;}}
 if(id==2.&&K<2.5){bool glass=false;float y=p.y;
  if(y>.93&&y<1.36){float sidez=p.z+.12;if(abs(n.x)>.6){glass=sidez>-.62+.25*(y-.93)&&sidez<.6-.5*(y-.93)&&abs(sidez+.02)>.035;}else if(n.z<-.2)glass=abs(p.x)<.6-.2*(y-.93);else if(n.z>.2)glass=abs(p.x)<.62-.2*(y-.93);}
  if(glass){pt=false;al=vec3(.015,.02,.028);gl=.3+.6*fr;}}
 if(id==1.&&K>2.5){float o=K>3.5?.1:0.;float ax=abs(p.x);
  if(p.z<-1.12&&abs(p.y-.81-o-.06*(ax-.6))<.075&&ax>.42&&p.y<1.05+o){al=vec3(.5,.01,.01);pt=false;em=vec3(.75,.03,.02);if(abs(p.y-.81-o)<.01||abs(ax-.6)<.01){al*=.2;em*=.15;}}
  if(p.z<-1.25&&abs(p.y-.6-o)<.07&&ax<.19){al=vec3(.75);gl=.05;pt=false;}
  if(p.z<-1.2&&p.y<.44+o){al=vec3(.03);pt=false;}
  if(p.z>1.08&&abs(p.y-.72-o-.14*(ax-.6))<.042&&ax>.5&&p.z>1.12){al=vec3(.9);pt=false;em=vec3(.6,.58,.5);}
  if(p.z>1.2&&abs(p.y-.66-o)<.06&&ax<.3){al=vec3(.02);pt=false;}
  if(p.z>1.2&&p.y<.5+o&&ax<.55){al=vec3(.02);pt=false;}
  if(S_>.5&&p.z>.96&&p.z<1.05&&ax<.22&&p.y>.9+(K>3.5?.11:0.)&&n.z>.4){al=vec3(.01);pt=false;gl=.02;}
  if(ax>.75&&n.y<.6&&p.y>.42&&p.y<.97+o&&(abs(p.z-.45)<.01||abs(p.z+.22)<.01||(abs(p.z+.74)<.01&&p.y>.75)))al*=.2;
  if(ax>.75&&abs(p.y-.84-o)<.016&&(abs(p.z+.12)<.06||abs(p.z+.62)<.06))al*=.25;
  if(p.z<-1.25&&abs(p.y-.92-o)<.008)al*=.3;}
 if(id==1.&&K<2.5){
  if(p.z<-1.2&&abs(p.y-.68)<.085&&abs(p.x)>.4&&abs(p.x)<.82){al=vec3(.5,.01,.01);pt=false;em=vec3(.75,.03,.02);if(abs(abs(p.x)-.61)<.012){al*=.2;em*=.1;}}
  if(p.z<-1.3&&abs(p.y-.6)<.075&&abs(p.x)<.2){al=vec3(.75);gl=.05;pt=false;}
  if(p.z>1.2&&abs(p.y-.62)<.08&&abs(p.x)>.42&&abs(p.x)<.8){al=vec3(.9);pt=false;em=vec3(.6,.58,.5);}
  if(p.z>1.3&&abs(p.y-.5)<.06&&abs(p.x)<.36){al=vec3(.02);pt=false;}
  if(abs(p.z+.08)<1.2&&abs(p.x)>.8&&(abs(p.z-.42)<.011||abs(p.z+.5)<.011)&&p.y>.4&&p.y<.86)al*=.25;
  if(p.z<-1.1&&abs(p.y-.79)<.01&&p.y<.85)al*=.3;}
 if(id==3.){pt=false;vec3 w=W(p);float q=length(w.yz);if(K>2.5&&q<.3&&abs(n.x)>.5){float a=atan(w.y,w.z);float k=abs(fract(a/6.2832*10.)-.5)*6.2832/10.*q;al=q<.05||q>.268||k<.024?vec3(L_==2.?.8:0.):vec3(.02);gl=.25;}else if(q<.27&&abs(n.x)>.5){float a=atan(w.y,w.z);al=q<.06||q>.225||abs(fract(a/6.2832*5.)-.5)<.17?vec3(L_==2.?.8:0.):vec3(.03);gl=.25;}else{al=vec3(.025);gl=.03;}}
 if(id==4.){al=vec3(.03);gl=.05;pt=false;}
 if(id==5.){al=vec3(.5);gl=.4;pt=false;}
 vec3 col=al*(df*1.45*vec3(1.05,1.,.93)+.38*(.6+.4*n.y)*ao)+env(wr)*gl*ao+em;
 col+=vec3(1.)*pow(max(dot(rf,L),0.),sp)*sh*(K>2.5?.22:.7);
 col=col/(1.+col*.28);col=pow(col,vec3(1./2.2));acc+=vec4(col,1);}
 o=vec4(acc.rgb/4.,acc.a/4.);}`;
const [out,size='192']=process.argv.slice(2),S=+size,STEP=5,COLS=6,ROWS=7,TILT=58,DROP=0.35;
(async()=>{
 const b=await chromium.launch({args:['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader']}),pg=await b.newPage();
 pg.on('console',m=>{if(!/GPU stall/.test(m.text()))console.log(m.text())});
 for(const [k,name] of ['coupe','hatch','sedan','sport','suv'].entries()){
  const files=await pg.evaluate(({SHADER,S,STEP,COLS,ROWS,TILT,DROP,k})=>{
   const c=document.createElement('canvas');c.width=c.height=S;const g=c.getContext('webgl2',{premultipliedAlpha:true,preserveDrawingBuffer:true});
   const p=g.createProgram();for(const [t,s] of [[g.VERTEX_SHADER,`#version 300 es
void main(){gl_Position=vec4(vec2(gl_VertexID&1,gl_VertexID>>1)*4.-1.,0,1);}`],[g.FRAGMENT_SHADER,SHADER]]){const x=g.createShader(t);g.shaderSource(x,s);g.compileShader(x);if(!g.getShaderParameter(x,g.COMPILE_STATUS))console.log(g.getShaderInfoLog(x));g.attachShader(p,x)}
   g.linkProgram(p);g.useProgram(p);g.viewport(0,0,S,S);const u=(n,...v)=>g['uniform'+v.length+'f'](g.getUniformLocation(p,n),...v);
   u('R',S,S);u('K',k);
   const px=l=>{u('L_',l);g.clear(16384);g.drawArrays(g.TRIANGLES,0,3);const a=new Uint8Array(S*S*4);g.readPixels(0,0,S,S,g.RGBA,g.UNSIGNED_BYTE,a);return a};
   // Without paint, and how much light white paint and white wheels add to that.
   const car=(scoop,wing)=>{u('S_',scoop);u('V_',wing);return [px(0),px(1),px(2)]};
   const sheets={};
   const put=(name,i,im)=>{if(!sheets[name]){const s=document.createElement('canvas');s.width=S*COLS;s.height=S*ROWS;sheets[name]=s}
    sheets[name].getContext('2d').putImageData(im,i%COLS*S,Math.floor(i/COLS)*S)};
   const n=180/STEP+1;
   for(let i=0;i<=n;i++){const t=i<n?TILT:0;u('H',(i<n?i*STEP:0)*Math.PI/180);u('T',t);u('C',t?DROP:0);
    const plain=car(0,0);
    // A part's sheets hold only the pixels that it changes.
    for(const [prefix,a] of [['',plain],['scoop-',car(1,0)],['wing-',car(0,1)]]){
     const im=[0,1,2].map(()=>new ImageData(S,S));
     for(let y=0;y<S;y++)for(let x=0;x<S;x++){const s=((S-1-y)*S+x)*4,d=(y*S+x)*4,al=a[0][s+3];
      const same=prefix&&a.every((v,j)=>[0,1,2,3].every(q=>Math.abs(v[s+q]-plain[j][s+q])<4));
      if(!prefix)im[1].data[d+3]=im[2].data[d+3]=255;
      if(!al||same)continue;
      im[1].data[d+3]=im[2].data[d+3]=255;im[0].data[d+3]=al;
      // The canvas wants plain, not premultiplied, colors.
      for(let q=0;q<3;q++){im[0].data[d+q]=Math.min(255,a[0][s+q]*255/al);for(const j of [1,2])im[j].data[d+q]=Math.min(255,Math.max(0,a[j][s+q]-a[0][s+q])*255/al)}}
     put(prefix+'base',i,im[0]);put(prefix+'paint',i,im[1]);if(!prefix)put('wheels',i,im[2]);}}
   return Object.entries(sheets).map(([name,s])=>[name,s.toDataURL('image/webp',0.86)]);
  },{SHADER,S,STEP,COLS,ROWS,TILT,DROP,k});
  for(const [part,d] of files)fs.writeFileSync(`${out}/${name}-${part}.webp`,Buffer.from(d.split(',')[1],'base64'));
 }
 await b.close();
})().catch(e=>{console.error(e);process.exit(1)});
