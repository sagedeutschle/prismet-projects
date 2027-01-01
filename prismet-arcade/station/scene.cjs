const fs=require('fs'),path=require('path'),{chromium}=require('playwright');
(async()=>{
const b=await chromium.launch({executablePath:process.env.CHROME_BIN,headless:true,args:['--enable-webgl','--enable-unsafe-swiftshader','--use-angle=swiftshader']});
try {
const p=await b.newPage({viewport:{width:540,height:960},serviceWorkers:'block'}),src=process.env.W+'/showcase',st=src+'/tools/station',three=path.dirname(require.resolve('three')),arc=src+'/prismet-site/pages/arcade';
p.on('pageerror',e=>console.log('Error',e.stack.slice(0,550)));p.on('console',e=>console.log(e.text().slice(0,200)));
await p.route('**/*',async r=>{
 const url=new URL(r.request().url()); if(url.hostname!=='scene.invalid')return r.abort(); const f=url.pathname;
 if(f==='/')return r.fulfill({contentType:'text/html',body:'<!DOCTYPE html><style>@font-face{font-family:Barlow;font-weight:800;src:url(/tools/station/media/BarlowCondensed-ExtraBold.ttf)}body{background:#060b20;margin:0}</style><script type=importmap>{"imports":{"three":"/three/three.module.js"}}</script><body></body>'});
 if(process.env.SKIP_MISSING&&f==='/tools/station/cabinet.js')return r.fulfill({contentType:'application/javascript',body:fs.readFileSync(st+'/cabinet.js','utf8').replace("if(!position)throw Error('No clear space in '+b.id);","if(!position){console.log('SKIP',b.id);return;}")});
 if(f==='/tools/station/images.js')return r.fulfill({contentType:'application/javascript',body:"import {catalog} from '/prismet-site/pages/arcade/catalog.js';export const art=Object.fromEntries(catalog.map(g=>[g.id,g.art]))"});
 const file=f.startsWith('/three/')?three+f.slice(6):f.startsWith('/arcade/art/')?arc+f.slice(7):src+f;
 if(![st+'/',three+'/',arc+'/'].some(prefix=>file.startsWith(prefix))||!fs.existsSync(file)){console.log('No file',f);return r.abort()}
 return r.fulfill({path:file});
});
await p.goto('https://scene.invalid');
const details=await p.evaluate(async()=>{
 const T=await import('three'),{street}=await import('/tools/station/scene/street.js'),{pedestrianDeck}=await import('/tools/station/scene/mezzanine.js');
 await document.fonts.load('800 76px Barlow');
 const canvas=document.createElement('canvas');document.body.append(canvas);
 const gpu=new T.WebGLRenderer({canvas,antialias:true,alpha:false,preserveDrawingBuffer:true});
 gpu.setSize(810,1440,false);gpu.outputColorSpace=T.SRGBColorSpace;
 const scene=new T.Scene(),camera=new T.PerspectiveCamera(93.26,.5625,.04,480);
 scene.background=new T.Color(0x060b20);scene.add(new T.HemisphereLight(0xffedec,0x8245b8,2.05));
 function lamp(col,power,x,y,z){const l=new T.DirectionalLight(col,power);l.position.set(x,y,z);scene.add(l)}
 lamp(0xffdda0,2.38,-4,8,2);lamp(0x998bff,1.8,2,4,-6);
 scene.fog=new T.FogExp2(0x401139,.006);
 const deck=pedestrianDeck();deck.reset();
 const city=street(scene,[],[],[],deck);scene.updateMatrixWorld(true);
 const group=scene.getObjectByName('cabinet:chess'), k=group.getWorldPosition(new T.Vector3()), dir=group.getWorldDirection(new T.Vector3());
 window.record=([x,z,p,yaw,t,fov])=>{
 camera.position.set(x,1.67,z); camera.rotation.set(p,yaw,0,'YXZ');camera.fov=fov||93.26;camera.updateProjectionMatrix();camera.updateMatrixWorld();
 city.draw(t,camera); gpu.render(scene,camera);return canvas.toDataURL('image/jpeg',.94).split(',')[1]
 };
 const check=(a,b,c,d)=>{for(let i=0;i<=300;i++)if(!city.canStep(a+(c-a)*i/300,b+(d-b)*i/300))return [i,a+(c-a)*i/300,b+(d-b)*i/300];return 'ok'};
 const cab=[k.x+dir.x*1.74,k.z+dir.z*1.74,-.13,Math.atan2(dir.x,dir.z),5];
 return {revision:T.REVISION,position:k,dir,cab,walk:[check(0,-30,0,-26.5),check(0,-26.5,-29,-26.5),check(-29,-26.5,-29,-30.2),check(-29,-30.2,-29,-24.5),check(-29,-24.5,...cab)]}
});
console.log(JSON.stringify(details));
await p.waitForTimeout(500);
const shots={row:[0,-30,.092,0,2],citadel:[-29,-30.2,.074,Math.PI,3],chess:details.cab,inside:[-29,-24.2,.025,Math.PI+.43,5],street:[0,-46,.20,0,4.5]};
for (const [name,pose] of Object.entries(shots)){
 const data=await p.evaluate(arg=>window.record(arg),pose);fs.writeFileSync(name+'.jpg',Buffer.from(data,'base64'));console.log(name,data.length)
}
}finally{await b.close()}
})()
