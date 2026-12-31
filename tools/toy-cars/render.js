// Renders the toy cars of the map marker. Usage: node render.js <output folder>. See README.md.
const {chromium}=require('playwright'),fs=require('fs');
const SHADER=`#version 300 es
precision highp float; out vec4 o; uniform vec2 R; uniform float H,T; uniform vec3 P; uniform float K,L_,C;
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
 if(K>.5&&K<1.5){d=min(d,rb(p-vec3(0,.98,.72),vec3(.2,.07,.2),.05));}
 return d*.85;}
float wing(vec3 p){if(K>1.5)return 9.;float y=K>.5?1.5:1.12;float z=K>.5?-1.18:-1.36;vec3 q=p-vec3(0,y,z);float d=rb(q,vec3(.74,.035,.17),.03);d=min(d,rb(vec3(abs(q.x)-.6,q.y+.13,q.z),vec3(.03,.15,.1),.02));return d;}
float M;float map(vec3 p){float b=body(p),c=cabin(p),d=smin(b,c,.06);M=1.;if(c<b)M=2.;float w=wing(p);if(w<d){d=w;M=1.;}
 vec3 q=W(p);float t=cy(q,.37,.17,.07);if(t<d){d=t;M=3.;}
 float s=rb(p-vec3(0,.27,0),vec3(.84,.09,1.46),.06);if(s<d){d=s;M=4.;}
 float e=length(vec2(abs(p.x)-.5,p.y-.27))-.075;e=max(e,abs(p.z+1.44)-.1);if(e<d){d=e;M=5.;}
 float m=rb(vec3(abs(p.x)-.93,p.y-.98,p.z-.42),vec3(.1,.075,.06),.05);if(m<d){d=m;M=1.;}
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
 vec3 al=vec3(L_>.5?.62:0.);bool pt=true;float gl=.04+.4*fr,sp=60.;vec3 em=vec3(0);
 if(id==2.){bool glass=false;float y=p.y;
  if(y>.93&&y<1.36){float sidez=p.z+.12;if(abs(n.x)>.6){glass=sidez>-.62+.25*(y-.93)&&sidez<.6-.5*(y-.93)&&abs(sidez+.02)>.035;}else if(n.z<-.2)glass=abs(p.x)<.6-.2*(y-.93);else if(n.z>.2)glass=abs(p.x)<.62-.2*(y-.93);}
  if(glass){pt=false;al=vec3(.015,.02,.028);gl=.3+.6*fr;}}
 if(id==1.){
  if(p.z<-1.2&&abs(p.y-.68)<.085&&abs(p.x)>.4&&abs(p.x)<.82){al=vec3(.5,.01,.01);pt=false;em=vec3(.75,.03,.02);if(abs(abs(p.x)-.61)<.012){al*=.2;em*=.1;}}
  if(p.z<-1.3&&abs(p.y-.6)<.075&&abs(p.x)<.2){al=vec3(.75);gl=.05;pt=false;}
  if(p.z>1.2&&abs(p.y-.62)<.08&&abs(p.x)>.42&&abs(p.x)<.8){al=vec3(.9);pt=false;em=vec3(.6,.58,.5);}
  if(p.z>1.3&&abs(p.y-.5)<.06&&abs(p.x)<.36){al=vec3(.02);pt=false;}
  if(abs(p.z+.08)<1.2&&abs(p.x)>.8&&(abs(p.z-.42)<.011||abs(p.z+.5)<.011)&&p.y>.4&&p.y<.86)al*=.25;
  if(p.z<-1.1&&abs(p.y-.79)<.01&&p.y<.85)al*=.3;}
 if(id==3.){pt=false;vec3 w=W(p);float q=length(w.yz);if(q<.27&&abs(n.x)>.5){float a=atan(w.y,w.z);al=q<.06||q>.225||abs(fract(a/6.2832*5.)-.5)<.17?vec3(.72,.55,.3):vec3(.03);gl=.25;}else{al=vec3(.025);gl=.03;}}
 if(id==4.){al=vec3(.03);gl=.05;pt=false;}
 if(id==5.){al=vec3(.5);gl=.4;pt=false;}
 vec3 col=al*(df*1.45*vec3(1.05,1.,.93)+.38*(.6+.4*n.y)*ao)+env(wr)*gl*ao+em;
 col+=vec3(1.)*pow(max(dot(rf,L),0.),sp)*sh*.7;
 col=col/(1.+col*.28);col=pow(col,vec3(1./2.2));if(L_>1.5)col=pt?vec3(1):vec3(0);acc+=vec4(col,1);}
 o=vec4(acc.rgb/4.,acc.a/4.);}`;
