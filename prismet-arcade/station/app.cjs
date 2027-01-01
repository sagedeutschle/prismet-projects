const fs=require('fs'),path=require('path'),{chromium}=require('playwright');
(async()=>{
const b=await chromium.launch({executablePath:process.env.CHROME_BIN,headless:true,args:['--enable-webgl','--enable-unsafe-swiftshader','--use-angle=swiftshader']});
try {
const p=await b.newPage({viewport:{width:432,height:768},colorScheme:'dark',deviceScaleFactor:1.5,serviceWorkers:'block'}),src=process.env.W+'/showcase',st=src+'/tools/station',three=path.dirname(require.resolve('three')),arc=src+'/prismet-site/pages/arcade';
p.on('pageerror',e=>console.log('Error',e.stack.slice(0,550)));p.on('console',e=>console.log(e.text().slice(0,200)));
await p.route('**/*',async r=>{
 const url=new URL(r.request().url()); if(url.hostname!=='scene.invalid')return r.abort(); const f=url.pathname;
 if(['/arcade/station.js','/arcade/station.css','/arcade/BarlowCondensed-ExtraBold.ttf'].includes(f))return r.fulfill({path:path.resolve(arc,path.basename(f))}); if(['/assets/fonts/Marcellus.woff2','/assets/fonts/MartianMono.woff2','/assets/fonts/HankenGrotesk.woff2','/assets/fonts/Unbounded.woff2'].includes(f)) return r.fulfill({path:src+f});
 if(f==='/'){
 const html=process.env.BUILT?fs.readFileSync(process.env.BUILT,'utf8'):fs.readFileSync(st+'/station.html','utf8').replace('<!--STYLE-->','<link rel=stylesheet href="/tools/station/base.css"><link rel=stylesheet href="/tools/station/station.css">').replace('<!--SCRIPT-->','<script type=importmap>{"imports":{"three":"/three/three.module.js"}}</script><script type=module src="/tools/station/app.js"></script>');
 return r.fulfill({contentType:'text/html',body:html})}
 if(f==='/tools/station/BarlowCondensed-ExtraBold.ttf')return r.fulfill({path:st+'/media/BarlowCondensed-ExtraBold.ttf'});
 if(f==='/tools/station/images.js')return r.fulfill({contentType:'application/javascript',body:"import {catalog} from '/prismet-site/pages/arcade/catalog.js';export const art=Object.fromEntries(catalog.map(g=>[g.id,g.art]));export const pictures={station:'/tools/station/media/station.webp',orbit:'/tools/station/media/orbit.webp',casino:'/tools/station/media/casino.webp'};"});
 const pg=src+'/prismet-site/pages',file=f==='/arcade/chess'?arc+'/game.html':f.startsWith('/three/')?three+f.slice(6):f.startsWith('/tools/')||f.startsWith('/prismet-site/')?src+f:f.startsWith('/site.')?src+'/prismet-site/src'+f:pg+f;
 if(![st+'/',three+'/',arc+'/',pg+'/art/',pg+'/prismet-mark.svg',src+'/prismet-site/src/site.'].some(prefix=>file.startsWith(prefix))||!fs.existsSync(file)){console.log('No file',f.slice(0,100));return r.abort()}
 return r.fulfill({path:file});
});
p.setDefaultTimeout(30000);
const shot=async name=>{await p.waitForTimeout(450); await p.screenshot({path:(process.env.PREFIX||'local-')+name+'.jpg',quality:94})};
await p.goto('https://scene.invalid');await p.locator('[data-wing=agents]').waitFor();
console.log((await p.locator('body').innerText()).slice(0,270));
await p.waitForTimeout(900);await shot('overview');
if(process.env.ROW){
 await p.locator('#walk').click();await p.waitForTimeout(860);await shot('row');await shot('row2');await shot('row3');await p.goto('https://scene.invalid');await p.locator('[data-wing=agents]').waitFor()}

await p.locator('[data-wing=agents]').click();await shot('choices');
if(process.env.WALK){
 await p.locator('[data-walk=chess]').click();await p.mouse.move(216,384);await p.waitForTimeout(950);
 await shot('door');
 console.log('door', (await p.locator('body').innerText()).slice(0,210));
 await p.keyboard.down('w');
 try{await p.locator('.sv-open:not([hidden])').waitFor({timeout:52000})}finally{await p.keyboard.up('w')}
 console.log('interior', (await p.locator('body').innerText()).slice(0,190));
 await shot('room');await p.locator('.sv-open').click();await shot('choose');
}
await p.locator('[data-play=chess]').click();await p.waitForURL('**/arcade/chess');
console.log('Route',p.url());const sq=id=>p.locator('#board [aria-label^="'+id+':"]');
await sq('e2').scrollIntoViewIfNeeded();await p.locator('#board').evaluate(e=>e.scrollIntoView({block:'center',behavior:'instant'}));await shot('board');await sq('e2').click();await shot('selected');console.log('selected',await sq('e4').getAttribute('aria-label'));await sq('e4').click();await shot('move');
console.log('moved',await sq('e4').getAttribute('aria-label'),await sq('e2').getAttribute('aria-label'));
}finally{await b.close()}
})()