const [out,size='192']=process.argv.slice(2),S=+size,STEP=5,COLS=6,ROWS=7,TILT=58,DROP=0.35;
(async()=>{
 const b=await chromium.launch({args:['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader']}),pg=await b.newPage();
 pg.on('console',m=>{if(!/GPU stall/.test(m.text()))console.log(m.text())});
 for(const [k,name] of ['coupe','hatch','sedan'].entries()){
  const urls=await pg.evaluate(({SHADER,S,STEP,COLS,ROWS,TILT,DROP,k})=>{
   const c=document.createElement('canvas');c.width=c.height=S;const g=c.getContext('webgl2',{premultipliedAlpha:true,preserveDrawingBuffer:true});
   const p=g.createProgram();for(const [t,s] of [[g.VERTEX_SHADER,`#version 300 es
void main(){gl_Position=vec4(vec2(gl_VertexID&1,gl_VertexID>>1)*4.-1.,0,1);}`],[g.FRAGMENT_SHADER,SHADER]]){const x=g.createShader(t);g.shaderSource(x,s);g.compileShader(x);if(!g.getShaderParameter(x,g.COMPILE_STATUS))console.log(g.getShaderInfoLog(x));g.attachShader(p,x)}
   g.linkProgram(p);g.useProgram(p);g.viewport(0,0,S,S);const u=(n,...v)=>g['uniform'+v.length+'f'](g.getUniformLocation(p,n),...v);
   u('R',S,S);u('K',k);
   const px=(h,t,l)=>{u('H',h*Math.PI/180);u('T',t);u('C',t?DROP:0);u('L_',l);g.clear(16384);g.drawArrays(g.TRIANGLES,0,3);const a=new Uint8Array(S*S*4);g.readPixels(0,0,S,S,g.RGBA,g.UNSIGNED_BYTE,a);return a};
   const sheets=[0,1].map(()=>{const s=document.createElement('canvas');s.width=S*COLS;s.height=S*ROWS;return s});
   const n=180/STEP+1;
   for(let i=0;i<=n;i++){const h=i<n?i*STEP:0,t=i<n?TILT:0,base=px(h,t,0),lit=px(h,t,1),mask=px(h,t,2);
    const im=[new ImageData(S,S),new ImageData(S,S)];
    for(let y=0;y<S;y++)for(let x=0;x<S;x++){const s=((S-1-y)*S+x)*4,d=(y*S+x)*4,a=base[s+3];if(!a)continue;
     // The canvas wants plain, not premultiplied, colors.
     for(let q=0;q<3;q++){im[0].data[d+q]=Math.min(255,base[s+q]*255/a);im[1].data[d+q]=mask[s]?Math.min(255,Math.max(0,lit[s+q]-base[s+q])*255/a):0}
     im[0].data[d+3]=a;im[1].data[d+3]=255;}
    [0,1].forEach(j=>sheets[j].getContext('2d').putImageData(im[j],i%COLS*S,Math.floor(i/COLS)*S));}
   const x=sheets[1].getContext('2d');x.globalCompositeOperation='destination-over';x.fillStyle='#000';x.fillRect(0,0,S*COLS,S*ROWS);
   return sheets.map(s=>s.toDataURL('image/webp',0.86));
  },{SHADER,S,STEP,COLS,ROWS,TILT,DROP,k});
  urls.forEach((d,j)=>fs.writeFileSync(`${out}/${name}-${j?'paint':'base'}.webp`,Buffer.from(d.split(',')[1],'base64')));
 }
 await b.close();
})().catch(e=>{console.error(e);process.exit(1)});
